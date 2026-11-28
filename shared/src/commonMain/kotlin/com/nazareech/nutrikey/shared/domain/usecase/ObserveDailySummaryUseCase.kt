package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.local.dao.DailyActivityDao
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WaterRepository
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.DailyNutritionSummary
import com.nazareech.nutrikey.shared.domain.model.roundToOneDecimal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Combines reactive Room streams (`user_profile`, `daily_target_snapshots`, `meal_entries`,
 * `water_logs`, `daily_activity`) into a single [DailyNutritionSummary] for any ISO date `YYYY-MM-DD`.
 */
class ObserveDailySummaryUseCase(
    private val userProfileRepository: UserProfileRepository,
    private val mealRepository: MealRepository,
    private val waterRepository: WaterRepository,
    private val dailyActivityDao: DailyActivityDao,
    private val nutritionCalculator: NutritionCalculator,
    private val dateTimeProvider: DateTimeProvider,
) {
    operator fun invoke(
        date: String = dateTimeProvider.todayIsoDate(),
    ): Flow<DailyNutritionSummary> =
        combine(
            userProfileRepository.observeProfile(),
            userProfileRepository.observeTargetSnapshotOnOrBefore(date),
            mealRepository.observeMealsByDate(date),
            waterRepository.observeTotalMlByDate(date),
            dailyActivityDao.observeByDate(date),
        ) { profile, targetSnapshot, meals, waterConsumedMl, activity ->
            val baseCalorieTarget = targetSnapshot?.calorieTarget ?: profile?.dailyCalorieTarget ?: 0
            val proteinTargetG = targetSnapshot?.proteinTargetG ?: profile?.proteinTargetG ?: 0.0
            val fatTargetG = targetSnapshot?.fatTargetG ?: profile?.fatTargetG ?: 0.0
            val carbsTargetG = targetSnapshot?.carbsTargetG ?: profile?.carbsTargetG ?: 0.0
            val waterTargetMl = targetSnapshot?.waterTargetMl ?: profile?.waterTargetMl ?: 0

            val stepsCount = activity?.stepsCount ?: 0
            val activeCaloriesBurned = activity?.activeCaloriesBurned ?: 0
            val addBurned = profile?.addBurnedCaloriesToTarget ?: false
            val effectiveCalorieTarget = nutritionCalculator.calculateEffectiveCalorieTarget(
                baseTargetKcal = baseCalorieTarget,
                activeBurnedKcal = activeCaloriesBurned,
                addBurnedCaloriesToTarget = addBurned,
            )

            val caloriesConsumed = meals.sumOf { it.totalCalories }
            val proteinConsumedG = roundToOneDecimal(meals.sumOf { it.proteinGrams })
            val fatConsumedG = roundToOneDecimal(meals.sumOf { it.fatGrams })
            val carbsConsumedG = roundToOneDecimal(meals.sumOf { it.carbsGrams })

            DailyNutritionSummary(
                date = date,
                hasProfile = profile != null,
                baseCalorieTarget = baseCalorieTarget,
                effectiveCalorieTarget = effectiveCalorieTarget,
                caloriesConsumed = caloriesConsumed,
                caloriesRemaining = effectiveCalorieTarget - caloriesConsumed,
                proteinConsumedG = proteinConsumedG,
                proteinTargetG = proteinTargetG,
                proteinRemainingG = roundToOneDecimal(proteinTargetG - proteinConsumedG),
                fatConsumedG = fatConsumedG,
                fatTargetG = fatTargetG,
                fatRemainingG = roundToOneDecimal(fatTargetG - fatConsumedG),
                carbsConsumedG = carbsConsumedG,
                carbsTargetG = carbsTargetG,
                carbsRemainingG = roundToOneDecimal(carbsTargetG - carbsConsumedG),
                waterConsumedMl = waterConsumedMl,
                waterTargetMl = waterTargetMl,
                waterRemainingMl = (waterTargetMl - waterConsumedMl).coerceAtLeast(0),
                stepsCount = stepsCount,
                activeCaloriesBurned = activeCaloriesBurned,
                addBurnedCaloriesToTarget = addBurned,
                mealCount = meals.size,
                meals = meals,
            )
        }.distinctUntilChanged()
}
