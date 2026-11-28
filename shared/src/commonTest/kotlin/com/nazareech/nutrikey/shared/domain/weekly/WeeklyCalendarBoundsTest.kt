package com.nazareech.nutrikey.shared.domain.weekly

import com.nazareech.nutrikey.shared.domain.model.WeekDateRange
import com.nazareech.nutrikey.shared.domain.model.WeeklyCalendarBounds
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WeeklyCalendarBoundsTest {

    @Test
    fun previousCompletedWeekHandlesMondaySundayMonthYearAndLeapBoundaries() {
        // Monday: previous completed week ended yesterday (Sunday).
        assertEquals(
            WeekDateRange(startDate = "2026-11-23", endDate = "2026-11-29"),
            WeeklyCalendarBounds.previousCompletedWeek(LocalDate(2026, 11, 30)),
        )

        // Sunday: current week is still in progress, so previous completed week is the one before.
        assertEquals(
            WeekDateRange(startDate = "2026-11-16", endDate = "2026-11-22"),
            WeeklyCalendarBounds.previousCompletedWeek(LocalDate(2026, 11, 29)),
        )

        // Month boundary (Dec 2, 2026 is Wednesday -> current week Mon Nov 30..Sun Dec 6).
        assertEquals(
            WeekDateRange(startDate = "2026-11-23", endDate = "2026-11-29"),
            WeeklyCalendarBounds.previousCompletedWeek(LocalDate(2026, 12, 2)),
        )

        // Year boundary crossing Dec 30, 2024 .. Jan 5, 2025.
        assertEquals(
            WeekDateRange(startDate = "2024-12-30", endDate = "2025-01-05"),
            WeeklyCalendarBounds.previousCompletedWeek(LocalDate(2025, 1, 6)),
        )

        // New Year's Day (2025-01-01 is Wednesday -> current week started 2024-12-30).
        assertEquals(
            WeekDateRange(startDate = "2024-12-23", endDate = "2024-12-29"),
            WeeklyCalendarBounds.previousCompletedWeek(LocalDate(2025, 1, 1)),
        )

        // Leap year: 2024-03-04 (Monday) -> previous completed week includes 2024-02-29.
        val leapWeek = WeeklyCalendarBounds.previousCompletedWeek(LocalDate(2024, 3, 4))
        assertEquals(WeekDateRange(startDate = "2024-02-26", endDate = "2024-03-03"), leapWeek)
        val leapDates = WeeklyCalendarBounds.datesInWeek(LocalDate.parse(leapWeek.startDate))
        assertEquals(7, leapDates.size)
        assertTrue(leapDates.contains(LocalDate(2024, 2, 29)))

        // Non-leap year: 2025-03-03 (Monday) -> 2025-02-24..2025-03-02 (no Feb 29).
        val regularWeek = WeeklyCalendarBounds.previousCompletedWeek(LocalDate(2025, 3, 3))
        assertEquals(WeekDateRange(startDate = "2025-02-24", endDate = "2025-03-02"), regularWeek)
        val regularDates = WeeklyCalendarBounds.datesInWeek(LocalDate.parse(regularWeek.startDate))
        assertEquals(7, regularDates.size)
        assertFalse(regularDates.any { it.month.ordinal == 1 && it.day == 29 })
    }

    @Test
    fun requireMondayWeekRangeValidatesMondayStrictly() {
        assertEquals(
            WeekDateRange(startDate = "2026-11-23", endDate = "2026-11-29"),
            WeeklyCalendarBounds.requireMondayWeekRange("2026-11-23"),
        )
        assertFailsWith<IllegalArgumentException> {
            WeeklyCalendarBounds.requireMondayWeekRange("2026-11-24") // Tuesday
        }
        assertFailsWith<IllegalArgumentException> {
            WeeklyCalendarBounds.requireMondayWeekRange("2026-11-29") // Sunday
        }
        assertFailsWith<IllegalArgumentException> {
            WeeklyCalendarBounds.requireMondayWeekRange("not-a-date")
        }
    }
}
