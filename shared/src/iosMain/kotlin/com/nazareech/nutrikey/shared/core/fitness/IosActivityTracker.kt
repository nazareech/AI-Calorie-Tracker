package com.nazareech.nutrikey.shared.core.fitness

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import platform.CoreMotion.CMAuthorizationStatusAuthorized
import platform.CoreMotion.CMAuthorizationStatusNotDetermined
import platform.CoreMotion.CMPedometer
import platform.CoreMotion.CMPedometerData
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.NSError
import platform.HealthKit.HKAuthorizationRequestStatusShouldRequest
import platform.HealthKit.HKAuthorizationRequestStatusUnnecessary
import platform.HealthKit.HKErrorAuthorizationDenied
import platform.HealthKit.HKErrorAuthorizationNotDetermined
import platform.HealthKit.HKErrorNoData
import platform.HealthKit.HKHealthStore
import platform.HealthKit.HKObjectType
import platform.HealthKit.HKQuantityType
import platform.HealthKit.HKQuantityTypeIdentifierActiveEnergyBurned
import platform.HealthKit.HKQuantityTypeIdentifierStepCount
import platform.HealthKit.HKQuery
import platform.HealthKit.HKQueryOptionStrictStartDate
import platform.HealthKit.HKStatisticsOptionCumulativeSum
import platform.HealthKit.HKStatisticsQuery
import platform.HealthKit.HKUnit
import platform.HealthKit.countUnit
import platform.HealthKit.kilocalorieUnit
import platform.HealthKit.predicateForSamplesWithStartDate
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * iOS activity tracker using Apple HealthKit (`HKStatisticsQuery` with `HKStatisticsOptionCumulativeSum`
 * to prevent double-counting between iPhone and Apple Watch) with fallback to `CMPedometer` (`CoreMotion`).
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosActivityTracker : ActivityTracker {

    private val healthStore: HKHealthStore by lazy { HKHealthStore() }
    private val pedometer: CMPedometer by lazy { CMPedometer() }

    override suspend fun getPermissionStatus(): ActivityPermissionStatus {
        if (HKHealthStore.isHealthDataAvailable()) {
            val readTypes = buildHealthKitReadTypes()
            if (readTypes.isNotEmpty()) {
                val requestStatus = queryHealthKitRequestStatus(readTypes)
                if (requestStatus == HKAuthorizationRequestStatusUnnecessary) {
                    return ActivityPermissionStatus.GRANTED
                }
                if (requestStatus == HKAuthorizationRequestStatusShouldRequest) {
                    if (isPedometerAuthorized()) return ActivityPermissionStatus.SENSOR_ONLY
                    return ActivityPermissionStatus.PERMISSION_REQUIRED
                }
            }
        }

        if (CMPedometer.isStepCountingAvailable()) {
            return when (CMPedometer.authorizationStatus()) {
                CMAuthorizationStatusAuthorized -> ActivityPermissionStatus.SENSOR_ONLY
                CMAuthorizationStatusNotDetermined -> ActivityPermissionStatus.PERMISSION_REQUIRED
                else -> ActivityPermissionStatus.PERMISSION_REQUIRED
            }
        }

        return ActivityPermissionStatus.UNAVAILABLE
    }

    suspend fun requestHealthKitReadAuthorization(): Boolean {
        if (!HKHealthStore.isHealthDataAvailable()) return false
        val readTypes = buildHealthKitReadTypes()
        if (readTypes.isEmpty()) return false

        return suspendCancellableCoroutine { continuation ->
            healthStore.requestAuthorizationToShareTypes(
                typesToShare = emptySet<Any?>(),
                readTypes = readTypes,
            ) { success, _ ->
                if (continuation.isActive) {
                    continuation.resume(success)
                }
            }
        }
    }

    override suspend fun readDailyActivity(date: LocalDate): ActivityReadResult {
        val (startDate, endDate) = localDayBounds(date)
            ?: return ActivityReadResult.Error("Unable to compute iOS local calendar bounds for $date")

        if (HKHealthStore.isHealthDataAvailable()) {
            val stepType = HKQuantityTypeIdentifierStepCount?.let {
                HKObjectType.quantityTypeForIdentifier(it)
            }
            val energyType = HKQuantityTypeIdentifierActiveEnergyBurned?.let {
                HKObjectType.quantityTypeForIdentifier(it)
            }
            if (stepType != null && energyType != null) {
                val readTypes = setOf<Any>(stepType, energyType)
                val requestStatus = queryHealthKitRequestStatus(readTypes)
                if (requestStatus == HKAuthorizationRequestStatusUnnecessary) {
                    val hkResult = readFromHealthKit(
                        date = date,
                        startDate = startDate,
                        endDate = endDate,
                        stepType = stepType,
                        energyType = energyType,
                    )
                    if (hkResult is ActivityReadResult.Success) {
                        return hkResult
                    }
                    // Fallback to CoreMotion CMPedometer if HealthKit read is unavailable or denied.
                    return readFromPedometerOrFallback(date, startDate, endDate, fallback = hkResult)
                }
            }
        }

        return readFromPedometerOrFallback(
            date = date,
            startDate = startDate,
            endDate = endDate,
            fallback = if (HKHealthStore.isHealthDataAvailable() || CMPedometer.isStepCountingAvailable()) {
                ActivityReadResult.PermissionRequired
            } else {
                ActivityReadResult.Unavailable
            },
        )
    }

    private suspend fun readFromHealthKit(
        date: LocalDate,
        startDate: NSDate,
        endDate: NSDate,
        stepType: HKQuantityType,
        energyType: HKQuantityType,
    ): ActivityReadResult =
        try {
            val stepsQueryResult = queryCumulativeSum(
                quantityType = stepType,
                unit = HKUnit.countUnit(),
                startDate = startDate,
                endDate = endDate,
            )
            val energyQueryResult = queryCumulativeSum(
                quantityType = energyType,
                unit = HKUnit.kilocalorieUnit(),
                startDate = startDate,
                endDate = endDate,
            )

            when {
                stepsQueryResult is HealthKitSumResult.PermissionDenied ||
                    energyQueryResult is HealthKitSumResult.PermissionDenied -> {
                    ActivityReadResult.PermissionRequired
                }

                stepsQueryResult is HealthKitSumResult.Failure &&
                    energyQueryResult is HealthKitSumResult.Failure -> {
                    ActivityReadResult.Error(stepsQueryResult.message)
                }

                else -> {
                    val steps = (stepsQueryResult as? HealthKitSumResult.Value)?.value
                        ?.takeIf { it.isFinite() }
                        ?.coerceAtLeast(0.0)
                        ?.roundToInt()
                        ?: 0
                    val activeKcal = (energyQueryResult as? HealthKitSumResult.Value)?.value
                        ?.takeIf { it.isFinite() }
                        ?.coerceAtLeast(0.0)
                        ?.roundToInt()
                        ?: 0

                    ActivityReadResult.Success(
                        DailyActivityReading(
                            date = date.toString(),
                            stepsCount = steps,
                            activeCaloriesBurned = activeKcal,
                            source = ActivitySource.HEALTHKIT,
                        ),
                    )
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            ActivityReadResult.Error(t.message ?: "Failed to query HealthKit statistics")
        }

    private suspend fun queryCumulativeSum(
        quantityType: HKQuantityType,
        unit: HKUnit,
        startDate: NSDate,
        endDate: NSDate,
    ): HealthKitSumResult = suspendCancellableCoroutine { continuation ->
        val predicate = HKQuery.predicateForSamplesWithStartDate(
            startDate = startDate,
            endDate = endDate,
            options = HKQueryOptionStrictStartDate,
        )
        val query = HKStatisticsQuery(
            quantityType = quantityType,
            quantitySamplePredicate = predicate,
            options = HKStatisticsOptionCumulativeSum,
        ) { _, statistics, error ->
            if (!continuation.isActive) return@HKStatisticsQuery

            if (error != null) {
                val result = when (error.code) {
                    HKErrorNoData -> HealthKitSumResult.Value(0.0)
                    HKErrorAuthorizationDenied,
                    HKErrorAuthorizationNotDetermined,
                    -> HealthKitSumResult.PermissionDenied

                    else -> HealthKitSumResult.Failure(
                        error.localizedDescription.ifBlank { "HealthKit query error (code=${error.code})" },
                    )
                }
                continuation.resume(result)
                return@HKStatisticsQuery
            }

            val sum = statistics?.sumQuantity()?.doubleValueForUnit(unit) ?: 0.0
            continuation.resume(HealthKitSumResult.Value(sum))
        }

        continuation.invokeOnCancellation {
            healthStore.stopQuery(query)
        }
        healthStore.executeQuery(query)
    }

    private suspend fun readFromPedometerOrFallback(
        date: LocalDate,
        startDate: NSDate,
        endDate: NSDate,
        fallback: ActivityReadResult,
    ): ActivityReadResult {
        if (!CMPedometer.isStepCountingAvailable()) return fallback
        if (!isPedometerAuthorized()) {
            return ActivityReadResult.PermissionRequired
        }

        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation {
                pedometer.stopPedometerUpdates()
            }
            pedometer.queryPedometerDataFromDate(
                startDate,
                toDate = endDate,
            ) { data: CMPedometerData?, error: NSError? ->
                if (!continuation.isActive) return@queryPedometerDataFromDate

                if (error != null) {
                    continuation.resume(
                        ActivityReadResult.Error(
                            error.localizedDescription.ifBlank { "CMPedometer query error (code=${error.code})" },
                        ),
                    )
                    return@queryPedometerDataFromDate
                }

                val steps = (data?.numberOfSteps?.intValue ?: 0).coerceAtLeast(0)
                continuation.resume(
                    ActivityReadResult.Success(
                        DailyActivityReading(
                            date = date.toString(),
                            stepsCount = steps,
                            activeCaloriesBurned = 0,
                            source = ActivitySource.DEVICE_SENSOR,
                        ),
                    ),
                )
            }
        }
    }

    private suspend fun queryHealthKitRequestStatus(readTypes: Set<Any>): Long? =
        suspendCancellableCoroutine { continuation ->
            healthStore.getRequestStatusForAuthorizationToShareTypes(
                typesToShare = emptySet<Any?>(),
                readTypes = readTypes,
            ) { status, error ->
                if (!continuation.isActive) return@getRequestStatusForAuthorizationToShareTypes
                continuation.resume(if (error == null) status else null)
            }
        }

    private fun buildHealthKitReadTypes(): Set<Any> = buildSet {
        HKQuantityTypeIdentifierStepCount
            ?.let { HKObjectType.quantityTypeForIdentifier(it) }
            ?.let { add(it) }
        HKQuantityTypeIdentifierActiveEnergyBurned
            ?.let { HKObjectType.quantityTypeForIdentifier(it) }
            ?.let { add(it) }
    }

    private fun isPedometerAuthorized(): Boolean =
        CMPedometer.isStepCountingAvailable() &&
            CMPedometer.authorizationStatus() == CMAuthorizationStatusAuthorized

    private fun localDayBounds(date: LocalDate): Pair<NSDate, NSDate>? {
        val calendar = NSCalendar.currentCalendar
        val startComponents = NSDateComponents().apply {
            year = date.year.toLong()
            month = date.month.number.toLong()
            day = date.day.toLong()
            hour = 0
            minute = 0
            second = 0
        }
        val startDate = calendar.dateFromComponents(startComponents) ?: return null
        val endDate = calendar.dateByAddingUnit(
            unit = NSCalendarUnitDay,
            value = 1,
            toDate = startDate,
            options = 0u,
        ) ?: return null
        return startDate to endDate
    }

    private sealed interface HealthKitSumResult {
        data class Value(val value: Double) : HealthKitSumResult
        data object PermissionDenied : HealthKitSumResult
        data class Failure(val message: String) : HealthKitSumResult
    }
}
