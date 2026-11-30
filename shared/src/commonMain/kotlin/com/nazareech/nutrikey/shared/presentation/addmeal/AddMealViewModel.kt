package com.nazareech.nutrikey.shared.presentation.addmeal

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeProduct
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.BarcodeProductRepository
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealEntry
import com.nazareech.nutrikey.shared.domain.model.MealIngredientDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType
import com.nazareech.nutrikey.shared.domain.model.roundToOneDecimal
import com.nazareech.nutrikey.shared.domain.model.roundToTwoDecimals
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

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
    val isEditingExistingMeal: Boolean = false,
    val isLoadingExistingMeal: Boolean = false,
    val totalGrams: Int? = null,
)

/**
 * Unified shared StateHolder for all 4 meal-input modes (`PHOTO_AI`, `TEXT_AI`, `BARCODE`, `MANUAL`),
 * editing logged meals (`openForEdit` / `openExistingMealForEditing`), editable confirmation
 * (`MealDraft`), non-drifting portion scaling (`applyPortionMultiplier` / `addPortion`),
 * proportional gram scaling (`updateIngredientGrams` / `updateTotalGrams`), and explicit
 * `VisionNotSupported` feedback for text-only AI models (FR-3).
 */
class AddMealViewModel(
    private val analyzeMealPhotoUseCase: AnalyzeMealPhotoUseCase,
    private val analyzeMealTextUseCase: AnalyzeMealTextUseCase,
    private val lookupBarcodeMealDraftUseCase: LookupBarcodeMealDraftUseCase,
    private val barcodeProductRepository: BarcodeProductRepository,
    private val mealRepository: MealRepository,
    private val saveMealUseCase: SaveMealUseCase,
    private val aiProviderRepository: AiProviderRepository,
    private val dateTimeProvider: DateTimeProvider,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private data class IngredientPerGramBasis(
        val caloriesPerGram: Double,
        val proteinPerGram: Double,
        val fatPerGram: Double,
        val carbsPerGram: Double,
    )

    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val _uiState = MutableStateFlow(
        AddMealUiState(selectedDate = dateTimeProvider.todayIsoDate()),
    )
    val uiState: StateFlow<AddMealUiState> = _uiState.asStateFlow()

    private var scalingBaseDraft: MealDraft? = null
    private var ingredientPerGramBases: List<IngredientPerGramBasis?> = emptyList()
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

    fun openForEdit(mealId: String): Job {
        activeAnalyzeJob?.cancel()
        scalingBaseDraft = null
        ingredientPerGramBases = emptyList()
        val job = scope.launch {
            _uiState.update {
                it.copy(
                    isEditingExistingMeal = true,
                    isLoadingExistingMeal = true,
                    isAnalyzing = false,
                    isSaving = false,
                    draft = null,
                    totalGrams = null,
                    savedMeal = null,
                    portionMultiplier = 1.0,
                    error = null,
                )
            }

            val existing = mealRepository.getMealById(mealId)
            if (existing != null) {
                openExistingMealForEditing(existing)
            } else {
                _uiState.update {
                    it.copy(
                        isEditingExistingMeal = true,
                        isLoadingExistingMeal = false,
                        error = PresentationAiError.ValidationError("Meal not found"),
                    )
                }
            }
        }
        activeAnalyzeJob = job
        return job
    }

    fun openExistingMealForEditing(meal: MealEntry) {
        val ingredients = meal.ingredients.map {
            MealIngredientDraft(
                id = it.id,
                name = it.name,
                weightGrams = it.weightGrams,
                calories = it.calories,
                proteinGrams = it.proteinGrams,
                fatGrams = it.fatGrams,
                carbsGrams = it.carbsGrams,
            )
        }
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
            ingredients = ingredients,
            existingPhotoLocalPath = meal.photoLocalPath,
            isManuallyEdited = meal.isManuallyEdited,
            portionWeightGrams = ingredients.sumOf { it.weightGrams }.takeIf { it > 0 },
        )
        _uiState.update {
            it.copy(
                selectedMode = meal.inputSource,
                selectedDate = meal.date,
                selectedMealType = meal.mealType,
                isEditingExistingMeal = true,
                isLoadingExistingMeal = false,
            )
        }
        enterConfirmation(draft, isEditingExistingMeal = true)
    }

    fun applyPortionMultiplier(multiplier: Double) {
        if (!multiplier.isFinite() || multiplier <= 0.0) return
        val base = scalingBaseDraft ?: _uiState.value.draft ?: return
        val clamped = roundToTwoDecimals(
            multiplier.coerceIn(MIN_PORTION_MULTIPLIER, MAX_PORTION_MULTIPLIER),
        )
        val scaled = if (clamped == 1.0) base else base.scalePortion(clamped)
        _uiState.update {
            it.copy(
                draft = scaled,
                portionMultiplier = clamped,
                totalGrams = scaled.effectiveTotalGrams,
                error = null,
            )
        }
    }

    fun addPortion(delta: Double) {
        if (!delta.isFinite() || delta == 0.0) return
        if (_uiState.value.draft == null) return
        val nextMultiplier = roundToTwoDecimals(
            (_uiState.value.portionMultiplier + delta)
                .coerceIn(MIN_PORTION_MULTIPLIER, MAX_PORTION_MULTIPLIER),
        )
        applyPortionMultiplier(nextMultiplier)
    }

    fun updateTotalGrams(newTotalGrams: Int) {
        if (newTotalGrams <= 0) return
        val current = _uiState.value.draft ?: return
        val base = scalingBaseDraft ?: current
        val baseTotalGrams = base.effectiveTotalGrams ?: return
        if (current.effectiveTotalGrams == newTotalGrams) return

        val scaled = if (newTotalGrams == baseTotalGrams) {
            base
        } else {
            base.scaleToTotalGrams(newTotalGrams)
        }
        val ratio = roundToTwoDecimals(newTotalGrams.toDouble() / baseTotalGrams.toDouble())
        _uiState.update {
            it.copy(
                draft = scaled,
                portionMultiplier = ratio,
                totalGrams = scaled.effectiveTotalGrams,
                error = null,
            )
        }
    }

    fun updateIngredientGrams(index: Int, newGrams: Int) {
        val current = _uiState.value.draft ?: return
        if (index !in current.ingredients.indices) return
        val clampedGrams = newGrams.coerceAtLeast(0)
        val existingIngredient = current.ingredients[index]
        if (existingIngredient.weightGrams == clampedGrams) return

        val bases = alignedIngredientBases(current.ingredients)
        val basis = bases[index] ?: buildIngredientBasis(existingIngredient)

        val updatedIngredient = if (basis != null) {
            existingIngredient.copy(
                weightGrams = clampedGrams,
                calories = if (clampedGrams == 0) 0 else (basis.caloriesPerGram * clampedGrams).roundToInt(),
                proteinGrams = if (clampedGrams == 0) 0.0 else roundToOneDecimal(basis.proteinPerGram * clampedGrams),
                fatGrams = if (clampedGrams == 0) 0.0 else roundToOneDecimal(basis.fatPerGram * clampedGrams),
                carbsGrams = if (clampedGrams == 0) 0.0 else roundToOneDecimal(basis.carbsPerGram * clampedGrams),
            )
        } else {
            existingIngredient.copy(weightGrams = clampedGrams)
        }

        val updatedBases = bases.toMutableList()
        updatedBases[index] = basis ?: buildIngredientBasisIfNutritive(updatedIngredient)
        ingredientPerGramBases = updatedBases

        val updatedList = current.ingredients.toMutableList().apply { set(index, updatedIngredient) }
        val recalculated = current.copy(ingredients = updatedList).recalculateTotalsFromIngredients()
        scalingBaseDraft = recalculated
        _uiState.update {
            it.copy(
                draft = recalculated,
                portionMultiplier = 1.0,
                totalGrams = recalculated.effectiveTotalGrams,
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
        val nextDishName = dishName ?: current.dishName
        val nextCalories = (totalCalories ?: current.totalCalories).coerceAtLeast(0)
        val nextProtein = (proteinGrams ?: current.proteinGrams).coerceAtLeast(0.0)
        val nextFat = (fatGrams ?: current.fatGrams).coerceAtLeast(0.0)
        val nextCarbs = (carbsGrams ?: current.carbsGrams).coerceAtLeast(0.0)
        val nextMealType = mealType ?: current.mealType

        val nutritionChanged = nextCalories != current.totalCalories ||
            abs(nextProtein - current.proteinGrams) > 1e-6 ||
            abs(nextFat - current.fatGrams) > 1e-6 ||
            abs(nextCarbs - current.carbsGrams) > 1e-6
        val metadataChanged = nextDishName != current.dishName || nextMealType != current.mealType
        if (!nutritionChanged && !metadataChanged) return

        val edited = current.copy(
            dishName = nextDishName,
            totalCalories = nextCalories,
            proteinGrams = nextProtein,
            fatGrams = nextFat,
            carbsGrams = nextCarbs,
            mealType = nextMealType,
            isManuallyEdited = true,
        )

        if (nutritionChanged) {
            scalingBaseDraft = edited
            _uiState.update {
                it.copy(
                    selectedMealType = edited.mealType,
                    draft = edited,
                    portionMultiplier = 1.0,
                    totalGrams = edited.effectiveTotalGrams,
                    error = null,
                )
            }
        } else {
            scalingBaseDraft = scalingBaseDraft?.copy(
                dishName = edited.dishName,
                mealType = edited.mealType,
                isManuallyEdited = true,
            ) ?: edited
            _uiState.update {
                it.copy(
                    selectedMealType = edited.mealType,
                    draft = edited,
                    error = null,
                )
            }
        }
    }

    fun updateIngredient(index: Int, ingredient: MealIngredientDraft) {
        val current = _uiState.value.draft ?: return
        if (index !in current.ingredients.indices) return
        val bases = alignedIngredientBases(current.ingredients).toMutableList()
        bases[index] = if (ingredient.weightGrams > 0) {
            buildIngredientBasis(ingredient)
        } else {
            bases[index]
        }
        ingredientPerGramBases = bases

        val updatedList = current.ingredients.toMutableList().apply { set(index, ingredient) }
        val recalculated = current.copy(ingredients = updatedList).recalculateTotalsFromIngredients()
        scalingBaseDraft = recalculated
        _uiState.update {
            it.copy(
                draft = recalculated,
                portionMultiplier = 1.0,
                totalGrams = recalculated.effectiveTotalGrams,
                error = null,
            )
        }
    }

    fun addIngredient(ingredient: MealIngredientDraft) {
        val current = _uiState.value.draft ?: return
        val bases = alignedIngredientBases(current.ingredients)
        ingredientPerGramBases = bases + buildIngredientBasis(ingredient)

        val recalculated = current.copy(ingredients = current.ingredients + ingredient)
            .recalculateTotalsFromIngredients()
        scalingBaseDraft = recalculated
        _uiState.update {
            it.copy(
                draft = recalculated,
                portionMultiplier = 1.0,
                totalGrams = recalculated.effectiveTotalGrams,
                error = null,
            )
        }
    }

    fun removeIngredient(index: Int) {
        val current = _uiState.value.draft ?: return
        if (index !in current.ingredients.indices) return
        val bases = alignedIngredientBases(current.ingredients).toMutableList()
        bases.removeAt(index)
        ingredientPerGramBases = bases

        val updatedList = current.ingredients.toMutableList().apply { removeAt(index) }
        val updatedDraft = if (updatedList.isEmpty()) {
            current.copy(
                ingredients = emptyList(),
                portionWeightGrams = null,
                isManuallyEdited = true,
            )
        } else {
            current.copy(ingredients = updatedList).recalculateTotalsFromIngredients()
        }
        scalingBaseDraft = updatedDraft
        _uiState.update {
            it.copy(
                draft = updatedDraft,
                portionMultiplier = 1.0,
                totalGrams = updatedDraft.effectiveTotalGrams,
                error = null,
            )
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
        val result = withContext(NonCancellable) {
            saveMealUseCase(draft)
        }
        result.fold(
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
        ingredientPerGramBases = emptyList()
        _uiState.update {
            it.copy(
                step = AddMealStep.INPUT,
                draft = null,
                portionMultiplier = 1.0,
                totalGrams = null,
                isEditingExistingMeal = false,
                isLoadingExistingMeal = false,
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
        ingredientPerGramBases = emptyList()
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
                totalGrams = null,
                isEditingExistingMeal = false,
                isLoadingExistingMeal = false,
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

    private fun enterConfirmation(
        draft: MealDraft,
        isEditingExistingMeal: Boolean = draft.existingMealId != null,
    ) {
        scalingBaseDraft = draft
        ingredientPerGramBases = draft.ingredients.map(::buildIngredientBasis)
        _uiState.update {
            it.copy(
                isAnalyzing = false,
                isLoadingExistingMeal = false,
                isEditingExistingMeal = isEditingExistingMeal,
                draft = draft,
                portionMultiplier = 1.0,
                totalGrams = draft.effectiveTotalGrams,
                step = AddMealStep.CONFIRMATION,
                error = null,
            )
        }
    }

    private fun alignedIngredientBases(
        ingredients: List<MealIngredientDraft>,
    ): List<IngredientPerGramBasis?> {
        if (ingredientPerGramBases.size == ingredients.size) {
            return ingredientPerGramBases
        }
        return ingredients.mapIndexed { idx, ingredient ->
            ingredientPerGramBases.getOrNull(idx) ?: buildIngredientBasis(ingredient)
        }
    }

    private fun buildIngredientBasis(ingredient: MealIngredientDraft): IngredientPerGramBasis? {
        if (ingredient.weightGrams <= 0) return null
        val grams = ingredient.weightGrams.toDouble()
        return IngredientPerGramBasis(
            caloriesPerGram = ingredient.calories.toDouble() / grams,
            proteinPerGram = ingredient.proteinGrams / grams,
            fatPerGram = ingredient.fatGrams / grams,
            carbsPerGram = ingredient.carbsGrams / grams,
        )
    }

    private fun buildIngredientBasisIfNutritive(
        ingredient: MealIngredientDraft,
    ): IngredientPerGramBasis? {
        if (ingredient.weightGrams <= 0) return null
        val hasNutrition = ingredient.calories > 0 ||
            ingredient.proteinGrams > 0.0 ||
            ingredient.fatGrams > 0.0 ||
            ingredient.carbsGrams > 0.0
        return if (hasNutrition) buildIngredientBasis(ingredient) else null
    }

    companion object {
        const val MIN_PORTION_MULTIPLIER = 0.25
        const val MAX_PORTION_MULTIPLIER = 10.0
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
