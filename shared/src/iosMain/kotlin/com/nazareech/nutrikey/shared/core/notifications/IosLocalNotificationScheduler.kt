package com.nazareech.nutrikey.shared.core.notifications

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import platform.Foundation.NSDateComponents
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusEphemeral
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume
import kotlin.time.Instant

/**
 * 100% offline iOS local notification scheduler backed by `UNUserNotificationCenter`
 * and `UNCalendarNotificationTrigger` (FR-11, Zero Background AI Calls).
 *
 * Uses fixed request identifiers `nutrikey_weekly_weight` and `nutrikey_weekly_report_prompt`,
 * attaches the target deep link under `userInfo["deep_link"]`, and switches between repeating
 * weekly calendar triggers and exact-date deferred triggers when anti-spam or existing reports
 * require skipping the upcoming slot.
 */
class IosLocalNotificationScheduler(
    private val dateTimeProvider: DateTimeProvider,
) : LocalNotificationScheduler {

    private val notificationCenter: UNUserNotificationCenter
        get() = UNUserNotificationCenter.currentNotificationCenter()

    override suspend fun applySchedule(plan: NotificationSchedulePlan) {
        val center = notificationCenter

        val weightPlan = plan.weightReminder
        if (weightPlan != null) {
            scheduleNotification(center, weightPlan)
        } else {
            removeNotifications(center, listOf(NotificationSchedulingPolicy.WEIGHT_REMINDER_ID))
        }

        val reportPlan = plan.weeklyReportPrompt
        if (reportPlan != null) {
            scheduleNotification(center, reportPlan)
        } else {
            removeNotifications(center, listOf(NotificationSchedulingPolicy.WEEKLY_REPORT_PROMPT_ID))
        }
    }

    override suspend fun cancelAllProgressNotifications() {
        removeNotifications(
            center = notificationCenter,
            identifiers = listOf(
                NotificationSchedulingPolicy.WEIGHT_REMINDER_ID,
                NotificationSchedulingPolicy.WEEKLY_REPORT_PROMPT_ID,
            ),
        )
    }

    override suspend fun hasNotificationPermission(): Boolean =
        suspendCancellableCoroutine { continuation ->
            notificationCenter.getNotificationSettingsWithCompletionHandler { settings ->
                if (!continuation.isActive) return@getNotificationSettingsWithCompletionHandler
                val status = settings?.authorizationStatus
                val authorized = status == UNAuthorizationStatusAuthorized ||
                    status == UNAuthorizationStatusProvisional ||
                    status == UNAuthorizationStatusEphemeral
                continuation.resume(authorized)
            }
        }

    suspend fun requestNotificationPermission(): Boolean =
        suspendCancellableCoroutine { continuation ->
            val options = UNAuthorizationOptionAlert or
                UNAuthorizationOptionSound or
                UNAuthorizationOptionBadge
            notificationCenter.requestAuthorizationWithOptions(options) { granted, _ ->
                if (continuation.isActive) {
                    continuation.resume(granted)
                }
            }
        }

    private suspend fun scheduleNotification(
        center: UNUserNotificationCenter,
        notification: ScheduledLocalNotification,
    ) {
        center.removePendingNotificationRequestsWithIdentifiers(listOf(notification.identifier))

        val content = UNMutableNotificationContent().apply {
            setTitle(notification.title)
            setBody(notification.body)
            setSound(UNNotificationSound.defaultSound)
            setUserInfo(
                mapOf<Any?, Any?>(
                    KEY_DEEP_LINK to notification.deepLinkUri,
                    KEY_NOTIFICATION_TYPE to notification.type.name,
                ),
            )
        }

        val components = NSDateComponents()
        val repeats: Boolean
        if (notification.isDeferredToNextWeek) {
            val localDateTime = Instant.fromEpochMilliseconds(notification.nextTriggerEpochMillis)
                .toLocalDateTime(dateTimeProvider.currentTimeZone())
            components.year = localDateTime.year.toLong()
            components.month = localDateTime.month.number.toLong()
            components.day = localDateTime.day.toLong()
            components.hour = localDateTime.hour.toLong()
            components.minute = localDateTime.minute.toLong()
            repeats = false
        } else {
            components.weekday = isoDayOfWeekToAppleWeekday(notification.dayOfWeekIso).toLong()
            components.hour = notification.hour.toLong()
            components.minute = notification.minute.toLong()
            repeats = true
        }

        val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(
            dateMatchingComponents = components,
            repeats = repeats,
        )
        val request = UNNotificationRequest.requestWithIdentifier(
            identifier = notification.identifier,
            content = content,
            trigger = trigger,
        )

        suspendCancellableCoroutine { continuation ->
            center.addNotificationRequest(request) { _ ->
                if (continuation.isActive) {
                    continuation.resume(Unit)
                }
            }
        }
    }

    private fun removeNotifications(
        center: UNUserNotificationCenter,
        identifiers: List<String>,
    ) {
        center.removePendingNotificationRequestsWithIdentifiers(identifiers)
        center.removeDeliveredNotificationsWithIdentifiers(identifiers)
    }

    private fun isoDayOfWeekToAppleWeekday(isoDayOfWeek: Int): Int =
        // ISO: 1=Mon..6=Sat, 7=Sun -> Apple NSCalendar: 1=Sun, 2=Mon..7=Sat
        (isoDayOfWeek.coerceIn(1, 7) % 7) + 1

    companion object {
        const val KEY_DEEP_LINK: String = "deep_link"
        const val KEY_NOTIFICATION_TYPE: String = "notification_type"
    }
}
