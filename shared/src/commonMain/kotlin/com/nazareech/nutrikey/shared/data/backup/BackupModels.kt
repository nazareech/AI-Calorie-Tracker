package com.nazareech.nutrikey.shared.data.backup

import kotlinx.serialization.Serializable

enum class BackupImportMode {
    REPLACE_ALL,
    MERGE,
}

sealed class BackupError(
    override val message: String,
    override val cause: Throwable? = null,
) : Exception(message, cause) {

    class InvalidJson(cause: Throwable? = null) :
        BackupError(message = "Invalid NutriKey backup JSON payload", cause = cause)

    class UnsupportedSchemaVersion(
        val foundVersion: Int,
        val maxSupportedVersion: Int,
    ) : BackupError(
        message = "Unsupported backup schemaVersion=$foundVersion (max supported=$maxSupportedVersion)",
    )

    class IntegrityViolation(val reason: String) :
        BackupError(message = "Backup integrity check failed: $reason")

    class DatabaseFailure(
        override val message: String,
        override val cause: Throwable? = null,
    ) : BackupError(message = message, cause = cause)
}

data class BackupSummary(
    val schemaVersion: Int,
    val exportedAtEpochMillis: Long,
    val appVersion: String,
    val hasUserProfile: Boolean,
    val mealsCount: Int,
    val ingredientsCount: Int,
    val weightLogsCount: Int,
    val waterLogsCount: Int,
    val dailyActivityCount: Int,
    val dailyTargetSnapshotsCount: Int,
    val chatMessagesCount: Int,
    val weeklyReportsCount: Int,
    val aiProviderConfigsCount: Int,
    val barcodeProductsCount: Int,
    val friendsCount: Int,
    val friendDailyProgressCount: Int,
)

/**
 * Full local JSON backup schema (FR-8, Section 6.2).
 *
 * Security invariant: Contains ZERO secrets — no AI API keys and no Nostr private key
 * are ever included in this payload.
 */
@Serializable
data class NutriKeyBackupPayload(
    val schemaVersion: Int,
    val exportedAtEpochMillis: Long,
    val appVersion: String = DEFAULT_APP_VERSION,
    val userProfile: BackupUserProfile? = null,
    val aiProviderConfigs: List<BackupAiProviderConfig> = emptyList(),
    val mealEntries: List<BackupMealEntry> = emptyList(),
    val mealIngredients: List<BackupMealIngredient> = emptyList(),
    val weightLogs: List<BackupWeightLog> = emptyList(),
    val waterLogs: List<BackupWaterLog> = emptyList(),
    val dailyActivity: List<BackupDailyActivity> = emptyList(),
    val dailyTargetSnapshots: List<BackupDailyTargetSnapshot> = emptyList(),
    val chatMessages: List<BackupChatMessage> = emptyList(),
    val weeklyReports: List<BackupWeeklyReport> = emptyList(),
    val barcodeProductsCache: List<BackupBarcodeProduct> = emptyList(),
    val friends: List<BackupFriend> = emptyList(),
    val friendDailyProgress: List<BackupFriendDailyProgress> = emptyList(),
) {
    fun toSummary(): BackupSummary =
        BackupSummary(
            schemaVersion = schemaVersion,
            exportedAtEpochMillis = exportedAtEpochMillis,
            appVersion = appVersion,
            hasUserProfile = userProfile != null,
            mealsCount = mealEntries.size,
            ingredientsCount = mealIngredients.size,
            weightLogsCount = weightLogs.size,
            waterLogsCount = waterLogs.size,
            dailyActivityCount = dailyActivity.size,
            dailyTargetSnapshotsCount = dailyTargetSnapshots.size,
            chatMessagesCount = chatMessages.size,
            weeklyReportsCount = weeklyReports.size,
            aiProviderConfigsCount = aiProviderConfigs.size,
            barcodeProductsCount = barcodeProductsCache.size,
            friendsCount = friends.size,
            friendDailyProgressCount = friendDailyProgress.size,
        )

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
        const val DEFAULT_APP_VERSION: String = "1.0.0"
    }
}

@Serializable
data class BackupUserProfile(
    val nickname: String,
    val gender: String,
    val birthDate: String,
    val heightCm: Int,
    val currentWeightKg: Double,
    val targetWeightKg: Double? = null,
    val activityLevel: String,
    val goalType: String,
    val dailyCalorieTarget: Int,
    val proteinTargetG: Double,
    val fatTargetG: Double,
    val carbsTargetG: Double,
    val waterTargetMl: Int,
    val addBurnedCaloriesToTarget: Boolean = false,
    val progressTrackingEnabled: Boolean = true,
    val weeklyReminderEnabled: Boolean = true,
    val weeklyReminderDayOfWeek: Int = 7,
    val weeklyReminderTime: String = "09:00",
    val weeklyReportPromptEnabled: Boolean = true,
    val weeklyReportPromptTime: String = "10:00",
    val appLanguage: String = "en",
    val updatedAt: Long,
)

/**
 * Non-secret AI provider metadata ONLY (API keys live exclusively in `SecureKeyStorage`).
 */
@Serializable
data class BackupAiProviderConfig(
    val providerType: String,
    val selectedModel: String,
    val customBaseUrl: String? = null,
    val supportsVision: Boolean,
    val isActive: Boolean,
)

@Serializable
data class BackupMealEntry(
    val id: String,
    val date: String,
    val timestamp: Long,
    val mealType: String,
    val inputSource: String,
    val dishName: String,
    val userComment: String? = null,
    val photoLocalPath: String? = null,
    val totalCalories: Int,
    val proteinG: Double,
    val fatG: Double,
    val carbsG: Double,
    val isManuallyEdited: Boolean = false,
)

@Serializable
data class BackupMealIngredient(
    val id: String,
    val mealEntryId: String,
    val name: String,
    val weightGrams: Int,
    val calories: Int,
    val proteinG: Double,
    val fatG: Double,
    val carbsG: Double,
)

@Serializable
data class BackupWeightLog(
    val id: String,
    val date: String,
    val weightKg: Double,
    val note: String? = null,
    val timestamp: Long,
)

@Serializable
data class BackupWaterLog(
    val id: String,
    val date: String,
    val amountMl: Int,
    val timestamp: Long,
)

@Serializable
data class BackupDailyActivity(
    val date: String,
    val stepsCount: Int,
    val activeCaloriesBurned: Int,
    val source: String,
    val lastSyncedAt: Long,
)

@Serializable
data class BackupDailyTargetSnapshot(
    val date: String,
    val calorieTarget: Int,
    val proteinTargetG: Double,
    val fatTargetG: Double,
    val carbsTargetG: Double,
    val waterTargetMl: Int,
)

@Serializable
data class BackupChatMessage(
    val id: String,
    val date: String,
    val role: String,
    val content: String,
    val toolCallJson: String? = null,
    val linkedEntityId: String? = null,
    val providerType: String? = null,
    val timestamp: Long,
)

@Serializable
data class BackupWeeklyReport(
    val id: String,
    val weekStartDate: String,
    val weekEndDate: String,
    val statsJson: String,
    val markdownReport: String,
    val providerType: String,
    val createdAt: Long,
)

@Serializable
data class BackupBarcodeProduct(
    val barcode: String,
    val productName: String,
    val brand: String? = null,
    val kcalPer100g: Int,
    val proteinPer100g: Double,
    val fatPer100g: Double,
    val carbsPer100g: Double,
    val cachedAt: Long,
)

@Serializable
data class BackupFriend(
    val publicKey: String,
    val displayName: String,
    val shareExactNumbers: Boolean = true,
    val addedAt: Long,
)

@Serializable
data class BackupFriendDailyProgress(
    val id: String,
    val friendPublicKey: String,
    val date: String,
    val caloriesConsumed: Int? = null,
    val calorieTarget: Int? = null,
    val caloriesPercent: Double,
    val proteinPercent: Double,
    val stepsCount: Int,
    val waterPercent: Double,
    val streakDays: Int,
    val syncedAt: Long,
)
