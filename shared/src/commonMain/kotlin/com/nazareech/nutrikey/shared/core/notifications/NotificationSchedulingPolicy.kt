package com.nazareech.nutrikey.shared.core.notifications

import com.nazareech.nutrikey.shared.core.AppConfig
import com.nazareech.nutrikey.shared.core.localization.DomainMessageKey
import com.nazareech.nutrikey.shared.core.localization.LocalizedStringsProvider
import com.nazareech.nutrikey.shared.domain.model.UserProfile
import com.nazareech.nutrikey.shared.domain.model.WeeklyCalendarBounds
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Pure, deterministic scheduling policy for NutriKey's 100% local weekly notifications (FR-11).
 *
 * Rules enforced:
 * 1. Zero Background AI Calls — notifications only carry local localized copy and deep links.
 * 2. When `progressTrackingEnabled == false`, BOTH weekly notifications are cancelled (`null`).
 * 3. Independent toggles (`weeklyReminderEnabled`, `weeklyReportPromptEnabled`) are respected.
 * 4. Anti-spam window (48 hours): if a weight log occurred within 48h prior to the upcoming
 *    weight-reminder slot, that occurrence is skipped and deferred by 7 days.
 * 5. Monday report prompt suppression: if the upcoming Monday slot targets the same completed week
 *    for which a report already exists in `weekly_reports`, that occurrence is deferred by 7 days.
 */
class NotificationSchedulingPolicy(
    private val stringsProvider: LocalizedStringsProvider = LocalizedStringsProvider(),
) {

    fun buildSchedulePlan(
        profile: UserProfile?,
        lastWeightLogEpochMs: Long?,
        hasReportForPreviousCompletedWeek: Boolean,
        nowEpochMs: Long,
        timeZone: TimeZone,
    ): NotificationSchedulePlan {
        if (profile == null || !profile.progressTrackingEnabled) {
            return NotificationSchedulePlan(
                weightReminder = null,
                weeklyReportPrompt = null,
            )
        }

        val language = profile.appLanguage
        val nowLocal = Instant.fromEpochMilliseconds(nowEpochMs).toLocalDateTime(timeZone)

        val weightReminder = if (profile.weeklyReminderEnabled) {
            val dayOfWeek = profile.weeklyReminderDayOfWeek.coerceIn(MIN_DAY_OF_WEEK, MAX_DAY_OF_WEEK)
            val (hour, minute) = parseTimeOrDefault(
                raw = profile.weeklyReminderTime,
                defaultHour = DEFAULT_WEIGHT_REMINDER_HOUR,
                defaultMinute = DEFAULT_WEIGHT_REMINDER_MINUTE,
            )
            val firstCandidateMs = computeNextWeeklyTriggerEpochMs(
                nowEpochMs = nowEpochMs,
                timeZone = timeZone,
                targetIsoDayOfWeek = dayOfWeek,
                hour = hour,
                minute = minute,
                skipFirstOccurrence = false,
            )
            val suppressed = isWeightReminderSuppressedByAntiSpam(
                lastWeightLogEpochMs = lastWeightLogEpochMs,
                referenceEpochMs = firstCandidateMs,
            )
            val triggerMs = if (suppressed) {
                computeNextWeeklyTriggerEpochMs(
                    nowEpochMs = nowEpochMs,
                    timeZone = timeZone,
                    targetIsoDayOfWeek = dayOfWeek,
                    hour = hour,
                    minute = minute,
                    skipFirstOccurrence = true,
                )
            } else {
                firstCandidateMs
            }

            ScheduledLocalNotification(
                type = NotificationType.WEEKLY_WEIGHT_REMINDER,
                identifier = WEIGHT_REMINDER_ID,
                title = stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_TITLE, language),
                body = stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_BODY, language),
                deepLinkUri = WEIGHT_REMINDER_DEEP_LINK,
                dayOfWeekIso = dayOfWeek,
                hour = hour,
                minute = minute,
                nextTriggerEpochMillis = triggerMs,
                isDeferredToNextWeek = suppressed,
            )
        } else {
            null
        }

        val weeklyReportPrompt = if (profile.weeklyReportPromptEnabled) {
            val (hour, minute) = parseTimeOrDefault(
                raw = profile.weeklyReportPromptTime,
                defaultHour = DEFAULT_WEEKLY_REPORT_HOUR,
                defaultMinute = DEFAULT_WEEKLY_REPORT_MINUTE,
            )
            val firstCandidateMs = computeNextWeeklyTriggerEpochMs(
                nowEpochMs = nowEpochMs,
                timeZone = timeZone,
                targetIsoDayOfWeek = MONDAY_ISO_DAY_OF_WEEK,
                hour = hour,
                minute = minute,
                skipFirstOccurrence = false,
            )
            val firstCandidateDate = Instant.fromEpochMilliseconds(firstCandidateMs)
                .toLocalDateTime(timeZone)
                .date
            val candidateTargetsSameCompletedWeek =
                WeeklyCalendarBounds.previousCompletedWeek(firstCandidateDate).startDate ==
                    WeeklyCalendarBounds.previousCompletedWeek(nowLocal.date).startDate
            val skipCurrentMonday = hasReportForPreviousCompletedWeek && candidateTargetsSameCompletedWeek

            val triggerMs = if (skipCurrentMonday) {
                computeNextWeeklyTriggerEpochMs(
                    nowEpochMs = nowEpochMs,
                    timeZone = timeZone,
                    targetIsoDayOfWeek = MONDAY_ISO_DAY_OF_WEEK,
                    hour = hour,
                    minute = minute,
                    skipFirstOccurrence = true,
                )
            } else {
                firstCandidateMs
            }

            ScheduledLocalNotification(
                type = NotificationType.WEEKLY_REPORT_PROMPT,
                identifier = WEEKLY_REPORT_PROMPT_ID,
                title = stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_TITLE, language),
                body = stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_BODY, language),
                deepLinkUri = WEEKLY_REPORT_DEEP_LINK,
                dayOfWeekIso = MONDAY_ISO_DAY_OF_WEEK,
                hour = hour,
                minute = minute,
                nextTriggerEpochMillis = triggerMs,
                isDeferredToNextWeek = skipCurrentMonday,
            )
        } else {
            null
        }

        return NotificationSchedulePlan(
            weightReminder = weightReminder,
            weeklyReportPrompt = weeklyReportPrompt,
        )
    }

    /**
     * Returns `true` when [lastWeightLogEpochMs] falls within the 48-hour anti-spam window
     * immediately preceding [referenceEpochMs].
     */
    fun isWeightReminderSuppressedByAntiSpam(
        lastWeightLogEpochMs: Long?,
        referenceEpochMs: Long,
    ): Boolean {
        if (lastWeightLogEpochMs == null) return false
        val elapsedMs = referenceEpochMs - lastWeightLogEpochMs
        return elapsedMs in 0L..ANTI_SPAM_WINDOW_MS
    }

    fun computeNextWeeklyTriggerEpochMs(
        nowEpochMs: Long,
        timeZone: TimeZone,
        targetIsoDayOfWeek: Int,
        hour: Int,
        minute: Int,
        skipFirstOccurrence: Boolean = false,
    ): Long {
        require(targetIsoDayOfWeek in MIN_DAY_OF_WEEK..MAX_DAY_OF_WEEK) {
            "targetIsoDayOfWeek must be within 1..7, was $targetIsoDayOfWeek"
        }
        require(hour in 0..23 && minute in 0..59) {
            "Invalid time $hour:$minute"
        }

        val nowLocal = Instant.fromEpochMilliseconds(nowEpochMs).toLocalDateTime(timeZone)
        val daysUntilTarget = (targetIsoDayOfWeek - nowLocal.date.dayOfWeek.isoDayNumber + 7) % 7
        var candidateDate = nowLocal.date.plus(DatePeriod(days = daysUntilTarget))
        var candidateMs = LocalDateTime(candidateDate, LocalTime(hour, minute))
            .toInstant(timeZone)
            .toEpochMilliseconds()

        if (candidateMs <= nowEpochMs) {
            candidateDate = candidateDate.plus(DatePeriod(days = 7))
            candidateMs = LocalDateTime(candidateDate, LocalTime(hour, minute))
                .toInstant(timeZone)
                .toEpochMilliseconds()
        }

        if (skipFirstOccurrence) {
            candidateDate = candidateDate.plus(DatePeriod(days = 7))
            candidateMs = LocalDateTime(candidateDate, LocalTime(hour, minute))
                .toInstant(timeZone)
                .toEpochMilliseconds()
        }

        return candidateMs
    }

    companion object {
        const val WEIGHT_REMINDER_ID: String = "nutrikey_weekly_weight"
        const val WEEKLY_REPORT_PROMPT_ID: String = "nutrikey_weekly_report_prompt"

        const val WEIGHT_REMINDER_DEEP_LINK: String = "${AppConfig.DEEP_LINK_SCHEME}://update-progress"
        const val WEEKLY_REPORT_DEEP_LINK: String = "${AppConfig.DEEP_LINK_SCHEME}://weekly-report/generate"

        const val ANTI_SPAM_WINDOW_MS: Long = 48L * 60L * 60L * 1_000L

        const val MIN_DAY_OF_WEEK: Int = 1
        const val MAX_DAY_OF_WEEK: Int = 7
        const val MONDAY_ISO_DAY_OF_WEEK: Int = 1

        const val DEFAULT_WEIGHT_REMINDER_HOUR: Int = 9
        const val DEFAULT_WEIGHT_REMINDER_MINUTE: Int = 0
        const val DEFAULT_WEEKLY_REPORT_HOUR: Int = 10
        const val DEFAULT_WEEKLY_REPORT_MINUTE: Int = 0

        fun isValidTimeString(raw: String): Boolean = parseTime(raw) != null

        fun parseTime(raw: String): Pair<Int, Int>? {
            val trimmed = raw.trim()
            if (trimmed.length != 5 || trimmed[2] != ':') return null
            val hour = trimmed.substring(0, 2).toIntOrNull() ?: return null
            val minute = trimmed.substring(3, 5).toIntOrNull() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return hour to minute
        }

        fun parseTimeOrDefault(
            raw: String,
            defaultHour: Int,
            defaultMinute: Int,
        ): Pair<Int, Int> = parseTime(raw) ?: (defaultHour to defaultMinute)
    }
}
