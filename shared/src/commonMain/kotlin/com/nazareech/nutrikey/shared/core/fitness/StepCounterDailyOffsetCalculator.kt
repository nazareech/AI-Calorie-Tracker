package com.nazareech.nutrikey.shared.core.fitness

import kotlinx.serialization.Serializable

@Serializable
data class StepCounterState(
    val date: String,
    val baselineSensorSteps: Long,
    val carriedOverSteps: Int = 0,
    val lastRawSensorSteps: Long,
)

data class StepCounterCalculation(
    val dailySteps: Int,
    val updatedState: StepCounterState,
)

/**
 * Pure KMP calculator translating Android's monotonic boot-relative `Sensor.TYPE_STEP_COUNTER`
 * readings into accurate per-day step counts across:
 * 1. First-ever baseline initialization (daily steps start at 0 rather than steps since last boot).
 * 2. Normal intra-day monotonic increases.
 * 3. Midnight local date rollover (resets baseline and carried-over count).
 * 4. Intra-day device reboots where `rawSensorSteps` drops below `lastRawSensorSteps` or `baselineSensorSteps`
 *    (preserves pre-reboot steps in `carriedOverSteps` and resets baseline to 0).
 */
class StepCounterDailyOffsetCalculator {

    fun calculate(
        currentDate: String,
        rawSensorSteps: Long,
        previousState: StepCounterState?,
    ): StepCounterCalculation {
        require(currentDate.isNotBlank()) { "currentDate must not be blank" }
        require(rawSensorSteps >= 0L) { "rawSensorSteps must be non-negative, was $rawSensorSteps" }

        // First launch or midnight date rollover -> anchor new daily baseline at current raw counter.
        if (previousState == null || previousState.date != currentDate) {
            val freshState = StepCounterState(
                date = currentDate,
                baselineSensorSteps = rawSensorSteps,
                carriedOverSteps = 0,
                lastRawSensorSteps = rawSensorSteps,
            )
            return StepCounterCalculation(
                dailySteps = 0,
                updatedState = freshState,
            )
        }

        // Device reboot detected during the same day: counter reset to 0 after boot.
        val rebootDetected = rawSensorSteps < previousState.lastRawSensorSteps ||
            rawSensorSteps < previousState.baselineSensorSteps
        if (rebootDetected) {
            val stepsBeforeReboot = (
                previousState.carriedOverSteps.toLong() +
                    (previousState.lastRawSensorSteps - previousState.baselineSensorSteps).coerceAtLeast(0L)
                ).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

            val totalDailySteps = (stepsBeforeReboot.toLong() + rawSensorSteps)
                .coerceIn(0L, Int.MAX_VALUE.toLong())
                .toInt()

            val postRebootState = StepCounterState(
                date = currentDate,
                baselineSensorSteps = 0L,
                carriedOverSteps = stepsBeforeReboot,
                lastRawSensorSteps = rawSensorSteps,
            )
            return StepCounterCalculation(
                dailySteps = totalDailySteps,
                updatedState = postRebootState,
            )
        }

        // Standard monotonic intra-day progression.
        val deltaSinceBaseline = (rawSensorSteps - previousState.baselineSensorSteps).coerceAtLeast(0L)
        val totalDailySteps = (previousState.carriedOverSteps.toLong() + deltaSinceBaseline)
            .coerceIn(0L, Int.MAX_VALUE.toLong())
            .toInt()

        return StepCounterCalculation(
            dailySteps = totalDailySteps,
            updatedState = previousState.copy(lastRawSensorSteps = rawSensorSteps),
        )
    }
}
