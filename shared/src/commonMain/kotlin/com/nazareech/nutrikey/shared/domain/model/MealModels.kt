package com.nazareech.nutrikey.shared.domain.model

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class MealType {
    BREAKFAST,
    LUNCH,
    DINNER,
    SNACK;

    companion object {
        fun fromStorage(raw: String): MealType =
            entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: SNACK
    }
}

enum class MealInputSource {
    PHOTO_AI,
    TEXT_AI,
    BARCODE,
    MANUAL;

    companion object {
        fun fromStorage(raw: String): MealInputSource =
            entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: MANUAL
    }
}

data class MealIngredientDraft(
    val id: String? = null,
    val name: String,
    val weightGrams: Int,
    val calories: Int,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
) {
    fun scale(multiplier: Double): MealIngredientDraft {
        require(multiplier.isFinite() && multiplier > 0.0) {
            "Portion multiplier must be finite and positive, was $multiplier"
        }
        return copy(
            weightGrams = if (weightGrams == 0) 0 else max(1, (weightGrams * multiplier).roundToInt()),
            calories = (calories * multiplier).roundToInt(),
            proteinGrams = roundToOneDecimal(proteinGrams * multiplier),
            fatGrams = roundToOneDecimal(fatGrams * multiplier),
            carbsGrams = roundToOneDecimal(carbsGrams * multiplier),
        )
    }
}

data class MealDraft(
    val existingMealId: String? = null,
    val date: String,
    val mealType: MealType,
    val inputSource: MealInputSource,
    val dishName: String,
    val userComment: String? = null,
    val totalCalories: Int,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
    val ingredients: List<MealIngredientDraft> = emptyList(),
    val confidenceScore: Double? = null,
    val aiNotes: String? = null,
    val compressedJpegBytes: ByteArray? = null,
    val existingPhotoLocalPath: String? = null,
    val isManuallyEdited: Boolean = false,
    val barcode: String? = null,
    val portionWeightGrams: Int? = null,
) {
    val effectiveTotalGrams: Int?
        get() {
            val ingredientsSum = ingredients.sumOf { it.weightGrams }
            if (ingredientsSum > 0) return ingredientsSum
            return portionWeightGrams?.takeIf { it > 0 }
        }

    fun scalePortion(multiplier: Double): MealDraft {
        require(multiplier.isFinite() && multiplier > 0.0) {
            "Portion multiplier must be finite and positive, was $multiplier"
        }
        if (multiplier == 1.0) return this
        val scaledIngredients = ingredients.map { it.scale(multiplier) }
        val scaledTotalWeight = scaledIngredients.sumOf { it.weightGrams }.takeIf { it > 0 }
            ?: portionWeightGrams?.let { max(1, (it * multiplier).roundToInt()) }
        return copy(
            totalCalories = (totalCalories * multiplier).roundToInt(),
            proteinGrams = roundToOneDecimal(proteinGrams * multiplier),
            fatGrams = roundToOneDecimal(fatGrams * multiplier),
            carbsGrams = roundToOneDecimal(carbsGrams * multiplier),
            ingredients = scaledIngredients,
            portionWeightGrams = scaledTotalWeight,
            isManuallyEdited = true,
        )
    }

    fun scaleToTotalGrams(targetTotalGrams: Int): MealDraft {
        require(targetTotalGrams > 0) {
            "Target total grams must be positive, was $targetTotalGrams"
        }
        val baseTotalGrams = effectiveTotalGrams ?: return this
        if (targetTotalGrams == baseTotalGrams) return this
        val ratio = targetTotalGrams.toDouble() / baseTotalGrams.toDouble()
        val scaledIngredients = if (ingredients.any { it.weightGrams > 0 }) {
            val distributedWeights = distributeWeightsProportionally(
                baseWeights = ingredients.map { it.weightGrams },
                targetTotal = targetTotalGrams,
            )
            ingredients.mapIndexed { index, ingredient ->
                if (ingredient.weightGrams <= 0) {
                    ingredient
                } else {
                    ingredient.copy(
                        weightGrams = distributedWeights[index],
                        calories = (ingredient.calories * ratio).roundToInt(),
                        proteinGrams = roundToOneDecimal(ingredient.proteinGrams * ratio),
                        fatGrams = roundToOneDecimal(ingredient.fatGrams * ratio),
                        carbsGrams = roundToOneDecimal(ingredient.carbsGrams * ratio),
                    )
                }
            }
        } else {
            ingredients
        }
        return copy(
            totalCalories = (totalCalories * ratio).roundToInt(),
            proteinGrams = roundToOneDecimal(proteinGrams * ratio),
            fatGrams = roundToOneDecimal(fatGrams * ratio),
            carbsGrams = roundToOneDecimal(carbsGrams * ratio),
            ingredients = scaledIngredients,
            portionWeightGrams = targetTotalGrams,
            isManuallyEdited = true,
        )
    }

    fun recalculateTotalsFromIngredients(): MealDraft {
        if (ingredients.isEmpty()) return this
        val totalIngredientGrams = ingredients.sumOf { it.weightGrams }
        return copy(
            totalCalories = ingredients.sumOf { it.calories },
            proteinGrams = roundToOneDecimal(ingredients.sumOf { it.proteinGrams }),
            fatGrams = roundToOneDecimal(ingredients.sumOf { it.fatGrams }),
            carbsGrams = roundToOneDecimal(ingredients.sumOf { it.carbsGrams }),
            portionWeightGrams = totalIngredientGrams.takeIf { it > 0 },
            isManuallyEdited = true,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MealDraft) return false
        return existingMealId == other.existingMealId &&
            date == other.date &&
            mealType == other.mealType &&
            inputSource == other.inputSource &&
            dishName == other.dishName &&
            userComment == other.userComment &&
            totalCalories == other.totalCalories &&
            proteinGrams == other.proteinGrams &&
            fatGrams == other.fatGrams &&
            carbsGrams == other.carbsGrams &&
            ingredients == other.ingredients &&
            confidenceScore == other.confidenceScore &&
            aiNotes == other.aiNotes &&
            compressedJpegBytes.contentEquals(other.compressedJpegBytes) &&
            existingPhotoLocalPath == other.existingPhotoLocalPath &&
            isManuallyEdited == other.isManuallyEdited &&
            barcode == other.barcode &&
            portionWeightGrams == other.portionWeightGrams
    }

    override fun hashCode(): Int {
        var result = existingMealId?.hashCode() ?: 0
        result = 31 * result + date.hashCode()
        result = 31 * result + mealType.hashCode()
        result = 31 * result + inputSource.hashCode()
        result = 31 * result + dishName.hashCode()
        result = 31 * result + (userComment?.hashCode() ?: 0)
        result = 31 * result + totalCalories
        result = 31 * result + proteinGrams.hashCode()
        result = 31 * result + fatGrams.hashCode()
        result = 31 * result + carbsGrams.hashCode()
        result = 31 * result + ingredients.hashCode()
        result = 31 * result + (confidenceScore?.hashCode() ?: 0)
        result = 31 * result + (aiNotes?.hashCode() ?: 0)
        result = 31 * result + (compressedJpegBytes?.contentHashCode() ?: 0)
        result = 31 * result + (existingPhotoLocalPath?.hashCode() ?: 0)
        result = 31 * result + isManuallyEdited.hashCode()
        result = 31 * result + (barcode?.hashCode() ?: 0)
        result = 31 * result + (portionWeightGrams ?: 0)
        return result
    }
}

data class MealIngredient(
    val id: String,
    val mealEntryId: String,
    val name: String,
    val weightGrams: Int,
    val calories: Int,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
)

data class MealEntry(
    val id: String,
    val date: String,
    val timestamp: Long,
    val mealType: MealType,
    val inputSource: MealInputSource,
    val dishName: String,
    val userComment: String?,
    val photoLocalPath: String?,
    val totalCalories: Int,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
    val isManuallyEdited: Boolean,
    val ingredients: List<MealIngredient>,
)

internal fun roundToOneDecimal(value: Double): Double =
    (value * 10.0).roundToLong() / 10.0

internal fun roundToTwoDecimals(value: Double): Double =
    (value * 100.0).roundToLong() / 100.0

private fun distributeWeightsProportionally(
    baseWeights: List<Int>,
    targetTotal: Int,
): List<Int> {
    val positiveIndices = baseWeights.indices.filter { baseWeights[it] > 0 }
    if (positiveIndices.isEmpty()) return baseWeights
    val baseSum = positiveIndices.sumOf { baseWeights[it] }
    if (baseSum <= 0) return baseWeights

    val result = IntArray(baseWeights.size)
    val fractions = DoubleArray(baseWeights.size)
    var floorSum = 0

    for (i in positiveIndices) {
        val exact = baseWeights[i].toDouble() * targetTotal.toDouble() / baseSum.toDouble()
        val floored = floor(exact).toInt()
        result[i] = floored
        fractions[i] = exact - floored
        floorSum += floored
    }

    var remainder = targetTotal - floorSum
    if (remainder > 0) {
        val ranked = positiveIndices.sortedWith(
            compareByDescending<Int> { fractions[it] }
                .thenByDescending { baseWeights[it] }
                .thenBy { it },
        )
        var cursor = 0
        while (remainder > 0 && ranked.isNotEmpty()) {
            result[ranked[cursor % ranked.size]]++
            remainder--
            cursor++
        }
    }

    return result.toList()
}
