package com.nazareech.nutrikey.shared.domain.model

import kotlin.math.abs

enum class Gender {
    MALE,
    FEMALE,
}

enum class ActivityLevel(val multiplier: Double) {
    SEDENTARY(1.2),
    LIGHT(1.375),
    MODERATE(1.55),
    ACTIVE(1.725),
    VERY_ACTIVE(1.9),
}

enum class GoalType(val calorieMultiplier: Double) {
    LOSE(0.85),
    MAINTAIN(1.0),
    GAIN(1.12),
}

data class MacroSplit(
    val proteinRatio: Double,
    val fatRatio: Double,
    val carbsRatio: Double,
) {
    init {
        require(proteinRatio.isFinite() && proteinRatio in 0.0..1.0) {
            "Protein ratio must be finite and within 0.0..1.0, was $proteinRatio"
        }
        require(fatRatio.isFinite() && fatRatio in 0.0..1.0) {
            "Fat ratio must be finite and within 0.0..1.0, was $fatRatio"
        }
        require(carbsRatio.isFinite() && carbsRatio in 0.0..1.0) {
            "Carbs ratio must be finite and within 0.0..1.0, was $carbsRatio"
        }
        val total = proteinRatio + fatRatio + carbsRatio
        require(abs(total - 1.0) <= RATIO_SUM_EPSILON) {
            "Macro ratios must sum to 1.0, was $total"
        }
    }

    companion object {
        private const val RATIO_SUM_EPSILON = 1e-6

        fun defaultFor(goalType: GoalType): MacroSplit =
            when (goalType) {
                GoalType.LOSE -> MacroSplit(proteinRatio = 0.30, fatRatio = 0.25, carbsRatio = 0.45)
                GoalType.MAINTAIN -> MacroSplit(proteinRatio = 0.25, fatRatio = 0.30, carbsRatio = 0.45)
                GoalType.GAIN -> MacroSplit(proteinRatio = 0.25, fatRatio = 0.25, carbsRatio = 0.50)
            }
    }
}

data class NutritionCalculationInput(
    val gender: Gender,
    val ageYears: Int,
    val heightCm: Int,
    val weightKg: Double,
    val activityLevel: ActivityLevel,
    val goalType: GoalType,
    val customMacroSplit: MacroSplit? = null,
)

data class MacroTargets(
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
)

data class NutritionTargets(
    val bmrKcal: Double,
    val tdeeKcal: Double,
    val dailyCalorieTarget: Int,
    val macros: MacroTargets,
    val waterTargetMl: Int,
    val wasClampedToSafeMinimum: Boolean,
)
