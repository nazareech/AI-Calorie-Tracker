package com.nazareech.nutrikey.shared.core.notifications

enum class NotificationType {
    WEEKLY_WEIGHT_REMINDER,
    WEEKLY_REPORT_PROMPT,
}

data class ScheduledLocalNotification(
    val type: NotificationType,
    val identifier: String,
    val title: String,
    val body: String,
    val deepLinkUri: String,
    val dayOfWeekIso: Int,
    val hour: Int,
    val minute: Int,
    val nextTriggerEpochMillis: Long,
    val isDeferredToNextWeek: Boolean = false,
)

data class NotificationSchedulePlan(
    val weightReminder: ScheduledLocalNotification?,
    val weeklyReportPrompt: ScheduledLocalNotification?,
)

/**
 * 100% local notification scheduler (Zero Background AI Calls).
 * - Android: WorkManager (`WeeklyProgressReminderWorker`, `WeeklyReportPromptWorker`) + `NotificationCompat`.
 * - iOS: `UNUserNotificationCenter` (`UNCalendarNotificationTrigger`).
 */
interface LocalNotificationScheduler {
    suspend fun applySchedule(plan: NotificationSchedulePlan)
    suspend fun cancelAllProgressNotifications()
    suspend fun hasNotificationPermission(): Boolean
}

object NoOpLocalNotificationScheduler : LocalNotificationScheduler {
    override suspend fun applySchedule(plan: NotificationSchedulePlan) = Unit
    override suspend fun cancelAllProgressNotifications() = Unit
    override suspend fun hasNotificationPermission(): Boolean = false
}

interface ProgressNotificationRescheduler {
    suspend fun reschedule(): NotificationSchedulePlan
}

object NoOpProgressNotificationRescheduler : ProgressNotificationRescheduler {
    override suspend fun reschedule(): NotificationSchedulePlan =
        NotificationSchedulePlan(weightReminder = null, weeklyReportPrompt = null)
}
