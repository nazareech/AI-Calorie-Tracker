package com.nazareech.nutrikey.shared.core.fitness

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StepCounterDailyOffsetCalculatorTest {

    private val calculator = StepCounterDailyOffsetCalculator()

    @Test
    fun firstRunAnchorsBaselineAndStartsDailyCountAtZero() {
        val result = calculator.calculate(
            currentDate = "2026-11-28",
            rawSensorSteps = 42_500L,
            previousState = null,
        )

        assertEquals(0, result.dailySteps)
        assertEquals(
            StepCounterState(
                date = "2026-11-28",
                baselineSensorSteps = 42_500L,
                carriedOverSteps = 0,
                lastRawSensorSteps = 42_500L,
            ),
            result.updatedState,
        )
    }

    @Test
    fun intraDayMonotonicProgressionAccumulatesExactSteps() {
        val initial = calculator.calculate("2026-11-28", 10_000L, null)
        val morning = calculator.calculate("2026-11-28", 12_350L, initial.updatedState)
        val evening = calculator.calculate("2026-11-28", 18_920L, morning.updatedState)

        assertEquals(2_350, morning.dailySteps)
        assertEquals(8_920, evening.dailySteps)
        assertEquals(10_000L, evening.updatedState.baselineSensorSteps)
        assertEquals(18_920L, evening.updatedState.lastRawSensorSteps)
    }

    @Test
    fun midnightDateChangeResetsBaselineAndDailySteps() {
        val day1Start = calculator.calculate("2026-11-28", 50_000L, null)
        val day1End = calculator.calculate("2026-11-28", 57_400L, day1Start.updatedState)
        assertEquals(7_400, day1End.dailySteps)

        // Rollover to 2026-11-29 while sensor continues monotonically from 57_400.
        val day2First = calculator.calculate("2026-11-29", 57_400L, day1End.updatedState)
        assertEquals(0, day2First.dailySteps)
        assertEquals("2026-11-29", day2First.updatedState.date)
        assertEquals(57_400L, day2First.updatedState.baselineSensorSteps)
        assertEquals(0, day2First.updatedState.carriedOverSteps)

        val day2Later = calculator.calculate("2026-11-29", 58_650L, day2First.updatedState)
        assertEquals(1_250, day2Later.dailySteps)
    }

    @Test
    fun deviceRebootMidDayPreservesPreRebootStepsAndCountsPostBootSteps() {
        val start = calculator.calculate("2026-11-28", 30_000L, null)
        val beforeReboot = calculator.calculate("2026-11-28", 34_200L, start.updatedState)
        assertEquals(4_200, beforeReboot.dailySteps)

        // Device reboots -> hardware TYPE_STEP_COUNTER resets to 0 and reports 380 steps since boot.
        val afterFirstReboot = calculator.calculate("2026-11-28", 380L, beforeReboot.updatedState)
        assertEquals(4_580, afterFirstReboot.dailySteps)
        assertEquals(0L, afterFirstReboot.updatedState.baselineSensorSteps)
        assertEquals(4_200, afterFirstReboot.updatedState.carriedOverSteps)
        assertEquals(380L, afterFirstReboot.updatedState.lastRawSensorSteps)

        // Normal walking after reboot continues cleanly.
        val postRebootWalk = calculator.calculate("2026-11-28", 1_500L, afterFirstReboot.updatedState)
        assertEquals(5_700, postRebootWalk.dailySteps)

        // Second reboot on the exact same day preserves all 5_700 steps and adds new post-boot steps.
        val afterSecondReboot = calculator.calculate("2026-11-28", 120L, postRebootWalk.updatedState)
        assertEquals(5_820, afterSecondReboot.dailySteps)
        assertEquals(5_700, afterSecondReboot.updatedState.carriedOverSteps)
    }

    @Test
    fun rejectsNegativeRawCounterAndBlankDate() {
        assertFailsWith<IllegalArgumentException> {
            calculator.calculate("2026-11-28", -1L, null)
        }
        assertFailsWith<IllegalArgumentException> {
            calculator.calculate("   ", 100L, null)
        }
    }
}
