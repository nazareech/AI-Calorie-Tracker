package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "nickname")
    val nickname: String,
    @ColumnInfo(name = "gender")
    val gender: String,
    @ColumnInfo(name = "birth_date")
    val birthDate: String,
    @ColumnInfo(name = "height_cm")
    val heightCm: Int,
    @ColumnInfo(name = "current_weight_kg")
    val currentWeightKg: Double,
    @ColumnInfo(name = "target_weight_kg")
    val targetWeightKg: Double? = null,
    @ColumnInfo(name = "activity_level")
    val activityLevel: String,
    @ColumnInfo(name = "goal_type")
    val goalType: String,
    @ColumnInfo(name = "daily_calorie_target")
    val dailyCalorieTarget: Int,
    @ColumnInfo(name = "protein_target_g")
    val proteinTargetG: Double,
    @ColumnInfo(name = "fat_target_g")
    val fatTargetG: Double,
    @ColumnInfo(name = "carbs_target_g")
    val carbsTargetG: Double,
    @ColumnInfo(name = "water_target_ml")
    val waterTargetMl: Int,
    @ColumnInfo(name = "add_burned_calories_to_target")
    val addBurnedCaloriesToTarget: Boolean = false,
    @ColumnInfo(name = "progress_tracking_enabled")
    val progressTrackingEnabled: Boolean = true,
    @ColumnInfo(name = "weekly_reminder_enabled")
    val weeklyReminderEnabled: Boolean = true,
    @ColumnInfo(name = "weekly_reminder_day_of_week")
    val weeklyReminderDayOfWeek: Int = DEFAULT_WEEKLY_REMINDER_DAY,
    @ColumnInfo(name = "weekly_reminder_time")
    val weeklyReminderTime: String = DEFAULT_WEEKLY_REMINDER_TIME,
    @ColumnInfo(name = "weekly_report_prompt_enabled")
    val weeklyReportPromptEnabled: Boolean = true,
    @ColumnInfo(name = "weekly_report_prompt_time")
    val weeklyReportPromptTime: String = DEFAULT_WEEKLY_REPORT_PROMPT_TIME,
    @ColumnInfo(name = "app_language")
    val appLanguage: String = "en",
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
) {
    companion object {
        const val SINGLETON_ID = 1
        const val DEFAULT_WEEKLY_REMINDER_DAY = 7
        const val DEFAULT_WEEKLY_REMINDER_TIME = "09:00"
        const val DEFAULT_WEEKLY_REPORT_PROMPT_TIME = "10:00"
    }
}
