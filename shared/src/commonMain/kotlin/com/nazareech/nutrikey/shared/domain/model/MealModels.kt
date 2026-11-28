package com.nazareech.nutrikey.shared.domain.model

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
    fun scalePortion(multiplier: Double): MealDraft {
        require(multiplier.isFinite() && multiplier > 0.0) {
            "Portion multiplier must be finite and positive, was $multiplier"
        }
        if (multiplier == 1.0) return this
        return copy(
            totalCalories = (totalCalories * multiplier).roundToInt(),
            proteinGrams = roundToOneDecimal(proteinGrams * multiplier),
            fatGrams = roundToOneDecimal(fatGrams * multiplier),
            carbsGrams = roundToOneDecimal(carbsGrams * multiplier),
            ingredients = ingredients.map { it.scale(multiplier) },
            portionWeightGrams = portionWeightGrams?.let { max(1, (it * multiplier).roundToInt()) },
            isManuallyEdited = true,
        )
    }

    fun recalculateTotalsFromIngredients(): MealDraft {
        if (ingredients.isEmpty()) return this
        return copy(
            totalCalories = ingredients.sumOf { it.calories },
            proteinGrams = roundToOneDecimal(ingredients.sumOf { it.proteinGrams }),
            fatGrams = roundToOneDecimal(ingredients.sumOf { it.fatGrams }),
            carbsGrams = roundToOneDecimal(ingredients.sumOf { it.carbsGrams }),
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
