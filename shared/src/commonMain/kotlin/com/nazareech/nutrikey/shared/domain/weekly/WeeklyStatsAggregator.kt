package com.nazareech.nutrikey.shared.domain.weekly

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.local.dao.DailyActivityDao
import com.nazareech.nutrikey.shared.data.local.dao.DailyTargetSnapshotDao
import com.nazareech.nutrikey.shared.data.local.dao.MealDao
import com.nazareech.nutrikey.shared.data.local.dao.WaterLogDao
import com.nazareech.nutrikey.shared.data.local.dao.WeightLogDao
import com.nazareech.nutrikey.shared.data.local.entity.DailyTargetSnapshotEntity
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.DailyWeekPoint
import com.nazareech.nutrikey.shared.domain.model.WeeklyCalendarBounds
import com.nazareech.nutrikey.shared.domain.model.WeeklyLocalStats
import com.nazareech.nutrikey.shared.domain.model.WeeklyWeightTrend
import com.nazareech.nutrikey.shared.domain.model.roundToOneDecimal
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 100% offline Room-only aggregator computing Monday..Sunday weekly nutrition, hydration, activity,
 * and weight statistics without ever performing network or AI requests.
 */
class WeeklyStatsAggregator(
    private val userProfileRepository: UserProfileRepository,
    private val mealDao: MealDao,
    private val waterLogDao: WaterLogDao,
    private val weightLogDao: WeightLogDao,
    private val dailyActivityDao: DailyActivityDao,
    private val dailyTargetSnapshotDao: DailyTargetSnapshotDao,
    private val nutritionCalculator: NutritionCalculator,
    private val dateTimeProvider: DateTimeProvider,
) {
    suspend fun aggregatePreviousCompletedWeek(): WeeklyLocalStats {
        val range = WeeklyCalendarBounds.previousCompletedWeek(dateTimeProvider.todayLocalDate())
        return aggregateWeek(range.startDate)
    }

    /**
     * Aggregates all 7 calendar days strictly within Monday..Sunday starting on [weekStartDate].
     * Resolves each day's target from historical `daily_target_snapshots` (`date <= d`) so mid-week
     * profile/weight target changes never distort earlier days of the same week.
     */
    suspend fun aggregateWeek(weekStartDate: String): WeeklyLocalStats {
        val range = WeeklyCalendarBounds.requireMondayWeekRange(weekStartDate)
        val monday = LocalDate.parse(range.startDate)
        val weekDates = WeeklyCalendarBounds.datesInWeek(monday)

        val profile = userProfileRepository.getProfile()
        val addBurnedToTarget = profile?.addBurnedCaloriesToTarget ?: false
        val progressTrackingEnabled = profile?.progressTrackingEnabled ?: true

        val mealSummariesByDate = mealDao
            .getDailySummariesInRange(range.startDate, range.endDate)
            .associateBy { it.date }
        val waterByDate = waterLogDao
            .getDailyWaterTotalsInRange(range.startDate, range.endDate)
            .associateBy { it.date }
        val activityByDate = dailyActivityDao
            .getByDateRange(range.startDate, range.endDate)
            .associateBy { it.date }

        val baselineSnapshot = dailyTargetSnapshotDao.getLatestOnOrBefore(range.startDate)
        val inWeekSnapshotsByDate = dailyTargetSnapshotDao
            .getByDateRange(range.startDate, range.endDate)
            .associateBy { it.date }

        var activeSnapshot: DailyTargetSnapshotEntity? = baselineSnapshot
        val dailyPoints = weekDates.map { date ->
            val dateStr = date.toString()
            inWeekSnapshotsByDate[dateStr]?.let { activeSnapshot = it }

            val baseCalorieTarget = activeSnapshot?.calorieTarget ?: profile?.dailyCalorieTarget ?: 0
            val proteinTargetG = activeSnapshot?.proteinTargetG ?: profile?.proteinTargetG ?: 0.0
            val fatTargetG = activeSnapshot?.fatTargetG ?: profile?.fatTargetG ?: 0.0
            val carbsTargetG = activeSnapshot?.carbsTargetG ?: profile?.carbsTargetG ?: 0.0
            val waterTargetMl = activeSnapshot?.waterTargetMl ?: profile?.waterTargetMl ?: 0

            val mealAggregate = mealSummariesByDate[dateStr]
            val caloriesConsumed = mealAggregate?.totalCalories ?: 0
            val proteinGrams = roundToOneDecimal(mealAggregate?.totalProteinG ?: 0.0)
            val fatGrams = roundToOneDecimal(mealAggregate?.totalFatG ?: 0.0)
            val carbsGrams = roundToOneDecimal(mealAggregate?.totalCarbsG ?: 0.0)
            val mealCount = mealAggregate?.mealCount ?: 0
            val hasMeals = mealCount > 0

            val waterMl = waterByDate[dateStr]?.totalMl ?: 0
            val activity = activityByDate[dateStr]
            val stepsCount = activity?.stepsCount ?: 0
            val activeBurnedKcal = activity?.activeCaloriesBurned ?: 0

            val effectiveCalorieTarget = nutritionCalculator.calculateEffectiveCalorieTarget(
                baseTargetKcal = baseCalorieTarget,
                activeBurnedKcal = activeBurnedKcal,
                addBurnedCaloriesToTarget = addBurnedToTarget,
            )

            val withinTarget = isWithinTargetBand(
                hasMeals = hasMeals,
                caloriesConsumed = caloriesConsumed,
                effectiveTarget = effectiveCalorieTarget,
            )

            DailyWeekPoint(
                date = dateStr,
                caloriesConsumed = caloriesConsumed,
                proteinGrams = proteinGrams,
                fatGrams = fatGrams,
                carbsGrams = carbsGrams,
                waterMl = waterMl,
                stepsCount = stepsCount,
                activeCaloriesBurned = activeBurnedKcal,
                baseCalorieTarget = baseCalorieTarget,
                effectiveCalorieTarget = effectiveCalorieTarget,
                proteinTargetG = proteinTargetG,
                fatTargetG = fatTargetG,
                carbsTargetG = carbsTargetG,
                waterTargetMl = waterTargetMl,
                mealCount = mealCount,
                hasMeals = hasMeals,
                isWithinCalorieTarget = withinTarget,
            )
        }

        val loggedDays = dailyPoints.filter { it.hasMeals }
        val loggedDaysCount = loggedDays.size
        val daysWithinTargetCount = loggedDays.count { it.isWithinCalorieTarget }

        val averageCalories = if (loggedDaysCount == 0) {
            0
        } else {
            (loggedDays.sumOf { it.caloriesConsumed }.toDouble() / loggedDaysCount).roundToInt()
        }

        val averageCalorieTarget = if (loggedDaysCount == 0) {
            val withTarget = dailyPoints.filter { it.effectiveCalorieTarget > 0 }
            if (withTarget.isEmpty()) 0 else (withTarget.sumOf { it.effectiveCalorieTarget }.toDouble() / withTarget.size).roundToInt()
        } else {
            (loggedDays.sumOf { it.effectiveCalorieTarget }.toDouble() / loggedDaysCount).roundToInt()
        }

        val averageCalorieDeviationPercent = if (loggedDaysCount == 0 || averageCalorieTarget <= 0) {
            0.0
        } else {
            val totalConsumed = loggedDays.sumOf { it.caloriesConsumed }.toDouble()
            val totalTarget = loggedDays.sumOf { it.effectiveCalorieTarget }.toDouble()
            if (totalTarget <= 0.0) {
                0.0
            } else {
                roundToOneDecimal(((totalConsumed - totalTarget) / totalTarget) * 100.0)
            }
        }

        val averageProteinGrams = if (loggedDaysCount == 0) {
            0.0
        } else {
            roundToOneDecimal(loggedDays.sumOf { it.proteinGrams } / loggedDaysCount)
        }
        val averageFatGrams = if (loggedDaysCount == 0) {
            0.0
        } else {
            roundToOneDecimal(loggedDays.sumOf { it.fatGrams } / loggedDaysCount)
        }
        val averageCarbsGrams = if (loggedDaysCount == 0) {
            0.0
        } else {
            roundToOneDecimal(loggedDays.sumOf { it.carbsGrams } / loggedDaysCount)
        }

        val activeHydrationDays = dailyPoints.filter { it.hasMeals || it.waterMl > 0 }
        val averageWaterMl = if (activeHydrationDays.isEmpty()) {
            0
        } else {
            (activeHydrationDays.sumOf { it.waterMl }.toDouble() / activeHydrationDays.size).roundToInt()
        }

        val totalSteps = dailyPoints.sumOf { it.stepsCount }
        val activeStepDaysCount = dailyPoints.count { it.stepsCount > 0 }
        val averageSteps = if (activeStepDaysCount == 0) {
            0
        } else {
            (totalSteps.toDouble() / activeStepDaysCount).roundToInt()
        }

        val loggedDaysWithTarget = loggedDays.filter { it.effectiveCalorieTarget > 0 }
        val bestDayDate = loggedDaysWithTarget
            .minByOrNull { day -> relativeDeviation(day.caloriesConsumed, day.effectiveCalorieTarget) }
            ?.date
        val hardestDayDate = if (loggedDaysWithTarget.size >= 2) {
            loggedDaysWithTarget
                .maxByOrNull { day -> relativeDeviation(day.caloriesConsumed, day.effectiveCalorieTarget) }
                ?.date
        } else {
            null
        }

        val weekWeights = weightLogDao.getByDateRange(range.startDate, range.endDate)
        val hasWeightLoggedInWeek = weekWeights.isNotEmpty()
        val weightTrend = if (progressTrackingEnabled && weekWeights.isNotEmpty()) {
            val first = weekWeights.first()
            val last = weekWeights.last()
            WeeklyWeightTrend(
                startWeightKg = first.weightKg,
                endWeightKg = last.weightKg,
                deltaKg = roundToOneDecimal(last.weightKg - first.weightKg),
                measurementsCount = weekWeights.size,
                startDate = first.date,
                endDate = last.date,
            )
        } else {
            null
        }

        return WeeklyLocalStats(
            weekStartDate = range.startDate,
            weekEndDate = range.endDate,
            days = dailyPoints,
            loggedDaysCount = loggedDaysCount,
            daysWithinTargetCount = daysWithinTargetCount,
            averageCalories = averageCalories,
            averageCalorieTarget = averageCalorieTarget,
            averageCalorieDeviationPercent = averageCalorieDeviationPercent,
            averageProteinGrams = averageProteinGrams,
            averageFatGrams = averageFatGrams,
            averageCarbsGrams = averageCarbsGrams,
            averageWaterMl = averageWaterMl,
            totalSteps = totalSteps,
            averageSteps = averageSteps,
            weightTrend = weightTrend,
            bestDayDate = bestDayDate,
            hardestDayDate = hardestDayDate,
            progressTrackingEnabled = progressTrackingEnabled,
            hasWeightLoggedInWeek = hasWeightLoggedInWeek,
        )
    }

    private fun isWithinTargetBand(
        hasMeals: Boolean,
        caloriesConsumed: Int,
        effectiveTarget: Int,
    ): Boolean {
        if (!hasMeals || effectiveTarget <= 0) return false
        return relativeDeviation(caloriesConsumed, effectiveTarget) <= TARGET_TOLERANCE_RATIO + EPSILON
    }

    private fun relativeDeviation(consumed: Int, target: Int): Double =
        abs(consumed - target).toDouble() / target.toDouble()

    companion object {
        const val TARGET_TOLERANCE_RATIO = 0.10
        private const val EPSILON = 1e-9
    }
}
