package com.nazareech.nutrikey.shared.domain.calculator

import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeProduct
import com.nazareech.nutrikey.shared.data.remote.barcode.ScaledBarcodeNutrition
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class BarcodeNutritionCalculator {

    fun calculatePortion(
        product: BarcodeProduct,
        weightGrams: Int,
    ): ScaledBarcodeNutrition = calculatePortion(
        kcalPer100g = product.kcalPer100g,
        proteinPer100g = product.proteinPer100g,
        fatPer100g = product.fatPer100g,
        carbsPer100g = product.carbsPer100g,
        weightGrams = weightGrams,
    )

    fun calculatePortion(
        kcalPer100g: Int,
        proteinPer100g: Double,
        fatPer100g: Double,
        carbsPer100g: Double,
        weightGrams: Int,
    ): ScaledBarcodeNutrition {
        require(weightGrams > 0) { "Portion weightGrams must be positive, was $weightGrams" }
        require(kcalPer100g >= 0) { "kcalPer100g must be non-negative, was $kcalPer100g" }
        require(proteinPer100g.isFinite() && proteinPer100g >= 0.0) {
            "proteinPer100g must be finite and non-negative, was $proteinPer100g"
        }
        require(fatPer100g.isFinite() && fatPer100g >= 0.0) {
            "fatPer100g must be finite and non-negative, was $fatPer100g"
        }
        require(carbsPer100g.isFinite() && carbsPer100g >= 0.0) {
            "carbsPer100g must be finite and non-negative, was $carbsPer100g"
        }

        val factor = weightGrams.toDouble() / 100.0
        return ScaledBarcodeNutrition(
            weightGrams = weightGrams,
            calories = (kcalPer100g * factor).roundToInt(),
            proteinGrams = roundTo1Decimal(proteinPer100g * factor),
            fatGrams = roundTo1Decimal(fatPer100g * factor),
            carbsGrams = roundTo1Decimal(carbsPer100g * factor),
        )
    }

    companion object {
        internal fun roundTo1Decimal(value: Double): Double =
            (value * 10.0).roundToLong() / 10.0
    }
}
