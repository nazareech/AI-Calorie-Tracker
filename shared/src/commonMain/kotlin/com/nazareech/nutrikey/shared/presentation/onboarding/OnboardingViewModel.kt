package com.nazareech.nutrikey.shared.presentation.onboarding

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.NutritionCalculationInput
import com.nazareech.nutrikey.shared.domain.model.NutritionTargets
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileInput
import com.nazareech.nutrikey.shared.domain.usecase.OnboardingProfileUseCase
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

data class OnboardingUiState(
    val nickname: String = "",
    val gender: Gender = Gender.MALE,
    val birthDate: String = DEFAULT_BIRTH_DATE,
    val heightCm: Int = DEFAULT_HEIGHT_CM,
    val weightKg: Double = DEFAULT_WEIGHT_KG,
    val targetWeightKg: Double? = null,
    val activityLevel: ActivityLevel = ActivityLevel.MODERATE,
    val goalType: GoalType = GoalType.MAINTAIN,
    val selectedLanguage: AppLanguage = AppLanguage.EN,
    val medicalDisclaimerAccepted: Boolean = false,
    val livePreviewTargets: NutritionTargets? = null,
    val previewError: String? = null,
    val isSaving: Boolean = false,
    val isCompleted: Boolean = false,
    val submissionError: String? = null,
) {
    val canSubmit: Boolean
        get() = nickname.trim().isNotEmpty() &&
            medicalDisclaimerAccepted &&
            livePreviewTargets != null &&
            !isSaving

    companion object {
        const val DEFAULT_BIRTH_DATE: String = "1995-01-01"
        const val DEFAULT_HEIGHT_CM: Int = 175
        const val DEFAULT_WEIGHT_KG: Double = 75.0
    }
}

/**
 * Shared SKIE-friendly onboarding StateHolder with live [NutritionCalculator] target preview,
 * mandatory medical disclaimer confirmation (FR-1), and atomic persistence via [OnboardingProfileUseCase].
 */
class OnboardingViewModel(
    private val nutritionCalculator: NutritionCalculator,
    private val onboardingProfileUseCase: OnboardingProfileUseCase,
    private val languageManager: AppLanguageManager,
    private val dateTimeProvider: DateTimeProvider,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val _uiState = MutableStateFlow(
        recalculatePreview(
            OnboardingUiState(selectedLanguage = languageManager.currentLanguage.value),
        ),
    )
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    fun updateNickname(value: String) {
        _uiState.update { it.copy(nickname = value, submissionError = null) }
    }

    fun updateGender(gender: Gender) {
        _uiState.update { recalculatePreview(it.copy(gender = gender, submissionError = null)) }
    }

    fun updateBirthDate(isoDate: String) {
        _uiState.update { recalculatePreview(it.copy(birthDate = isoDate, submissionError = null)) }
    }

    fun updateHeightCm(heightCm: Int) {
        _uiState.update { recalculatePreview(it.copy(heightCm = heightCm, submissionError = null)) }
    }

    fun updateWeightKg(weightKg: Double) {
        _uiState.update { recalculatePreview(it.copy(weightKg = weightKg, submissionError = null)) }
    }

    fun updateTargetWeightKg(targetWeightKg: Double?) {
        _uiState.update {
            recalculatePreview(it.copy(targetWeightKg = targetWeightKg, submissionError = null))
        }
    }

    fun updateActivityLevel(activityLevel: ActivityLevel) {
        _uiState.update {
            recalculatePreview(it.copy(activityLevel = activityLevel, submissionError = null))
        }
    }

    fun updateGoalType(goalType: GoalType) {
        _uiState.update { recalculatePreview(it.copy(goalType = goalType, submissionError = null)) }
    }

    fun updateLanguage(language: AppLanguage): Job {
        _uiState.update { it.copy(selectedLanguage = language, submissionError = null) }
        return scope.launch {
            languageManager.setLanguage(
                language = language,
                updatedAtEpochMs = dateTimeProvider.nowEpochMs(),
            )
        }
    }

    fun setMedicalDisclaimerAccepted(accepted: Boolean) {
        _uiState.update {
            it.copy(medicalDisclaimerAccepted = accepted, submissionError = null)
        }
    }

    fun completeOnboarding(): Job = scope.launch {
        val current = _uiState.value
        if (current.isSaving) return@launch

        if (current.nickname.trim().isEmpty()) {
            _uiState.update { it.copy(submissionError = "Nickname must not be blank") }
            return@launch
        }
        if (!current.medicalDisclaimerAccepted) {
            _uiState.update { it.copy(submissionError = "Medical disclaimer must be accepted") }
            return@launch
        }
        if (current.livePreviewTargets == null) {
            _uiState.update {
                it.copy(submissionError = current.previewError ?: "Invalid anthropometric parameters")
            }
            return@launch
        }

        _uiState.update { it.copy(isSaving = true, submissionError = null) }

        val input = SaveUserProfileInput(
            nickname = current.nickname.trim(),
            gender = current.gender,
            birthDate = current.birthDate.trim(),
            heightCm = current.heightCm,
            currentWeightKg = current.weightKg,
            targetWeightKg = current.targetWeightKg,
            activityLevel = current.activityLevel,
            goalType = current.goalType,
            appLanguage = current.selectedLanguage,
        )

        withContext(NonCancellable) {
            onboardingProfileUseCase(input = input, recordInitialWeightLog = true).fold(
                onSuccess = {
                    _uiState.update { it.copy(isSaving = false, isCompleted = true, submissionError = null) }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            submissionError = err.message ?: "Failed to save onboarding profile",
                        )
                    }
                },
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(submissionError = null) }
    }

    fun clear() {
        scope.cancel()
    }

    private fun recalculatePreview(state: OnboardingUiState): OnboardingUiState {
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
