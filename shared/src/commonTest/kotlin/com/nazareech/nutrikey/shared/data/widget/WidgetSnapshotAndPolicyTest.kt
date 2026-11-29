package com.nazareech.nutrikey.shared.data.widget

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.localization.DomainMessageKey
import com.nazareech.nutrikey.shared.core.localization.LocalizedStringsProvider
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulingPolicy
import com.nazareech.nutrikey.shared.core.notifications.NotificationType
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.UserProfile
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class WidgetSnapshotAndPolicyTest {

    private val stringsProvider = LocalizedStringsProvider()
    private val policy = NotificationSchedulingPolicy(stringsProvider)
    private val utc = TimeZone.UTC

    private fun epochMsUtc(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
    ): Long = LocalDateTime(year, month, day, hour, minute, 0, 0)
        .toInstant(utc)
        .toEpochMilliseconds()

    private fun sampleProfile(
        language: AppLanguage = AppLanguage.UK,
        progressTrackingEnabled: Boolean = true,
        weeklyReminderEnabled: Boolean = true,
        weeklyReminderDayOfWeek: Int = 7,
        weeklyReminderTime: String = "09:00",
        weeklyReportPromptEnabled: Boolean = true,
        weeklyReportPromptTime: String = "10:00",
    ): UserProfile = UserProfile(
        nickname = "Oleh",
        gender = Gender.MALE,
        birthDate = "1995-05-10",
        heightCm = 180,
        currentWeightKg = 80.0,
        targetWeightKg = 75.0,
        activityLevel = ActivityLevel.MODERATE,
        goalType = GoalType.LOSE,
        dailyCalorieTarget = 2100,
        proteinTargetG = 158.0,
        fatTargetG = 58.0,
        carbsTargetG = 236.0,
        waterTargetMl = 2650,
        addBurnedCaloriesToTarget = false,
        progressTrackingEnabled = progressTrackingEnabled,
        weeklyReminderEnabled = weeklyReminderEnabled,
        weeklyReminderDayOfWeek = weeklyReminderDayOfWeek,
        weeklyReminderTime = weeklyReminderTime,
        weeklyReportPromptEnabled = weeklyReportPromptEnabled,
        weeklyReportPromptTime = weeklyReportPromptTime,
        appLanguage = language,
        updatedAt = 1_795_800_000_000L,
    )

    @Test
    fun widgetDailySnapshotRoundTripSerializationPreservesNegativeRemaining() {
        val original = WidgetDailySnapshot(
            date = "2026-11-29",
            caloriesConsumed = 2350,
            caloriesTarget = 2100,
            caloriesRemaining = -250,
            proteinConsumedG = 162,
            proteinTargetG = 158,
            carbsConsumedG = 260,
            carbsTargetG = 236,
            fatConsumedG = 72,
            fatTargetG = 58,
            waterConsumedMl = 2250,
            waterTargetMl = 2650,
            languageCode = AppLanguage.UK.code,
            labels = WidgetLocalizedLabels.forLanguage(AppLanguage.UK, stringsProvider),
            updatedAtEpochMillis = 1_795_950_000_000L,
        )

        val encoded = NutriKeyJson.encodeToString(original)
        val decoded = NutriKeyJson.decodeFromString<WidgetDailySnapshot>(encoded)

        assertEquals(original, decoded)
        assertEquals(-250, decoded.caloriesRemaining)
        assertEquals(AppLanguage.UK, decoded.language)
        assertEquals("Понад норму", decoded.labels.overTargetLabel)
        assertEquals("+ Їжа", decoded.labels.addMealLabel)
    }

    @Test
    fun widgetDailySnapshotMidnightRolloverResetsConsumedAndKeepsTargetsAndLabels() {
        val yesterday = WidgetDailySnapshot(
            date = "2026-11-29",
            caloriesConsumed = 1850,
            caloriesTarget = 2100,
            caloriesRemaining = 250,
            proteinConsumedG = 140,
            proteinTargetG = 158,
            carbsConsumedG = 190,
            carbsTargetG = 236,
            fatConsumedG = 52,
            fatTargetG = 58,
            waterConsumedMl = 2000,
            waterTargetMl = 2650,
            languageCode = AppLanguage.PL.code,
            labels = WidgetLocalizedLabels.forLanguage(AppLanguage.PL, stringsProvider),
            updatedAtEpochMillis = 1_795_950_000_000L,
        )

        val sameDay = yesterday.forDate("2026-11-29", nowEpochMillis = 1_795_960_000_000L)
        assertEquals(yesterday, sameDay)

        val nextDayMs = 1_796_000_000_000L
        val rolledOver = yesterday.forDate("2026-11-30", nowEpochMillis = nextDayMs)

        assertEquals("2026-11-30", rolledOver.date)
        assertEquals(0, rolledOver.caloriesConsumed)
        assertEquals(2100, rolledOver.caloriesTarget)
        assertEquals(2100, rolledOver.caloriesRemaining)
        assertEquals(0, rolledOver.proteinConsumedG)
        assertEquals(158, rolledOver.proteinTargetG)
        assertEquals(0, rolledOver.carbsConsumedG)
        assertEquals(236, rolledOver.carbsTargetG)
        assertEquals(0, rolledOver.fatConsumedG)
        assertEquals(58, rolledOver.fatTargetG)
        assertEquals(0, rolledOver.waterConsumedMl)
        assertEquals(2650, rolledOver.waterTargetMl)
        assertEquals(yesterday.labels, rolledOver.labels)
        assertEquals(nextDayMs, rolledOver.updatedAtEpochMillis)
    }

    @Test
    fun notificationPolicyCancelsBothWhenProgressTrackingDisabled() {
        val nowMs = epochMsUtc(2026, 11, 28, 12, 0) // Saturday
        val plan = policy.buildSchedulePlan(
            profile = sampleProfile(
                progressTrackingEnabled = false,
                weeklyReminderEnabled = true,
                weeklyReportPromptEnabled = true,
            ),
            lastWeightLogEpochMs = null,
            hasReportForPreviousCompletedWeek = false,
            nowEpochMs = nowMs,
            timeZone = utc,
        )

        assertNull(plan.weightReminder)
        assertNull(plan.weeklyReportPrompt)
    }

    @Test
    fun notificationPolicyRespectsIndependentChildToggles() {
        val nowMs = epochMsUtc(2026, 11, 28, 12, 0) // Saturday

        val onlyWeight = policy.buildSchedulePlan(
            profile = sampleProfile(
                progressTrackingEnabled = true,
                weeklyReminderEnabled = true,
                weeklyReportPromptEnabled = false,
            ),
            lastWeightLogEpochMs = null,
            hasReportForPreviousCompletedWeek = false,
            nowEpochMs = nowMs,
            timeZone = utc,
        )
        assertNotNull(onlyWeight.weightReminder)
        assertNull(onlyWeight.weeklyReportPrompt)

        val onlyReport = policy.buildSchedulePlan(
            profile = sampleProfile(
                progressTrackingEnabled = true,
                weeklyReminderEnabled = false,
                weeklyReportPromptEnabled = true,
            ),
            lastWeightLogEpochMs = null,
            hasReportForPreviousCompletedWeek = false,
            nowEpochMs = nowMs,
            timeZone = utc,
        )
        assertNull(onlyReport.weightReminder)
        assertNotNull(onlyReport.weeklyReportPrompt)
    }

    @Test
    fun notificationPolicyEnforces48HourAntiSpamOnWeightReminder() {
        // Sunday 2026-11-29 09:00 UTC is the upcoming slot.
        val upcomingSundayMs = epochMsUtc(2026, 11, 29, 9, 0)
        val nextSundayMs = epochMsUtc(2026, 12, 6, 9, 0)

        // Exact 48h helper boundary checks
        assertTrue(
            policy.isWeightReminderSuppressedByAntiSpam(
                lastWeightLogEpochMs = upcomingSundayMs - NotificationSchedulingPolicy.ANTI_SPAM_WINDOW_MS,
                referenceEpochMs = upcomingSundayMs,
            ),
        )
        assertFalse(
            policy.isWeightReminderSuppressedByAntiSpam(
                lastWeightLogEpochMs = upcomingSundayMs - NotificationSchedulingPolicy.ANTI_SPAM_WINDOW_MS - 1L,
                referenceEpochMs = upcomingSundayMs,
            ),
        )

        // Logged Saturday 18:00 (15h before Sunday 09:00) -> deferred +7 days to next Sunday
        val saturdayEveningMs = epochMsUtc(2026, 11, 28, 18, 0)
        val suppressedPlan = policy.buildSchedulePlan(
            profile = sampleProfile(weeklyReminderDayOfWeek = 7, weeklyReminderTime = "09:00"),
            lastWeightLogEpochMs = saturdayEveningMs,
            hasReportForPreviousCompletedWeek = false,
            nowEpochMs = saturdayEveningMs,
            timeZone = utc,
        )
        val deferredReminder = assertNotNull(suppressedPlan.weightReminder)
        assertTrue(deferredReminder.isDeferredToNextWeek)
        assertEquals(nextSundayMs, deferredReminder.nextTriggerEpochMillis)

        // Logged Friday 08:00 (49h before Sunday 09:00) -> fires THIS Sunday 09:00
        val fridayMorningMs = epochMsUtc(2026, 11, 27, 8, 0)
        val activePlan = policy.buildSchedulePlan(
            profile = sampleProfile(weeklyReminderDayOfWeek = 7, weeklyReminderTime = "09:00"),
            lastWeightLogEpochMs = fridayMorningMs,
            hasReportForPreviousCompletedWeek = false,
            nowEpochMs = saturdayEveningMs,
            timeZone = utc,
        )
        val activeReminder = assertNotNull(activePlan.weightReminder)
        assertFalse(activeReminder.isDeferredToNextWeek)
        assertEquals(upcomingSundayMs, activeReminder.nextTriggerEpochMillis)
    }

    @Test
    fun notificationPolicySkipsMondayReportPromptOnlyWhenReportExistsForSameCompletedWeek() {
        // Monday 2026-11-30 08:00 UTC (prompt scheduled at 10:00 UTC)
        val mondayMorningMs = epochMsUtc(2026, 11, 30, 8, 0)
        val thisMondayPromptMs = epochMsUtc(2026, 11, 30, 10, 0)
        val nextMondayPromptMs = epochMsUtc(2026, 12, 7, 10, 0)

        // Report NOT yet generated -> fires today at 10:00
        val pendingPlan = policy.buildSchedulePlan(
            profile = sampleProfile(weeklyReportPromptTime = "10:00"),
            lastWeightLogEpochMs = null,
            hasReportForPreviousCompletedWeek = false,
            nowEpochMs = mondayMorningMs,
            timeZone = utc,
        )
        val pendingPrompt = assertNotNull(pendingPlan.weeklyReportPrompt)
        assertFalse(pendingPrompt.isDeferredToNextWeek)
        assertEquals(thisMondayPromptMs, pendingPrompt.nextTriggerEpochMillis)

        // Report ALREADY generated on Monday morning -> skip today, schedule next Monday 10:00
        val skippedPlan = policy.buildSchedulePlan(
            profile = sampleProfile(weeklyReportPromptTime = "10:00"),
            lastWeightLogEpochMs = null,
            hasReportForPreviousCompletedWeek = true,
            nowEpochMs = mondayMorningMs,
            timeZone = utc,
        )
        val skippedPrompt = assertNotNull(skippedPlan.weeklyReportPrompt)
        assertTrue(skippedPrompt.isDeferredToNextWeek)
        assertEquals(nextMondayPromptMs, skippedPrompt.nextTriggerEpochMillis)

        // Tuesday 2026-12-01 14:00 UTC with last week's report already generated ->
        // next Monday (2026-12-07) targets the NEW week, so it must NOT be skipped!
        val tuesdayAfternoonMs = epochMsUtc(2026, 12, 1, 14, 0)
        val tuesdayPlan = policy.buildSchedulePlan(
            profile = sampleProfile(weeklyReportPromptTime = "10:00"),
            lastWeightLogEpochMs = null,
            hasReportForPreviousCompletedWeek = true,
            nowEpochMs = tuesdayAfternoonMs,
            timeZone = utc,
        )
        val tuesdayPrompt = assertNotNull(tuesdayPlan.weeklyReportPrompt)
        assertFalse(tuesdayPrompt.isDeferredToNextWeek)
        assertEquals(nextMondayPromptMs, tuesdayPrompt.nextTriggerEpochMillis)
        val triggerDate = Instant.fromEpochMilliseconds(tuesdayPrompt.nextTriggerEpochMillis)
            .toLocalDateTime(utc)
            .date
        assertEquals("2026-12-07", triggerDate.toString())
    }

    @Test
    fun notificationPolicyLocalizesCopyAndDeepLinksAcrossUkEnPl() {
        val nowMs = epochMsUtc(2026, 11, 28, 12, 0)

        for (lang in AppLanguage.entries) {
            val plan = policy.buildSchedulePlan(
                profile = sampleProfile(language = lang),
                lastWeightLogEpochMs = null,
                hasReportForPreviousCompletedWeek = false,
                nowEpochMs = nowMs,
                timeZone = utc,
            )

            val weight = assertNotNull(plan.weightReminder)
            assertEquals(NotificationType.WEEKLY_WEIGHT_REMINDER, weight.type)
            assertEquals(NotificationSchedulingPolicy.WEIGHT_REMINDER_ID, weight.identifier)
            assertEquals(NotificationSchedulingPolicy.WEIGHT_REMINDER_DEEP_LINK, weight.deepLinkUri)
            assertEquals(
                stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_TITLE, lang),
                weight.title,
            )
            assertEquals(
                stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_BODY, lang),
                weight.body,
            )

            val report = assertNotNull(plan.weeklyReportPrompt)
            assertEquals(NotificationType.WEEKLY_REPORT_PROMPT, report.type)
            assertEquals(NotificationSchedulingPolicy.WEEKLY_REPORT_PROMPT_ID, report.identifier)
            assertEquals(NotificationSchedulingPolicy.WEEKLY_REPORT_DEEP_LINK, report.deepLinkUri)
            assertEquals(
                stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_TITLE, lang),
                report.title,
            )
            assertEquals(
                stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_BODY, lang),
                report.body,
            )
        }
    }

    @Test
    fun notificationPolicyValidatesTimeStrings() {
        assertTrue(NotificationSchedulingPolicy.isValidTimeString("00:00"))
        assertTrue(NotificationSchedulingPolicy.isValidTimeString("09:00"))
        assertTrue(NotificationSchedulingPolicy.isValidTimeString("23:59"))
        assertFalse(NotificationSchedulingPolicy.isValidTimeString("9:00"))
        assertFalse(NotificationSchedulingPolicy.isValidTimeString("24:00"))
        assertFalse(NotificationSchedulingPolicy.isValidTimeString("12:60"))
        assertFalse(NotificationSchedulingPolicy.isValidTimeString("invalid"))
    }
}
