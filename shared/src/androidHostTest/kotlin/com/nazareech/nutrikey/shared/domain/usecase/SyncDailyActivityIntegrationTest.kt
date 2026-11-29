package com.nazareech.nutrikey.shared.domain.usecase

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
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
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
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.ActivityLevel
import com.nazareech.nutrikey.shared.domain.model.ActivitySyncResult
import com.nazareech.nutrikey.shared.domain.model.ActivitySyncSkipReason
import com.nazareech.nutrikey.shared.domain.model.Gender
import com.nazareech.nutrikey.shared.domain.model.GoalType
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors

class SyncDailyActivityIntegrationTest {

    private class MutableClock(
        var today: LocalDate = LocalDate(2026, 11, 28),
        var epochMs: Long = 1_795_870_000_000L,
    ) : DateTimeProvider {
        override fun nowEpochMs(): Long = epochMs
        override fun todayLocalDate(): LocalDate = today
    }

    private class ScriptedActivityTracker(
        var permissionStatus: ActivityPermissionStatus = ActivityPermissionStatus.GRANTED,
        var nextResult: ActivityReadResult = ActivityReadResult.Unavailable,
    ) : ActivityTracker {
        override suspend fun getPermissionStatus(): ActivityPermissionStatus = permissionStatus
        override suspend fun readDailyActivity(date: LocalDate): ActivityReadResult = nextResult
    }

    private class StubLocaleController : PlatformLocaleController {
        override fun getSystemLanguageTag(): String = "uk-UA"
        override fun applyLanguage(language: AppLanguage) = Unit
    }

    private lateinit var queryDispatcher: ExecutorCoroutineDispatcher
    private lateinit var database: AppDatabase
    private lateinit var clock: MutableClock
    private lateinit var tracker: ScriptedActivityTracker

    private lateinit var userProfileRepository: UserProfileRepository
    private lateinit var dailyActivityRepository: DailyActivityRepository
    private lateinit var onboardingProfileUseCase: OnboardingProfileUseCase
    private lateinit var observeDailySummaryUseCase: ObserveDailySummaryUseCase
    private lateinit var syncDailyActivityUseCase: SyncDailyActivityUseCase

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
        tracker = ScriptedActivityTracker()
        val txRunner = RoomDatabaseTransactionRunner(database)
        val calculator = NutritionCalculator()
        val languageManager = AppLanguageManager(database.userProfileDao(), StubLocaleController())

        userProfileRepository = UserProfileRepository(
            userProfileDao = database.userProfileDao(),
            dailyTargetSnapshotDao = database.dailyTargetSnapshotDao(),
            transactionRunner = txRunner,
        )
        dailyActivityRepository = DailyActivityRepository(database.dailyActivityDao())

        val saveProfileUseCase = SaveUserProfileUseCase(
            userProfileRepository = userProfileRepository,
            nutritionCalculator = calculator,
            languageManager = languageManager,
            dateTimeProvider = clock,
        )
        var seq = 0
        onboardingProfileUseCase = OnboardingProfileUseCase(
            saveUserProfileUseCase = saveProfileUseCase,
            weightRepository = WeightRepository(database.weightLogDao()),
            languageManager = languageManager,
            dateTimeProvider = clock,
            idGenerator = IdGenerator { "act-id-${++seq}" },
            transactionRunner = txRunner,
        )
        observeDailySummaryUseCase = ObserveDailySummaryUseCase(
            userProfileRepository = userProfileRepository,
            mealRepository = MealRepository(database.mealDao()),
            waterRepository = WaterRepository(database.waterLogDao()),
            dailyActivityDao = database.dailyActivityDao(),
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
        )
        syncDailyActivityUseCase = SyncDailyActivityUseCase(
            activityTracker = tracker,
            dailyActivityRepository = dailyActivityRepository,
            dateTimeProvider = clock,
        )
    }

    @After
    fun tearDown() {
        database.close()
        queryDispatcher.close()
    }

    @Test
    fun syncUpdatesRoomAndObserveDailySummaryWithBurnedCaloriesToggleOffAndOn() = runTest {
        val onboarded = onboardingProfileUseCase(
            SaveUserProfileInput(
                nickname = "Nazar",
                gender = Gender.MALE,
                birthDate = "1996-05-14",
                heightCm = 182,
                currentWeightKg = 80.0,
                activityLevel = ActivityLevel.MODERATE,
                goalType = GoalType.LOSE,
                appLanguage = AppLanguage.UK,
            ),
        ).getOrThrow()
        val baseTarget = onboarded.targets.dailyCalorieTarget

        val liveSummary = MutableStateFlow<com.nazareech.nutrikey.shared.domain.model.DailyNutritionSummary?>(null)
        val job = launch(Dispatchers.Default) {
            observeDailySummaryUseCase("2026-11-28").collect { liveSummary.value = it }
        }
        try {
            withContext(Dispatchers.Default) {
                withTimeout(5_000L) {
                    liveSummary.first { it != null && it.hasProfile }
                }

                // 1. Sync Health Connect activity while addBurnedCaloriesToTarget == false.
                tracker.nextResult = ActivityReadResult.Success(
                    DailyActivityReading(
                        date = "2026-11-28",
                        stepsCount = 9_200,
                        activeCaloriesBurned = 380,
                        source = ActivitySource.HEALTH_CONNECT,
                    ),
                )
                val syncResult = syncDailyActivityUseCase(LocalDate(2026, 11, 28))
                assertTrue(syncResult is ActivitySyncResult.Synced)

                val summaryOff = withTimeout(5_000L) {
                    liveSummary.first { it != null && it.stepsCount == 9_200 }
                }!!
                assertEquals(380, summaryOff.activeCaloriesBurned)
                assertEquals(baseTarget, summaryOff.effectiveCalorieTarget)

                // 2. Enable addBurnedCaloriesToTarget -> effectiveCalorieTarget increases by +380 kcal.
                userProfileRepository.updateAddBurnedCaloriesToTarget(
                    enabled = true,
                    updatedAtEpochMs = clock.epochMs + 1_000L,
                )
                val summaryOn = withTimeout(5_000L) {
                    liveSummary.first { it != null && it.addBurnedCaloriesToTarget }
                }!!
                assertEquals(baseTarget + 380, summaryOn.effectiveCalorieTarget)

                // 3. Subsequent Health Connect sync with higher values propagates immediately.
                clock.epochMs += 60_000L
                tracker.nextResult = ActivityReadResult.Success(
                    DailyActivityReading(
                        date = "2026-11-28",
                        stepsCount = 11_450,
                        activeCaloriesBurned = 460,
                        source = ActivitySource.HEALTH_CONNECT,
                    ),
                )
                assertTrue(syncDailyActivityUseCase(LocalDate(2026, 11, 28)) is ActivitySyncResult.Synced)

                val summaryUpdated = withTimeout(5_000L) {
                    liveSummary.first { it != null && it.stepsCount == 11_450 }
                }!!
                assertEquals(460, summaryUpdated.activeCaloriesBurned)
                assertEquals(baseTarget + 460, summaryUpdated.effectiveCalorieTarget)
            }
        } finally {
            job.cancel()
        }
    }

    @Test
    fun preservesValidActivityOnPermissionDeniedUnavailableOrTransientError() = runTest {
        val date = LocalDate(2026, 11, 28)

        // When no row exists yet and permission is missing -> returns PermissionRequired and writes nothing.
        tracker.nextResult = ActivityReadResult.PermissionRequired
        assertEquals(ActivitySyncResult.PermissionRequired, syncDailyActivityUseCase(date))
        assertNull(dailyActivityRepository.getByDate("2026-11-28"))

        // Seed valid Health Connect activity.
        tracker.nextResult = ActivityReadResult.Success(
            DailyActivityReading("2026-11-28", 8_400, 320, ActivitySource.HEALTH_CONNECT),
        )
        assertTrue(syncDailyActivityUseCase(date) is ActivitySyncResult.Synced)

        // Temporary permission revocation must NOT overwrite valid row with zeros.
        tracker.nextResult = ActivityReadResult.PermissionRequired
        val permResult = syncDailyActivityUseCase(date)
        assertTrue(permResult is ActivitySyncResult.PreservedExisting)
        assertEquals(
            ActivitySyncSkipReason.PERMISSION_REQUIRED,
            (permResult as ActivitySyncResult.PreservedExisting).reason,
        )
        assertEquals(8_400, dailyActivityRepository.getByDate("2026-11-28")?.stepsCount)
        assertEquals(320, dailyActivityRepository.getByDate("2026-11-28")?.activeCaloriesBurned)

        // Temporary unavailability preserves row.
        tracker.nextResult = ActivityReadResult.Unavailable
        val unavailableResult = syncDailyActivityUseCase(date)
        assertTrue(unavailableResult is ActivitySyncResult.PreservedExisting)
        assertEquals(
            ActivitySyncSkipReason.TRACKER_UNAVAILABLE,
            (unavailableResult as ActivitySyncResult.PreservedExisting).reason,
        )

        // Transient error preserves row.
        tracker.nextResult = ActivityReadResult.Error("IPC connection dropped")
        val errorResult = syncDailyActivityUseCase(date)
        assertTrue(errorResult is ActivitySyncResult.Failed)
        assertEquals(8_400, (errorResult as ActivitySyncResult.Failed).preservedExisting?.stepsCount)
        assertEquals(8_400, dailyActivityRepository.getByDate("2026-11-28")?.stepsCount)
    }

    @Test
    fun preventsSourceDowngradeFromHealthAggregatorToSensorButAllowsUpgrade() = runTest {
        val date = LocalDate(2026, 11, 28)

        // Start with hardware DEVICE_SENSOR reading.
        tracker.nextResult = ActivityReadResult.Success(
            DailyActivityReading("2026-11-28", 2_500, 0, ActivitySource.DEVICE_SENSOR),
        )
        assertTrue(syncDailyActivityUseCase(date) is ActivitySyncResult.Synced)

        // Transient lower sensor reading (0 steps) must not roll back existing sensor steps.
        tracker.nextResult = ActivityReadResult.Success(
            DailyActivityReading("2026-11-28", 0, 0, ActivitySource.DEVICE_SENSOR),
        )
        val sensorGlitch = syncDailyActivityUseCase(date)
        assertTrue(sensorGlitch is ActivitySyncResult.PreservedExisting)
        assertEquals(2_500, dailyActivityRepository.getByDate("2026-11-28")?.stepsCount)

        // Upgrading from DEVICE_SENSOR to HEALTH_CONNECT succeeds cleanly.
        tracker.nextResult = ActivityReadResult.Success(
            DailyActivityReading("2026-11-28", 6_800, 290, ActivitySource.HEALTH_CONNECT),
        )
        assertTrue(syncDailyActivityUseCase(date) is ActivitySyncResult.Synced)
        assertEquals(ActivitySource.HEALTH_CONNECT, dailyActivityRepository.getByDate("2026-11-28")?.source)

        // Downgrading from HEALTH_CONNECT back to DEVICE_SENSOR (even with 0 or phone-only steps) is blocked.
        tracker.nextResult = ActivityReadResult.Success(
            DailyActivityReading("2026-11-28", 0, 0, ActivitySource.DEVICE_SENSOR),
        )
        val downgradeZero = syncDailyActivityUseCase(date)
        assertTrue(downgradeZero is ActivitySyncResult.PreservedExisting)
        assertEquals(
            ActivitySyncSkipReason.SOURCE_DOWNGRADE_PREVENTED,
            (downgradeZero as ActivitySyncResult.PreservedExisting).reason,
        )

        tracker.nextResult = ActivityReadResult.Success(
            DailyActivityReading("2026-11-28", 7_100, 0, ActivitySource.DEVICE_SENSOR),
        )
        val downgradeSensor = syncDailyActivityUseCase(date)
        assertTrue(downgradeSensor is ActivitySyncResult.PreservedExisting)
        assertEquals(
            ActivitySyncSkipReason.SOURCE_DOWNGRADE_PREVENTED,
            (downgradeSensor as ActivitySyncResult.PreservedExisting).reason,
        )

        val preserved = requireNotNull(dailyActivityRepository.getByDate("2026-11-28"))
        assertEquals(ActivitySource.HEALTH_CONNECT, preserved.source)
        assertEquals(6_800, preserved.stepsCount)
        assertEquals(290, preserved.activeCaloriesBurned)
    }
}
