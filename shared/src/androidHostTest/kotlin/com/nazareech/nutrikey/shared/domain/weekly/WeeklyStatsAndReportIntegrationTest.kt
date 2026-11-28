package com.nazareech.nutrikey.shared.domain.weekly

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.crypto.FakeSecureKeyStorage
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.local.entity.DailyActivityEntity
import com.nazareech.nutrikey.shared.data.local.entity.DailyTargetSnapshotEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealEntryEntity
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import com.nazareech.nutrikey.shared.data.local.entity.WaterLogEntity
import com.nazareech.nutrikey.shared.data.local.entity.WeightLogEntity
import com.nazareech.nutrikey.shared.data.local.room.AppDatabase
import com.nazareech.nutrikey.shared.data.local.room.ForeignKeyEnforcingSQLiteDriver
import com.nazareech.nutrikey.shared.data.local.room.RoomDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.TestWasmSQLiteDriver
import com.nazareech.nutrikey.shared.data.local.room.buildAppDatabase
import com.nazareech.nutrikey.shared.data.remote.ai.ActiveAiConfig
import com.nazareech.nutrikey.shared.data.remote.ai.AiChatResponse
import com.nazareech.nutrikey.shared.data.remote.ai.AiError
import com.nazareech.nutrikey.shared.data.remote.ai.AiMessagePayload
import com.nazareech.nutrikey.shared.data.remote.ai.AiProvider
import com.nazareech.nutrikey.shared.data.remote.ai.MealAnalysisResult
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WeeklyReportRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.di.AiProviderRegistry
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.prompts.AiToolDefinition
import com.nazareech.nutrikey.shared.domain.prompts.PromptBuilder
import com.nazareech.nutrikey.shared.domain.usecase.GenerateWeeklyReportUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LogWeightUseCase
import com.nazareech.nutrikey.shared.presentation.weekly.WeeklyReportError
import com.nazareech.nutrikey.shared.presentation.weekly.WeeklyReportViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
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
import java.util.concurrent.Executors

class WeeklyStatsAndReportIntegrationTest {

    private class MutableClock(
        var today: LocalDate = LocalDate(2026, 11, 30), // Monday
        var epochMs: Long = 1_796_036_000_000L,
    ) : DateTimeProvider {
        override fun nowEpochMs(): Long = epochMs
        override fun todayLocalDate(): LocalDate = today
    }

    private class SequentialIds : IdGenerator {
        private var seq = 0
        override fun nextId(): String = "wr-uuid-${++seq}"
    }

    private class StubLocaleController : PlatformLocaleController {
        override fun getSystemLanguageTag(): String = "uk-UA"
        override fun applyLanguage(language: AppLanguage) = Unit
    }

    private class ScriptedWeeklyAiProvider(
        override val providerType: AiProviderType = AiProviderType.GEMINI,
        var nextHandler: (callIndex: Int, systemPrompt: String, statsJson: String) -> Result<String>,
    ) : AiProvider {
        var callsCount = 0
        var lastSystemPrompt: String? = null
        var lastStatsJson: String? = null

        override suspend fun validateConnection(config: ActiveAiConfig) = Result.success(Unit)
        override suspend fun analyzeMealPhoto(
            config: ActiveAiConfig,
            imageJpegBytes: ByteArray,
            userComment: String?,
            language: AppLanguage?,
        ) = Result.failure<MealAnalysisResult>(UnsupportedOperationException())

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
        ): Result<String> {
            callsCount++
            lastSystemPrompt = systemPrompt
            lastStatsJson = weeklyStatsJson
            return nextHandler(callsCount, systemPrompt, weeklyStatsJson)
        }
    }

    private lateinit var queryDispatcher: ExecutorCoroutineDispatcher
    private lateinit var database: AppDatabase
    private lateinit var clock: MutableClock
    private lateinit var ids: SequentialIds
    private lateinit var txRunner: RoomDatabaseTransactionRunner
    private lateinit var calculator: NutritionCalculator
    private lateinit var languageManager: AppLanguageManager

    private lateinit var userProfileRepository: UserProfileRepository
    private lateinit var weightRepository: WeightRepository
    private lateinit var weeklyReportRepository: WeeklyReportRepository
    private lateinit var aggregator: WeeklyStatsAggregator
    private lateinit var logWeightUseCase: LogWeightUseCase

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

        clock = MutableClock()
        ids = SequentialIds()
        txRunner = RoomDatabaseTransactionRunner(database)
        calculator = NutritionCalculator()
        languageManager = AppLanguageManager(database.userProfileDao(), StubLocaleController())

        userProfileRepository = UserProfileRepository(
            userProfileDao = database.userProfileDao(),
            dailyTargetSnapshotDao = database.dailyTargetSnapshotDao(),
            transactionRunner = txRunner,
        )
        weightRepository = WeightRepository(database.weightLogDao())
        weeklyReportRepository = WeeklyReportRepository(database.weeklyReportDao())
        aggregator = WeeklyStatsAggregator(
            userProfileRepository = userProfileRepository,
            mealDao = database.mealDao(),
            waterLogDao = database.waterLogDao(),
            weightLogDao = database.weightLogDao(),
            dailyActivityDao = database.dailyActivityDao(),
            dailyTargetSnapshotDao = database.dailyTargetSnapshotDao(),
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
        )
        logWeightUseCase = LogWeightUseCase(
            weightRepository = weightRepository,
            userProfileRepository = userProfileRepository,
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
            idGenerator = ids,
            transactionRunner = txRunner,
        )
    }

    @After
    fun tearDown() {
        database.close()
        queryDispatcher.close()
    }

    @Test
    fun aggregatesPartialWeekWithHistoricalSnapshotsBurnedToggleAndStrictBoundaries() = runTest {
        database.userProfileDao().upsert(
            sampleProfile(
                addBurnedCaloriesToTarget = true,
                progressTrackingEnabled = true,
            ),
        )
        // Historical snapshots: pre-week 2200 kcal -> mid-week Thu 2026-11-26 changed to 2000 kcal.
        database.dailyTargetSnapshotDao().upsertAll(
            listOf(
                DailyTargetSnapshotEntity("2026-11-20", 2200, 165.0, 61.0, 247.5, 2650),
                DailyTargetSnapshotEntity("2026-11-26", 2000, 150.0, 55.0, 225.0, 2550),
            ),
        )
        // Meals on 3 of 7 days inside Mon 2026-11-23..Sun 2026-11-29 + 2 out-of-week boundary rows.
        database.mealDao().upsertMeals(
            listOf(
                meal("m-prev-sun", "2026-11-22", 3000, 100.0, 100.0, 300.0), // Excluded!
                meal("m-mon", "2026-11-23", 2150, 150.0, 60.0, 240.0),       // Effective target: 2200+300=2500 (-14%, outside ±10%)
                meal("m-wed", "2026-11-25", 2200, 165.0, 60.0, 250.0),       // Effective target: 2200 (0%, within ±10%)
                meal("m-fri", "2026-11-27", 2050, 155.0, 55.0, 230.0),       // Effective target: 2000 (+2.5%, within ±10%)
                meal("m-next-mon", "2026-11-30", 4000, 120.0, 120.0, 400.0), // Excluded!
            ),
        )
        database.waterLogDao().upsertAll(
            listOf(
                WaterLogEntity("w-1", "2026-11-23", 2400, 1_000L),
                WaterLogEntity("w-2", "2026-11-25", 2100, 2_000L),
                WaterLogEntity("w-3", "2026-11-27", 1800, 3_000L),
            ),
        )
        database.dailyActivityDao().upsertAll(
            listOf(
                DailyActivityEntity("2026-11-23", 10_000, 300, "HEALTH_CONNECT", 1_000L),
                DailyActivityEntity("2026-11-25", 8_000, 0, "HEALTH_CONNECT", 2_000L),
                DailyActivityEntity("2026-11-27", 6_000, 0, "HEALTH_CONNECT", 3_000L),
            ),
        )
        database.weightLogDao().upsertAll(
            listOf(
                WeightLogEntity("wt-prev", "2026-11-22", 83.0, null, 500L), // Excluded!
                WeightLogEntity("wt-1", "2026-11-23", 81.4, null, 1_000L),
                WeightLogEntity("wt-2", "2026-11-28", 80.6, null, 2_000L),
            ),
        )

        val stats = aggregator.aggregatePreviousCompletedWeek()

        assertEquals("2026-11-23", stats.weekStartDate)
        assertEquals("2026-11-29", stats.weekEndDate)
        assertEquals(7, stats.days.size)
        assertEquals(3, stats.loggedDaysCount)
        assertEquals(2, stats.daysWithinTargetCount)

        // Verify per-day historical snapshot resolution + burned calories toggle.
        val monday = stats.days[0]
        val wednesday = stats.days[2]
        val thursday = stats.days[3]
        val friday = stats.days[4]
        assertEquals(2200, monday.baseCalorieTarget)
        assertEquals(2500, monday.effectiveCalorieTarget)
        assertFalse(monday.isWithinCalorieTarget)
        assertEquals(2200, wednesday.effectiveCalorieTarget)
        assertTrue(wednesday.isWithinCalorieTarget)
        assertEquals(2000, thursday.baseCalorieTarget)
        assertFalse(thursday.hasMeals)
        assertEquals(2000, friday.effectiveCalorieTarget)
        assertTrue(friday.isWithinCalorieTarget)

        // Averages strictly over 3 logged days: (2150+2200+2050)/3 = 2133.33 -> 2133
        assertEquals(2133, stats.averageCalories)
        assertEquals(156.7, stats.averageProteinGrams, 0.001)
        assertEquals(58.3, stats.averageFatGrams, 0.001)
        assertEquals(240.0, stats.averageCarbsGrams, 0.001)
        assertEquals(2100, stats.averageWaterMl)
        assertEquals(24_000, stats.totalSteps)
        assertEquals(8_000, stats.averageSteps)
        assertEquals("2026-11-25", stats.bestDayDate)
        assertEquals("2026-11-23", stats.hardestDayDate)

        // Weight trend strictly within Mon..Sun.
        val trend = requireNotNull(stats.weightTrend)
        assertEquals(81.4, trend.startWeightKg, 0.001)
        assertEquals(80.6, trend.endWeightKg, 0.001)
        assertEquals(-0.8, trend.deltaKg, 0.001)
        assertEquals(2, trend.measurementsCount)
        assertTrue(stats.hasWeightLoggedInWeek)
    }

    @Test
    fun aggregatesEmptyWeekSafelyWithoutNanOrDivisionByZero() = runTest {
        database.userProfileDao().upsert(sampleProfile())
        val stats = aggregator.aggregateWeek("2026-11-23")

        assertEquals(7, stats.days.size)
        assertTrue(stats.days.all { !it.hasMeals && !it.isWithinCalorieTarget })
        assertEquals(0, stats.loggedDaysCount)
        assertEquals(0, stats.daysWithinTargetCount)
        assertEquals(0, stats.averageCalories)
        assertEquals(0.0, stats.averageCalorieDeviationPercent, 0.001)
        assertFalse(stats.averageCalorieDeviationPercent.isNaN())
        assertEquals(0.0, stats.averageProteinGrams, 0.001)
        assertEquals(0.0, stats.averageFatGrams, 0.001)
        assertEquals(0.0, stats.averageCarbsGrams, 0.001)
        assertEquals(0, stats.averageWaterMl)
        assertEquals(0, stats.totalSteps)
        assertEquals(0, stats.averageSteps)
        assertNull(stats.weightTrend)
        assertNull(stats.bestDayDate)
        assertNull(stats.hardestDayDate)
        assertFalse(stats.hasWeightLoggedInWeek)
    }

    @Test
    fun cachesWeeklyReportSupportsForceRegenerateAndKeepsLocalStatsOnAiError() = runTest {
        database.userProfileDao().upsert(sampleProfile(appLanguage = "uk"))
        database.mealDao().upsertMeal(meal("m-1", "2026-11-24", 2100, 150.0, 60.0, 230.0))

        val aiProvider = ScriptedWeeklyAiProvider { callIndex, _, _ ->
            when (callIndex) {
                1 -> Result.success("# Підсумок тижня v1\n\nЧудовий результат!")
                2 -> Result.success("# Підсумок тижня v2\n\nОновлений аналіз!")
                else -> Result.failure(AiError.QuotaOrBalanceExceeded(AiProviderType.GEMINI, 429))
            }
        }
        val aiRepo = createAiRepository(aiProvider)
        val generateUseCase = GenerateWeeklyReportUseCase(
            weeklyStatsAggregator = aggregator,
            weeklyReportRepository = weeklyReportRepository,
            aiProviderRepository = aiRepo,
            promptBuilder = PromptBuilder(languageManager),
            languageManager = languageManager,
            dateTimeProvider = clock,
            idGenerator = ids,
        )
        val viewModel = WeeklyReportViewModel(
            generateWeeklyReportUseCase = generateUseCase,
            weeklyReportRepository = weeklyReportRepository,
            logWeightUseCase = logWeightUseCase,
            userProfileRepository = userProfileRepository,
            aiProviderRepository = aiRepo,
            dateTimeProvider = clock,
        )

        try {
            // 1. Opening screen loads local stats 100% offline — ZERO AI calls.
            viewModel.loadPreviousCompletedWeek().join()
            val afterLoad = viewModel.uiState.value
            assertEquals(0, aiProvider.callsCount)
            assertEquals("2026-11-23", afterLoad.selectedWeekStartDate)
            assertEquals(1, afterLoad.localStats?.loggedDaysCount)
            assertNull(afterLoad.report)
            assertNull(afterLoad.error)

            // 2. First explicit foreground generation calls AI once with Ukrainian prompt & caches in Room.
            viewModel.generateAiReport(forceRegenerate = false).join()
            assertEquals(1, aiProvider.callsCount)
            assertTrue(requireNotNull(aiProvider.lastSystemPrompt).contains("Ukrainian"))
            assertEquals("# Підсумок тижня v1\n\nЧудовий результат!", viewModel.uiState.value.report?.markdownReport)

            // 3. Cached call with forceRegenerate = false does NOT invoke AI again.
            val cachedResult = generateUseCase.generate("2026-11-23", forceRegenerate = false).getOrThrow()
            assertTrue(cachedResult.wasServedFromCache)
            assertEquals(1, aiProvider.callsCount)

            // 4. forceRegenerate = true calls AI again and updates the single unique week_start_date row.
            viewModel.generateAiReport(forceRegenerate = true).join()
            assertEquals(2, aiProvider.callsCount)
            assertEquals("# Підсумок тижня v2\n\nОновлений аналіз!", viewModel.uiState.value.report?.markdownReport)
            assertEquals(1, database.weeklyReportDao().getAll().size)

            // Archive stream reflects saved report.
            withContext(Dispatchers.Default) {
                withTimeout(5_000L) {
                    viewModel.uiState.first { it.archiveItems.size == 1 }
                }
            }

            // 5. AiError during regeneration exposes typed error WITHOUT wiping localStats or cached report.
            viewModel.generateAiReport(forceRegenerate = true).join()
            val afterError = viewModel.uiState.value
            assertEquals(WeeklyReportError.QuotaOrBalanceExceeded(AiProviderType.GEMINI), afterError.error)
            assertNotNull("Local stats must remain available on AI failure", afterError.localStats)
            assertEquals(2100, afterError.localStats?.averageCalories)
            assertNotNull("Previously cached report stays intact on failed regeneration", afterError.report)
        } finally {
            viewModel.clear()
        }
    }

    @Test
    fun quickWeightUpdateRecalculatesWeeklyStatsAndProgressToggleHidesPrompt() = runTest {
        database.userProfileDao().upsert(
            sampleProfile(currentWeightKg = 82.0, progressTrackingEnabled = true),
        )
        database.mealDao().upsertMeal(meal("m-1", "2026-11-25", 2050, 155.0, 58.0, 220.0))

        val aiProvider = ScriptedWeeklyAiProvider { _, _, _ -> Result.success("# Report") }
        val aiRepo = createAiRepository(aiProvider)
        val generateUseCase = GenerateWeeklyReportUseCase(
            weeklyStatsAggregator = aggregator,
            weeklyReportRepository = weeklyReportRepository,
            aiProviderRepository = aiRepo,
            promptBuilder = PromptBuilder(languageManager),
            languageManager = languageManager,
            dateTimeProvider = clock,
            idGenerator = ids,
        )
        val viewModel = WeeklyReportViewModel(
            generateWeeklyReportUseCase = generateUseCase,
            weeklyReportRepository = weeklyReportRepository,
            logWeightUseCase = logWeightUseCase,
            userProfileRepository = userProfileRepository,
            aiProviderRepository = aiRepo,
            dateTimeProvider = clock,
        )

        try {
            // No weigh-ins during 2026-11-23..2026-11-29 & progressTrackingEnabled == true -> prompt shown.
            viewModel.loadPreviousCompletedWeek().join()
            assertTrue(viewModel.uiState.value.showQuickWeightPrompt)
            assertNull(viewModel.uiState.value.localStats?.weightTrend)

            // Quick weight submission logs via LogWeightUseCase and refreshes local stats immediately.
            viewModel.submitQuickWeight(weightKg = 79.4, note = "Before Monday digest").join()
            val afterWeight = viewModel.uiState.value
            assertFalse(afterWeight.showQuickWeightPrompt)
            assertTrue(afterWeight.localStats?.hasWeightLoggedInWeek == true)
            assertEquals(79.4, requireNotNull(afterWeight.localStats?.weightTrend).endWeightKg, 0.001)
            assertEquals(79.4, requireNotNull(userProfileRepository.getProfile()).currentWeightKg, 0.001)
            assertNotNull(userProfileRepository.getTargetSnapshotByDate("2026-11-30"))

            // Disabling progressTrackingEnabled hides prompt & weightTrend without deleting historical weight_logs.
            database.userProfileDao().updateProgressAndNotificationSettings(
                progressTrackingEnabled = false,
                weeklyReminderEnabled = false,
                weeklyReminderDayOfWeek = 7,
                weeklyReminderTime = "09:00",
                weeklyReportPromptEnabled = false,
                weeklyReportPromptTime = "10:00",
                updatedAt = clock.epochMs + 1_000L,
            )
            withContext(Dispatchers.Default) {
                withTimeout(5_000L) {
                    viewModel.uiState.first { !it.progressTrackingEnabled }
                }
            }
            // Reload a week with zero weight logs while progress tracking is disabled -> prompt stays hidden!
            viewModel.selectWeek("2026-11-16").join()
            assertFalse(viewModel.uiState.value.progressTrackingEnabled)
            assertFalse(viewModel.uiState.value.showQuickWeightPrompt)
            assertNull(viewModel.uiState.value.localStats?.weightTrend)
            assertEquals(1, database.weightLogDao().getAll().size)
        } finally {
            viewModel.clear()
        }
    }

    private suspend fun createAiRepository(provider: AiProvider): AiProviderRepository {
        val repo = AiProviderRepository(
            configDao = database.aiProviderConfigDao(),
            secureKeyStorage = FakeSecureKeyStorage(),
            providerRegistry = AiProviderRegistry(mapOf(provider.providerType to provider)),
        )
        repo.saveProviderConfiguration(
            providerType = provider.providerType,
            selectedModel = "gemini-2.5-flash",
            supportsVision = true,
            apiKey = SecretValue("synthetic-weekly-key"),
            activate = true,
        )
        return repo
    }

    private fun sampleProfile(
        currentWeightKg: Double = 80.0,
        addBurnedCaloriesToTarget: Boolean = false,
        progressTrackingEnabled: Boolean = true,
        appLanguage: String = "uk",
    ) = UserProfileEntity(
        nickname = "Nazar",
        gender = "MALE",
        birthDate = "1996-05-14",
        heightCm = 182,
        currentWeightKg = currentWeightKg,
        targetWeightKg = 76.0,
        activityLevel = "MODERATE",
        goalType = "LOSE",
        dailyCalorieTarget = 2200,
        proteinTargetG = 165.0,
        fatTargetG = 61.0,
        carbsTargetG = 247.5,
        waterTargetMl = 2650,
        addBurnedCaloriesToTarget = addBurnedCaloriesToTarget,
        progressTrackingEnabled = progressTrackingEnabled,
        appLanguage = appLanguage,
        updatedAt = 1_795_000_000_000L,
    )

    private fun meal(
        id: String,
        date: String,
        calories: Int,
        protein: Double,
        fat: Double,
        carbs: Double,
    ) = MealEntryEntity(
        id = id,
        date = date,
        timestamp = 1_000L,
        mealType = "LUNCH",
        inputSource = "MANUAL",
        dishName = "Meal $id",
        totalCalories = calories,
        proteinG = protein,
        fatG = fat,
        carbsG = carbs,
    )
}
