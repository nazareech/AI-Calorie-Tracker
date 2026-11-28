package com.nazareech.nutrikey.shared.domain.model

import com.nazareech.nutrikey.shared.core.fitness.ActivitySource

data class DailyActivityRecord(
    val date: String,
    val stepsCount: Int,
    val activeCaloriesBurned: Int,
    val source: ActivitySource,
    val lastSyncedAt: Long,
)

enum class ActivitySyncSkipReason {
    PERMISSION_REQUIRED,
    TRACKER_UNAVAILABLE,
    SOURCE_DOWNGRADE_PREVENTED,
}

/**
 * SKIE-friendly synchronization outcome returned by `SyncDailyActivityUseCase`.
 */
sealed interface ActivitySyncResult {
    data class Synced(val record: DailyActivityRecord) : ActivitySyncResult
    data class PreservedExisting(
        val existing: DailyActivityRecord,
        val reason: ActivitySyncSkipReason,
    ) : ActivitySyncResult

    data object PermissionRequired : ActivitySyncResult
    data object Unavailable : ActivitySyncResult
    data class Failed(
        val message: String,
        val preservedExisting: DailyActivityRecord?,
    ) : ActivitySyncResult
}
