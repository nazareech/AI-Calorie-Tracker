package com.nazareech.nutrikey.shared.presentation.profile

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.NutritionCalculationInput
import com.nazareech.nutrikey.shared.domain.model.NutritionTargets
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileInput
import com.nazareech.nutrikey.shared.domain.usecase.SaveUserProfileUseCase
import com.nazareech.nutrikey.shared.presentation.onboarding.OnboardingUiState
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
import kotlinx.datetime.LocalDate

data class EditProfileUiState(
    val isLoading: Boolean = true,
    val hasLoadedProfile: Boolean = false,
    val nickname: String = "",
    val gender: Gender = Gender.MALE,
    val birthDate: String = OnboardingUiState.DEFAULT_BIRTH_DATE,
    val heightCm: Int = OnboardingUiState.DEFAULT_HEIGHT_CM,
    val weightKg: Double = OnboardingUiState.DEFAULT_WEIGHT_KG,
    val targetWeightKg: Double? = null,
    val activityLevel: ActivityLevel = ActivityLevel.MODERATE,
    val goalType: GoalType = GoalType.MAINTAIN,
    val livePreviewTargets: NutritionTargets? = null,
    val previewError: String? = null,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    val submissionError: String? = null,
) {
    val canSubmit: Boolean
        get() = hasLoadedProfile &&
            nickname.trim().isNotEmpty() &&
            livePreviewTargets != null &&
            !isSaving
}

/**
 * Shared SKIE-friendly StateHolder for editing an existing user profile and body goals.
 * Loads the persisted [com.nazareech.nutrikey.shared.domain.model.UserProfile], displays
 * live recalculated targets via [NutritionCalculator] before saving, and persists changes
 * through [SaveUserProfileUseCase] inside [NonCancellable] (updating only today's
 * `daily_target_snapshots` while keeping historical past snapshots untouched).
 */
class EditProfileViewModel(
    private val userProfileRepository: UserProfileRepository,
    private val saveUserProfileUseCase: SaveUserProfileUseCase,
    private val nutritionCalculator: NutritionCalculator,
    private val dateTimeProvider: DateTimeProvider,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val _uiState = MutableStateFlow(EditProfileUiState())
    val uiState: StateFlow<EditProfileUiState> = _uiState.asStateFlow()

    init {
        loadCurrentProfile()
    }

    fun loadCurrentProfile(): Job = scope.launch {
        _uiState.update { it.copy(isLoading = true, submissionError = null, isSaved = false) }
        val existing = userProfileRepository.getProfile()
        if (existing == null) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    hasLoadedProfile = false,
                    submissionError = "Profile not found",
                )
            }
            return@launch
        }
        _uiState.update { state ->
            recalculatePreview(
                state.copy(
                    isLoading = false,
                    hasLoadedProfile = true,
                    nickname = existing.nickname,
                    gender = existing.gender,
                    birthDate = existing.birthDate,
                    heightCm = existing.heightCm,
                    weightKg = existing.currentWeightKg,
                    targetWeightKg = existing.targetWeightKg,
                    activityLevel = existing.activityLevel,
                    goalType = existing.goalType,
                    submissionError = null,
                    isSaved = false,
                ),
            )
        }
    }

    fun updateNickname(value: String) {
        _uiState.update { it.copy(nickname = value, submissionError = null, isSaved = false) }
    }

    fun updateGender(gender: Gender) {
        _uiState.update {
            recalculatePreview(it.copy(gender = gender, submissionError = null, isSaved = false))
        }
    }

    fun updateBirthDate(isoDate: String) {
        _uiState.update {
            recalculatePreview(it.copy(birthDate = isoDate, submissionError = null, isSaved = false))
        }
    }

    fun updateHeightCm(heightCm: Int) {
        _uiState.update {
            recalculatePreview(it.copy(heightCm = heightCm, submissionError = null, isSaved = false))
        }
    }

    fun updateWeightKg(weightKg: Double) {
        _uiState.update {
            recalculatePreview(it.copy(weightKg = weightKg, submissionError = null, isSaved = false))
        }
    }

    fun updateTargetWeightKg(targetWeightKg: Double?) {
        _uiState.update {
            recalculatePreview(it.copy(targetWeightKg = targetWeightKg, submissionError = null, isSaved = false))
        }
    }

    fun updateActivityLevel(activityLevel: ActivityLevel) {
        _uiState.update {
            recalculatePreview(it.copy(activityLevel = activityLevel, submissionError = null, isSaved = false))
        }
    }

    fun updateGoalType(goalType: GoalType) {
        _uiState.update {
            recalculatePreview(it.copy(goalType = goalType, submissionError = null, isSaved = false))
        }
    }

    fun saveProfile(): Job = scope.launch {
        val current = _uiState.value
        if (current.isSaving || !current.hasLoadedProfile) return@launch

        if (current.nickname.trim().isEmpty()) {
            _uiState.update { it.copy(submissionError = "Nickname must not be blank") }
            return@launch
        }
        if (current.livePreviewTargets == null) {
            _uiState.update {
                it.copy(submissionError = current.previewError ?: "Invalid anthropometric parameters")
            }
            return@launch
        }

        _uiState.update { it.copy(isSaving = true, submissionError = null, isSaved = false) }

        val input = SaveUserProfileInput(
            nickname = current.nickname.trim(),
            gender = current.gender,
            birthDate = current.birthDate.trim(),
            heightCm = current.heightCm,
            currentWeightKg = current.weightKg,
            targetWeightKg = current.targetWeightKg,
            activityLevel = current.activityLevel,
            goalType = current.goalType,
            appLanguage = null,
        )

        withContext(NonCancellable) {
            saveUserProfileUseCase(input).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            isSaved = true,
                            submissionError = null,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            isSaved = false,
                            submissionError = err.message ?: "Failed to save profile",
                        )
                    }
                },
            )
        }
    }

    fun consumeSavedFlag() {
        _uiState.update { it.copy(isSaved = false) }
    }

    fun clearError() {
        _uiState.update { it.copy(submissionError = null) }
    }

    fun clear() {
        scope.cancel()
    }

    private fun recalculatePreview(state: EditProfileUiState): EditProfileUiState {
        return try {
            val parsedBirthDate = LocalDate.parse(state.birthDate.trim())
            val ageYears = nutritionCalculator.calculateAgeYears(
                birthDate = parsedBirthDate,
                referenceDate = dateTimeProvider.todayLocalDate(),
            )
            state.targetWeightKg?.let { target ->
                require(target.isFinite() && target in NutritionCalculator.MIN_WEIGHT_KG..NutritionCalculator.MAX_WEIGHT_KG) {
                    "Target weight must be within ${NutritionCalculator.MIN_WEIGHT_KG}..${NutritionCalculator.MAX_WEIGHT_KG} kg"
                }
            }
            val calculated = nutritionCalculator.calculate(
                NutritionCalculationInput(
                    gender = state.gender,
                    ageYears = ageYears,
                    heightCm = state.heightCm,
                    weightKg = state.weightKg,
                    activityLevel = state.activityLevel,
                    goalType = state.goalType,
                ),
            )
            state.copy(livePreviewTargets = calculated, previewError = null)
        } catch (e: IllegalArgumentException) {
            state.copy(livePreviewTargets = null, previewError = e.message ?: "Invalid parameters")
        }
    }
}
