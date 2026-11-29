package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.notifications.LocalNotificationScheduler
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulePlan
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulingPolicy
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WeeklyReportRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.domain.model.WeeklyCalendarBounds
import kotlinx.coroutines.CancellationException

/**
 * Re-evaluates [NotificationSchedulingPolicy] against local Room data (profile, latest weight log,
 * previous completed week's report) and updates platform local notifications via [LocalNotificationScheduler].
 *
 * 100% offline — performs zero network or AI calls.
 */
class RescheduleNotificationsUseCase(
    private val userProfileRepository: UserProfileRepository,
    private val weightRepository: WeightRepository,
    private val weeklyReportRepository: WeeklyReportRepository,
    private val policy: NotificationSchedulingPolicy,
    private val scheduler: LocalNotificationScheduler,
    private val dateTimeProvider: DateTimeProvider,
) : ProgressNotificationRescheduler {

    suspend operator fun invoke(): NotificationSchedulePlan = reschedule()

    override suspend fun reschedule(): NotificationSchedulePlan =
        try {
            val profile = userProfileRepository.getProfile()
            if (profile == null || !profile.progressTrackingEnabled) {
                scheduler.cancelAllProgressNotifications()
                NotificationSchedulePlan(
                    weightReminder = null,
                    weeklyReportPrompt = null,
                )
            } else {
                val latestWeight = weightRepository.getLatest()
                val previousWeek = WeeklyCalendarBounds.previousCompletedWeek(
                    dateTimeProvider.todayLocalDate(),
                )
                val hasPreviousWeekReport = weeklyReportRepository.existsForWeek(previousWeek.startDate)

                val plan = policy.buildSchedulePlan(
                    profile = profile,
                    lastWeightLogEpochMs = latestWeight?.timestamp,
                    hasReportForPreviousCompletedWeek = hasPreviousWeekReport,
                    nowEpochMs = dateTimeProvider.nowEpochMs(),
                    timeZone = dateTimeProvider.currentTimeZone(),
                )
                scheduler.applySchedule(plan)
                plan
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            NotificationSchedulePlan(
                weightReminder = null,
                weeklyReportPrompt = null,
            )
        }
}
