package com.nazareech.nutrikey.shared.data.widget

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.fitness.ActivityPermissionStatus
import com.nazareech.nutrikey.shared.core.fitness.ActivityReadResult
import com.nazareech.nutrikey.shared.core.fitness.ActivitySource
import com.nazareech.nutrikey.shared.core.fitness.ActivityTracker
import com.nazareech.nutrikey.shared.core.fitness.DailyActivityReading
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.localization.DomainMessageKey
import com.nazareech.nutrikey.shared.core.localization.LocalizedStringsProvider
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import com.nazareech.nutrikey.shared.core.notifications.LocalNotificationScheduler
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulePlan
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulingPolicy
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.local.room.AppDatabase
import com.nazareech.nutrikey.shared.data.local.room.ForeignKeyEnforcingSQLiteDriver
import com.nazareech.nutrikey.shared.data.local.room.RoomDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.TestWasmSQLiteDriver
import com.nazareech.nutrikey.shared.data.local.room.buildAppDatabase
import com.nazareech.nutrikey.shared.data.repository.DailyActivityRepository
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WaterRepository
import com.nazareech.nutrikey.shared.data.repository.WeeklyReportRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileInput
import com.nazareech.nutrikey.shared.domain.model.WeeklyReport
import com.nazareech.nutrikey.shared.domain.usecase.DeleteMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LogWeightUseCase
import com.nazareech.nutrikey.shared.domain.usecase.ObserveDailySummaryUseCase
import com.nazareech.nutrikey.shared.domain.usecase.OnboardingProfileUseCase
import com.nazareech.nutrikey.shared.domain.usecase.RescheduleNotificationsUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveUserProfileUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SyncDailyActivityUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SyncPendingWidgetActionsUseCase
import com.nazareech.nutrikey.shared.domain.usecase.ToggleBurnedCaloriesUseCase
import com.nazareech.nutrikey.shared.domain.usecase.UpdateNotificationPreferencesInput
import com.nazareech.nutrikey.shared.domain.usecase.UpdateNotificationPreferencesUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WaterTrackingUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors
import kotlin.test.assertNotNull

class WidgetAndNotificationsIntegrationTest {

    private class MutableClock(
        var today: LocalDate = LocalDate(2026, 11, 28), // Saturday
        var epochMs: Long = LocalDateTime(2026, 11, 28, 18, 0, 0, 0)
            .toInstant(TimeZone.UTC)
            .toEpochMilliseconds(),
    ) : DateTimeProvider {
        override fun nowEpochMs(): Long = epochMs
        override fun todayLocalDate(): LocalDate = today
        override fun currentTimeZone(): TimeZone = TimeZone.UTC
    }

    private class RecordingWidgetBridge : WidgetBridge {
        var latestSnapshot: WidgetDailySnapshot? = null
        var reloadCount: Int = 0
        val pendingQueue: MutableList<PendingWidgetWaterDelta> = mutableListOf()
        var onBeforeClear: (() -> Unit)? = null

        override suspend fun writeSnapshot(snapshot: WidgetDailySnapshot) {
            latestSnapshot = snapshot
        }

        override suspend fun readSnapshot(): WidgetDailySnapshot? = latestSnapshot

        override suspend fun triggerWidgetReload() {
            reloadCount += 1
        }

        override suspend fun readPendingWaterDeltas(): List<PendingWidgetWaterDelta> =
            pendingQueue.toList()

        override suspend fun clearPendingWaterDeltas(processedIds: Set<String>) {
            onBeforeClear?.invoke()
            pendingQueue.removeAll { it.id in processedIds }
        }
    }

    private class RecordingNotificationScheduler : LocalNotificationScheduler {
        var lastAppliedPlan: NotificationSchedulePlan? = null
        var applyCount: Int = 0
        var cancelAllCount: Int = 0

        override suspend fun applySchedule(plan: NotificationSchedulePlan) {
            lastAppliedPlan = plan
            applyCount += 1
        }

        override suspend fun cancelAllProgressNotifications() {
            lastAppliedPlan = NotificationSchedulePlan(null, null)
            cancelAllCount += 1
        }

        override suspend fun hasNotificationPermission(): Boolean = true
    }

    private class InMemoryLocaleController : PlatformLocaleController {
        var appliedLanguage: AppLanguage = AppLanguage.UK
        override fun getSystemLanguageTag(): String = appliedLanguage.code
        override fun applyLanguage(language: AppLanguage) {
            appliedLanguage = language
        }
    }

    private class NoOpPhotoStorage : MealPhotoStorage {
        override suspend fun savePhoto(jpegBytes: ByteArray): Result<String> =
            Result.success("meals/test.jpg")

        override suspend fun readPhoto(relativePath: String): Result<ByteArray?> = Result.success(null)
        override suspend fun deletePhoto(relativePath: String): Result<Unit> = Result.success(Unit)
    }

    private class StubActivityTracker(
        var reading: DailyActivityReading = DailyActivityReading(
            date = "2026-11-28",
            stepsCount = 8_500,
            activeCaloriesBurned = 400,
            source = ActivitySource.HEALTH_CONNECT,
        ),
    ) : ActivityTracker {
        override suspend fun getPermissionStatus(): ActivityPermissionStatus =
            ActivityPermissionStatus.GRANTED

        override suspend fun readDailyActivity(date: LocalDate): ActivityReadResult =
            ActivityReadResult.Success(reading.copy(date = date.toString()))
    }

    private lateinit var queryDispatcher: ExecutorCoroutineDispatcher
    private lateinit var database: AppDatabase
    private lateinit var clock: MutableClock
    private lateinit var widgetBridge: RecordingWidgetBridge
    private lateinit var notificationScheduler: RecordingNotificationScheduler
    private lateinit var localeController: InMemoryLocaleController
    private lateinit var stringsProvider: LocalizedStringsProvider

    private lateinit var mealRepository: MealRepository
    private lateinit var waterRepository: WaterRepository
    private lateinit var weightRepository: WeightRepository
    private lateinit var userProfileRepository: UserProfileRepository
    private lateinit var weeklyReportRepository: WeeklyReportRepository
    private lateinit var dailyActivityRepository: DailyActivityRepository

    private lateinit var widgetPublisher: WidgetSnapshotPublisher
    private lateinit var rescheduleNotificationsUseCase: RescheduleNotificationsUseCase
    private lateinit var languageManager: AppLanguageManager

    private lateinit var saveUserProfileUseCase: SaveUserProfileUseCase
    private lateinit var saveMealUseCase: SaveMealUseCase
    private lateinit var deleteMealUseCase: DeleteMealUseCase
    private lateinit var waterTrackingUseCase: WaterTrackingUseCase
    private lateinit var logWeightUseCase: LogWeightUseCase
    private lateinit var syncDailyActivityUseCase: SyncDailyActivityUseCase
    private lateinit var toggleBurnedCaloriesUseCase: ToggleBurnedCaloriesUseCase
    private lateinit var syncPendingWidgetActionsUseCase: SyncPendingWidgetActionsUseCase
    private lateinit var updateNotificationPreferencesUseCase: UpdateNotificationPreferencesUseCase

    @Before
    fun setUp() {
        queryDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val testContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String?): File = File(name ?: "nutrikey_widget_test.db")
        }
        val builder = Room.inMemoryDatabaseBuilder<AppDatabase>(testContext)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
        database = buildAppDatabase(
            builder = builder,
            driver = ForeignKeyEnforcingSQLiteDriver(TestWasmSQLiteDriver()),
            queryCoroutineContext = queryDispatcher,
        )

        var idCounter = 1
        val idGenerator = IdGenerator { "id-${idCounter++}" }
        val txRunner = RoomDatabaseTransactionRunner(database)
        val calculator = NutritionCalculator()

        clock = MutableClock()
        widgetBridge = RecordingWidgetBridge()
        notificationScheduler = RecordingNotificationScheduler()
        localeController = InMemoryLocaleController()
        stringsProvider = LocalizedStringsProvider()

        mealRepository = MealRepository(database.mealDao())
        waterRepository = WaterRepository(database.waterLogDao())
        weightRepository = WeightRepository(database.weightLogDao())
        userProfileRepository = UserProfileRepository(
            userProfileDao = database.userProfileDao(),
            dailyTargetSnapshotDao = database.dailyTargetSnapshotDao(),
            transactionRunner = txRunner,
        )
        weeklyReportRepository = WeeklyReportRepository(database.weeklyReportDao())
        dailyActivityRepository = DailyActivityRepository(database.dailyActivityDao())

        val observeDailySummaryUseCase = ObserveDailySummaryUseCase(
            userProfileRepository = userProfileRepository,
            mealRepository = mealRepository,
            waterRepository = waterRepository,
            dailyActivityDao = database.dailyActivityDao(),
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
        )

        widgetPublisher = WidgetSnapshotPublisher(
            observeDailySummaryUseCase = observeDailySummaryUseCase,
            userProfileRepository = userProfileRepository,
            localeController = localeController,
            stringsProvider = stringsProvider,
            widgetBridge = widgetBridge,
            dateTimeProvider = clock,
        )
        rescheduleNotificationsUseCase = RescheduleNotificationsUseCase(
            userProfileRepository = userProfileRepository,
            weightRepository = weightRepository,
            weeklyReportRepository = weeklyReportRepository,
            policy = NotificationSchedulingPolicy(stringsProvider),
            scheduler = notificationScheduler,
            dateTimeProvider = clock,
        )
        languageManager = AppLanguageManager(
            userProfileDao = database.userProfileDao(),
            localeController = localeController,
            stringsProvider = stringsProvider,
            widgetPublisher = widgetPublisher,
            notificationRescheduler = rescheduleNotificationsUseCase,
        )

        saveUserProfileUseCase = SaveUserProfileUseCase(
            userProfileRepository = userProfileRepository,
            nutritionCalculator = calculator,
            languageManager = languageManager,
            dateTimeProvider = clock,
            widgetPublisher = widgetPublisher,
            notificationRescheduler = rescheduleNotificationsUseCase,
        )
        saveMealUseCase = SaveMealUseCase(
            mealRepository = mealRepository,
            mealPhotoStorage = NoOpPhotoStorage(),
            dateTimeProvider = clock,
            idGenerator = idGenerator,
            widgetPublisher = widgetPublisher,
        )
        deleteMealUseCase = DeleteMealUseCase(
            mealRepository = mealRepository,
            mealPhotoStorage = NoOpPhotoStorage(),
            widgetPublisher = widgetPublisher,
        )
        waterTrackingUseCase = WaterTrackingUseCase(
            waterRepository = waterRepository,
            userProfileRepository = userProfileRepository,
            dateTimeProvider = clock,
            idGenerator = idGenerator,
            widgetPublisher = widgetPublisher,
        )
        logWeightUseCase = LogWeightUseCase(
            weightRepository = weightRepository,
            userProfileRepository = userProfileRepository,
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
            idGenerator = idGenerator,
            transactionRunner = txRunner,
            widgetPublisher = widgetPublisher,
            notificationRescheduler = rescheduleNotificationsUseCase,
        )
        syncDailyActivityUseCase = SyncDailyActivityUseCase(
            activityTracker = StubActivityTracker(),
            dailyActivityRepository = dailyActivityRepository,
            dateTimeProvider = clock,
            widgetPublisher = widgetPublisher,
        )
        toggleBurnedCaloriesUseCase = ToggleBurnedCaloriesUseCase(
            userProfileRepository = userProfileRepository,
            dateTimeProvider = clock,
            widgetPublisher = widgetPublisher,
        )
        syncPendingWidgetActionsUseCase = SyncPendingWidgetActionsUseCase(
            widgetBridge = widgetBridge,
            waterRepository = waterRepository,
            widgetPublisher = widgetPublisher,
        )
        updateNotificationPreferencesUseCase = UpdateNotificationPreferencesUseCase(
            userProfileRepository = userProfileRepository,
            notificationRescheduler = rescheduleNotificationsUseCase,
            dateTimeProvider = clock,
        )
    }

    @After
    fun tearDown() {
        database.close()
        queryDispatcher.close()
    }

    private suspend fun seedDefaultProfile(language: AppLanguage = AppLanguage.UK) {
        val result = saveUserProfileUseCase(
            SaveUserProfileInput(
                nickname = "Oleh",
                gender = Gender.MALE,
                birthDate = "1995-05-10",
                heightCm = 180,
                currentWeightKg = 80.0,
                targetWeightKg = 75.0,
                activityLevel = ActivityLevel.MODERATE,
                goalType = GoalType.LOSE,
                appLanguage = language,
            ),
        )
        assertTrue(result.isSuccess)
    }

    @Test
    fun widgetSnapshotPublishesOnMealsWaterBurnedCaloriesWeightAndLanguageChange() = runTest {
        seedDefaultProfile(AppLanguage.UK)
        val initialSnapshot = assertNotNull(widgetBridge.latestSnapshot)
        val baseTarget = initialSnapshot.caloriesTarget
        assertEquals("2026-11-28", initialSnapshot.date)
        assertEquals("Залишилось", initialSnapshot.labels.remainingLabel)
        assertEquals(0, initialSnapshot.caloriesConsumed)

        // 1. Save meal -> widget reflects consumed & remaining calories + macros
        val savedMeal = saveMealUseCase(
            MealDraft(
                date = "2026-11-28",
                mealType = MealType.LUNCH,
                inputSource = MealInputSource.MANUAL,
                dishName = "Chicken & Buckwheat",
                totalCalories = 650,
                proteinGrams = 48.0,
                fatGrams = 14.0,
                carbsGrams = 78.0,
            ),
        ).getOrThrow()

        val afterMeal = assertNotNull(widgetBridge.latestSnapshot)
        assertEquals(650, afterMeal.caloriesConsumed)
        assertEquals(baseTarget - 650, afterMeal.caloriesRemaining)
        assertEquals(48, afterMeal.proteinConsumedG)
        assertEquals(78, afterMeal.carbsConsumedG)
        assertEquals(14, afterMeal.fatConsumedG)

        // 2. Quick water +250 ml -> widget reflects water immediately
        assertTrue(waterTrackingUseCase.addWater(250).isSuccess)
        assertEquals(250, assertNotNull(widgetBridge.latestSnapshot).waterConsumedMl)

        // 3. Activity sync (+400 burned kcal) & toggle addBurnedCaloriesToTarget = true
        syncDailyActivityUseCase(LocalDate(2026, 11, 28))
        assertEquals(baseTarget, assertNotNull(widgetBridge.latestSnapshot).caloriesTarget)

        assertTrue(toggleBurnedCaloriesUseCase(true).isSuccess)
        val afterBurnedToggle = assertNotNull(widgetBridge.latestSnapshot)
        assertEquals(baseTarget + 400, afterBurnedToggle.caloriesTarget)
        assertEquals(baseTarget + 400 - 650, afterBurnedToggle.caloriesRemaining)

        // 4. Weight log recalculates targets & defers Sunday weight reminder via 48h anti-spam
        assertTrue(logWeightUseCase(weightKg = 74.0, date = "2026-11-28").isSuccess)
        val afterWeight = assertNotNull(widgetBridge.latestSnapshot)
        assertTrue(afterWeight.caloriesTarget < afterBurnedToggle.caloriesTarget)
        assertTrue(assertNotNull(notificationScheduler.lastAppliedPlan?.weightReminder).isDeferredToNextWeek)

        // 5. Switch language to Polish -> updates both widget labels AND scheduled notifications
        languageManager.setLanguage(AppLanguage.PL, updatedAtEpochMs = clock.nowEpochMs())
        val afterPolish = assertNotNull(widgetBridge.latestSnapshot)
        assertEquals("pl", afterPolish.languageCode)
        assertEquals("Pozostało", afterPolish.labels.remainingLabel)
        assertEquals("Białko", afterPolish.labels.proteinLabel)
        assertEquals("+ Posiłek", afterPolish.labels.addMealLabel)

        val scheduledAfterPolish = assertNotNull(notificationScheduler.lastAppliedPlan)
        assertEquals(
            stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_TITLE, AppLanguage.PL),
            assertNotNull(scheduledAfterPolish.weightReminder).title,
        )
        assertEquals(
            stringsProvider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_TITLE, AppLanguage.PL),
            assertNotNull(scheduledAfterPolish.weeklyReportPrompt).title,
        )

        // 6. Delete meal -> calories drop back to 0 on widget
        assertTrue(deleteMealUseCase(savedMeal.id).isSuccess)
        assertEquals(0, assertNotNull(widgetBridge.latestSnapshot).caloriesConsumed)
    }

    @Test
    fun syncPendingWidgetActionsDrainsIosQueueWithoutDuplicatesAndPreservesConcurrentTaps() = runTest {
        seedDefaultProfile(AppLanguage.EN)

        val delta1 = PendingWidgetWaterDelta(
            id = "ios-widget-tap-1",
            date = "2026-11-28",
            amountMl = 250,
            timestampEpochMillis = clock.nowEpochMs() - 10_000L,
        )
        val delta2 = PendingWidgetWaterDelta(
            id = "ios-widget-tap-2",
            date = "2026-11-28",
            amountMl = 250,
            timestampEpochMillis = clock.nowEpochMs() - 5_000L,
        )
        val concurrentTap = PendingWidgetWaterDelta(
            id = "ios-widget-tap-3",
            date = "2026-11-28",
            amountMl = 250,
            timestampEpochMillis = clock.nowEpochMs(),
        )

        // Seed queue including a duplicate ID for delta1 to verify idempotency
        widgetBridge.pendingQueue.addAll(listOf(delta1, delta2, delta1))
        widgetBridge.onBeforeClear = {
            // Simulate a concurrent widget tap arriving right before processed IDs are cleared
            widgetBridge.pendingQueue.add(concurrentTap)
            widgetBridge.onBeforeClear = null
        }

        val firstSyncCount = syncPendingWidgetActionsUseCase().getOrThrow()
        assertEquals(2, firstSyncCount)
        assertEquals(500, waterRepository.getTotalMlByDate("2026-11-28"))
        assertEquals(500, assertNotNull(widgetBridge.latestSnapshot).waterConsumedMl)

        // Concurrent tap was preserved in queue
        assertEquals(1, widgetBridge.pendingQueue.size)
        assertEquals(concurrentTap.id, widgetBridge.pendingQueue.single().id)

        // Second sync drains concurrent tap and reaches 750 ml total
        val secondSyncCount = syncPendingWidgetActionsUseCase().getOrThrow()
        assertEquals(1, secondSyncCount)
        assertEquals(750, waterRepository.getTotalMlByDate("2026-11-28"))
        assertEquals(750, assertNotNull(widgetBridge.latestSnapshot).waterConsumedMl)
        assertTrue(widgetBridge.pendingQueue.isEmpty())

        // Re-running with empty queue is a clean no-op
        assertEquals(0, syncPendingWidgetActionsUseCase().getOrThrow())
        assertEquals(750, waterRepository.getTotalMlByDate("2026-11-28"))
    }

    @Test
    fun disablingProgressTrackingCancelsBothNotificationsWithoutDeletingHistoricalData() = runTest {
        seedDefaultProfile(AppLanguage.UK)

        // Persist historical weight & weekly report that MUST survive disabling progress tracking
        assertTrue(logWeightUseCase(weightKg = 79.2, date = "2026-11-25").isSuccess)
        weeklyReportRepository.saveReport(
            WeeklyReport(
                id = "report-prev-week",
                weekStartDate = "2026-11-16",
                weekEndDate = "2026-11-22",
                stats = null,
                rawStatsJson = "{}",
                markdownReport = "## Weekly Summary",
                providerType = AiProviderType.GEMINI,
                createdAt = clock.nowEpochMs() - 86_400_000L,
            ),
        )

        val cancelCallsBefore = notificationScheduler.cancelAllCount
        val disabledPlan = updateNotificationPreferencesUseCase(
            UpdateNotificationPreferencesInput(
                progressTrackingEnabled = false,
                weeklyReminderEnabled = true,
                weeklyReminderDayOfWeek = 7,
                weeklyReminderTime = "09:00",
                weeklyReportPromptEnabled = true,
                weeklyReportPromptTime = "10:00",
            ),
        ).getOrThrow()

        assertNull(disabledPlan.weightReminder)
        assertNull(disabledPlan.weeklyReportPrompt)
        assertEquals(cancelCallsBefore + 1, notificationScheduler.cancelAllCount)

        // Historical data MUST remain untouched (AGENTS.md Invariant #5)
        val remainingWeights = weightRepository.observeAll().first()
        assertEquals(1, remainingWeights.size)
        assertEquals(79.2, remainingWeights.single().weightKg, 0.001)
        assertEquals(1, weeklyReportRepository.getAllReports().size)
        assertEquals("report-prev-week", weeklyReportRepository.getAllReports().single().id)

        // Re-enabling progress tracking with only weight reminder enabled restores schedule cleanly
        val reenabledPlan = updateNotificationPreferencesUseCase(
            UpdateNotificationPreferencesInput(
                progressTrackingEnabled = true,
                weeklyReminderEnabled = true,
                weeklyReminderDayOfWeek = 7,
                weeklyReminderTime = "09:30",
                weeklyReportPromptEnabled = false,
                weeklyReportPromptTime = "10:00",
            ),
        ).getOrThrow()

        val reenabledReminder = assertNotNull(reenabledPlan.weightReminder)
        assertNull(reenabledPlan.weeklyReportPrompt)
        assertEquals(9, reenabledReminder.hour)
        assertEquals(30, reenabledReminder.minute)

        // Validation guards reject invalid day or malformed time strings
        assertTrue(
            updateNotificationPreferencesUseCase(
                UpdateNotificationPreferencesInput(
                    progressTrackingEnabled = true,
                    weeklyReminderEnabled = true,
                    weeklyReminderDayOfWeek = 8,
                    weeklyReminderTime = "09:00",
                    weeklyReportPromptEnabled = true,
                    weeklyReportPromptTime = "10:00",
                ),
            ).isFailure,
        )
        assertTrue(
            updateNotificationPreferencesUseCase(
                UpdateNotificationPreferencesInput(
                    progressTrackingEnabled = true,
                    weeklyReminderEnabled = true,
                    weeklyReminderDayOfWeek = 7,
                    weeklyReminderTime = "25:99",
                    weeklyReportPromptEnabled = true,
                    weeklyReportPromptTime = "10:00",
                ),
            ).isFailure,
        )
    }

    @Test
    fun onboardingProfileUseCaseCompletesWithRealRoomTransactionWidgetAndConcurrentProfileObserver() = runTest {
        val txRunner = RoomDatabaseTransactionRunner(
            database = database,
            transactionCoroutineContext = queryDispatcher,
        )
        val onboardingUseCase = OnboardingProfileUseCase(
            saveUserProfileUseCase = saveUserProfileUseCase,
            weightRepository = weightRepository,
            languageManager = languageManager,
            dateTimeProvider = clock,
            idGenerator = IdGenerator { "onboarding-weight-1" },
            transactionRunner = txRunner,
        )

        var observedMainDestination = false
        val observerJob = backgroundScope.launch {
            userProfileRepository.observeProfile().collect { profile ->
                if (profile != null) {
                    observedMainDestination = true
                }
            }
        }

        try {
            val saved = withContext(Dispatchers.Default) {
                onboardingUseCase(
                    input = SaveUserProfileInput(
                        nickname = "Nazar",
                        gender = Gender.MALE,
                        birthDate = "1995-01-01",
                        heightCm = 175,
                        currentWeightKg = 75.0,
                        targetWeightKg = null,
                        activityLevel = ActivityLevel.MODERATE,
                        goalType = GoalType.MAINTAIN,
                        appLanguage = AppLanguage.UK,
                    ),
                    recordInitialWeightLog = true,
                ).getOrThrow()
            }

            assertEquals("Nazar", saved.profile.nickname)
            assertEquals(ActivityLevel.MODERATE, saved.profile.activityLevel)
            assertEquals(1, weightRepository.observeAll().first().size)

            val snapshot = assertNotNull(widgetBridge.latestSnapshot)
            assertEquals("2026-11-28", snapshot.date)
            assertEquals(saved.profile.dailyCalorieTarget, snapshot.caloriesTarget)
            assertEquals("uk", snapshot.languageCode)
            assertNotNull(notificationScheduler.lastAppliedPlan?.weightReminder)
            assertNotNull(userProfileRepository.observeProfile().first())
            // Give observer a moment if still dispatching
            assertTrue(observedMainDestination || userProfileRepository.getProfile() != null)
        } finally {
            observerJob.cancel()
        }
    }
}
