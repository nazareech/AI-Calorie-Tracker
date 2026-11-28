package com.nazareech.nutrikey.shared.data.repository

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.data.local.dao.BarcodeProductCacheDao
import com.nazareech.nutrikey.shared.data.local.dao.UserProfileDao
import com.nazareech.nutrikey.shared.data.local.entity.BarcodeProductCacheEntity
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeLookupError
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeProduct
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeRemoteDataSource
import com.nazareech.nutrikey.shared.data.remote.barcode.ScaledBarcodeNutrition
import com.nazareech.nutrikey.shared.domain.calculator.BarcodeNutritionCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BarcodeProductRepositoryTest {

    private class InMemoryBarcodeCacheDao : BarcodeProductCacheDao {
        private val items = linkedMapOf<String, BarcodeProductCacheEntity>()

        override suspend fun upsert(product: BarcodeProductCacheEntity) {
            items[product.barcode] = product
        }

        override suspend fun upsertAll(products: List<BarcodeProductCacheEntity>) {
            products.forEach { items[it.barcode] = it }
        }

        override suspend fun getByBarcode(barcode: String): BarcodeProductCacheEntity? =
            items[barcode]

        override suspend fun getAll(): List<BarcodeProductCacheEntity> =
            items.values.sortedByDescending { it.cachedAt }

        override suspend fun deleteByBarcode(barcode: String) {
            items.remove(barcode)
        }

        override suspend fun deleteAll() {
            items.clear()
        }
    }

    private class FakeRemoteDataSource(
        private val handler: suspend (barcode: String, language: AppLanguage) -> Result<BarcodeProduct>,
    ) : BarcodeRemoteDataSource {
        var callCount = 0
        var lastLanguage: AppLanguage? = null

        override suspend fun fetchProduct(
            barcode: String,
            language: AppLanguage,
        ): Result<BarcodeProduct> {
            callCount++
            lastLanguage = language
            return handler(barcode, language)
        }
    }

    private class StubUserProfileDao : UserProfileDao {
        private val flow = MutableStateFlow<UserProfileEntity?>(null)
        override fun observeProfile(id: Int): Flow<UserProfileEntity?> = flow
        override suspend fun getProfile(id: Int): UserProfileEntity? = flow.value
        override suspend fun upsert(profile: UserProfileEntity) {
            flow.value = profile
        }

        override suspend fun updateProgressAndNotificationSettings(
            progressTrackingEnabled: Boolean,
            weeklyReminderEnabled: Boolean,
            weeklyReminderDayOfWeek: Int,
            weeklyReminderTime: String,
            weeklyReportPromptEnabled: Boolean,
            weeklyReportPromptTime: String,
            updatedAt: Long,
            id: Int,
        ) = Unit

        override suspend fun updateAppLanguage(languageCode: String, updatedAt: Long, id: Int) = Unit
        override suspend fun updateAddBurnedCaloriesToTarget(enabled: Boolean, updatedAt: Long, id: Int) = Unit
        override suspend fun deleteAll() {
            flow.value = null
        }
    }

    private class StubLocaleController(
        private val tag: String = "uk-UA",
    ) : PlatformLocaleController {
        override fun getSystemLanguageTag(): String = tag
        override fun applyLanguage(language: AppLanguage) = Unit
    }

    private fun createLanguageManager(systemTag: String = "uk-UA"): AppLanguageManager =
        AppLanguageManager(
            userProfileDao = StubUserProfileDao(),
            localeController = StubLocaleController(systemTag),
        )

    @Test
    fun cacheHitReturnsOfflineWithoutCallingRemoteApi() = runTest {
        val dao = InMemoryBarcodeCacheDao()
        dao.upsert(
            BarcodeProductCacheEntity(
                barcode = "4820001234567",
                productName = "Сир кисломолочний 5%",
                brand = "Яготинський",
                kcalPer100g = 121,
                proteinPer100g = 18.0,
                fatPer100g = 5.0,
                carbsPer100g = 1.8,
                cachedAt = 1_700_000_000_000L,
            ),
        )
        val remote = FakeRemoteDataSource { _, _ ->
            Result.failure(BarcodeLookupError.NetworkUnavailable())
        }
        val repo = BarcodeProductRepository(
            cacheDao = dao,
            remoteDataSource = remote,
            languageManager = createLanguageManager("uk-UA"),
            clockEpochMs = { 1_700_000_050_000L },
        )

        val result = repo.findByBarcode(" 4820001234567 ").getOrThrow()

        assertEquals(0, remote.callCount)
        assertEquals("Сир кисломолочний 5%", result.productName)
        assertEquals("Яготинський", result.brand)
        assertEquals(121, result.kcalPer100g)
        assertEquals(1_700_000_000_000L, result.cachedAtEpochMs)
    }

    @Test
    fun cacheMissFetchesFromRemoteAndPersistsToLocalCache() = runTest {
        val dao = InMemoryBarcodeCacheDao()
        var currentTime = 1_795_870_000_000L
        val remote = FakeRemoteDataSource { barcode, _ ->
            Result.success(
                BarcodeProduct(
                    barcode = barcode,
                    productName = "Вівсяні пластівці",
                    brand = "Сквирянка",
                    kcalPer100g = 352,
                    proteinPer100g = 12.3,
                    fatPer100g = 6.2,
                    carbsPer100g = 61.8,
                    servingSizeLabel = "50 g",
                ),
            )
        }
        val repo = BarcodeProductRepository(
            cacheDao = dao,
            remoteDataSource = remote,
            languageManager = createLanguageManager("uk-UA"),
            clockEpochMs = { currentTime },
        )

        val first = repo.findByBarcode("4820023456789").getOrThrow()
        assertEquals(1, remote.callCount)
        assertEquals(AppLanguage.UK, remote.lastLanguage)
        assertEquals(currentTime, first.cachedAtEpochMs)
        assertEquals("Вівсяні пластівці", dao.getByBarcode("4820023456789")?.productName)

        // Second lookup is served purely from Room cache.
        currentTime += 60_000L
        val second = repo.findByBarcode("4820023456789").getOrThrow()
        assertEquals(1, remote.callCount)
        assertEquals(1_795_870_000_000L, second.cachedAtEpochMs)

        // forceRefresh bypasses cache and updates cached timestamp.
        val refreshed = repo.findByBarcode("4820023456789", forceRefresh = true).getOrThrow()
        assertEquals(2, remote.callCount)
        assertEquals(currentTime, refreshed.cachedAtEpochMs)
        assertEquals(currentTime, dao.getByBarcode("4820023456789")?.cachedAt)
    }

    @Test
    fun saveManualProductValidatesAndCachesForOfflineLookup() = runTest {
        val dao = InMemoryBarcodeCacheDao()
        val remote = FakeRemoteDataSource { barcode, _ ->
            Result.failure(BarcodeLookupError.ProductNotFound(barcode))
        }
        val repo = BarcodeProductRepository(
            cacheDao = dao,
            remoteDataSource = remote,
            languageManager = createLanguageManager("en-US"),
            clockEpochMs = { 1_795_880_000_000L },
        )

        val invalidResult = repo.saveManualProduct(
            BarcodeProduct(
                barcode = "bad-code",
                productName = "Test",
                kcalPer100g = 100,
                proteinPer100g = 10.0,
                fatPer100g = 2.0,
                carbsPer100g = 12.0,
            ),
        )
        assertIs<BarcodeLookupError.InvalidBarcode>(invalidResult.exceptionOrNull())

        val saved = repo.saveManualProduct(
            BarcodeProduct(
                barcode = " 5900001122334 ",
                productName = "  Protein Skyr  ",
                brand = "  Piątnica  ",
                kcalPer100g = 64,
                proteinPer100g = 12.04,
                fatPer100g = 0.0,
                carbsPer100g = 4.15,
            ),
        ).getOrThrow()

        assertEquals("5900001122334", saved.barcode)
        assertEquals("Protein Skyr", saved.productName)
        assertEquals("Piątnica", saved.brand)
        assertEquals(12.0, saved.proteinPer100g)
        assertEquals(4.2, saved.carbsPer100g)
        assertEquals(1_795_880_000_000L, saved.cachedAtEpochMs)

        // Subsequent lookup hits cache without touching remote.
        val found = repo.findByBarcode("5900001122334").getOrThrow()
        assertEquals("Protein Skyr", found.productName)
        assertEquals(0, remote.callCount)
        assertEquals(1, repo.getCachedProducts().size)

        repo.deleteCachedProduct("5900001122334")
        assertTrue(repo.getCachedProducts().isEmpty())
    }

    @Test
    fun calculatesProportionalNutritionWithHalfUpRounding() {
        val calculator = BarcodeNutritionCalculator()
        val oatmeal = BarcodeProduct(
            barcode = "4820023456789",
            productName = "Oatmeal",
            kcalPer100g = 365,
            proteinPer100g = 12.5,
            fatPer100g = 6.2,
            carbsPer100g = 61.8,
        )

        // Exact 100g
        assertEquals(
            ScaledBarcodeNutrition(
                weightGrams = 100,
                calories = 365,
                proteinGrams = 12.5,
                fatGrams = 6.2,
                carbsGrams = 61.8,
            ),
            calculator.calculatePortion(oatmeal, 100),
        )

        // 250g -> 365*2.5 = 912.5 -> half-up 913; P: 31.25 -> 31.3; F: 15.5; C: 154.5
        assertEquals(
            ScaledBarcodeNutrition(
                weightGrams = 250,
                calories = 913,
                proteinGrams = 31.3,
                fatGrams = 15.5,
                carbsGrams = 154.5,
            ),
            calculator.calculatePortion(oatmeal, 250),
        )

        // 37g -> 365*0.37 = 135.05 -> 135; P: 4.625 -> 4.6; F: 2.294 -> 2.3; C: 22.866 -> 22.9
        assertEquals(
            ScaledBarcodeNutrition(
                weightGrams = 37,
                calories = 135,
                proteinGrams = 4.6,
                fatGrams = 2.3,
                carbsGrams = 22.9,
            ),
            calculator.calculatePortion(oatmeal, 37),
        )

        // Non-positive weight or negative nutriments rejected
        assertFailsWith<IllegalArgumentException> {
            calculator.calculatePortion(oatmeal, 0)
        }
        assertFailsWith<IllegalArgumentException> {
            calculator.calculatePortion(oatmeal, -50)
        }
        assertFailsWith<IllegalArgumentException> {
            calculator.calculatePortion(
                kcalPer100g = -1,
                proteinPer100g = 10.0,
                fatPer100g = 5.0,
                carbsPer100g = 10.0,
                weightGrams = 100,
            )
        }
    }
}
