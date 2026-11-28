package com.nazareech.nutrikey.shared.domain.chat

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
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.local.room.AppDatabase
import com.nazareech.nutrikey.shared.data.local.room.ForeignKeyEnforcingSQLiteDriver
import com.nazareech.nutrikey.shared.data.local.room.RoomDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.TestWasmSQLiteDriver
import com.nazareech.nutrikey.shared.data.local.room.buildAppDatabase
import com.nazareech.nutrikey.shared.data.remote.ai.ActiveAiConfig
import com.nazareech.nutrikey.shared.data.remote.ai.AiChatResponse
import com.nazareech.nutrikey.shared.data.remote.ai.AiChatRole
import com.nazareech.nutrikey.shared.data.remote.ai.AiError
import com.nazareech.nutrikey.shared.data.remote.ai.AiMessagePayload
import com.nazareech.nutrikey.shared.data.remote.ai.AiProvider
import com.nazareech.nutrikey.shared.data.remote.ai.AiToolCall
import com.nazareech.nutrikey.shared.data.remote.ai.AnalyzedIngredient
import com.nazareech.nutrikey.shared.data.remote.ai.MealAnalysisResult
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.ChatRepository
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WaterRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.di.AiProviderRegistry
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.ChatMessageRole
import com.nazareech.nutrikey.shared.domain.model.ChatToolActionType
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileInput
import com.nazareech.nutrikey.shared.domain.prompts.AiToolDefinition
import com.nazareech.nutrikey.shared.domain.prompts.PromptBuilder
import com.nazareech.nutrikey.shared.domain.usecase.DeleteMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LogWeightUseCase
import com.nazareech.nutrikey.shared.domain.usecase.ObserveDailySummaryUseCase
import com.nazareech.nutrikey.shared.domain.usecase.OnboardingProfileUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveUserProfileUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SendChatMessageUseCase
import com.nazareech.nutrikey.shared.domain.usecase.UndoChatActionUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WaterTrackingUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors

class ChatFunctionCallingIntegrationTest {

    private class MutableClock(
        var currentDate: LocalDate = LocalDate(2026, 11, 27),
        var currentEpochMs: Long = 1_795_780_000_000L,
    ) : DateTimeProvider {
        override fun nowEpochMs(): Long = currentEpochMs
        override fun todayLocalDate(): LocalDate = currentDate
    }

    private class SequentialIdGenerator : IdGenerator {
        private var seq = 0
        override fun nextId(): String = "chat-uuid-${++seq}"
    }

    private class StubLocaleController : PlatformLocaleController {
        override fun getSystemLanguageTag(): String = "uk-UA"
        override fun applyLanguage(language: AppLanguage) = Unit
    }

    private data class RecordedAiRequest(
        val systemPrompt: String,
        val messages: List<AiMessagePayload>,
        val tools: List<AiToolDefinition>,
    )

    private class ScriptedAiProvider(
        override val providerType: AiProviderType = AiProviderType.GEMINI,
        private val responder: (callIndex: Int, request: RecordedAiRequest) -> Result<AiChatResponse>,
    ) : AiProvider {
        val requests = mutableListOf<RecordedAiRequest>()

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
        ): Result<AiChatResponse> {
            val recorded = RecordedAiRequest(systemPrompt, messages, tools)
            requests += recorded
            return responder(requests.size, recorded)
        }

        override suspend fun generateWeeklySummary(
            config: ActiveAiConfig,
            systemPrompt: String,
            weeklyStatsJson: String,
        ) = Result.failure<String>(UnsupportedOperationException())
    }

    private lateinit var queryDispatcher: ExecutorCoroutineDispatcher
    private lateinit var database: AppDatabase
    private lateinit var tempPhotoRoot: File

    private lateinit var clock: MutableClock
    private lateinit var ids: SequentialIdGenerator
    private lateinit var txRunner: RoomDatabaseTransactionRunner
    private lateinit var calculator: NutritionCalculator
    private lateinit var languageManager: AppLanguageManager

    private lateinit var mealRepository: MealRepository
    private lateinit var waterRepository: WaterRepository
    private lateinit var weightRepository: WeightRepository
    private lateinit var userProfileRepository: UserProfileRepository
    private lateinit var chatRepository: ChatRepository

    private lateinit var onboardingProfileUseCase: OnboardingProfileUseCase
    private lateinit var observeDailySummaryUseCase: ObserveDailySummaryUseCase
    private lateinit var chatContextBuilder: ChatContextBuilder
    private lateinit var aiToolExecutor: AiToolExecutor
    private lateinit var undoChatActionUseCase: UndoChatActionUseCase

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

        tempPhotoRoot = Files.createTempDirectory("nutrikey-phase4-chat-").toFile()
        clock = MutableClock()
        ids = SequentialIdGenerator()
        txRunner = RoomDatabaseTransactionRunner(database)
        calculator = NutritionCalculator()
        val photoStorage = AndroidMealPhotoStorage(
            rootDir = tempPhotoRoot,
            ioDispatcher = Dispatchers.Unconfined,
            idGenerator = { ids.nextId() },
        )
        languageManager = AppLanguageManager(database.userProfileDao(), StubLocaleController())

        mealRepository = MealRepository(database.mealDao())
        waterRepository = WaterRepository(database.waterLogDao())
        weightRepository = WeightRepository(database.weightLogDao())
        userProfileRepository = UserProfileRepository(
            userProfileDao = database.userProfileDao(),
            dailyTargetSnapshotDao = database.dailyTargetSnapshotDao(),
            transactionRunner = txRunner,
        )
        chatRepository = ChatRepository(database.chatMessageDao())

        val saveMealUseCase = SaveMealUseCase(mealRepository, photoStorage, clock, ids)
        val deleteMealUseCase = DeleteMealUseCase(mealRepository, photoStorage)
        val waterTrackingUseCase = WaterTrackingUseCase(waterRepository, userProfileRepository, clock, ids)
        val saveUserProfileUseCase = SaveUserProfileUseCase(userProfileRepository, calculator, languageManager, clock)
        onboardingProfileUseCase = OnboardingProfileUseCase(
            saveUserProfileUseCase = saveUserProfileUseCase,
            weightRepository = weightRepository,
            languageManager = languageManager,
            dateTimeProvider = clock,
            idGenerator = ids,
            transactionRunner = txRunner,
        )
        val logWeightUseCase = LogWeightUseCase(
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
        chatContextBuilder = ChatContextBuilder(
            observeDailySummaryUseCase = observeDailySummaryUseCase,
            userProfileRepository = userProfileRepository,
            promptBuilder = PromptBuilder(languageManager),
            dateTimeProvider = clock,
        )
        aiToolExecutor = AiToolExecutor(
            saveMealUseCase = saveMealUseCase,
            deleteMealUseCase = deleteMealUseCase,
            waterTrackingUseCase = waterTrackingUseCase,
            logWeightUseCase = logWeightUseCase,
            weightRepository = weightRepository,
            userProfileRepository = userProfileRepository,
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
            idGenerator = ids,
            transactionRunner = txRunner,
        )
        undoChatActionUseCase = UndoChatActionUseCase(chatRepository, aiToolExecutor)
    }

    @After
    fun tearDown() {
        database.close()
        queryDispatcher.close()
        tempPhotoRoot.deleteRecursively()
    }

    @Test
    fun functionCallingLogsMealWaterWeightAndUndoRevertsAllThreeIncludingTargets() = runTest {
        // Day 1 (2026-11-27): onboarding at 82.0 kg.
        clock.currentDate = LocalDate(2026, 11, 27)
        clock.currentEpochMs = 1_795_780_000_000L
        onboardingProfileUseCase(
            SaveUserProfileInput(
                nickname = "Nazar",
                gender = Gender.MALE,
                birthDate = "1996-05-14",
                heightCm = 182,
                currentWeightKg = 82.0,
                targetWeightKg = 76.0,
                activityLevel = ActivityLevel.MODERATE,
                goalType = GoalType.LOSE,
                appLanguage = AppLanguage.UK,
            ),
        ).getOrThrow()
        val day1Profile = requireNotNull(userProfileRepository.getProfile())
        val day1Snapshot = requireNotNull(userProfileRepository.getTargetSnapshotByDate("2026-11-27"))

        // Day 2 (2026-11-28): user asks AI to log cottage cheese, 300ml water, and 79.5 kg weight.
        clock.currentDate = LocalDate(2026, 11, 28)
        clock.currentEpochMs = 1_795_866_400_000L

        val provider = ScriptedAiProvider { callIndex, _ ->
            when (callIndex) {
                1 -> Result.success(
                    AiChatResponse(
                        textContent = null,
                        toolCalls = listOf(
                            AiToolCall.LogMeal(
                                callId = "call_meal_1",
                                mealType = "DINNER",
                                dishName = "Сир кисломолочний 5%",
                                totalCalories = 242,
                                proteinGrams = 36.0,
                                fatGrams = 10.0,
                                carbsGrams = 3.6,
                                ingredients = listOf(
                                    AnalyzedIngredient("Сир 5%", 200, 242, 36.0, 10.0, 3.6),
                                ),
                            ),
                            AiToolCall.LogWater(callId = "call_water_1", amountMl = 300),
                            AiToolCall.LogWeight(callId = "call_weight_1", weightKg = 79.5, note = "Ранкове зважування"),
                        ),
                    ),
                )

                else -> Result.success(
                    AiChatResponse(
                        textContent = "Додав 200 г сиру (242 ккал, 36 г білка), 300 мл води та оновив вагу до 79.5 кг!",
                        toolCalls = emptyList(),
                    ),
                )
            }
        }

        val sendUseCase = createSendUseCase(provider)
        val turn = sendUseCase("Додай 200г сиру 5% на вечерю, 300мл води і вагу 79.5 кг").getOrThrow()

        // Verify 2 API calls (tool round + final text reply), fresh context on call 2, and 3 persisted actions.
        assertEquals(2, provider.requests.size)
        assertEquals(3, provider.requests[0].tools.size)
        assertTrue(provider.requests[0].systemPrompt.contains("Current weight: 82.0 kg"))
        assertTrue(provider.requests[1].systemPrompt.contains("Current weight: 79.5 kg"))
        assertTrue(provider.requests[1].systemPrompt.contains("Consumed Today: 242 kcal"))
        assertTrue(provider.requests[1].systemPrompt.contains("Water: 300 /"))
        assertEquals(3, provider.requests[1].messages.count { it.role == AiChatRole.TOOL })

        assertEquals(1, turn.toolRoundsExecuted)
        assertFalse(turn.hitMaxToolRounds)
        assertEquals(3, turn.executedActions.size)
        assertEquals(ChatMessageRole.USER, turn.userMessage.role)
        assertEquals(ChatMessageRole.ASSISTANT, turn.assistantMessage.role)
        assertEquals(AiProviderType.GEMINI, turn.assistantMessage.providerType)
        assertNotNull(turn.assistantMessage.linkedEntityId)

        // Verify Room database state after tool execution.
        assertEquals(1, database.mealDao().getAllMeals().size)
        assertEquals(1, database.mealDao().getAllIngredients().size)
        assertEquals(300, database.waterLogDao().getTotalMlByDate("2026-11-28"))
        assertEquals(2, database.weightLogDao().getAll().size)

        val updatedProfile = requireNotNull(userProfileRepository.getProfile())
        assertEquals(79.5, updatedProfile.currentWeightKg, 0.001)
        assertTrue(updatedProfile.dailyCalorieTarget < day1Profile.dailyCalorieTarget)
        assertEquals(
            updatedProfile.dailyCalorieTarget,
            userProfileRepository.getTargetSnapshotByDate("2026-11-28")?.calorieTarget,
        )
        // Yesterday's snapshot untouched.
        assertEquals(day1Snapshot, userProfileRepository.getTargetSnapshotByDate("2026-11-27"))

        // Undo 1: Meal -> meal & ingredients removed in Room, chip marked undone.
        val mealAction = turn.executedActions.first { it.type == ChatToolActionType.LOG_MEAL }
        val afterMealUndo = undoChatActionUseCase(turn.assistantMessage.id, mealAction.actionId).getOrThrow()
        assertTrue(database.mealDao().getAllMeals().isEmpty())
        assertTrue(database.mealDao().getAllIngredients().isEmpty())
        assertTrue(afterMealUndo.executedActions.first { it.actionId == mealAction.actionId }.isUndone)

        // Undo 2: Water -> total water back to 0 ml.
        val waterAction = turn.executedActions.first { it.type == ChatToolActionType.LOG_WATER }
        undoChatActionUseCase(turn.assistantMessage.id, waterAction.actionId).getOrThrow()
        assertEquals(0, database.waterLogDao().getTotalMlByDate("2026-11-28"))

        // Undo 3: Latest Weight -> weight log removed AND profile + today's snapshot revert to 82.0 kg targets!
        val weightAction = turn.executedActions.first { it.type == ChatToolActionType.LOG_WEIGHT }
        val afterAllUndone = undoChatActionUseCase(turn.assistantMessage.id, weightAction.actionId).getOrThrow()
        assertEquals(1, database.weightLogDao().getAll().size)
        val revertedProfile = requireNotNull(userProfileRepository.getProfile())
        assertEquals(82.0, revertedProfile.currentWeightKg, 0.001)
        assertEquals(day1Profile.dailyCalorieTarget, revertedProfile.dailyCalorieTarget)
        assertEquals(day1Profile.waterTargetMl, revertedProfile.waterTargetMl)
        assertEquals(
            day1Profile.dailyCalorieTarget,
            userProfileRepository.getTargetSnapshotByDate("2026-11-28")?.calorieTarget,
        )
        assertEquals(day1Snapshot, userProfileRepository.getTargetSnapshotByDate("2026-11-27"))
        assertTrue(afterAllUndone.executedActions.all { it.isUndone })

        // Verify persisted chat history reflects undone state across reloads.
        val reloaded = requireNotNull(chatRepository.getMessageById(turn.assistantMessage.id))
        assertTrue(reloaded.executedActions.all { it.isUndone })
    }

    @Test
    fun enforcesMaxThreeToolRoundsGuardAgainstInfiniteLlmLoop() = runTest {
        clock.currentDate = LocalDate(2026, 11, 28)
        clock.currentEpochMs = 1_795_870_000_000L

        // Rogue LLM ignores tools=emptyList() and keeps requesting LogWater indefinitely.
        val runawayProvider = ScriptedAiProvider { callIndex, _ ->
            Result.success(
                AiChatResponse(
                    textContent = null,
                    toolCalls = listOf(AiToolCall.LogWater(callId = "loop_$callIndex", amountMl = 100)),
                ),
            )
        }

        val sendUseCase = createSendUseCase(runawayProvider)
        val result = sendUseCase("Add water").getOrThrow()

        // 3 tool rounds + 1 finalization call with empty tools list; 4th tool call is NEVER executed.
        assertEquals(4, runawayProvider.requests.size)
        assertTrue(runawayProvider.requests[0].tools.isNotEmpty())
        assertTrue(runawayProvider.requests[1].tools.isNotEmpty())
        assertTrue(runawayProvider.requests[2].tools.isNotEmpty())
        assertTrue("Final call after max rounds must disable tools", runawayProvider.requests[3].tools.isEmpty())

        assertEquals(3, result.toolRoundsExecuted)
        assertTrue(result.hitMaxToolRounds)
        assertEquals(3, result.executedActions.size)
        assertEquals(300, database.waterLogDao().getTotalMlByDate("2026-11-28"))
        assertTrue(result.assistantMessage.content.isNotBlank())
    }

    @Test
    fun preservesUserMessageInRoomWhenAiProviderReturnsAiError() = runTest {
        clock.currentDate = LocalDate(2026, 11, 28)
        clock.currentEpochMs = 1_795_870_000_000L

        val failingProvider = ScriptedAiProvider { _, _ ->
            Result.failure(AiError.QuotaOrBalanceExceeded(AiProviderType.GEMINI, httpStatus = 429))
        }

        val sendUseCase = createSendUseCase(failingProvider)
        val result = sendUseCase("Що приготувати на 500 ккал із високим білком?")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is AiError.QuotaOrBalanceExceeded)

        // User message MUST remain persisted in chat_messages even after network/API error.
        val storedMessages = chatRepository.observeRecentMessages().first()
        assertEquals(1, storedMessages.size)
        assertEquals(ChatMessageRole.USER, storedMessages[0].role)
        assertEquals("Що приготувати на 500 ккал із високим білком?", storedMessages[0].content)
    }

    private suspend fun createSendUseCase(provider: AiProvider): SendChatMessageUseCase {
        val secretStorage = FakeSecureKeyStorage()
        val aiRepo = AiProviderRepository(
            configDao = database.aiProviderConfigDao(),
            secureKeyStorage = secretStorage,
            providerRegistry = AiProviderRegistry(mapOf(provider.providerType to provider)),
        )
        aiRepo.saveProviderConfiguration(
            providerType = provider.providerType,
            selectedModel = "gemini-2.5-flash",
            supportsVision = true,
            apiKey = SecretValue("synthetic-chat-test-key"),
            activate = true,
        )
        return SendChatMessageUseCase(
            chatRepository = chatRepository,
            chatContextBuilder = chatContextBuilder,
            aiProviderRepository = aiRepo,
            aiToolExecutor = aiToolExecutor,
            languageManager = languageManager,
            dateTimeProvider = clock,
            idGenerator = ids,
        )
    }
}
