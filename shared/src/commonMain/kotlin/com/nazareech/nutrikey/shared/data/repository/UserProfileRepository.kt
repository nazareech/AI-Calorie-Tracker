package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.data.local.dao.DailyTargetSnapshotDao
import com.nazareech.nutrikey.shared.data.local.dao.UserProfileDao
import com.nazareech.nutrikey.shared.data.local.entity.DailyTargetSnapshotEntity
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import com.nazareech.nutrikey.shared.data.local.room.DatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.DirectDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.DailyTargets
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class UserProfileRepository(
    private val userProfileDao: UserProfileDao,
    private val dailyTargetSnapshotDao: DailyTargetSnapshotDao,
    private val transactionRunner: DatabaseTransactionRunner = DirectDatabaseTransactionRunner,
) {
    fun observeProfile(): Flow<UserProfile?> =
        userProfileDao.observeProfile().map { it?.toDomain() }

    suspend fun getProfile(): UserProfile? =
        userProfileDao.getProfile()?.toDomain()

    fun observeTargetSnapshotOnOrBefore(date: String): Flow<DailyTargets?> =
        dailyTargetSnapshotDao.observeLatestOnOrBefore(date).map { it?.toDomain() }

    suspend fun getTargetSnapshotByDate(date: String): DailyTargets? =
        dailyTargetSnapshotDao.getByDate(date)?.toDomain()

    suspend fun saveProfileAndSnapshot(
        profile: UserProfile,
        snapshot: DailyTargets,
    ) {
        transactionRunner.runInTransaction {
            userProfileDao.upsert(profile.toEntity())
            dailyTargetSnapshotDao.upsert(snapshot.toEntity())
        }
    }

    suspend fun updateAddBurnedCaloriesToTarget(
        enabled: Boolean,
        updatedAtEpochMs: Long,
    ) {
        userProfileDao.updateAddBurnedCaloriesToTarget(
            enabled = enabled,
            updatedAt = updatedAtEpochMs,
        )
    }

    suspend fun updateProgressAndNotificationSettings(
        progressTrackingEnabled: Boolean,
        weeklyReminderEnabled: Boolean,
        weeklyReminderDayOfWeek: Int,
        weeklyReminderTime: String,
        weeklyReportPromptEnabled: Boolean,
        weeklyReportPromptTime: String,
        updatedAtEpochMs: Long,
    ) {
        userProfileDao.updateProgressAndNotificationSettings(
            progressTrackingEnabled = progressTrackingEnabled,
            weeklyReminderEnabled = weeklyReminderEnabled,
            weeklyReminderDayOfWeek = weeklyReminderDayOfWeek,
            weeklyReminderTime = weeklyReminderTime,
            weeklyReportPromptEnabled = weeklyReportPromptEnabled,
            weeklyReportPromptTime = weeklyReportPromptTime,
            updatedAt = updatedAtEpochMs,
        )
    }

    private fun UserProfileEntity.toDomain(): UserProfile =
        UserProfile(
            nickname = nickname,
            gender = parseGender(gender),
            birthDate = birthDate,
            heightCm = heightCm,
            currentWeightKg = currentWeightKg,
            targetWeightKg = targetWeightKg,
            activityLevel = parseActivityLevel(activityLevel),
            goalType = parseGoalType(goalType),
            dailyCalorieTarget = dailyCalorieTarget,
            proteinTargetG = proteinTargetG,
            fatTargetG = fatTargetG,
            carbsTargetG = carbsTargetG,
            waterTargetMl = waterTargetMl,
            addBurnedCaloriesToTarget = addBurnedCaloriesToTarget,
            progressTrackingEnabled = progressTrackingEnabled,
            weeklyReminderEnabled = weeklyReminderEnabled,
            weeklyReminderDayOfWeek = weeklyReminderDayOfWeek,
            weeklyReminderTime = weeklyReminderTime,
            weeklyReportPromptEnabled = weeklyReportPromptEnabled,
            weeklyReportPromptTime = weeklyReportPromptTime,
            appLanguage = AppLanguage.fromCode(appLanguage),
            updatedAt = updatedAt,
        )

    private fun UserProfile.toEntity(): UserProfileEntity =
        UserProfileEntity(
            id = UserProfileEntity.SINGLETON_ID,
            nickname = nickname,
            gender = gender.name,
            birthDate = birthDate,
            heightCm = heightCm,
            currentWeightKg = currentWeightKg,
            targetWeightKg = targetWeightKg,
            activityLevel = activityLevel.name,
            goalType = goalType.name,
            dailyCalorieTarget = dailyCalorieTarget,
            proteinTargetG = proteinTargetG,
            fatTargetG = fatTargetG,
            carbsTargetG = carbsTargetG,
            waterTargetMl = waterTargetMl,
            addBurnedCaloriesToTarget = addBurnedCaloriesToTarget,
            progressTrackingEnabled = progressTrackingEnabled,
            weeklyReminderEnabled = weeklyReminderEnabled,
            weeklyReminderDayOfWeek = weeklyReminderDayOfWeek,
            weeklyReminderTime = weeklyReminderTime,
            weeklyReportPromptEnabled = weeklyReportPromptEnabled,
            weeklyReportPromptTime = weeklyReportPromptTime,
            appLanguage = appLanguage.code,
            updatedAt = updatedAt,
        )

    private fun DailyTargetSnapshotEntity.toDomain(): DailyTargets =
        DailyTargets(
            date = date,
            calorieTarget = calorieTarget,
            proteinTargetG = proteinTargetG,
            fatTargetG = fatTargetG,
            carbsTargetG = carbsTargetG,
            waterTargetMl = waterTargetMl,
        )

    private fun DailyTargets.toEntity(): DailyTargetSnapshotEntity =
        DailyTargetSnapshotEntity(
            date = date,
            calorieTarget = calorieTarget,
            proteinTargetG = proteinTargetG,
            fatTargetG = fatTargetG,
            carbsTargetG = carbsTargetG,
            waterTargetMl = waterTargetMl,
        )

    private fun parseGender(raw: String): Gender =
        Gender.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: Gender.MALE

    private fun parseActivityLevel(raw: String): ActivityLevel =
        ActivityLevel.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ActivityLevel.MODERATE

    private fun parseGoalType(raw: String): GoalType =
        GoalType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GoalType.MAINTAIN
}
