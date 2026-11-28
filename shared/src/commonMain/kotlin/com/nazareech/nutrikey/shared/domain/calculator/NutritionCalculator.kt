package com.nazareech.nutrikey.shared.domain.calculator

import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.MacroSplit
import com.nazareech.nutrikey.shared.domain.model.MacroTargets
import com.nazareech.nutrikey.shared.domain.model.NutritionCalculationInput
import com.nazareech.nutrikey.shared.domain.model.NutritionTargets
import kotlinx.datetime.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class NutritionCalculator {

    fun calculate(input: NutritionCalculationInput): NutritionTargets {
        val bmr = calculateBmr(
            gender = input.gender,
            weightKg = input.weightKg,
            heightCm = input.heightCm,
            ageYears = input.ageYears,
        )
        val tdee = calculateTdee(bmrKcal = bmr, activityLevel = input.activityLevel)
        val rawGoalCalories = tdee * input.goalType.calorieMultiplier
        val safeMin = safeMinimumCalories(input.gender)
        val clampedToMinimum = input.goalType == GoalType.LOSE && rawGoalCalories < safeMin
        val dailyCalorieTarget = calculateDailyCalorieTarget(
            tdeeKcal = tdee,
            gender = input.gender,
            goalType = input.goalType,
        )
        val macroSplit = input.customMacroSplit ?: MacroSplit.defaultFor(input.goalType)
        val macros = calculateMacros(
            dailyCalorieTarget = dailyCalorieTarget,
            macroSplit = macroSplit,
        )
        val waterTargetMl = calculateWaterTargetMl(input.weightKg)

        return NutritionTargets(
            bmrKcal = roundToOneDecimal(bmr),
            tdeeKcal = roundToOneDecimal(tdee),
            dailyCalorieTarget = dailyCalorieTarget,
            macros = macros,
            waterTargetMl = waterTargetMl,
            wasClampedToSafeMinimum = clampedToMinimum,
        )
    }

    fun calculateBmr(
        gender: Gender,
        weightKg: Double,
        heightCm: Int,
        ageYears: Int,
    ): Double {
        validateWeight(weightKg)
        validateHeight(heightCm)
        validateAge(ageYears)

        val base = 10.0 * weightKg + 6.25 * heightCm - 5.0 * ageYears
        return when (gender) {
            Gender.MALE -> base + MALE_BMR_OFFSET
            Gender.FEMALE -> base + FEMALE_BMR_OFFSET
        }
    }

    fun calculateTdee(
        bmrKcal: Double,
        activityLevel: ActivityLevel,
    ): Double {
        require(bmrKcal.isFinite() && bmrKcal > 0.0) {
            "BMR must be finite and positive, was $bmrKcal"
        }
        return bmrKcal * activityLevel.multiplier
    }

    fun calculateDailyCalorieTarget(
        tdeeKcal: Double,
        gender: Gender,
        goalType: GoalType,
    ): Int {
        require(tdeeKcal.isFinite() && tdeeKcal > 0.0) {
            "TDEE must be finite and positive, was $tdeeKcal"
        }
        val adjusted = when (goalType) {
            GoalType.LOSE -> max(
                safeMinimumCalories(gender).toDouble(),
                tdeeKcal * goalType.calorieMultiplier,
            )

            GoalType.MAINTAIN -> tdeeKcal
            GoalType.GAIN -> tdeeKcal * goalType.calorieMultiplier
        }
        return adjusted.roundToInt()
    }

    fun calculateMacros(
        dailyCalorieTarget: Int,
        macroSplit: MacroSplit,
    ): MacroTargets {
        require(dailyCalorieTarget > 0) {
            "Daily calorie target must be positive, was $dailyCalorieTarget"
        }
        val proteinGrams = roundToOneDecimal(
            (dailyCalorieTarget * macroSplit.proteinRatio) / KCAL_PER_GRAM_PROTEIN,
        )
        val fatGrams = roundToOneDecimal(
            (dailyCalorieTarget * macroSplit.fatRatio) / KCAL_PER_GRAM_FAT,
        )
        val carbsGrams = roundToOneDecimal(
            (dailyCalorieTarget * macroSplit.carbsRatio) / KCAL_PER_GRAM_CARBS,
        )
        return MacroTargets(
            proteinGrams = proteinGrams,
            fatGrams = fatGrams,
            carbsGrams = carbsGrams,
        )
    }

    fun calculateWaterTargetMl(weightKg: Double): Int {
        validateWeight(weightKg)
        val rawMl = weightKg * WATER_ML_PER_KG
        return (rawMl / WATER_ROUNDING_STEP_ML).roundToInt() * WATER_ROUNDING_STEP_ML
    }

    fun calculateAgeYears(
        birthDate: LocalDate,
        referenceDate: LocalDate,
    ): Int {
        require(birthDate <= referenceDate) {
            "Birth date $birthDate cannot be after reference date $referenceDate"
        }
        var age = referenceDate.year - birthDate.year
        val birthdayNotReachedYet =
            referenceDate.month < birthDate.month ||
                (referenceDate.month == birthDate.month && referenceDate.day < birthDate.day)
        if (birthdayNotReachedYet) {
            age -= 1
        }
        validateAge(age)
        return age
    }

    fun calculateEffectiveCalorieTarget(
        baseTargetKcal: Int,
        activeBurnedKcal: Int,
        addBurnedCaloriesToTarget: Boolean,
    ): Int {
        require(baseTargetKcal >= 0) {
            "Base calorie target must be non-negative, was $baseTargetKcal"
        }
        require(activeBurnedKcal >= 0) {
            "Active burned calories must be non-negative, was $activeBurnedKcal"
        }
        return if (addBurnedCaloriesToTarget) {
            baseTargetKcal + activeBurnedKcal
        } else {
            baseTargetKcal
        }
    }

    fun safeMinimumCalories(gender: Gender): Int =
        when (gender) {
            Gender.MALE -> MIN_SAFE_CALORIES_MALE
            Gender.FEMALE -> MIN_SAFE_CALORIES_FEMALE
        }

    private fun validateWeight(weightKg: Double) {
        require(weightKg.isFinite() && weightKg in MIN_WEIGHT_KG..MAX_WEIGHT_KG) {
            "Weight must be finite and within $MIN_WEIGHT_KG..$MAX_WEIGHT_KG kg, was $weightKg"
        }
    }

    private fun validateHeight(heightCm: Int) {
        require(heightCm in MIN_HEIGHT_CM..MAX_HEIGHT_CM) {
            "Height must be within $MIN_HEIGHT_CM..$MAX_HEIGHT_CM cm, was $heightCm"
        }
    }

    private fun validateAge(ageYears: Int) {
        require(ageYears in MIN_AGE_YEARS..MAX_AGE_YEARS) {
            "Age must be within $MIN_AGE_YEARS..$MAX_AGE_YEARS years, was $ageYears"
        }
    }

    private fun roundToOneDecimal(value: Double): Double = (value * 10.0).roundToLong() / 10.0

    companion object {
        const val MIN_HEIGHT_CM = 100
        const val MAX_HEIGHT_CM = 250
        const val MIN_WEIGHT_KG = 30.0
        const val MAX_WEIGHT_KG = 300.0
        const val MIN_AGE_YEARS = 10
        const val MAX_AGE_YEARS = 120

        const val MIN_SAFE_CALORIES_FEMALE = 1200
        const val MIN_SAFE_CALORIES_MALE = 1500

        const val MALE_BMR_OFFSET = 5.0
        const val FEMALE_BMR_OFFSET = -161.0

        const val WATER_ML_PER_KG = 33.0
        const val WATER_ROUNDING_STEP_ML = 50

        const val KCAL_PER_GRAM_PROTEIN = 4.0
        const val KCAL_PER_GRAM_FAT = 9.0
        const val KCAL_PER_GRAM_CARBS = 4.0
    }
}
