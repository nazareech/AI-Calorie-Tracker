package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeProduct
import com.nazareech.nutrikey.shared.data.repository.BarcodeProductRepository
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealIngredientDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType

/**
 * Looks up a packaged food product via cache-first [BarcodeProductRepository] and produces an editable
 * [MealDraft] scaled proportionally from per-100g values to [weightGrams].
 */
class LookupBarcodeMealDraftUseCase(
    private val barcodeProductRepository: BarcodeProductRepository,
    private val dateTimeProvider: DateTimeProvider,
) {
    suspend operator fun invoke(
        barcode: String,
        weightGrams: Int = DEFAULT_PORTION_WEIGHT_GRAMS,
        mealType: MealType = MealType.SNACK,
        date: String = dateTimeProvider.todayIsoDate(),
        forceRefresh: Boolean = false,
        language: AppLanguage? = null,
    ): Result<MealDraft> {
        val normalizedDate = validateIsoDate(date).getOrElse { return Result.failure(it) }
        if (weightGrams <= 0) {
            return Result.failure(IllegalArgumentException("Portion weightGrams must be positive, was $weightGrams"))
        }

        val product = barcodeProductRepository.findByBarcode(
            barcode = barcode,
            forceRefresh = forceRefresh,
            language = language,
        ).getOrElse { return Result.failure(it) }

        return Result.success(
            createDraftFromProduct(
                product = product,
                weightGrams = weightGrams,
                mealType = mealType,
                date = normalizedDate,
            ),
        )
    }

    fun createDraftFromProduct(
        product: BarcodeProduct,
        weightGrams: Int,
        mealType: MealType = MealType.SNACK,
        date: String = dateTimeProvider.todayIsoDate(),
    ): MealDraft {
        val scaled = barcodeProductRepository.calculatePortion(product, weightGrams)
        val displayName = product.brand
            ?.takeIf { it.isNotBlank() && !product.productName.contains(it, ignoreCase = true) }
            ?.let { "${product.productName} ($it)" }
            ?: product.productName

        return MealDraft(
            date = date,
            mealType = mealType,
            inputSource = MealInputSource.BARCODE,
            dishName = displayName,
            userComment = product.brand,
            totalCalories = scaled.calories,
            proteinGrams = scaled.proteinGrams,
            fatGrams = scaled.fatGrams,
            carbsGrams = scaled.carbsGrams,
            ingredients = listOf(
                MealIngredientDraft(
                    name = product.productName,
                    weightGrams = scaled.weightGrams,
                    calories = scaled.calories,
                    proteinGrams = scaled.proteinGrams,
                    fatGrams = scaled.fatGrams,
                    carbsGrams = scaled.carbsGrams,
                ),
            ),
            confidenceScore = null,
            aiNotes = product.servingSizeLabel,
            compressedJpegBytes = null,
            isManuallyEdited = false,
            barcode = product.barcode,
            portionWeightGrams = weightGrams,
        )
    }

    companion object {
        const val DEFAULT_PORTION_WEIGHT_GRAMS = 100
    }
}
