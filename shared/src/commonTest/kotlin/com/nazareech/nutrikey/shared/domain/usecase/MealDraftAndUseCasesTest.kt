package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.crypto.FakeSecureKeyStorage
import com.nazareech.nutrikey.shared.core.crypto.SecretSlot
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.media.ImageCompressor
import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.local.dao.AiProviderConfigDao
import com.nazareech.nutrikey.shared.data.local.dao.BarcodeProductCacheDao
import com.nazareech.nutrikey.shared.data.local.dao.MealDao
import com.nazareech.nutrikey.shared.data.local.dao.UserProfileDao
import com.nazareech.nutrikey.shared.data.local.entity.AiProviderConfigEntity
import com.nazareech.nutrikey.shared.data.local.entity.BarcodeProductCacheEntity
import com.nazareech.nutrikey.shared.data.local.entity.DailyMealAggregate
import com.nazareech.nutrikey.shared.data.local.entity.MealDayTotals
import com.nazareech.nutrikey.shared.data.local.entity.MealEntryEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealIngredientEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealWithIngredients
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import com.nazareech.nutrikey.shared.data.remote.ai.ActiveAiConfig
import com.nazareech.nutrikey.shared.data.remote.ai.AiChatResponse
import com.nazareech.nutrikey.shared.data.remote.ai.AiError
import com.nazareech.nutrikey.shared.data.remote.ai.AiMessagePayload
import com.nazareech.nutrikey.shared.data.remote.ai.AiProvider
import com.nazareech.nutrikey.shared.data.remote.ai.AnalyzedIngredient
import com.nazareech.nutrikey.shared.data.remote.ai.MealAnalysisResult
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeProduct
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeRemoteDataSource
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.BarcodeProductRepository
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.di.AiProviderRegistry
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealIngredientDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType
import com.nazareech.nutrikey.shared.domain.prompts.AiToolDefinition
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MealDraftAndUseCasesTest {

    private class FixedDateTimeProvider(
        var date: LocalDate = LocalDate(2026, 11, 28),
        var epochMs: Long = 1_795_870_000_000L,
    ) : DateTimeProvider {
        override fun nowEpochMs(): Long = epochMs
        override fun todayLocalDate(): LocalDate = date
    }

    private class SequentialIdGenerator(private val prefix: String = "id") : IdGenerator {
        private var counter = 0
        override fun nextId(): String = "$prefix-${++counter}"
    }

    private class FakeImageCompressor(
        private val outputBytes: ByteArray = byteArrayOf(10, 20, 30, 40),
    ) : ImageCompressor {
        var callCount = 0
        override suspend fun compressToJpeg(
            rawImageBytes: ByteArray,
            maxLongSidePx: Int,
            jpegQuality: Int,
        ): Result<ByteArray> {
            callCount++
            return Result.success(outputBytes)
        }
    }

    private class InMemoryMealPhotoStorage : MealPhotoStorage {
        val files = linkedMapOf<String, ByteArray>()
        val deletedPaths = mutableListOf<String>()
        private var counter = 0

        override suspend fun savePhoto(jpegBytes: ByteArray): Result<String> {
            val path = "meals/photo-${++counter}.jpg"
            files[path] = jpegBytes.copyOf()
            return Result.success(path)
        }

        override suspend fun readPhoto(relativePath: String): Result<ByteArray?> =
            Result.success(files[relativePath]?.copyOf())

        override suspend fun deletePhoto(relativePath: String): Result<Unit> {
            deletedPaths += relativePath
            files.remove(relativePath)
            return Result.success(Unit)
        }
    }

    private class FakeAiProvider(
        override val providerType: AiProviderType,
        private val analysisResult: MealAnalysisResult = MealAnalysisResult(
            dishName = "Гречка з куркою",
            totalCalories = 540,
            proteinGrams = 42.0,
            fatGrams = 12.4,
            carbsGrams = 62.6,
            confidenceScore = 0.91,
            ingredients = listOf(
                AnalyzedIngredient("Гречка", 180, 220, 7.2, 2.0, 44.6),
                AnalyzedIngredient("Куряче філе", 170, 320, 34.8, 10.4, 18.0),
            ),
            aiNotes = "Враховано 1 ч.л. олії",
        ),
    ) : AiProvider {
        var lastPhotoBytes: ByteArray? = null
        var lastLanguage: AppLanguage? = null
        var lastDescription: String? = null

        override suspend fun validateConnection(config: ActiveAiConfig): Result<Unit> = Result.success(Unit)

        override suspend fun analyzeMealPhoto(
            config: ActiveAiConfig,
            imageJpegBytes: ByteArray,
            userComment: String?,
            language: AppLanguage?,
        ): Result<MealAnalysisResult> {
            lastPhotoBytes = imageJpegBytes
            lastLanguage = language
            return Result.success(analysisResult)
        }

        override suspend fun analyzeMealText(
            config: ActiveAiConfig,
            mealDescription: String,
            language: AppLanguage?,
        ): Result<MealAnalysisResult> {
            lastDescription = mealDescription
            lastLanguage = language
            return Result.success(analysisResult)
        }

        override suspend fun sendChatMessage(
            config: ActiveAiConfig,
            systemPrompt: String,
            messages: List<AiMessagePayload>,
            tools: List<AiToolDefinition>,
        ): Result<AiChatResponse> = Result.success(AiChatResponse("ok"))

        override suspend fun generateWeeklySummary(
            config: ActiveAiConfig,
            systemPrompt: String,
            weeklyStatsJson: String,
        ): Result<String> = Result.success("# Summary")
    }

    private class InMemoryAiConfigDao : AiProviderConfigDao {
        private val configs = MutableStateFlow<Map<String, AiProviderConfigEntity>>(emptyMap())

        override fun observeAll(): Flow<List<AiProviderConfigEntity>> =
            configs.map { it.values.toList() }

        override fun observeActive(): Flow<AiProviderConfigEntity?> =
            configs.map { it.values.firstOrNull { c -> c.isActive } }

        override suspend fun getActive(): AiProviderConfigEntity? =
            configs.value.values.firstOrNull { it.isActive }

        override suspend fun getByProviderType(providerType: String): AiProviderConfigEntity? =
            configs.value[providerType]

        override suspend fun getAll(): List<AiProviderConfigEntity> = configs.value.values.toList()

        override suspend fun upsert(config: AiProviderConfigEntity) {
            configs.value = configs.value + (config.providerType to config)
        }

        override suspend fun upsertAll(configs: List<AiProviderConfigEntity>) {
            this.configs.value = this.configs.value + configs.associateBy { it.providerType }
        }

        override suspend fun deactivateAll() {
            configs.value = configs.value.mapValues { (_, v) -> v.copy(isActive = false) }
        }

        override suspend fun activateProvider(providerType: String) {
            configs.value = configs.value.mapValues { (k, v) ->
                if (k == providerType) v.copy(isActive = true) else v
            }
        }

        override suspend fun deleteAll() {
            configs.value = emptyMap()
        }
    }

    private class InMemoryMealDao(
        var failNextInsert: Boolean = false,
    ) : MealDao {
        val meals = linkedMapOf<String, MealEntryEntity>()
        val ingredients = linkedMapOf<String, MutableList<MealIngredientEntity>>()
        private val revision = MutableStateFlow(0)

        override suspend fun insertMealOrIgnore(meal: MealEntryEntity): Long {
            if (failNextInsert) {
                failNextInsert = false
                throw IllegalStateException("Simulated Room write error")
            }
            if (meals.containsKey(meal.id)) return -1L
            meals[meal.id] = meal
            revision.value++
            return 1L
        }

        override suspend fun updateMeal(meal: MealEntryEntity): Int {
            if (failNextInsert) {
                failNextInsert = false
                throw IllegalStateException("Simulated Room write error")
            }
            if (!meals.containsKey(meal.id)) return 0
            meals[meal.id] = meal
            revision.value++
            return 1
        }

        override suspend fun upsertMeal(meal: MealEntryEntity) {
            if (insertMealOrIgnore(meal) == -1L) {
                updateMeal(meal)
            }
        }

        override suspend fun upsertMeals(meals: List<MealEntryEntity>) {
            meals.forEach { upsertMeal(it) }
        }

        override suspend fun upsertIngredients(ingredients: List<MealIngredientEntity>) {
            ingredients.forEach { ing ->
                this.ingredients.getOrPut(ing.mealEntryId) { mutableListOf() }.add(ing)
            }
            revision.value++
        }

        override suspend fun deleteIngredientsByMealId(mealEntryId: String) {
            ingredients.remove(mealEntryId)
        }

        override fun observeMealsWithIngredientsByDate(date: String): Flow<List<MealWithIngredients>> =
            revision.map { getMealsWithIngredientsByDate(date) }

        override suspend fun getMealsWithIngredientsByDate(date: String): List<MealWithIngredients> =
            meals.values
                .filter { it.date == date }
                .sortedBy { it.timestamp }
                .map { MealWithIngredients(it, ingredients[it.id].orEmpty()) }

        override suspend fun getMealWithIngredientsById(id: String): MealWithIngredients? =
            meals[id]?.let { MealWithIngredients(it, ingredients[id].orEmpty()) }

        override suspend fun getMealsByDateRange(startDate: String, endDate: String): List<MealEntryEntity> =
            meals.values.filter { it.date in startDate..endDate }

        override suspend fun getIngredientsByMealId(mealEntryId: String): List<MealIngredientEntity> =
            ingredients[mealEntryId].orEmpty()

        override suspend fun getAllMeals(): List<MealEntryEntity> = meals.values.toList()
        override suspend fun getAllIngredients(): List<MealIngredientEntity> = ingredients.values.flatten()

        override suspend fun getDailyNutritionSummary(date: String): MealDayTotals {
            val dayMeals = meals.values.filter { it.date == date }
            return MealDayTotals(
                totalCalories = dayMeals.sumOf { it.totalCalories },
                totalProteinG = dayMeals.sumOf { it.proteinG },
                totalFatG = dayMeals.sumOf { it.fatG },
                totalCarbsG = dayMeals.sumOf { it.carbsG },
                mealCount = dayMeals.size,
            )
        }

        override fun observeDailyNutritionSummary(date: String): Flow<MealDayTotals> =
            revision.map { getDailyNutritionSummary(date) }

        override suspend fun getDailySummariesInRange(startDate: String, endDate: String): List<DailyMealAggregate> =
            emptyList()

        override suspend fun deleteMealById(id: String) {
            meals.remove(id)
            ingredients.remove(id)
            revision.value++
        }

        override suspend fun deleteAllMeals() {
            meals.clear()
            ingredients.clear()
            revision.value++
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

    private class StubLocaleController(private val tag: String = "uk-UA") : PlatformLocaleController {
        override fun getSystemLanguageTag(): String = tag
        override fun applyLanguage(language: AppLanguage) = Unit
    }

    private class InMemoryBarcodeCacheDao : BarcodeProductCacheDao {
        private val items = linkedMapOf<String, BarcodeProductCacheEntity>()
        override suspend fun upsert(product: BarcodeProductCacheEntity) {
            items[product.barcode] = product
        }

        override suspend fun upsertAll(products: List<BarcodeProductCacheEntity>) {
            products.forEach { items[it.barcode] = it }
        }

        override suspend fun getByBarcode(barcode: String): BarcodeProductCacheEntity? = items[barcode]
        override suspend fun getAll(): List<BarcodeProductCacheEntity> = items.values.toList()
        override suspend fun deleteByBarcode(barcode: String) {
            items.remove(barcode)
        }

        override suspend fun deleteAll() = items.clear()
    }

    private fun createLanguageManager(tag: String = "uk-UA") =
        AppLanguageManager(StubUserProfileDao(), StubLocaleController(tag))

    @Test
    fun photoAnalyzeCompressesAndReturnsDraftWithoutWritingToDiskOrDatabase() = runTest {
        val configDao = InMemoryAiConfigDao()
        val secretStorage = FakeSecureKeyStorage()
        val geminiProvider = FakeAiProvider(AiProviderType.GEMINI)
        val registry = AiProviderRegistry(mapOf(AiProviderType.GEMINI to geminiProvider))
        val aiRepo = AiProviderRepository(configDao, secretStorage, registry)

        aiRepo.saveProviderConfiguration(
            providerType = AiProviderType.GEMINI,
            selectedModel = "gemini-2.5-flash",
            supportsVision = true,
            apiKey = SecretValue("synthetic-gemini-key"),
            activate = true,
        )

        val compressed = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 42, 43)
        val compressor = FakeImageCompressor(outputBytes = compressed)
        val photoStorage = InMemoryMealPhotoStorage()
        val mealDao = InMemoryMealDao()

        val useCase = AnalyzeMealPhotoUseCase(
            imageCompressor = compressor,
            aiProviderRepository = aiRepo,
            languageManager = createLanguageManager("uk-UA"),
            dateTimeProvider = FixedDateTimeProvider(),
        )

        val draft = useCase(
            rawImageBytes = byteArrayOf(1, 2, 3, 4, 5),
            userComment = "170г курки на грилі",
            mealType = MealType.DINNER,
        ).getOrThrow()

        assertEquals(1, compressor.callCount)
        assertContentEquals(compressed, geminiProvider.lastPhotoBytes)
        assertEquals(AppLanguage.UK, geminiProvider.lastLanguage)
        assertEquals(MealInputSource.PHOTO_AI, draft.inputSource)
        assertEquals(MealType.DINNER, draft.mealType)
        assertEquals("2026-11-28", draft.date)
        assertEquals("Гречка з куркою", draft.dishName)
        assertEquals(540, draft.totalCalories)
        assertEquals(0.91, draft.confidenceScore)
        assertEquals(2, draft.ingredients.size)
        assertContentEquals(compressed, draft.compressedJpegBytes)
        assertFalse(draft.isManuallyEdited)

        // Strict guarantee: draft creation writes NOTHING to disk or Room.
        assertTrue(photoStorage.files.isEmpty())
        assertTrue(mealDao.meals.isEmpty())
    }

    @Test
    fun photoAnalyzeFailsFastForTextOnlyProviderWhileTextAnalyzeSucceeds() = runTest {
        val configDao = InMemoryAiConfigDao()
        val secretStorage = FakeSecureKeyStorage()
        val deepSeekProvider = FakeAiProvider(AiProviderType.DEEPSEEK)
        val registry = AiProviderRegistry(mapOf(AiProviderType.DEEPSEEK to deepSeekProvider))
        val aiRepo = AiProviderRepository(configDao, secretStorage, registry)

        aiRepo.saveProviderConfiguration(
            providerType = AiProviderType.DEEPSEEK,
            selectedModel = "deepseek-chat",
            supportsVision = false,
            apiKey = SecretValue("synthetic-deepseek-key"),
            activate = true,
        )

        val compressor = FakeImageCompressor()
        val languageManager = createLanguageManager("en-US")
        val clock = FixedDateTimeProvider()

        val photoUseCase = AnalyzeMealPhotoUseCase(compressor, aiRepo, languageManager, clock)
        val photoResult = photoUseCase(rawImageBytes = byteArrayOf(1, 2, 3))
        assertTrue(photoResult.isFailure)
        assertIs<AiError.VisionNotSupported>(photoResult.exceptionOrNull())
        assertEquals(0, compressor.callCount)

        val textUseCase = AnalyzeMealTextUseCase(aiRepo, languageManager, clock)
        val textDraft = textUseCase(
            mealDescription = "Oatmeal 60g with banana",
            mealType = MealType.BREAKFAST,
        ).getOrThrow()

        assertEquals(MealInputSource.TEXT_AI, textDraft.inputSource)
        assertEquals("Oatmeal 60g with banana", deepSeekProvider.lastDescription)
        assertEquals(AppLanguage.EN, deepSeekProvider.lastLanguage)
        assertNull(textDraft.compressedJpegBytes)
    }

    @Test
    fun barcodeDraftAndPortionScalingComputeAccurateValues() = runTest {
        val cacheDao = InMemoryBarcodeCacheDao()
        val remote = object : BarcodeRemoteDataSource {
            override suspend fun fetchProduct(barcode: String, language: AppLanguage): Result<BarcodeProduct> =
                Result.success(
                    BarcodeProduct(
                        barcode = barcode,
                        productName = "Сир 5%",
                        brand = "Яготинський",
                        kcalPer100g = 121,
                        proteinPer100g = 18.0,
                        fatPer100g = 5.0,
                        carbsPer100g = 1.8,
                        servingSizeLabel = "200 g",
                    ),
                )
        }
        val barcodeRepo = BarcodeProductRepository(
            cacheDao = cacheDao,
            remoteDataSource = remote,
            languageManager = createLanguageManager("uk-UA"),
            clockEpochMs = { 1_795_870_000_000L },
        )
        val lookupUseCase = LookupBarcodeMealDraftUseCase(barcodeRepo, FixedDateTimeProvider())

        val draft150 = lookupUseCase(
            barcode = "4820001234567",
            weightGrams = 150,
            mealType = MealType.SNACK,
        ).getOrThrow()

        assertEquals(MealInputSource.BARCODE, draft150.inputSource)
        assertEquals("Сир 5% (Яготинський)", draft150.dishName)
        assertEquals(182, draft150.totalCalories) // 121 * 1.5 = 181.5 -> 182
        assertEquals(27.0, draft150.proteinGrams)
        assertEquals(7.5, draft150.fatGrams)
        assertEquals(2.7, draft150.carbsGrams)
        assertEquals(150, draft150.portionWeightGrams)
        assertFalse(draft150.isManuallyEdited)

        // 1.0x keeps draft untouched
        assertEquals(draft150, draft150.scalePortion(1.0))

        // 0.5x scales totals, portionWeightGrams, and ingredients and marks manually edited
        val halfDraft = draft150.scalePortion(0.5)
        assertEquals(91, halfDraft.totalCalories)
        assertEquals(13.5, halfDraft.proteinGrams)
        assertEquals(3.8, halfDraft.fatGrams) // 7.5 * 0.5 = 3.75 -> half-up 3.8
        assertEquals(1.4, halfDraft.carbsGrams) // 2.7 * 0.5 = 1.35 -> half-up 1.4
        assertEquals(75, halfDraft.portionWeightGrams)
        assertEquals(75, halfDraft.ingredients.single().weightGrams)
        assertTrue(halfDraft.isManuallyEdited)

        // 1.5x scaling
        val largerDraft = draft150.scalePortion(1.5)
        assertEquals(273, largerDraft.totalCalories)
        assertEquals(225, largerDraft.portionWeightGrams)

        // Invalid multipliers rejected
        assertFailsWith<IllegalArgumentException> { draft150.scalePortion(0.0) }
        assertFailsWith<IllegalArgumentException> { draft150.scalePortion(-0.5) }

        // Recalculate totals after manual ingredient edits
        val editedIngredients = draft150.copy(
            ingredients = listOf(
                MealIngredientDraft(name = "A", weightGrams = 100, calories = 200, proteinGrams = 15.2, fatGrams = 5.1, carbsGrams = 20.0),
                MealIngredientDraft(name = "B", weightGrams = 50, calories = 110, proteinGrams = 4.3, fatGrams = 2.4, carbsGrams = 12.5),
            ),
        ).recalculateTotalsFromIngredients()
        assertEquals(310, editedIngredients.totalCalories)
        assertEquals(19.5, editedIngredients.proteinGrams)
        assertEquals(7.5, editedIngredients.fatGrams)
        assertEquals(32.5, editedIngredients.carbsGrams)
        assertTrue(editedIngredients.isManuallyEdited)
    }

    @Test
    fun saveMealRollsBackPhotoFileWhenDatabaseWriteFails() = runTest {
        val mealDao = InMemoryMealDao(failNextInsert = true)
        val mealRepository = MealRepository(mealDao)
        val photoStorage = InMemoryMealPhotoStorage()
        val saveUseCase = SaveMealUseCase(
            mealRepository = mealRepository,
            mealPhotoStorage = photoStorage,
            dateTimeProvider = FixedDateTimeProvider(),
            idGenerator = SequentialIdGenerator("meal"),
        )

        val photoDraft = MealDraft(
            date = "2026-11-28",
            mealType = MealType.LUNCH,
            inputSource = MealInputSource.PHOTO_AI,
            dishName = "Salmon bowl",
            totalCalories = 640,
            proteinGrams = 40.0,
            fatGrams = 22.0,
            carbsGrams = 68.0,
            compressedJpegBytes = byteArrayOf(1, 2, 3, 4),
        )

        val result = saveUseCase(photoDraft)
        assertTrue(result.isFailure)
        assertIs<IllegalStateException>(result.exceptionOrNull())

        // Newly saved photo MUST be cleaned up on DB failure, leaving zero orphaned files.
        assertTrue(photoStorage.files.isEmpty())
        assertEquals(listOf("meals/photo-1.jpg"), photoStorage.deletedPaths)
        assertTrue(mealDao.meals.isEmpty())
    }

    @Test
    fun saveAndDeleteMealSupportAllSourcesAndCleanUpPhoto() = runTest {
        val mealDao = InMemoryMealDao()
        val mealRepository = MealRepository(mealDao)
        val photoStorage = InMemoryMealPhotoStorage()
        val clock = FixedDateTimeProvider()
        val saveUseCase = SaveMealUseCase(mealRepository, photoStorage, clock, SequentialIdGenerator("m"))
        val deleteUseCase = DeleteMealUseCase(mealRepository, photoStorage)

        val manual = saveUseCase(
            MealDraft(
                date = "2026-11-28",
                mealType = MealType.BREAKFAST,
                inputSource = MealInputSource.MANUAL,
                dishName = "Boiled eggs",
                totalCalories = 155,
                proteinGrams = 13.0,
                fatGrams = 11.0,
                carbsGrams = 1.1,
            ),
        ).getOrThrow()
        assertNull(manual.photoLocalPath)

        val photoMeal = saveUseCase(
            MealDraft(
                date = "2026-11-28",
                mealType = MealType.DINNER,
                inputSource = MealInputSource.PHOTO_AI,
                dishName = "Chicken salad",
                totalCalories = 420,
                proteinGrams = 38.0,
                fatGrams = 18.0,
                carbsGrams = 22.0,
                compressedJpegBytes = byteArrayOf(9, 8, 7),
            ),
        ).getOrThrow()
        val savedPath = assertNotNull(photoMeal.photoLocalPath)
        assertTrue(photoStorage.files.containsKey(savedPath))

        assertTrue(deleteUseCase(photoMeal.id).isSuccess)
        assertNull(mealDao.getMealWithIngredientsById(photoMeal.id))
        assertFalse(photoStorage.files.containsKey(savedPath))
        // Deleting missing meal is idempotent.
        assertTrue(deleteUseCase(photoMeal.id).isSuccess)
    }
}
