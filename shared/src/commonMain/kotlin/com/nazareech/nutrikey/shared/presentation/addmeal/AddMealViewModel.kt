package com.nazareech.nutrikey.shared.presentation.addmeal

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeProduct
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.BarcodeProductRepository
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealEntry
import com.nazareech.nutrikey.shared.domain.model.MealIngredientDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType
import com.nazareech.nutrikey.shared.domain.usecase.AnalyzeMealPhotoUseCase
import com.nazareech.nutrikey.shared.domain.usecase.AnalyzeMealTextUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LookupBarcodeMealDraftUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveMealUseCase
import com.nazareech.nutrikey.shared.presentation.common.PresentationAiError
import com.nazareech.nutrikey.shared.presentation.common.toPresentationAiError
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AddMealStep {
    INPUT,
    CONFIRMATION,
    SAVED,
}

data class AddMealUiState(
    val selectedMode: MealInputSource = MealInputSource.PHOTO_AI,
    val selectedDate: String,
    val selectedMealType: MealType = MealType.LUNCH,
    val step: AddMealStep = AddMealStep.INPUT,
    val activeProviderType: AiProviderType? = null,
    val activeModelId: String? = null,
    val activeProviderSupportsVision: Boolean = true,
    val activeProviderHasApiKey: Boolean = false,
    val photoComment: String = "",
    val textInput: String = "",
    val barcodeInput: String = "",
    val barcodeWeightGrams: Int = LookupBarcodeMealDraftUseCase.DEFAULT_PORTION_WEIGHT_GRAMS,
    val draft: MealDraft? = null,
    val portionMultiplier: Double = 1.0,
    val isAnalyzing: Boolean = false,
    val isSaving: Boolean = false,
    val savedMeal: MealEntry? = null,
    val visionNotSupportedWarning: PresentationAiError.VisionNotSupported? = null,
    val error: PresentationAiError? = null,
)

/**
 * Unified shared StateHolder for all 4 meal-input modes (`PHOTO_AI`, `TEXT_AI`, `BARCODE`, `MANUAL`)
 * plus editable confirmation (`MealDraft`), portion scaling (`0.5x`/`1.0x`/`1.5x` without drift),
 * ingredient editing, and explicit `VisionNotSupported` feedback for text-only AI models (FR-3).
 */
class AddMealViewModel(
    private val analyzeMealPhotoUseCase: AnalyzeMealPhotoUseCase,
    private val analyzeMealTextUseCase: AnalyzeMealTextUseCase,
    private val lookupBarcodeMealDraftUseCase: LookupBarcodeMealDraftUseCase,
    private val barcodeProductRepository: BarcodeProductRepository,
    private val saveMealUseCase: SaveMealUseCase,
    private val aiProviderRepository: AiProviderRepository,
    private val dateTimeProvider: DateTimeProvider,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val _uiState = MutableStateFlow(
        AddMealUiState(selectedDate = dateTimeProvider.todayIsoDate()),
    )
    val uiState: StateFlow<AddMealUiState> = _uiState.asStateFlow()

    private var scalingBaseDraft: MealDraft? = null
    private var activeAnalyzeJob: Job? = null

    init {
        observeActiveProvider()
    }

    fun selectMode(mode: MealInputSource) {
        _uiState.update { state ->
            state.copy(
                selectedMode = mode,
                step = AddMealStep.INPUT,
                error = null,
                visionNotSupportedWarning = computeVisionWarning(
                    mode = mode,
                    provider = state.activeProviderType,
                    modelId = state.activeModelId,
                    supportsVision = state.activeProviderSupportsVision,
                ),
            )
        }
    }

    fun selectDate(isoDate: String) {
        _uiState.update { state ->
            val updatedDraft = state.draft?.copy(date = isoDate)
            scalingBaseDraft = scalingBaseDraft?.copy(date = isoDate)
            state.copy(selectedDate = isoDate, draft = updatedDraft, error = null)
        }
    }

    fun selectMealType(mealType: MealType) {
        _uiState.update { state ->
            val updatedDraft = state.draft?.copy(mealType = mealType)
            scalingBaseDraft = scalingBaseDraft?.copy(mealType = mealType)
            state.copy(selectedMealType = mealType, draft = updatedDraft)
        }
    }

    fun updatePhotoComment(comment: String) {
        _uiState.update { it.copy(photoComment = comment, error = null) }
    }

    fun updateTextInput(text: String) {
        _uiState.update { it.copy(textInput = text, error = null) }
    }

    fun updateBarcodeInput(barcode: String) {
        _uiState.update { it.copy(barcodeInput = barcode, error = null) }
    }

    fun updateBarcodeWeightGrams(weightGrams: Int) {
        _uiState.update { it.copy(barcodeWeightGrams = weightGrams.coerceAtLeast(1), error = null) }
    }

    fun analyzePhoto(
        rawImageBytes: ByteArray,
        commentOverride: String? = null,
    ): Job {
        activeAnalyzeJob?.cancel()
        val job = scope.launch {
            val state = _uiState.value
            val provider = state.activeProviderType
            val modelId = state.activeModelId
            if (provider != null && modelId != null && !state.activeProviderSupportsVision) {
                val visionErr = PresentationAiError.VisionNotSupported(provider, modelId)
                _uiState.update {
                    it.copy(
                        selectedMode = MealInputSource.PHOTO_AI,
                        isAnalyzing = false,
                        visionNotSupportedWarning = visionErr,
                        error = visionErr,
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    selectedMode = MealInputSource.PHOTO_AI,
                    isAnalyzing = true,
                    error = null,
                )
            }

            val comment = commentOverride ?: state.photoComment
            analyzeMealPhotoUseCase(
                rawImageBytes = rawImageBytes,
                userComment = comment.takeIf { it.isNotBlank() },
                mealType = state.selectedMealType,
                date = state.selectedDate,
            ).fold(
                onSuccess = { draft -> enterConfirmation(draft) },
                onFailure = { err ->
                    val mapped = err.toPresentationAiError()
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            visionNotSupportedWarning = mapped as? PresentationAiError.VisionNotSupported
                                ?: it.visionNotSupportedWarning,
                            error = mapped,
                        )
                    }
                },
            )
        }
        activeAnalyzeJob = job
        return job
    }

    fun analyzeText(textOverride: String? = null): Job {
        activeAnalyzeJob?.cancel()
        val job = scope.launch {
            val state = _uiState.value
            val description = (textOverride ?: state.textInput).trim()
            if (description.isEmpty()) {
                _uiState.update {
                    it.copy(error = PresentationAiError.ValidationError("Meal description must not be blank"))
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    selectedMode = MealInputSource.TEXT_AI,
                    textInput = description,
                    isAnalyzing = true,
                    error = null,
                )
            }

            analyzeMealTextUseCase(
                mealDescription = description,
                mealType = state.selectedMealType,
                date = state.selectedDate,
            ).fold(
                onSuccess = { draft -> enterConfirmation(draft) },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            error = err.toPresentationAiError(),
                        )
                    }
                },
            )
        }
        activeAnalyzeJob = job
        return job
    }

    fun lookupBarcode(
        barcodeOverride: String? = null,
        weightGramsOverride: Int? = null,
        forceRefresh: Boolean = false,
    ): Job {
        activeAnalyzeJob?.cancel()
        val job = scope.launch {
            val state = _uiState.value
            val code = (barcodeOverride ?: state.barcodeInput).trim()
            val grams = weightGramsOverride ?: state.barcodeWeightGrams

            _uiState.update {
                it.copy(
                    selectedMode = MealInputSource.BARCODE,
                    barcodeInput = code,
                    barcodeWeightGrams = grams,
                    isAnalyzing = true,
                    error = null,
                )
            }

            lookupBarcodeMealDraftUseCase(
                barcode = code,
                weightGrams = grams,
                mealType = state.selectedMealType,
                date = state.selectedDate,
                forceRefresh = forceRefresh,
            ).fold(
                onSuccess = { draft -> enterConfirmation(draft) },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            error = err.toPresentationAiError(),
                        )
                    }
                },
            )
        }
        activeAnalyzeJob = job
        return job
    }

    /**
     * Fallback flow when a scanned barcode is missing in Open Food Facts: caches the user-entered
     * product locally into `barcode_products_cache` and opens the confirmation draft immediately.
     */
    fun saveManualBarcodeProduct(
        barcode: String,
        productName: String,
        brand: String?,
        kcalPer100g: Int,
        proteinPer100g: Double,
        fatPer100g: Double,
        carbsPer100g: Double,
        portionWeightGrams: Int = _uiState.value.barcodeWeightGrams,
    ): Job = scope.launch {
        _uiState.update { it.copy(isAnalyzing = true, error = null) }
        val product = BarcodeProduct(
            barcode = barcode,
            productName = productName,
            brand = brand,
            kcalPer100g = kcalPer100g,
            proteinPer100g = proteinPer100g,
            fatPer100g = fatPer100g,
            carbsPer100g = carbsPer100g,
        )
        barcodeProductRepository.saveManualProduct(product).fold(
            onSuccess = { saved ->
                val state = _uiState.value
                val draft = lookupBarcodeMealDraftUseCase.createDraftFromProduct(
                    product = saved,
                    weightGrams = portionWeightGrams.coerceAtLeast(1),
                    mealType = state.selectedMealType,
                    date = state.selectedDate,
                )
                enterConfirmation(draft)
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        error = err.toPresentationAiError(),
                    )
                }
            },
        )
    }

    fun startManualDraft(
        dishName: String = "",
        totalCalories: Int = 0,
        proteinGrams: Double = 0.0,
        fatGrams: Double = 0.0,
        carbsGrams: Double = 0.0,
        portionWeightGrams: Int? = null,
    ) {
        val state = _uiState.value
        val manualDraft = MealDraft(
            date = state.selectedDate,
            mealType = state.selectedMealType,
            inputSource = MealInputSource.MANUAL,
            dishName = dishName,
            totalCalories = totalCalories.coerceAtLeast(0),
            proteinGrams = proteinGrams.coerceAtLeast(0.0),
            fatGrams = fatGrams.coerceAtLeast(0.0),
            carbsGrams = carbsGrams.coerceAtLeast(0.0),
            portionWeightGrams = portionWeightGrams,
            isManuallyEdited = true,
        )
        _uiState.update { it.copy(selectedMode = MealInputSource.MANUAL) }
        enterConfirmation(manualDraft)
    }

    fun openExistingMealForEditing(meal: MealEntry) {
        val draft = MealDraft(
            existingMealId = meal.id,
            date = meal.date,
            mealType = meal.mealType,
            inputSource = meal.inputSource,
            dishName = meal.dishName,
            userComment = meal.userComment,
            totalCalories = meal.totalCalories,
            proteinGrams = meal.proteinGrams,
            fatGrams = meal.fatGrams,
            carbsGrams = meal.carbsGrams,
            ingredients = meal.ingredients.map {
                MealIngredientDraft(
                    id = it.id,
                    name = it.name,
                    weightGrams = it.weightGrams,
                    calories = it.calories,
                    proteinGrams = it.proteinGrams,
                    fatGrams = it.fatGrams,
                    carbsGrams = it.carbsGrams,
                )
            },
            existingPhotoLocalPath = meal.photoLocalPath,
            isManuallyEdited = meal.isManuallyEdited,
        )
        _uiState.update {
            it.copy(
                selectedMode = meal.inputSource,
                selectedDate = meal.date,
                selectedMealType = meal.mealType,
            )
        }
        enterConfirmation(draft)
    }

    fun applyPortionMultiplier(multiplier: Double) {
        if (!multiplier.isFinite() || multiplier <= 0.0) return
        val base = scalingBaseDraft ?: _uiState.value.draft ?: return
        val scaled = if (multiplier == 1.0) base else base.scalePortion(multiplier)
        _uiState.update {
            it.copy(
                draft = scaled,
                portionMultiplier = multiplier,
                error = null,
            )
        }
    }

    fun updateDraftFields(
        dishName: String? = null,
        totalCalories: Int? = null,
        proteinGrams: Double? = null,
        fatGrams: Double? = null,
        carbsGrams: Double? = null,
        mealType: MealType? = null,
    ) {
        val current = _uiState.value.draft ?: return
        val edited = current.copy(
            dishName = dishName ?: current.dishName,
            totalCalories = (totalCalories ?: current.totalCalories).coerceAtLeast(0),
            proteinGrams = (proteinGrams ?: current.proteinGrams).coerceAtLeast(0.0),
            fatGrams = (fatGrams ?: current.fatGrams).coerceAtLeast(0.0),
            carbsGrams = (carbsGrams ?: current.carbsGrams).coerceAtLeast(0.0),
            mealType = mealType ?: current.mealType,
            isManuallyEdited = true,
        )
        scalingBaseDraft = edited
        _uiState.update {
            it.copy(
                selectedMealType = edited.mealType,
                draft = edited,
                portionMultiplier = 1.0,
                error = null,
            )
        }
    }

    fun updateIngredient(index: Int, ingredient: MealIngredientDraft) {
        val current = _uiState.value.draft ?: return
        if (index !in current.ingredients.indices) return
        val updatedList = current.ingredients.toMutableList().apply { set(index, ingredient) }
        val recalculated = current.copy(ingredients = updatedList).recalculateTotalsFromIngredients()
        scalingBaseDraft = recalculated
        _uiState.update {
            it.copy(draft = recalculated, portionMultiplier = 1.0, error = null)
        }
    }

    fun addIngredient(ingredient: MealIngredientDraft) {
        val current = _uiState.value.draft ?: return
        val recalculated = current.copy(ingredients = current.ingredients + ingredient)
            .recalculateTotalsFromIngredients()
        scalingBaseDraft = recalculated
        _uiState.update {
            it.copy(draft = recalculated, portionMultiplier = 1.0, error = null)
        }
    }

    fun removeIngredient(index: Int) {
        val current = _uiState.value.draft ?: return
        if (index !in current.ingredients.indices) return
        val updatedList = current.ingredients.toMutableList().apply { removeAt(index) }
        val updatedDraft = if (updatedList.isEmpty()) {
            current.copy(ingredients = emptyList(), isManuallyEdited = true)
        } else {
            current.copy(ingredients = updatedList).recalculateTotalsFromIngredients()
        }
        scalingBaseDraft = updatedDraft
        _uiState.update {
            it.copy(draft = updatedDraft, portionMultiplier = 1.0, error = null)
        }
    }

    fun saveCurrentDraft(): Job = scope.launch {
        val draft = _uiState.value.draft ?: run {
            _uiState.update {
                it.copy(error = PresentationAiError.ValidationError("No meal draft to save"))
            }
            return@launch
        }
        if (_uiState.value.isSaving) return@launch

        _uiState.update { it.copy(isSaving = true, error = null) }
        saveMealUseCase(draft).fold(
            onSuccess = { saved ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        savedMeal = saved,
                        step = AddMealStep.SAVED,
                        error = null,
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        error = err.toPresentationAiError(),
                    )
                }
            },
        )
    }

    fun backToInput() {
        scalingBaseDraft = null
        _uiState.update {
            it.copy(
                step = AddMealStep.INPUT,
                draft = null,
                portionMultiplier = 1.0,
                savedMeal = null,
                error = null,
            )
        }
    }

    fun resetForMode(
        mode: MealInputSource,
        date: String = dateTimeProvider.todayIsoDate(),
    ) {
        activeAnalyzeJob?.cancel()
        scalingBaseDraft = null
        _uiState.update { state ->
            state.copy(
                selectedMode = mode,
                selectedDate = date,
                step = AddMealStep.INPUT,
                photoComment = "",
                textInput = "",
                barcodeInput = "",
                draft = null,
                portionMultiplier = 1.0,
                isAnalyzing = false,
                isSaving = false,
                savedMeal = null,
                error = null,
                visionNotSupportedWarning = computeVisionWarning(
                    mode = mode,
                    provider = state.activeProviderType,
                    modelId = state.activeModelId,
                    supportsVision = state.activeProviderSupportsVision,
                ),
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    fun clear() {
        scope.cancel()
    }

    private fun enterConfirmation(draft: MealDraft) {
        scalingBaseDraft = draft
        _uiState.update {
            it.copy(
                isAnalyzing = false,
                draft = draft,
                portionMultiplier = 1.0,
                step = AddMealStep.CONFIRMATION,
                error = null,
            )
        }
    }

    private fun observeActiveProvider() {
        scope.launch {
            aiProviderRepository.observeActiveProviderSettings().collect { active ->
                _uiState.update { state ->
                    val supportsVision = active?.supportsVision ?: true
                    state.copy(
                        activeProviderType = active?.providerType,
                        activeModelId = active?.selectedModel,
                        activeProviderSupportsVision = supportsVision,
                        activeProviderHasApiKey = active?.hasApiKey ?: false,
                        visionNotSupportedWarning = computeVisionWarning(
                            mode = state.selectedMode,
                            provider = active?.providerType,
                            modelId = active?.selectedModel,
                            supportsVision = supportsVision,
                        ),
                    )
                }
            }
        }
    }

    private fun computeVisionWarning(
        mode: MealInputSource,
        provider: AiProviderType?,
        modelId: String?,
        supportsVision: Boolean,
    ): PresentationAiError.VisionNotSupported? {
        if (mode != MealInputSource.PHOTO_AI || supportsVision) return null
        if (provider == null || modelId == null) return null
        return PresentationAiError.VisionNotSupported(provider = provider, modelId = modelId)
    }
}
