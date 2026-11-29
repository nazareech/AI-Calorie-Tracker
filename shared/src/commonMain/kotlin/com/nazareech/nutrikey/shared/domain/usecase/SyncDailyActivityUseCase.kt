package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.fitness.ActivityPermissionStatus
import com.nazareech.nutrikey.shared.core.fitness.ActivityReadResult
import com.nazareech.nutrikey.shared.core.fitness.ActivitySource
import com.nazareech.nutrikey.shared.core.fitness.ActivityTracker
import com.nazareech.nutrikey.shared.core.fitness.DailyActivityReading
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.DailyActivityRepository
import com.nazareech.nutrikey.shared.data.widget.NoOpTodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.model.ActivitySyncResult
import com.nazareech.nutrikey.shared.domain.model.ActivitySyncSkipReason
import com.nazareech.nutrikey.shared.domain.model.DailyActivityRecord
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate

/**
 * Synchronizes daily steps and active calories burned from the platform [ActivityTracker]
 * into Room (`daily_activity`), guarding against:
 * 1. Overwriting valid existing records with zeros on temporary errors or missing permissions.
 * 2. Downgrading higher-priority aggregator data (`HEALTH_CONNECT` / `HEALTHKIT`) with a
 *    lower-priority hardware sensor reading (`DEVICE_SENSOR`).
 */
class SyncDailyActivityUseCase(
    private val activityTracker: ActivityTracker,
    private val dailyActivityRepository: DailyActivityRepository,
    private val dateTimeProvider: DateTimeProvider,
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
) {
    suspend fun getPermissionStatus(): ActivityPermissionStatus =
        activityTracker.getPermissionStatus()

    suspend operator fun invoke(
        date: LocalDate = dateTimeProvider.todayLocalDate(),
    ): ActivitySyncResult {
        val dateStr = date.toString()
        val existing = try {
            dailyActivityRepository.getByDate(dateStr)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return ActivitySyncResult.Failed(
                message = t.message ?: "Failed to load existing daily activity",
                preservedExisting = null,
            )
        }

        val readResult = try {
            activityTracker.readDailyActivity(date)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return ActivitySyncResult.Failed(
                message = t.message ?: "Activity tracker read failed",
                preservedExisting = existing,
            )
        }

        return when (readResult) {
            is ActivityReadResult.PermissionRequired -> {
                if (existing != null) {
                    ActivitySyncResult.PreservedExisting(
                        existing = existing,
                        reason = ActivitySyncSkipReason.PERMISSION_REQUIRED,
                    )
                } else {
                    ActivitySyncResult.PermissionRequired
                }
            }

            is ActivityReadResult.Unavailable -> {
                if (existing != null) {
                    ActivitySyncResult.PreservedExisting(
                        existing = existing,
                        reason = ActivitySyncSkipReason.TRACKER_UNAVAILABLE,
                    )
                } else {
                    ActivitySyncResult.Unavailable
                }
            }

            is ActivityReadResult.Error -> {
                ActivitySyncResult.Failed(
                    message = readResult.message,
                    preservedExisting = existing,
                )
            }

            is ActivityReadResult.Success -> {
                val reading = readResult.reading
                if (shouldPreventOverwrite(existing = existing, incoming = reading)) {
                    return ActivitySyncResult.PreservedExisting(
                        existing = requireNotNull(existing),
                        reason = ActivitySyncSkipReason.SOURCE_DOWNGRADE_PREVENTED,
                    )
                }

                val sanitizedRecord = DailyActivityRecord(
                    date = dateStr,
                    stepsCount = reading.stepsCount.coerceAtLeast(0),
                    activeCaloriesBurned = reading.activeCaloriesBurned.coerceAtLeast(0),
                    source = reading.source,
                    lastSyncedAt = dateTimeProvider.nowEpochMs(),
                )
                try {
                    dailyActivityRepository.upsert(sanitizedRecord)
                    if (date == dateTimeProvider.todayLocalDate()) {
                        widgetPublisher.publishTodaySnapshot()
                    }
                    ActivitySyncResult.Synced(sanitizedRecord)
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    ActivitySyncResult.Failed(
                        message = t.message ?: "Failed to persist daily activity",
                        preservedExisting = existing,
                    )
                }
            }
        }
    }

    private fun shouldPreventOverwrite(
        existing: DailyActivityRecord?,
        incoming: DailyActivityReading,
    ): Boolean {
        if (existing == null) return false
        val existingHasData = existing.stepsCount > 0 || existing.activeCaloriesBurned > 0
        if (!existingHasData) return false

        // Never downgrade Health Connect / HealthKit data with hardware DEVICE_SENSOR readings.
        if (existing.source.priority > incoming.source.priority) {
            return true
        }

        // Prevent a transient zero sensor reading from rolling back already-recorded sensor steps.
        if (incoming.source == ActivitySource.DEVICE_SENSOR &&
            incoming.stepsCount < existing.stepsCount
        ) {
            return true
        }

        return false
    }
}
