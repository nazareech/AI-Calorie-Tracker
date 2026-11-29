package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulePlan
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulingPolicy
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import kotlinx.coroutines.CancellationException

data class UpdateNotificationPreferencesInput(
    val progressTrackingEnabled: Boolean,
    val weeklyReminderEnabled: Boolean,
    val weeklyReminderDayOfWeek: Int,
    val weeklyReminderTime: String,
    val weeklyReportPromptEnabled: Boolean,
    val weeklyReportPromptTime: String,
)

/**
 * Updates progress-tracking and local notification settings in `user_profile` and immediately
 * reconciles platform schedules.
 *
 * Disabling `progressTrackingEnabled` immediately cancels both weekly notifications while
 * **never deleting** historical `weight_logs` or `weekly_reports` (AGENTS.md Invariant #5).
 */
class UpdateNotificationPreferencesUseCase(
    private val userProfileRepository: UserProfileRepository,
    private val notificationRescheduler: ProgressNotificationRescheduler,
    private val dateTimeProvider: DateTimeProvider,
) {
    suspend operator fun invoke(
        input: UpdateNotificationPreferencesInput,
    ): Result<NotificationSchedulePlan> {
        if (input.weeklyReminderDayOfWeek !in
            NotificationSchedulingPolicy.MIN_DAY_OF_WEEK..NotificationSchedulingPolicy.MAX_DAY_OF_WEEK
        ) {
            return Result.failure(
                IllegalArgumentException(
                    "weeklyReminderDayOfWeek must be within 1..7, was ${input.weeklyReminderDayOfWeek}",
                ),
            )
        }
        val normalizedReminderTime = input.weeklyReminderTime.trim()
        if (!NotificationSchedulingPolicy.isValidTimeString(normalizedReminderTime)) {
            return Result.failure(
                IllegalArgumentException(
                    "weeklyReminderTime must follow HH:mm format, was '${input.weeklyReminderTime}'",
                ),
            )
        }
        val normalizedReportTime = input.weeklyReportPromptTime.trim()
        if (!NotificationSchedulingPolicy.isValidTimeString(normalizedReportTime)) {
            return Result.failure(
                IllegalArgumentException(
                    "weeklyReportPromptTime must follow HH:mm format, was '${input.weeklyReportPromptTime}'",
                ),
            )
        }

        return try {
            userProfileRepository.updateProgressAndNotificationSettings(
                progressTrackingEnabled = input.progressTrackingEnabled,
                weeklyReminderEnabled = input.weeklyReminderEnabled,
                weeklyReminderDayOfWeek = input.weeklyReminderDayOfWeek,
                weeklyReminderTime = normalizedReminderTime,
                weeklyReportPromptEnabled = input.weeklyReportPromptEnabled,
                weeklyReportPromptTime = normalizedReportTime,
                updatedAtEpochMs = dateTimeProvider.nowEpochMs(),
            )
            val plan = notificationRescheduler.reschedule()
            Result.success(plan)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }
}
