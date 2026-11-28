package com.nazareech.nutrikey.shared.domain.model

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable

@Serializable
data class WeekDateRange(
    val startDate: String,
    val endDate: String,
)

/**
 * Deterministic ISO Monday..Sunday calendar utilities (100% pure KMP via kotlinx-datetime).
 */
object WeeklyCalendarBounds {

    /**
     * Returns the Monday..Sunday range of the latest completed calendar week strictly preceding
     * the week containing [referenceDate].
     *
     * Examples:
     * - Mon 2026-11-30 -> 2026-11-23..2026-11-29
     * - Sun 2026-11-29 -> 2026-11-16..2026-11-22
     * - Mon 2025-01-06 -> 2024-12-30..2025-01-05 (year boundary)
     * - Mon 2024-03-04 -> 2024-02-26..2024-03-03 (leap year including Feb 29)
     */
    fun previousCompletedWeek(referenceDate: LocalDate): WeekDateRange {
        val currentWeekMonday = mondayOfWeekContaining(referenceDate)
        val previousMonday = currentWeekMonday.minus(DatePeriod(days = 7))
        val previousSunday = currentWeekMonday.minus(DatePeriod(days = 1))
        return WeekDateRange(
            startDate = previousMonday.toString(),
            endDate = previousSunday.toString(),
        )
    }

    fun weekBoundsContaining(date: LocalDate): WeekDateRange {
        val monday = mondayOfWeekContaining(date)
        val sunday = monday.plus(DatePeriod(days = 6))
        return WeekDateRange(
            startDate = monday.toString(),
            endDate = sunday.toString(),
        )
    }

    fun requireMondayWeekRange(weekStartIsoDate: String): WeekDateRange {
        val parsed = LocalDate.parse(weekStartIsoDate.trim())
        require(parsed.dayOfWeek == DayOfWeek.MONDAY) {
            "weekStartDate must be a Monday, but '$weekStartIsoDate' is ${parsed.dayOfWeek}"
        }
        val sunday = parsed.plus(DatePeriod(days = 6))
        return WeekDateRange(
            startDate = parsed.toString(),
            endDate = sunday.toString(),
        )
    }

    fun datesInWeek(monday: LocalDate): List<LocalDate> {
        require(monday.dayOfWeek == DayOfWeek.MONDAY) {
            "Expected Monday as week start, was $monday (${monday.dayOfWeek})"
        }
        return (0..6).map { offset -> monday.plus(DatePeriod(days = offset)) }
    }

    private fun mondayOfWeekContaining(date: LocalDate): LocalDate {
        val daysSinceMonday = date.dayOfWeek.isoDayNumber - 1
        return date.minus(DatePeriod(days = daysSinceMonday))
    }
}

@Serializable
data class DailyWeekPoint(
    val date: String,
    val caloriesConsumed: Int,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
    val waterMl: Int,
    val stepsCount: Int,
    val activeCaloriesBurned: Int,
    val baseCalorieTarget: Int,
    val effectiveCalorieTarget: Int,
    val proteinTargetG: Double,
    val fatTargetG: Double,
    val carbsTargetG: Double,
    val waterTargetMl: Int,
    val mealCount: Int,
    val hasMeals: Boolean,
    val isWithinCalorieTarget: Boolean,
)

@Serializable
data class WeeklyWeightTrend(
    val startWeightKg: Double,
    val endWeightKg: Double,
    val deltaKg: Double,
    val measurementsCount: Int,
    val startDate: String,
    val endDate: String,
)

@Serializable
data class WeeklyLocalStats(
    val weekStartDate: String,
    val weekEndDate: String,
    val days: List<DailyWeekPoint>,
    val loggedDaysCount: Int,
    val daysWithinTargetCount: Int,
    val averageCalories: Int,
    val averageCalorieTarget: Int,
    val averageCalorieDeviationPercent: Double,
    val averageProteinGrams: Double,
    val averageFatGrams: Double,
    val averageCarbsGrams: Double,
    val averageWaterMl: Int,
    val totalSteps: Int,
    val averageSteps: Int,
    val weightTrend: WeeklyWeightTrend?,
    val bestDayDate: String?,
    val hardestDayDate: String?,
    val progressTrackingEnabled: Boolean,
    val hasWeightLoggedInWeek: Boolean,
)

data class WeeklyReport(
    val id: String,
    val weekStartDate: String,
    val weekEndDate: String,
    val stats: WeeklyLocalStats?,
    val rawStatsJson: String,
    val markdownReport: String,
    val providerType: AiProviderType,
    val createdAt: Long,
)

data class WeeklyPreviewData(
    val stats: WeeklyLocalStats,
    val cachedReport: WeeklyReport?,
)

data class WeeklyReportGenerationResult(
    val report: WeeklyReport,
    val stats: WeeklyLocalStats,
    val wasServedFromCache: Boolean,
)
