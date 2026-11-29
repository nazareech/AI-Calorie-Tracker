package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.notifications.NoOpProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.widget.NoOpTodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.DailyTargets
import com.nazareech.nutrikey.shared.domain.model.NutritionCalculationInput
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileInput
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileResult
import com.nazareech.nutrikey.shared.domain.model.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate

/**
 * Calculates daily nutrition targets via [NutritionCalculator], persists `user_profile`, and creates
 * or updates `daily_target_snapshots` strictly for the current local date (never altering past snapshots).
 */
class SaveUserProfileUseCase(
    private val userProfileRepository: UserProfileRepository,
    private val nutritionCalculator: NutritionCalculator,
    private val languageManager: AppLanguageManager,
    private val dateTimeProvider: DateTimeProvider,
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
    private val notificationRescheduler: ProgressNotificationRescheduler = NoOpProgressNotificationRescheduler,
) {
    suspend operator fun invoke(input: SaveUserProfileInput): Result<SaveUserProfileResult> {
        val saved = saveProfileOnly(input)
        if (saved.isSuccess) {
            publishPostCommitEffects()
        }
        return saved
    }

    /**
     * Persists `user_profile` and today's `daily_target_snapshots` without running reactive
     * post-commit side effects (`WidgetSnapshotPublisher`, `RescheduleNotificationsUseCase`).
     * Callers executing inside a larger SQLite transaction MUST call [publishPostCommitEffects]
     * only after the transaction has committed and released the writer connection.
     */
    internal suspend fun saveProfileOnly(input: SaveUserProfileInput): Result<SaveUserProfileResult> {
        val trimmedNickname = input.nickname.trim()
        if (trimmedNickname.isEmpty()) {
            return Result.failure(IllegalArgumentException("Nickname must not be blank"))
        }
        val normalizedBirthDate = validateIsoDate(input.birthDate).getOrElse { return Result.failure(it) }

        input.targetWeightKg?.let { targetWeight ->
            if (!targetWeight.isFinite() ||
                targetWeight !in NutritionCalculator.MIN_WEIGHT_KG..NutritionCalculator.MAX_WEIGHT_KG
            ) {
                return Result.failure(
                    IllegalArgumentException(
                        "Target weight must be within ${NutritionCalculator.MIN_WEIGHT_KG}..${NutritionCalculator.MAX_WEIGHT_KG} kg",
                    ),
                )
            }
        }
        input.customWaterTargetMl?.let { customWater ->
            if (customWater !in MIN_CUSTOM_WATER_TARGET_ML..MAX_CUSTOM_WATER_TARGET_ML) {
                return Result.failure(
                    IllegalArgumentException(
                        "Custom water target must be within $MIN_CUSTOM_WATER_TARGET_ML..$MAX_CUSTOM_WATER_TARGET_ML ml",
                    ),
                )
            }
        }

        return try {
            val today = dateTimeProvider.todayLocalDate()
            val todayIso = today.toString()
            val ageYears = nutritionCalculator.calculateAgeYears(
                birthDate = LocalDate.parse(normalizedBirthDate),
                referenceDate = today,
            )
            val calculatedTargets = nutritionCalculator.calculate(
                NutritionCalculationInput(
                    gender = input.gender,
                    ageYears = ageYears,
                    heightCm = input.heightCm,
                    weightKg = input.currentWeightKg,
                    activityLevel = input.activityLevel,
                    goalType = input.goalType,
                    customMacroSplit = input.customMacroSplit,
                ),
            )
            val effectiveWaterTarget = input.customWaterTargetMl ?: calculatedTargets.waterTargetMl
            val effectiveTargets = calculatedTargets.copy(waterTargetMl = effectiveWaterTarget)

            val existing = userProfileRepository.getProfile()
            val effectiveLanguage = input.appLanguage
                ?: existing?.appLanguage
                ?: languageManager.currentLanguage.value
            val nowMs = dateTimeProvider.nowEpochMs()

            val profile = UserProfile(
                nickname = trimmedNickname,
                gender = input.gender,
                birthDate = normalizedBirthDate,
                heightCm = input.heightCm,
                currentWeightKg = input.currentWeightKg,
                targetWeightKg = input.targetWeightKg,
                activityLevel = input.activityLevel,
                goalType = input.goalType,
                dailyCalorieTarget = effectiveTargets.dailyCalorieTarget,
                proteinTargetG = effectiveTargets.macros.proteinGrams,
                fatTargetG = effectiveTargets.macros.fatGrams,
                carbsTargetG = effectiveTargets.macros.carbsGrams,
                waterTargetMl = effectiveWaterTarget,
                addBurnedCaloriesToTarget = existing?.addBurnedCaloriesToTarget ?: false,
                progressTrackingEnabled = existing?.progressTrackingEnabled ?: true,
                weeklyReminderEnabled = existing?.weeklyReminderEnabled ?: true,
                weeklyReminderDayOfWeek = existing?.weeklyReminderDayOfWeek
                    ?: UserProfileEntity.DEFAULT_WEEKLY_REMINDER_DAY,
                weeklyReminderTime = existing?.weeklyReminderTime
                    ?: UserProfileEntity.DEFAULT_WEEKLY_REMINDER_TIME,
                weeklyReportPromptEnabled = existing?.weeklyReportPromptEnabled ?: true,
                weeklyReportPromptTime = existing?.weeklyReportPromptTime
                    ?: UserProfileEntity.DEFAULT_WEEKLY_REPORT_PROMPT_TIME,
                appLanguage = effectiveLanguage,
                updatedAt = nowMs,
            )

            val todaySnapshot = DailyTargets(
                date = todayIso,
                calorieTarget = profile.dailyCalorieTarget,
                proteinTargetG = profile.proteinTargetG,
                fatTargetG = profile.fatTargetG,
                carbsTargetG = profile.carbsTargetG,
                waterTargetMl = profile.waterTargetMl,
            )

            userProfileRepository.saveProfileAndSnapshot(
                profile = profile,
                snapshot = todaySnapshot,
            )

            Result.success(
                SaveUserProfileResult(
                    profile = profile,
                    targets = effectiveTargets,
                    todaySnapshotDate = todayIso,
                ),
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    internal suspend fun publishPostCommitEffects() {
        widgetPublisher.publishTodaySnapshot()
        notificationRescheduler.reschedule()
    }

    companion object {
        const val MIN_CUSTOM_WATER_TARGET_ML = 500
        const val MAX_CUSTOM_WATER_TARGET_ML = 10_000
    }
}
