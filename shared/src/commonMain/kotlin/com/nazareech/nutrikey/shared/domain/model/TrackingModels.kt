package com.nazareech.nutrikey.shared.domain.model

import com.nazareech.nutrikey.shared.core.AppLanguage

data class WaterLogEntry(
    val id: String,
    val date: String,
    val amountMl: Int,
    val timestamp: Long,
)

/**
 * Reactive daily water progress.
 * [remainingMl] is clamped to `>= 0` once the hydration goal is met, while [consumedMl] preserves exact intake.
 */
data class DailyWaterSummary(
    val date: String,
    val consumedMl: Int,
    val targetMl: Int,
    val remainingMl: Int,
    val logs: List<WaterLogEntry>,
)

data class WeightLogEntry(
    val id: String,
    val date: String,
    val weightKg: Double,
    val note: String?,
    val timestamp: Long,
)

data class LogWeightResult(
    val entry: WeightLogEntry,
    val didUpdateProfileAndTodayTargets: Boolean,
    val updatedTargets: NutritionTargets?,
)

data class UserProfile(
    val nickname: String,
    val gender: Gender,
    val birthDate: String,
    val heightCm: Int,
    val currentWeightKg: Double,
    val targetWeightKg: Double?,
    val activityLevel: ActivityLevel,
    val goalType: GoalType,
    val dailyCalorieTarget: Int,
    val proteinTargetG: Double,
    val fatTargetG: Double,
    val carbsTargetG: Double,
    val waterTargetMl: Int,
    val addBurnedCaloriesToTarget: Boolean,
    val progressTrackingEnabled: Boolean,
    val weeklyReminderEnabled: Boolean,
    val weeklyReminderDayOfWeek: Int,
    val weeklyReminderTime: String,
    val weeklyReportPromptEnabled: Boolean,
    val weeklyReportPromptTime: String,
    val appLanguage: AppLanguage,
    val updatedAt: Long,
)

data class SaveUserProfileInput(
    val nickname: String,
    val gender: Gender,
    val birthDate: String,
    val heightCm: Int,
    val currentWeightKg: Double,
    val targetWeightKg: Double? = null,
    val activityLevel: ActivityLevel,
    val goalType: GoalType,
    val customMacroSplit: MacroSplit? = null,
    val customWaterTargetMl: Int? = null,
    val appLanguage: AppLanguage? = null,
)

data class SaveUserProfileResult(
    val profile: UserProfile,
    val targets: NutritionTargets,
    val todaySnapshotDate: String,
)

data class DailyTargets(
    val date: String,
    val calorieTarget: Int,
    val proteinTargetG: Double,
    val fatTargetG: Double,
    val carbsTargetG: Double,
    val waterTargetMl: Int,
)

/**
 * Unified reactive daily summary used as the Single Source of Truth across Dashboard,
 * AI Assistant context, and Home Screen Widgets.
 *
 * [caloriesRemaining] may be negative when [caloriesConsumed] exceeds [effectiveCalorieTarget].
 */
data class DailyNutritionSummary(
    val date: String,
    val hasProfile: Boolean,
    val baseCalorieTarget: Int,
    val effectiveCalorieTarget: Int,
    val caloriesConsumed: Int,
    val caloriesRemaining: Int,
    val proteinConsumedG: Double,
    val proteinTargetG: Double,
    val proteinRemainingG: Double,
    val fatConsumedG: Double,
    val fatTargetG: Double,
    val fatRemainingG: Double,
    val carbsConsumedG: Double,
    val carbsTargetG: Double,
    val carbsRemainingG: Double,
    val waterConsumedMl: Int,
    val waterTargetMl: Int,
    val waterRemainingMl: Int,
    val stepsCount: Int,
    val activeCaloriesBurned: Int,
    val addBurnedCaloriesToTarget: Boolean,
    val mealCount: Int,
    val meals: List<MealEntry>,
)
