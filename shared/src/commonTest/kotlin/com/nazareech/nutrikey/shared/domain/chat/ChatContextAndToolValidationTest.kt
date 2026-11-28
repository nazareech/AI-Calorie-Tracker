package com.nazareech.nutrikey.shared.domain.chat

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.local.dao.DailyActivityDao
import com.nazareech.nutrikey.shared.data.local.dao.DailyTargetSnapshotDao
import com.nazareech.nutrikey.shared.data.local.dao.MealDao
import com.nazareech.nutrikey.shared.data.local.dao.UserProfileDao
import com.nazareech.nutrikey.shared.data.local.dao.WaterLogDao
import com.nazareech.nutrikey.shared.data.local.dao.WeightLogDao
import com.nazareech.nutrikey.shared.data.local.entity.DailyActivityEntity
import com.nazareech.nutrikey.shared.data.local.entity.DailyMealAggregate
import com.nazareech.nutrikey.shared.data.local.entity.DailyTargetSnapshotEntity
import com.nazareech.nutrikey.shared.data.local.entity.DailyWaterTotal
import com.nazareech.nutrikey.shared.data.local.entity.MealDayTotals
import com.nazareech.nutrikey.shared.data.local.entity.MealEntryEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealIngredientEntity
import com.nazareech.nutrikey.shared.data.local.entity.MealWithIngredients
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import com.nazareech.nutrikey.shared.data.local.entity.WaterLogEntity
import com.nazareech.nutrikey.shared.data.local.entity.WeightLogEntity
import com.nazareech.nutrikey.shared.data.remote.ai.AiChatRole
import com.nazareech.nutrikey.shared.data.remote.ai.AiToolCall
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WaterRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.ChatMessage
import com.nazareech.nutrikey.shared.domain.model.ChatMessageRole
import com.nazareech.nutrikey.shared.domain.model.ChatToolActionType
import com.nazareech.nutrikey.shared.domain.model.ExecutedToolAction
import com.nazareech.nutrikey.shared.domain.prompts.PromptBuilder
import com.nazareech.nutrikey.shared.domain.usecase.DeleteMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LogWeightUseCase
import com.nazareech.nutrikey.shared.domain.usecase.ObserveDailySummaryUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WaterTrackingUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatContextAndToolValidationTest {

    private class FixedClock(
        private val date: LocalDate = LocalDate(2026, 11, 28),
        private val epochMs: Long = 1_795_870_000_000L,
    ) : DateTimeProvider {
        override fun nowEpochMs(): Long = epochMs
        override fun todayLocalDate(): LocalDate = date
    }

    private class StubMealDao(initialMeals: List<MealWithIngredients> = emptyList()) : MealDao {
        val insertedMeals = mutableListOf<MealEntryEntity>()
        private val mealsFlow = MutableStateFlow(initialMeals)

        override suspend fun insertMealOrIgnore(meal: MealEntryEntity): Long {
            insertedMeals += meal
            return 1L
        }

        override suspend fun updateMeal(meal: MealEntryEntity): Int = 0
        override suspend fun upsertIngredients(ingredients: List<MealIngredientEntity>) = Unit
        override suspend fun deleteIngredientsByMealId(mealEntryId: String) = Unit
        override fun observeMealsWithIngredientsByDate(date: String): Flow<List<MealWithIngredients>> = mealsFlow
        override suspend fun getMealsWithIngredientsByDate(date: String): List<MealWithIngredients> = mealsFlow.value
        override suspend fun getMealWithIngredientsById(id: String): MealWithIngredients? = null
        override suspend fun getMealsByDateRange(startDate: String, endDate: String): List<MealEntryEntity> = emptyList()
        override suspend fun getIngredientsByMealId(mealEntryId: String): List<MealIngredientEntity> = emptyList()
        override suspend fun getAllMeals(): List<MealEntryEntity> = insertedMeals
        override suspend fun getAllIngredients(): List<MealIngredientEntity> = emptyList()
        override suspend fun getDailyNutritionSummary(date: String): MealDayTotals = MealDayTotals(0, 0.0, 0.0, 0.0, 0)
        override fun observeDailyNutritionSummary(date: String): Flow<MealDayTotals> = flowOf(MealDayTotals(0, 0.0, 0.0, 0.0, 0))
        override suspend fun getDailySummariesInRange(startDate: String, endDate: String): List<DailyMealAggregate> = emptyList()
        override suspend fun deleteMealById(id: String) = Unit
        override suspend fun deleteAllMeals() = Unit
    }

    private class StubWaterDao : WaterLogDao {
        val saved = mutableListOf<WaterLogEntity>()
        override suspend fun upsert(log: WaterLogEntity) {
            saved += log
        }

        override suspend fun upsertAll(logs: List<WaterLogEntity>) {
            saved += logs
        }

        override fun observeByDate(date: String): Flow<List<WaterLogEntity>> = flowOf(saved)
        override suspend fun getByDate(date: String): List<WaterLogEntity> = saved
        override fun observeTotalMlByDate(date: String): Flow<Int> = flowOf(saved.sumOf { it.amountMl })
        override suspend fun getTotalMlByDate(date: String): Int = saved.sumOf { it.amountMl }
        override suspend fun getDailyWaterTotalsInRange(startDate: String, endDate: String): List<DailyWaterTotal> = emptyList()
        override suspend fun getLatestForDate(date: String): WaterLogEntity? = saved.lastOrNull()
        override suspend fun getAll(): List<WaterLogEntity> = saved
        override suspend fun deleteById(id: String) = Unit
        override suspend fun deleteAll() = saved.clear()
    }

    private class StubWeightDao : WeightLogDao {
        val saved = mutableListOf<WeightLogEntity>()
        override suspend fun upsert(log: WeightLogEntity) {
            saved += log
        }

        override suspend fun upsertAll(logs: List<WeightLogEntity>) {
            saved += logs
        }

        override fun observeAll(): Flow<List<WeightLogEntity>> = flowOf(saved)
        override fun observeByDateRange(startDate: String, endDate: String): Flow<List<WeightLogEntity>> = flowOf(saved)
        override suspend fun getByDateRange(startDate: String, endDate: String): List<WeightLogEntity> = saved
        override suspend fun getLatest(): WeightLogEntity? = saved.lastOrNull()
        override suspend fun getById(id: String): WeightLogEntity? = saved.firstOrNull { it.id == id }
        override suspend fun getAll(): List<WeightLogEntity> = saved
        override suspend fun deleteById(id: String) = Unit
        override suspend fun deleteAll() = saved.clear()
    }

    private class StubProfileDao(initial: UserProfileEntity? = null) : UserProfileDao {
        private val flow = MutableStateFlow(initial)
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

    private class StubSnapshotDao(initial: DailyTargetSnapshotEntity? = null) : DailyTargetSnapshotDao {
        private val flow = MutableStateFlow(initial)
        override suspend fun upsert(snapshot: DailyTargetSnapshotEntity) {
            flow.value = snapshot
        }

        override suspend fun upsertAll(snapshots: List<DailyTargetSnapshotEntity>) = Unit
        override fun observeByDate(date: String): Flow<DailyTargetSnapshotEntity?> = flow
        override suspend fun getByDate(date: String): DailyTargetSnapshotEntity? = flow.value
        override fun observeLatestOnOrBefore(date: String): Flow<DailyTargetSnapshotEntity?> = flow
        override suspend fun getLatestOnOrBefore(date: String): DailyTargetSnapshotEntity? = flow.value
        override suspend fun getByDateRange(startDate: String, endDate: String): List<DailyTargetSnapshotEntity> = emptyList()
        override suspend fun getAll(): List<DailyTargetSnapshotEntity> = listOfNotNull(flow.value)
        override suspend fun deleteAll() {
            flow.value = null
        }
    }

    private class StubActivityDao(initial: DailyActivityEntity? = null) : DailyActivityDao {
        private val flow = MutableStateFlow(initial)
        override suspend fun upsert(activity: DailyActivityEntity) {
            flow.value = activity
        }

        override suspend fun upsertAll(activities: List<DailyActivityEntity>) = Unit
        override fun observeByDate(date: String): Flow<DailyActivityEntity?> = flow
        override suspend fun getByDate(date: String): DailyActivityEntity? = flow.value
        override suspend fun getByDateRange(startDate: String, endDate: String): List<DailyActivityEntity> = emptyList()
        override suspend fun getAll(): List<DailyActivityEntity> = listOfNotNull(flow.value)
        override suspend fun deleteAll() {
            flow.value = null
        }
    }

    private class StubPhotoStorage : MealPhotoStorage {
        override suspend fun savePhoto(jpegBytes: ByteArray): Result<String> = Result.success("meals/fake.jpg")
        override suspend fun readPhoto(relativePath: String): Result<ByteArray?> = Result.success(null)
        override suspend fun deletePhoto(relativePath: String): Result<Unit> = Result.success(Unit)
    }

    private class StubLocaleController : PlatformLocaleController {
        override fun getSystemLanguageTag(): String = "uk-UA"
        override fun applyLanguage(language: AppLanguage) = Unit
    }

    @Test
    fun slidingWindowBoundsHistoryAndStartsWithUserTurn() {
        val profileDao = StubProfileDao()
        val languageManager = AppLanguageManager(profileDao, StubLocaleController())
        val userProfileRepo = UserProfileRepository(profileDao, StubSnapshotDao())
        val summaryUseCase = ObserveDailySummaryUseCase(
            userProfileRepository = userProfileRepo,
            mealRepository = MealRepository(StubMealDao()),
            waterRepository = WaterRepository(StubWaterDao()),
            dailyActivityDao = StubActivityDao(),
            nutritionCalculator = NutritionCalculator(),
            dateTimeProvider = FixedClock(),
        )
        val builder = ChatContextBuilder(
            observeDailySummaryUseCase = summaryUseCase,
            userProfileRepository = userProfileRepo,
            promptBuilder = PromptBuilder(languageManager),
            dateTimeProvider = FixedClock(),
        )

        // 20 alternating USER/ASSISTANT messages (indices 0..19, where even=USER, odd=ASSISTANT).
        val history = (0 until 20).map { index ->
            val isUser = index % 2 == 0
            ChatMessage(
                id = "msg-$index",
                date = "2026-11-28",
                role = if (isUser) ChatMessageRole.USER else ChatMessageRole.ASSISTANT,
                content = "Message #$index",
                executedActions = if (!isUser) {
                    listOf(
                        ExecutedToolAction(
                            actionId = "act-$index",
                            callId = "call-$index",
                            type = ChatToolActionType.LOG_WATER,
                            entityId = "w-$index",
                            summary = "+250 ml",
                            date = "2026-11-28",
                        ),
                    )
                } else {
                    emptyList()
                },
                timestamp = 1_000L + index,
            )
        }

        // Window of 12 keeps indices 8..19 (starts with USER #8).
        val window12 = builder.buildConversationWindow(history, maxMessages = 12)
        assertEquals(12, window12.size)
        assertEquals(AiChatRole.USER, window12.first().role)
        assertEquals("Message #8", window12.first().content)
        assertEquals("Message #19", window12.last().content)
        // Old history messages never re-send historical toolCalls payloads.
        assertTrue(window12.all { it.toolCalls.isEmpty() && it.toolCallId == null })

        // Odd window of 11 takes indices 9..19 -> index 9 is ASSISTANT, so it is trimmed to start at USER #10.
        val window11 = builder.buildConversationWindow(history, maxMessages = 11)
        assertEquals(10, window11.size)
        assertEquals(AiChatRole.USER, window11.first().role)
        assertEquals("Message #10", window11.first().content)

        // Out-of-bounds window sizes rejected.
        assertFailsWith<IllegalArgumentException> { builder.buildConversationWindow(history, maxMessages = 0) }
        assertFailsWith<IllegalArgumentException> { builder.buildConversationWindow(history, maxMessages = 16) }
    }

    @Test
    fun contextBuilderIncludesDailyMetricsAndExcludesPhotoPathsOrInternalIds() = runTest {
        val profile = UserProfileEntity(
            nickname = "Nazar",
            gender = "MALE",
            birthDate = "1996-05-14",
            heightCm = 182,
            currentWeightKg = 79.4,
            activityLevel = "MODERATE",
            goalType = "LOSE",
            dailyCalorieTarget = 2200,
            proteinTargetG = 165.0,
            fatTargetG = 61.0,
            carbsTargetG = 247.5,
            waterTargetMl = 2600,
            addBurnedCaloriesToTarget = true,
            appLanguage = "uk",
            updatedAt = 1_000L,
        )
        val mealWithPhoto = MealWithIngredients(
            meal = MealEntryEntity(
                id = "internal-secret-meal-uuid",
                date = "2026-11-28",
                timestamp = 1_000L,
                mealType = "BREAKFAST",
                inputSource = "PHOTO_AI",
                dishName = "Вівсянка з бананом",
                userComment = "без цукру",
                photoLocalPath = "meals/private-photo-999.jpg",
                totalCalories = 420,
                proteinG = 14.0,
                fatG = 8.5,
                carbsG = 72.0,
            ),
            ingredients = emptyList(),
        )
        val profileDao = StubProfileDao(profile)
        val waterDao = StubWaterDao().apply {
            saved += WaterLogEntity("w-1", "2026-11-28", 600, 1_000L)
        }
        val activityDao = StubActivityDao(
            DailyActivityEntity("2026-11-28", stepsCount = 8_200, activeCaloriesBurned = 300, source = "HEALTH_CONNECT", lastSyncedAt = 1_000L),
        )
        val userProfileRepo = UserProfileRepository(profileDao, StubSnapshotDao())
        val summaryUseCase = ObserveDailySummaryUseCase(
            userProfileRepository = userProfileRepo,
            mealRepository = MealRepository(StubMealDao(listOf(mealWithPhoto))),
            waterRepository = WaterRepository(waterDao),
            dailyActivityDao = activityDao,
            nutritionCalculator = NutritionCalculator(),
            dateTimeProvider = FixedClock(),
        )
        val builder = ChatContextBuilder(
            observeDailySummaryUseCase = summaryUseCase,
            userProfileRepository = userProfileRepo,
            promptBuilder = PromptBuilder(AppLanguageManager(profileDao, StubLocaleController())),
            dateTimeProvider = FixedClock(),
        )

        val prompt = builder.buildSystemPrompt(date = "2026-11-28", language = AppLanguage.UK)

        assertTrue(prompt.contains("Ukrainian"))
        assertTrue(prompt.contains("Goal: LOSE | Current weight: 79.4 kg"))
        // Effective target = 2200 + 300 burned = 2500 kcal; remaining = 2500 - 420 = 2080 kcal
        assertTrue(prompt.contains("Daily Target: 2500 kcal"))
        assertTrue(prompt.contains("Consumed Today: 420 kcal"))
        assertTrue(prompt.contains("Remaining Today: 2080 kcal"))
        assertTrue(prompt.contains("Water: 600 / 2600 ml"))
        assertTrue(prompt.contains("8200 steps, 300 active kcal burned (added to target: true)"))
        assertTrue(prompt.contains("Вівсянка з бананом"))

        // Privacy & token-efficiency: local photo paths and internal DB UUIDs are NEVER sent to LLM.
        assertFalse(prompt.contains("private-photo-999.jpg"))
        assertFalse(prompt.contains("internal-secret-meal-uuid"))
    }

    @Test
    fun toolExecutorRejectsOutOfRangeParametersWithoutWritingToDatabase() = runTest {
        val mealDao = StubMealDao()
        val waterDao = StubWaterDao()
        val weightDao = StubWeightDao()
        val profileRepo = UserProfileRepository(StubProfileDao(), StubSnapshotDao())
        val clock = FixedClock()
        val ids = IdGenerator { "gen-id" }
        val calculator = NutritionCalculator()

        val executor = AiToolExecutor(
            saveMealUseCase = SaveMealUseCase(MealRepository(mealDao), StubPhotoStorage(), clock, ids),
            deleteMealUseCase = DeleteMealUseCase(MealRepository(mealDao), StubPhotoStorage()),
            waterTrackingUseCase = WaterTrackingUseCase(WaterRepository(waterDao), profileRepo, clock, ids),
            logWeightUseCase = LogWeightUseCase(WeightRepository(weightDao), profileRepo, calculator, clock, ids),
            weightRepository = WeightRepository(weightDao),
            userProfileRepository = profileRepo,
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
            idGenerator = ids,
        )

        val invalidCalls = listOf(
            AiToolCall.LogWater(callId = "c1", amountMl = 0),
            AiToolCall.LogWater(callId = "c2", amountMl = 5_001),
            AiToolCall.LogWeight(callId = "c3", weightKg = 29.5),
            AiToolCall.LogWeight(callId = "c4", weightKg = 301.0),
            AiToolCall.LogMeal("c5", "LUNCH", "   ", 500, 20.0, 10.0, 50.0),
            AiToolCall.LogMeal("c6", "LUNCH", "Negative", -50, 20.0, 10.0, 50.0),
            AiToolCall.LogMeal("c7", "LUNCH", "Extreme", 15_000, 20.0, 10.0, 50.0),
        )

        invalidCalls.forEach { call ->
            val outcome = executor.execute(call, date = "2026-11-28")
            assertFalse(outcome.isSuccess, "Expected tool call $call to be rejected")
            assertNull(outcome.executedAction)
            assertTrue(outcome.resultPayloadJson.contains("\"status\":\"error\""))
        }

        assertTrue(mealDao.insertedMeals.isEmpty())
        assertTrue(waterDao.saved.isEmpty())
        assertTrue(weightDao.saved.isEmpty())
    }
}
