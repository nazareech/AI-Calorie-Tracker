package com.nazareech.nutrikey.shared.domain.usecase

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.crypto.FakeSecureKeyStorage
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.media.AndroidMealPhotoStorage
import com.nazareech.nutrikey.shared.core.media.ImageCompressor
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.local.entity.DailyActivityEntity
import com.nazareech.nutrikey.shared.data.local.room.AppDatabase
import com.nazareech.nutrikey.shared.data.local.room.DatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.ForeignKeyEnforcingSQLiteDriver
import com.nazareech.nutrikey.shared.data.local.room.RoomDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.TestWasmSQLiteDriver
import com.nazareech.nutrikey.shared.data.local.room.buildAppDatabase
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.WidgetDailySnapshot
import com.nazareech.nutrikey.shared.data.remote.ai.ActiveAiConfig
import com.nazareech.nutrikey.shared.data.remote.ai.AiChatResponse
import com.nazareech.nutrikey.shared.data.remote.ai.AiMessagePayload
import com.nazareech.nutrikey.shared.data.remote.ai.AiProvider
import com.nazareech.nutrikey.shared.data.remote.ai.AnalyzedIngredient
import com.nazareech.nutrikey.shared.data.remote.ai.MealAnalysisResult
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WaterRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.di.AiProviderRegistry
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealIngredientDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileInput
import com.nazareech.nutrikey.shared.domain.prompts.AiToolDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors

class Phase3RoomUseCasesIntegrationTest {

    private class MutableDateTimeProvider(
        var currentDate: LocalDate = LocalDate(2026, 11, 27),
        var currentEpochMs: Long = 1_795_780_000_000L,
    ) : DateTimeProvider {
        override fun nowEpochMs(): Long = currentEpochMs
        override fun todayLocalDate(): LocalDate = currentDate
    }

    private class SequentialIdGenerator : IdGenerator {
        private var seq = 0
        override fun nextId(): String = "uuid-${++seq}"
    }

    private class FakeLocaleController : PlatformLocaleController {
        val applied = mutableListOf<AppLanguage>()
        override fun getSystemLanguageTag(): String = "uk-UA"
        override fun applyLanguage(language: AppLanguage) {
            applied += language
        }
    }

    private lateinit var queryDispatcher: ExecutorCoroutineDispatcher
    private lateinit var database: AppDatabase
    private lateinit var tempPhotoRoot: File

    private lateinit var clock: MutableDateTimeProvider
    private lateinit var ids: SequentialIdGenerator
    private lateinit var txRunner: RoomDatabaseTransactionRunner
    private lateinit var calculator: NutritionCalculator
    private lateinit var photoStorage: AndroidMealPhotoStorage
    private lateinit var languageManager: AppLanguageManager

    private lateinit var mealRepository: MealRepository
    private lateinit var waterRepository: WaterRepository
    private lateinit var weightRepository: WeightRepository
    private lateinit var userProfileRepository: UserProfileRepository

    private lateinit var saveMealUseCase: SaveMealUseCase
    private lateinit var deleteMealUseCase: DeleteMealUseCase
    private lateinit var waterTrackingUseCase: WaterTrackingUseCase
    private lateinit var saveUserProfileUseCase: SaveUserProfileUseCase
    private lateinit var onboardingProfileUseCase: OnboardingProfileUseCase
    private lateinit var logWeightUseCase: LogWeightUseCase
    private lateinit var observeDailySummaryUseCase: ObserveDailySummaryUseCase

    @Before
    fun setUp() {
        queryDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val testContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String?): File = File(requireNotNull(name))
        }
        val builder = Room.inMemoryDatabaseBuilder<AppDatabase>(context = testContext)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .allowMainThreadQueries()
        database = buildAppDatabase(
            builder = builder,
            driver = ForeignKeyEnforcingSQLiteDriver(TestWasmSQLiteDriver()),
            queryCoroutineContext = queryDispatcher,
        )

        tempPhotoRoot = Files.createTempDirectory("nutrikey-phase3-integration-").toFile()
        clock = MutableDateTimeProvider()
        ids = SequentialIdGenerator()
        txRunner = RoomDatabaseTransactionRunner(database)
        calculator = NutritionCalculator()
        photoStorage = AndroidMealPhotoStorage(
            rootDir = tempPhotoRoot,
            ioDispatcher = Dispatchers.Unconfined,
            idGenerator = { ids.nextId() },
        )
        languageManager = AppLanguageManager(
            userProfileDao = database.userProfileDao(),
            localeController = FakeLocaleController(),
        )

        mealRepository = MealRepository(database.mealDao(), txRunner)
        waterRepository = WaterRepository(database.waterLogDao())
        weightRepository = WeightRepository(database.weightLogDao())
        userProfileRepository = UserProfileRepository(
            userProfileDao = database.userProfileDao(),
            dailyTargetSnapshotDao = database.dailyTargetSnapshotDao(),
            transactionRunner = txRunner,
        )

        saveMealUseCase = SaveMealUseCase(
            mealRepository = mealRepository,
            mealPhotoStorage = photoStorage,
            dateTimeProvider = clock,
            idGenerator = ids,
            transactionRunner = txRunner,
        )
        deleteMealUseCase = DeleteMealUseCase(mealRepository, photoStorage)
        waterTrackingUseCase = WaterTrackingUseCase(waterRepository, userProfileRepository, clock, ids)
        saveUserProfileUseCase = SaveUserProfileUseCase(userProfileRepository, calculator, languageManager, clock)
        onboardingProfileUseCase = OnboardingProfileUseCase(
            saveUserProfileUseCase = saveUserProfileUseCase,
            weightRepository = weightRepository,
            languageManager = languageManager,
            dateTimeProvider = clock,
            idGenerator = ids,
            transactionRunner = txRunner,
        )
        logWeightUseCase = LogWeightUseCase(
            weightRepository = weightRepository,
            userProfileRepository = userProfileRepository,
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
            idGenerator = ids,
            transactionRunner = txRunner,
        )
        observeDailySummaryUseCase = ObserveDailySummaryUseCase(
            userProfileRepository = userProfileRepository,
            mealRepository = mealRepository,
            waterRepository = waterRepository,
            dailyActivityDao = database.dailyActivityDao(),
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
        )
    }

    @After
    fun tearDown() {
        database.close()
        queryDispatcher.close()
        tempPhotoRoot.deleteRecursively()
    }

    @Test
    fun fullPhotoDraftScaleSaveAndDeleteLifecycleCleansUpRoomAndDiskFile() = runTest {
        val fakeProvider = object : AiProvider {
            override val providerType = AiProviderType.GEMINI
            override suspend fun validateConnection(config: ActiveAiConfig) = Result.success(Unit)
            override suspend fun analyzeMealPhoto(
                config: ActiveAiConfig,
                imageJpegBytes: ByteArray,
                userComment: String?,
                language: AppLanguage?,
            ) = Result.success(
                MealAnalysisResult(
                    dishName = "Омлет із сиром",
                    totalCalories = 400,
                    proteinGrams = 28.0,
                    fatGrams = 26.0,
                    carbsGrams = 6.0,
                    confidenceScore = 0.94,
                    ingredients = listOf(
                        AnalyzedIngredient("Яйця", 150, 220, 18.0, 15.0, 1.5),
                        AnalyzedIngredient("Сир твердий", 50, 180, 10.0, 11.0, 4.5),
                    ),
                ),
            )

            override suspend fun analyzeMealText(
                config: ActiveAiConfig,
                mealDescription: String,
                language: AppLanguage?,
            ) = Result.failure<MealAnalysisResult>(UnsupportedOperationException())

            override suspend fun sendChatMessage(
                config: ActiveAiConfig,
                systemPrompt: String,
                messages: List<AiMessagePayload>,
                tools: List<AiToolDefinition>,
            ) = Result.failure<AiChatResponse>(UnsupportedOperationException())

            override suspend fun generateWeeklySummary(
                config: ActiveAiConfig,
                systemPrompt: String,
                weeklyStatsJson: String,
            ) = Result.failure<String>(UnsupportedOperationException())
        }

        val secretStorage = FakeSecureKeyStorage()
        val aiRepo = AiProviderRepository(
            configDao = database.aiProviderConfigDao(),
            secureKeyStorage = secretStorage,
            providerRegistry = AiProviderRegistry(mapOf(AiProviderType.GEMINI to fakeProvider)),
        )
        aiRepo.saveProviderConfiguration(
            providerType = AiProviderType.GEMINI,
            selectedModel = "gemini-2.5-flash",
            supportsVision = true,
            apiKey = SecretValue("synthetic-test-key"),
            activate = true,
        )

        val fakeCompressor = object : ImageCompressor {
            override suspend fun compressToJpeg(
                rawImageBytes: ByteArray,
                maxLongSidePx: Int,
                jpegQuality: Int,
            ): Result<ByteArray> = Result.success(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3))
        }

        val analyzePhotoUseCase = AnalyzeMealPhotoUseCase(fakeCompressor, aiRepo, languageManager, clock)

        // 1. Draft creation: NO disk file, NO Room records yet.
        val draft = analyzePhotoUseCase(
            rawImageBytes = byteArrayOf(10, 20, 30, 40),
            userComment = "3 яйця",
            mealType = MealType.BREAKFAST,
            date = "2026-11-27",
        ).getOrThrow()

        val mealsDir = File(tempPhotoRoot, "meals")
        assertFalse("Photo must not be persisted before user confirms", mealsDir.exists())
        assertTrue(database.mealDao().getAllMeals().isEmpty())

        // 2. Scale portion 1.5x before saving.
        val scaledDraft = draft.scalePortion(1.5)
        assertEquals(600, scaledDraft.totalCalories)
        assertEquals(42.0, scaledDraft.proteinGrams, 0.001)
        assertEquals(225, scaledDraft.ingredients[0].weightGrams)
        assertTrue(scaledDraft.isManuallyEdited)

        // 3. Save meal -> writes JPEG file + Room meal & ingredients.
        val savedMeal = saveMealUseCase(scaledDraft).getOrThrow()
        val photoPath = requireNotNull(savedMeal.photoLocalPath)
        val savedFile = File(tempPhotoRoot, photoPath)
        assertTrue("Saved meal photo must exist on disk", savedFile.exists())

        val persisted = requireNotNull(mealRepository.getMealById(savedMeal.id))
        assertEquals(600, persisted.totalCalories)
        assertEquals(2, persisted.ingredients.size)
        assertEquals(photoPath, persisted.photoLocalPath)

        // 3b. Edit existing meal in Room (preserving photo and updating calories/ingredients).
        val editedMeal = saveMealUseCase(
            scaledDraft.copy(
                existingMealId = savedMeal.id,
                compressedJpegBytes = null,
                existingPhotoLocalPath = photoPath,
                totalCalories = 580,
                ingredients = scaledDraft.ingredients.take(1),
            ),
        ).getOrThrow()
        val afterEdit = requireNotNull(mealRepository.getMealById(editedMeal.id))
        assertEquals(580, afterEdit.totalCalories)
        assertEquals(1, afterEdit.ingredients.size)
        assertEquals(photoPath, afterEdit.photoLocalPath)

        // 4. Delete meal -> cascades Room ingredients AND removes disk photo file.
        assertTrue(deleteMealUseCase(savedMeal.id).isSuccess)
        assertNull(mealRepository.getMealById(savedMeal.id))
        assertTrue(database.mealDao().getAllIngredients().isEmpty())
        assertFalse("Meal photo file must be deleted alongside meal record", savedFile.exists())
    }

    @Test
    fun waterTrackingCalculatesReactiveTotalAndRemainingAndSupportsUndo() = runTest {
        onboardingProfileUseCase(sampleProfileInput(weightKg = 80.0)).getOrThrow()
        // 80 kg * 33 = 2640 -> rounded to nearest 50 ml = 2650 ml
        val initial = waterTrackingUseCase.observeDailyWater("2026-11-27").first()
        assertEquals(0, initial.consumedMl)
        assertEquals(2650, initial.targetMl)
        assertEquals(2650, initial.remainingMl)

        val quick = waterTrackingUseCase.addQuickGlass("2026-11-27").getOrThrow()
        assertEquals(250, quick.amountMl)

        clock.currentEpochMs += 1_000L
        val large = waterTrackingUseCase.addWater(500, "2026-11-27").getOrThrow()

        val afterTwo = waterTrackingUseCase.observeDailyWater("2026-11-27").first()
        assertEquals(750, afterTwo.consumedMl)
        assertEquals(1900, afterTwo.remainingMl)
        assertEquals(2, afterTwo.logs.size)

        // Exceeding target clamps remainingMl to 0 while preserving true consumedMl.
        clock.currentEpochMs += 1_000L
        waterTrackingUseCase.addWater(2_100, "2026-11-27").getOrThrow()
        val overTarget = waterTrackingUseCase.observeDailyWater("2026-11-27").first()
        assertEquals(2850, overTarget.consumedMl)
        assertEquals(0, overTarget.remainingMl)

        // Undo removes latest 2100 ml entry.
        val undone = waterTrackingUseCase.undoLastWaterLog("2026-11-27").getOrThrow()
        assertEquals(2_100, undone?.amountMl)
        assertEquals(750, waterTrackingUseCase.observeDailyWater("2026-11-27").first().consumedMl)

        // Delete specific log entry.
        waterTrackingUseCase.deleteWaterLog(large.id).getOrThrow()
        assertEquals(250, waterTrackingUseCase.observeDailyWater("2026-11-27").first().consumedMl)

        // Reject invalid amounts.
        assertTrue(waterTrackingUseCase.addWater(0, "2026-11-27").isFailure)
        assertTrue(waterTrackingUseCase.addWater(5_001, "2026-11-27").isFailure)
    }

    @Test
    fun logWeightUpdatesTodaySnapshotWithoutTouchingYesterdayAndIgnoresBackdatedWeight() = runTest {
        // Day 1: 2026-11-27 — onboarding at 85.0 kg
        clock.currentDate = LocalDate(2026, 11, 27)
        clock.currentEpochMs = 1_795_780_000_000L
        val onboarded = onboardingProfileUseCase(sampleProfileInput(weightKg = 85.0)).getOrThrow()
        val day1Snapshot = requireNotNull(userProfileRepository.getTargetSnapshotByDate("2026-11-27"))
        assertEquals(onboarded.targets.dailyCalorieTarget, day1Snapshot.calorieTarget)
        assertEquals(2800, day1Snapshot.waterTargetMl) // 85 * 33 = 2805 -> 2800

        // Day 2: 2026-11-28 — user logs a newer weight of 78.0 kg
        clock.currentDate = LocalDate(2026, 11, 28)
        clock.currentEpochMs = 1_795_866_400_000L
        val day2WeightResult = logWeightUseCase(
            weightKg = 78.0,
            date = "2026-11-28",
            note = "Morning weigh-in",
        ).getOrThrow()

        assertTrue(day2WeightResult.didUpdateProfileAndTodayTargets)
        val day2Targets = requireNotNull(day2WeightResult.updatedTargets)
        assertTrue(
            "Lower weight should yield lower daily calorie target",
            day2Targets.dailyCalorieTarget < day1Snapshot.calorieTarget,
        )

        val updatedProfile = requireNotNull(userProfileRepository.getProfile())
        assertEquals(78.0, updatedProfile.currentWeightKg, 0.001)
        assertEquals(day2Targets.dailyCalorieTarget, updatedProfile.dailyCalorieTarget)
        assertEquals(2550, updatedProfile.waterTargetMl) // 78 * 33 = 2574 -> 2550

        // Today's snapshot is updated; yesterday's snapshot remains strictly untouched!
        val day2Snapshot = requireNotNull(userProfileRepository.getTargetSnapshotByDate("2026-11-28"))
        val day1SnapshotAfter = requireNotNull(userProfileRepository.getTargetSnapshotByDate("2026-11-27"))
        assertEquals(day2Targets.dailyCalorieTarget, day2Snapshot.calorieTarget)
        assertEquals(2550, day2Snapshot.waterTargetMl)
        assertEquals(day1Snapshot, day1SnapshotAfter)

        // Backdated weigh-in (2026-11-25, 90.0 kg) must be stored in weight_logs WITHOUT altering profile or today's snapshot.
        clock.currentEpochMs += 1_000L
        val backdatedResult = logWeightUseCase(
            weightKg = 90.0,
            date = "2026-11-25",
            note = "Historical scale reading",
        ).getOrThrow()

        assertFalse(backdatedResult.didUpdateProfileAndTodayTargets)
        assertNull(backdatedResult.updatedTargets)
        assertEquals(3, database.weightLogDao().getAll().size)

        val profileAfterBackdate = requireNotNull(userProfileRepository.getProfile())
        assertEquals(78.0, profileAfterBackdate.currentWeightKg, 0.001)
        assertEquals(day2Snapshot, userProfileRepository.getTargetSnapshotByDate("2026-11-28"))
        assertEquals(day1Snapshot, userProfileRepository.getTargetSnapshotByDate("2026-11-27"))

        // ObserveDailySummaryUseCase resolves the historical snapshot for yesterday and new snapshot for today.
        val yesterdaySummary = observeDailySummaryUseCase("2026-11-27").first()
        val todaySummary = observeDailySummaryUseCase("2026-11-28").first()
        assertEquals(day1Snapshot.calorieTarget, yesterdaySummary.baseCalorieTarget)
        assertEquals(day2Snapshot.calorieTarget, todaySummary.baseCalorieTarget)
    }

    @Test
    fun observeDailySummaryReactsToBurnedCaloriesToggleMealsAndOverBudgetRemaining() = runTest {
        clock.currentDate = LocalDate(2026, 11, 28)
        clock.currentEpochMs = 1_795_870_000_000L

        val onboarded = onboardingProfileUseCase(sampleProfileInput(weightKg = 80.0)).getOrThrow()
        val baseTarget = onboarded.targets.dailyCalorieTarget

        database.dailyActivityDao().upsert(
            DailyActivityEntity(
                date = "2026-11-28",
                stepsCount = 9_450,
                activeCaloriesBurned = 420,
                source = "HEALTH_CONNECT",
                lastSyncedAt = clock.currentEpochMs,
            ),
        )
        saveMealUseCase(
            MealDraft(
                date = "2026-11-28",
                mealType = MealType.LUNCH,
                inputSource = MealInputSource.MANUAL,
                dishName = "Chicken & rice",
                totalCalories = 1_100,
                proteinGrams = 70.0,
                fatGrams = 20.0,
                carbsGrams = 155.0,
            ),
        ).getOrThrow()
        waterTrackingUseCase.addWater(750, "2026-11-28").getOrThrow()

        // Toggle OFF: burned calories do NOT increase effective target.
        val summaryOff = observeDailySummaryUseCase("2026-11-28").first()
        assertTrue(summaryOff.hasProfile)
        assertFalse(summaryOff.addBurnedCaloriesToTarget)
        assertEquals(baseTarget, summaryOff.baseCalorieTarget)
        assertEquals(baseTarget, summaryOff.effectiveCalorieTarget)
        assertEquals(1_100, summaryOff.caloriesConsumed)
        assertEquals(baseTarget - 1_100, summaryOff.caloriesRemaining)
        assertEquals(70.0, summaryOff.proteinConsumedG, 0.001)
        assertEquals(9_450, summaryOff.stepsCount)
        assertEquals(420, summaryOff.activeCaloriesBurned)
        assertEquals(750, summaryOff.waterConsumedMl)
        assertEquals(1_900, summaryOff.waterRemainingMl)
        assertEquals(1, summaryOff.mealCount)

        // Toggle ON while an active collector is subscribed: verifies live Room Flow emission.
        val liveSummaryFlow = observeDailySummaryUseCase("2026-11-28")
        val collected = kotlinx.coroutines.flow.MutableStateFlow<com.nazareech.nutrikey.shared.domain.model.DailyNutritionSummary?>(null)
        val collectorJob = launch(Dispatchers.Default) {
            liveSummaryFlow.collect { collected.value = it }
        }
        try {
            withContext(Dispatchers.Default) {
                withTimeout(5_000L) {
                    collected.first { it != null && !it.addBurnedCaloriesToTarget }
                }

                userProfileRepository.updateAddBurnedCaloriesToTarget(
                    enabled = true,
                    updatedAtEpochMs = clock.currentEpochMs + 1_000L,
                )
                val summaryOn = withTimeout(5_000L) {
                    collected.first { it != null && it.addBurnedCaloriesToTarget }
                }!!
                assertTrue(summaryOn.addBurnedCaloriesToTarget)
                assertEquals(baseTarget + 420, summaryOn.effectiveCalorieTarget)
                assertEquals((baseTarget + 420) - 1_100, summaryOn.caloriesRemaining)

                // Exceeding effective target produces negative caloriesRemaining.
                saveMealUseCase(
                    MealDraft(
                        date = "2026-11-28",
                        mealType = MealType.DINNER,
                        inputSource = MealInputSource.MANUAL,
                        dishName = "Celebration pizza",
                        totalCalories = 2_000,
                        proteinGrams = 60.0,
                        fatGrams = 80.0,
                        carbsGrams = 240.0,
                    ),
                ).getOrThrow()
                val summaryOver = withTimeout(5_000L) {
                    collected.first { it != null && it.mealCount == 2 }
                }!!
                assertEquals(3_100, summaryOver.caloriesConsumed)
                assertEquals((baseTarget + 420) - 3_100, summaryOver.caloriesRemaining)
                assertTrue("caloriesRemaining must be negative when over budget", summaryOver.caloriesRemaining < 0)
                assertEquals(2, summaryOver.mealCount)
            }
        } finally {
            collectorJob.cancel()
        }
    }

    @Test
    fun backdatedWeightWithoutPriorWeightLogsDoesNotOverwriteTodayProfile() = runTest {
        clock.currentDate = LocalDate(2026, 11, 28)
        clock.currentEpochMs = 1_795_870_000_000L

        onboardingProfileUseCase(
            input = sampleProfileInput(weightKg = 80.0),
            recordInitialWeightLog = false,
        ).getOrThrow()
        val initialSnapshot = requireNotNull(userProfileRepository.getTargetSnapshotByDate("2026-11-28"))

        val backdated = logWeightUseCase(
            weightKg = 86.0,
            date = "2026-11-20",
            note = "Last week",
        ).getOrThrow()

        assertFalse(backdated.didUpdateProfileAndTodayTargets)
        assertNull(backdated.updatedTargets)
        assertEquals(80.0, requireNotNull(userProfileRepository.getProfile()).currentWeightKg, 0.001)
        assertEquals(initialSnapshot, userProfileRepository.getTargetSnapshotByDate("2026-11-28"))
    }

    @Test
    fun editExistingMealAtomicallyUpdatesRoomPreservesOriginalMetadataAndPublishesWidgetAfterCommit() = runTest {
        clock.currentDate = LocalDate(2026, 11, 29)
        clock.currentEpochMs = 1_795_950_000_000L

        var activeTxDepth = 0
        var widgetPublishCount = 0
        var widgetPublishedInsideTransaction = false
        var caloriesVisibleToWidgetAtPublishTime = -1

        val trackingTxRunner = object : DatabaseTransactionRunner {
            override suspend fun <T> runInTransaction(block: suspend () -> T): T {
                activeTxDepth++
                return try {
                    txRunner.runInTransaction(block)
                } finally {
                    activeTxDepth--
                }
            }
        }

        val trackingMealRepo = MealRepository(database.mealDao(), trackingTxRunner)
        val trackingWidgetPublisher = object : TodayWidgetPublisher {
            override suspend fun publishTodaySnapshot(): WidgetDailySnapshot? {
                if (activeTxDepth > 0) widgetPublishedInsideTransaction = true
                widgetPublishCount++
                caloriesVisibleToWidgetAtPublishTime =
                    database.mealDao().getDailyNutritionSummary("2026-11-29").totalCalories
                return null
            }
        }
        val trackingSaveMealUseCase = SaveMealUseCase(
            mealRepository = trackingMealRepo,
            mealPhotoStorage = photoStorage,
            dateTimeProvider = clock,
            idGenerator = ids,
            widgetPublisher = trackingWidgetPublisher,
            transactionRunner = trackingTxRunner,
        )

        // 1. Seed initial PHOTO_AI meal with photo file and 2 ingredients
        val original = trackingSaveMealUseCase(
            MealDraft(
                date = "2026-11-29",
                mealType = MealType.LUNCH,
                inputSource = MealInputSource.PHOTO_AI,
                dishName = "Salmon & Rice",
                userComment = "Grilled salmon fillet",
                totalCalories = 620,
                proteinGrams = 44.0,
                fatGrams = 20.0,
                carbsGrams = 66.0,
                ingredients = listOf(
                    MealIngredientDraft(
                        name = "Salmon",
                        weightGrams = 160,
                        calories = 340,
                        proteinGrams = 36.0,
                        fatGrams = 18.0,
                        carbsGrams = 0.0,
                    ),
                    MealIngredientDraft(
                        name = "Rice",
                        weightGrams = 200,
                        calories = 280,
                        proteinGrams = 8.0,
                        fatGrams = 2.0,
                        carbsGrams = 66.0,
                    ),
                ),
                compressedJpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 42, 43),
            ),
        ).getOrThrow()

        val originalPhotoPath = requireNotNull(original.photoLocalPath)
        val originalTimestamp = original.timestamp
        assertEquals(1, widgetPublishCount)
        assertFalse(widgetPublishedInsideTransaction)
        assertEquals(620, caloriesVisibleToWidgetAtPublishTime)

        // Advance clock to prove timestamp is preserved on edit
        clock.currentEpochMs += 60_000L

        // 2. Edit existing meal: new dish name, new mealType, new macros, completely replaced ingredients;
        // intentionally pass different date/source/null existingPhotoLocalPath to verify preservation!
        val updated = trackingSaveMealUseCase(
            MealDraft(
                existingMealId = original.id,
                date = "2026-11-30",
                mealType = MealType.DINNER,
                inputSource = MealInputSource.MANUAL,
                dishName = "Salmon & Avocado Bowl",
                userComment = null,
                totalCalories = 790,
                proteinGrams = 51.5,
                fatGrams = 32.0,
                carbsGrams = 72.0,
                ingredients = listOf(
                    MealIngredientDraft(
                        name = "Salmon",
                        weightGrams = 200,
                        calories = 425,
                        proteinGrams = 45.0,
                        fatGrams = 22.5,
                        carbsGrams = 0.0,
                    ),
                    MealIngredientDraft(
                        name = "Avocado",
                        weightGrams = 60,
                        calories = 96,
                        proteinGrams = 1.2,
                        fatGrams = 8.8,
                        carbsGrams = 5.1,
                    ),
                    MealIngredientDraft(
                        name = "Rice",
                        weightGrams = 190,
                        calories = 269,
                        proteinGrams = 5.3,
                        fatGrams = 0.7,
                        carbsGrams = 66.9,
                    ),
                ),
                compressedJpegBytes = null,
                existingPhotoLocalPath = null,
                isManuallyEdited = false,
            ),
        ).getOrThrow()

        val persisted = requireNotNull(trackingMealRepo.getMealById(original.id))
        assertEquals(original.id, updated.id)
        assertEquals(original.id, persisted.id)
        // Original immutable metadata strictly preserved
        assertEquals("2026-11-29", persisted.date)
        assertEquals(originalTimestamp, persisted.timestamp)
        assertEquals(MealInputSource.PHOTO_AI, persisted.inputSource)
        assertEquals(originalPhotoPath, persisted.photoLocalPath)
        assertEquals("Grilled salmon fillet", persisted.userComment)
        assertTrue(File(tempPhotoRoot, originalPhotoPath).exists())

        // Updated editable fields & replaced ingredients persisted atomically
        assertEquals("Salmon & Avocado Bowl", persisted.dishName)
        assertEquals(MealType.DINNER, persisted.mealType)
        assertEquals(790, persisted.totalCalories)
        assertEquals(51.5, persisted.proteinGrams, 0.001)
        assertEquals(32.0, persisted.fatGrams, 0.001)
        assertEquals(72.0, persisted.carbsGrams, 0.001)
        assertTrue(persisted.isManuallyEdited)
        assertEquals(3, persisted.ingredients.size)
        assertEquals(listOf("Salmon", "Avocado", "Rice"), persisted.ingredients.map { it.name })
        assertEquals(3, database.mealDao().getAllIngredients().size)

        // Widget published strictly AFTER transaction commit and saw committed 790 kcal
        assertEquals(2, widgetPublishCount)
        assertFalse(
            "WidgetSnapshotPublisher MUST execute strictly after SQLite transaction commits",
            widgetPublishedInsideTransaction,
        )
        assertEquals(790, caloriesVisibleToWidgetAtPublishTime)
    }

    private fun sampleProfileInput(weightKg: Double) = SaveUserProfileInput(
        nickname = "Nazar",
        gender = Gender.MALE,
        birthDate = "1996-05-14",
        heightCm = 182,
        currentWeightKg = weightKg,
        targetWeightKg = 76.0,
        activityLevel = ActivityLevel.MODERATE,
        goalType = GoalType.LOSE,
        appLanguage = AppLanguage.UK,
    )
}
