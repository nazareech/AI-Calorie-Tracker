package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserProfileDao {

    @Query("SELECT * FROM user_profile WHERE id = :id LIMIT 1")
    fun observeProfile(id: Int = UserProfileEntity.SINGLETON_ID): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = :id LIMIT 1")
    suspend fun getProfile(id: Int = UserProfileEntity.SINGLETON_ID): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: UserProfileEntity)

    @Query(
        """
        UPDATE user_profile
        SET progress_tracking_enabled = :progressTrackingEnabled,
            weekly_reminder_enabled = :weeklyReminderEnabled,
            weekly_reminder_day_of_week = :weeklyReminderDayOfWeek,
            weekly_reminder_time = :weeklyReminderTime,
            weekly_report_prompt_enabled = :weeklyReportPromptEnabled,
            weekly_report_prompt_time = :weeklyReportPromptTime,
            updated_at = :updatedAt
        WHERE id = :id
        """,
    )
    suspend fun updateProgressAndNotificationSettings(
        progressTrackingEnabled: Boolean,
        weeklyReminderEnabled: Boolean,
        weeklyReminderDayOfWeek: Int,
        weeklyReminderTime: String,
        weeklyReportPromptEnabled: Boolean,
        weeklyReportPromptTime: String,
        updatedAt: Long,
        id: Int = UserProfileEntity.SINGLETON_ID,
    )

    @Query("UPDATE user_profile SET app_language = :languageCode, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateAppLanguage(
        languageCode: String,
        updatedAt: Long,
        id: Int = UserProfileEntity.SINGLETON_ID,
    )

    @Query(
        "UPDATE user_profile SET add_burned_calories_to_target = :enabled, updated_at = :updatedAt WHERE id = :id",
    )
    suspend fun updateAddBurnedCaloriesToTarget(
        enabled: Boolean,
        updatedAt: Long,
        id: Int = UserProfileEntity.SINGLETON_ID,
    )

    @Query("DELETE FROM user_profile")
    suspend fun deleteAll()
}
