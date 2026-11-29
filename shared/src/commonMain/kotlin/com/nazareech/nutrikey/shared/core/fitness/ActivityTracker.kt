package com.nazareech.nutrikey.shared.core.fitness

import kotlinx.datetime.LocalDate

enum class ActivitySource(val priority: Int) {
    HEALTH_CONNECT(priority = 2),
    HEALTHKIT(priority = 2),
    DEVICE_SENSOR(priority = 1);

    companion object {
        fun fromStorage(raw: String): ActivitySource =
            entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: DEVICE_SENSOR
    }
}

enum class ActivityPermissionStatus {
    GRANTED,
    SENSOR_ONLY,
    PERMISSION_REQUIRED,
    UNAVAILABLE,
}

data class DailyActivityReading(
    val date: String,
    val stepsCount: Int,
    val activeCaloriesBurned: Int,
    val source: ActivitySource,
)

sealed interface ActivityReadResult {
    data class Success(val reading: DailyActivityReading) : ActivityReadResult
    data object PermissionRequired : ActivityReadResult
    data object Unavailable : ActivityReadResult
    data class Error(val message: String) : ActivityReadResult
}

/**
 * Platform fitness aggregator contract:
 * - Android: Google Health Connect with graceful fallback to hardware `Sensor.TYPE_STEP_COUNTER`.
 * - iOS: Apple HealthKit (`HKStatisticsQuery` + `HKStatisticsOptionCumulativeSum`) with fallback to `CMPedometer`.
 */
interface ActivityTracker {
    suspend fun getPermissionStatus(): ActivityPermissionStatus
    suspend fun readDailyActivity(date: LocalDate): ActivityReadResult
}
