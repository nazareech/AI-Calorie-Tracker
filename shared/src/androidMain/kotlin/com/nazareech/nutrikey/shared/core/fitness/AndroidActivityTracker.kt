package com.nazareech.nutrikey.shared.core.fitness

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.math.roundToInt

class AndroidActivityTracker(
    private val context: Context,
    private val offsetCalculator: StepCounterDailyOffsetCalculator,
    private val dateTimeProvider: DateTimeProvider,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ActivityTracker {

    private val appContext: Context = context.applicationContext

    override suspend fun getPermissionStatus(): ActivityPermissionStatus = withContext(ioDispatcher) {
        val hcStatus = runCatching { HealthConnectClient.getSdkStatus(appContext) }
            .getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)

        if (hcStatus == HealthConnectClient.SDK_AVAILABLE) {
            val hcGranted = hasHealthConnectPermissions()
            if (hcGranted) return@withContext ActivityPermissionStatus.GRANTED
            if (hasStepCounterSensor() && hasActivityRecognitionPermission()) {
                return@withContext ActivityPermissionStatus.SENSOR_ONLY
            }
            return@withContext ActivityPermissionStatus.PERMISSION_REQUIRED
        }

        if (hasStepCounterSensor()) {
            return@withContext if (hasActivityRecognitionPermission()) {
                ActivityPermissionStatus.SENSOR_ONLY
            } else {
                ActivityPermissionStatus.PERMISSION_REQUIRED
            }
        }

        ActivityPermissionStatus.UNAVAILABLE
    }

    override suspend fun readDailyActivity(date: LocalDate): ActivityReadResult = withContext(ioDispatcher) {
        val hcStatus = runCatching { HealthConnectClient.getSdkStatus(appContext) }
            .getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)

        if (hcStatus == HealthConnectClient.SDK_AVAILABLE && hasHealthConnectPermissions()) {
            val hcResult = readFromHealthConnect(date)
            if (hcResult is ActivityReadResult.Success) {
                return@withContext hcResult
            }
            // Fall through to hardware sensor for today if Health Connect read fails transiently.
            val sensorFallback = tryReadTodayFromStepSensor(date)
            return@withContext sensorFallback ?: hcResult
        }

        // Health Connect unavailable or permissions not granted: try hardware step counter for today.
        val sensorResult = tryReadTodayFromStepSensor(date)
        if (sensorResult != null) {
            return@withContext sensorResult
        }

        if (hcStatus == HealthConnectClient.SDK_AVAILABLE || hasStepCounterSensor()) {
            ActivityReadResult.PermissionRequired
        } else {
            ActivityReadResult.Unavailable
        }
    }

    private suspend fun hasHealthConnectPermissions(): Boolean =
        try {
            val client = HealthConnectClient.getOrCreate(appContext)
            val granted = client.permissionController.getGrantedPermissions()
            granted.containsAll(REQUIRED_HEALTH_CONNECT_PERMISSIONS)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            false
        }

    private suspend fun readFromHealthConnect(date: LocalDate): ActivityReadResult =
        try {
            val client = HealthConnectClient.getOrCreate(appContext)
            val zone = ZoneId.systemDefault()
            val javaDate = java.time.LocalDate.of(date.year, date.month.number, date.day)
            val startOfDay = javaDate.atStartOfDay(zone).toInstant()
            val endOfDay = javaDate.plusDays(1).atStartOfDay(zone).toInstant().minusNanos(1)

            val response = client.aggregate(
                AggregateRequest(
                    metrics = setOf(
                        StepsRecord.COUNT_TOTAL,
                        ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
                    ),
                    timeRangeFilter = TimeRangeFilter.between(startOfDay, endOfDay),
                ),
            )

            val steps = (response[StepsRecord.COUNT_TOTAL] ?: 0L)
                .coerceIn(0L, Int.MAX_VALUE.toLong())
                .toInt()
            val activeKcal = (response[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories ?: 0.0)
                .takeIf { it.isFinite() }
                ?.coerceAtLeast(0.0)
                ?.roundToInt()
                ?: 0

            ActivityReadResult.Success(
                DailyActivityReading(
                    date = date.toString(),
                    stepsCount = steps,
                    activeCaloriesBurned = activeKcal,
                    source = ActivitySource.HEALTH_CONNECT,
                ),
            )
        } catch (sec: SecurityException) {
            ActivityReadResult.PermissionRequired
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            ActivityReadResult.Error(t.message ?: "Failed to read Health Connect activity")
        }

    private suspend fun tryReadTodayFromStepSensor(date: LocalDate): ActivityReadResult? {
        if (date != dateTimeProvider.todayLocalDate()) return null
        if (!hasStepCounterSensor()) return null
        if (!hasActivityRecognitionPermission()) return ActivityReadResult.PermissionRequired

        val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return ActivityReadResult.Unavailable
        val stepSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            ?: return ActivityReadResult.Unavailable

        val rawSteps = sampleSingleStepCounterReading(sensorManager, stepSensor)
            ?: return ActivityReadResult.Error("Step counter sensor timed out before reporting a value")

        val previousState = loadStepCounterState()
        val calculation = offsetCalculator.calculate(
            currentDate = date.toString(),
            rawSensorSteps = rawSteps,
            previousState = previousState,
        )
        saveStepCounterState(calculation.updatedState)

        return ActivityReadResult.Success(
            DailyActivityReading(
                date = date.toString(),
                stepsCount = calculation.dailySteps,
                activeCaloriesBurned = 0,
                source = ActivitySource.DEVICE_SENSOR,
            ),
        )
    }

    private suspend fun sampleSingleStepCounterReading(
        sensorManager: SensorManager,
        stepSensor: Sensor,
    ): Long? = withTimeoutOrNull(SENSOR_SAMPLE_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    val value = event?.values?.firstOrNull() ?: return
                    sensorManager.unregisterListener(this)
                    if (continuation.isActive) {
                        continuation.resume(value.toLong().coerceAtLeast(0L))
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }

            continuation.invokeOnCancellation {
                sensorManager.unregisterListener(listener)
            }

            val registered = sensorManager.registerListener(
                listener,
                stepSensor,
                SensorManager.SENSOR_DELAY_NORMAL,
            )
            if (!registered && continuation.isActive) {
                sensorManager.unregisterListener(listener)
                continuation.resume(null)
            }
        }
    }

    private fun hasStepCounterSensor(): Boolean {
        val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return false
        return sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null
    }

    private fun hasActivityRecognitionPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return appContext.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun loadStepCounterState(): StepCounterState? {
        val prefs = appContext.getSharedPreferences(STEP_COUNTER_PREFS, Context.MODE_PRIVATE)
        val date = prefs.getString(KEY_DATE, null) ?: return null
        if (!prefs.contains(KEY_BASELINE) || !prefs.contains(KEY_LAST_RAW)) return null
        return StepCounterState(
            date = date,
            baselineSensorSteps = prefs.getLong(KEY_BASELINE, 0L),
            carriedOverSteps = prefs.getInt(KEY_CARRIED_OVER, 0),
            lastRawSensorSteps = prefs.getLong(KEY_LAST_RAW, 0L),
        )
    }

    private fun saveStepCounterState(state: StepCounterState) {
        appContext.getSharedPreferences(STEP_COUNTER_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DATE, state.date)
            .putLong(KEY_BASELINE, state.baselineSensorSteps)
            .putInt(KEY_CARRIED_OVER, state.carriedOverSteps)
            .putLong(KEY_LAST_RAW, state.lastRawSensorSteps)
            .apply()
    }

    companion object {
        val REQUIRED_HEALTH_CONNECT_PERMISSIONS: Set<String> = setOf(
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
        )

        private const val SENSOR_SAMPLE_TIMEOUT_MS = 2_500L
        private const val STEP_COUNTER_PREFS = "nutrikey_step_counter_state"
        private const val KEY_DATE = "date"
        private const val KEY_BASELINE = "baseline_sensor_steps"
        private const val KEY_CARRIED_OVER = "carried_over_steps"
        private const val KEY_LAST_RAW = "last_raw_sensor_steps"
    }
}
