package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.data.local.dao.BarcodeProductCacheDao
import com.nazareech.nutrikey.shared.data.local.entity.BarcodeProductCacheEntity
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeLookupError
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeNormalizer
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeProduct
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeRemoteDataSource
import com.nazareech.nutrikey.shared.data.remote.barcode.ScaledBarcodeNutrition
import com.nazareech.nutrikey.shared.domain.calculator.BarcodeNutritionCalculator
import kotlin.time.Clock

class BarcodeProductRepository(
    private val cacheDao: BarcodeProductCacheDao,
    private val remoteDataSource: BarcodeRemoteDataSource,
    private val languageManager: AppLanguageManager,
    private val nutritionCalculator: BarcodeNutritionCalculator = BarcodeNutritionCalculator(),
    private val clockEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {

    /**
     * Cache-first barcode lookup:
     * 1. Validates barcode format locally.
     * 2. Returns cached product from Room (`barcode_products_cache`) offline unless [forceRefresh] is true.
     * 3. On cache miss (or forced refresh), queries Open Food Facts and persists the result in Room.
     */
    suspend fun findByBarcode(
        barcode: String,
        forceRefresh: Boolean = false,
        language: AppLanguage? = null,
    ): Result<BarcodeProduct> {
        val normalized = BarcodeNormalizer.normalize(barcode)
            ?: return Result.failure(BarcodeLookupError.InvalidBarcode(barcode))

        if (!forceRefresh) {
            val cached = cacheDao.getByBarcode(normalized)
            if (cached != null) {
                return Result.success(cached.toDomain())
            }
        }

        val resolvedLanguage = language ?: languageManager.currentLanguage.value
        val remoteResult = remoteDataSource.fetchProduct(
            barcode = normalized,
            language = resolvedLanguage,
        )
        return remoteResult.map { fetched ->
            val timestamp = clockEpochMs()
            val stamped = fetched.copy(cachedAtEpochMs = timestamp)
            cacheDao.upsert(stamped.toEntity(timestamp))
            stamped
        }
    }

    /**
     * Persists a manually entered or edited packaged product into `barcode_products_cache`
     * so future scans resolve offline immediately.
     */
    suspend fun saveManualProduct(product: BarcodeProduct): Result<BarcodeProduct> {
        val normalized = BarcodeNormalizer.normalize(product.barcode)
            ?: return Result.failure(BarcodeLookupError.InvalidBarcode(product.barcode))

        val trimmedName = product.productName.trim()
        if (trimmedName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Product name must not be blank"))
        }
        if (product.kcalPer100g < 0 ||
            !product.proteinPer100g.isFinite() || product.proteinPer100g < 0.0 ||
            !product.fatPer100g.isFinite() || product.fatPer100g < 0.0 ||
            !product.carbsPer100g.isFinite() || product.carbsPer100g < 0.0
        ) {
            return Result.failure(IllegalArgumentException("Per-100g nutrition values must be non-negative and finite"))
        }

        val timestamp = product.cachedAtEpochMs ?: clockEpochMs()
        val sanitized = product.copy(
            barcode = normalized,
            productName = trimmedName,
            brand = product.brand?.trim()?.takeIf { it.isNotEmpty() },
            proteinPer100g = BarcodeNutritionCalculator.roundTo1Decimal(product.proteinPer100g),
            fatPer100g = BarcodeNutritionCalculator.roundTo1Decimal(product.fatPer100g),
            carbsPer100g = BarcodeNutritionCalculator.roundTo1Decimal(product.carbsPer100g),
            cachedAtEpochMs = timestamp,
        )
        cacheDao.upsert(sanitized.toEntity(timestamp))
        return Result.success(sanitized)
    }

    fun calculatePortion(
        product: BarcodeProduct,
        weightGrams: Int,
    ): ScaledBarcodeNutrition = nutritionCalculator.calculatePortion(product, weightGrams)

    suspend fun getCachedProducts(): List<BarcodeProduct> =
        cacheDao.getAll().map { it.toDomain() }

    suspend fun deleteCachedProduct(barcode: String) {
        val normalized = BarcodeNormalizer.normalize(barcode) ?: return
        cacheDao.deleteByBarcode(normalized)
    }

    private fun BarcodeProductCacheEntity.toDomain(): BarcodeProduct =
        BarcodeProduct(
            barcode = barcode,
            productName = productName,
            brand = brand,
            kcalPer100g = kcalPer100g,
            proteinPer100g = proteinPer100g,
            fatPer100g = fatPer100g,
            carbsPer100g = carbsPer100g,
            servingSizeLabel = null,
            cachedAtEpochMs = cachedAt,
        )

    private fun BarcodeProduct.toEntity(timestamp: Long): BarcodeProductCacheEntity =
        BarcodeProductCacheEntity(
            barcode = barcode,
            productName = productName,
            brand = brand,
            kcalPer100g = kcalPer100g,
            proteinPer100g = proteinPer100g,
            fatPer100g = fatPer100g,
            carbsPer100g = carbsPer100g,
            cachedAt = timestamp,
        )
}
