package com.nazareech.nutrikey.shared.presentation

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.crypto.SecretSlot
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.core.fitness.ActivityPermissionStatus
import com.nazareech.nutrikey.shared.core.fitness.ActivityReadResult
import com.nazareech.nutrikey.shared.core.fitness.ActivitySource
import com.nazareech.nutrikey.shared.core.fitness.DailyActivityReading
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.localization.LocalizedStringsProvider
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulePlan
import com.nazareech.nutrikey.shared.core.notifications.NotificationSchedulingPolicy
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.backup.JsonBackupManager
import com.nazareech.nutrikey.shared.data.local.entity.DailyTargetSnapshotEntity
import com.nazareech.nutrikey.shared.data.local.room.DatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.DirectDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.remote.ai.AiError
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeProduct
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.data.repository.BarcodeProductRepository
import com.nazareech.nutrikey.shared.data.repository.DailyActivityRepository
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WaterRepository
import com.nazareech.nutrikey.shared.data.repository.WeeklyReportRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.data.widget.PendingWidgetWaterDelta
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.WidgetDailySnapshot
import com.nazareech.nutrikey.shared.data.widget.WidgetSnapshotPublisher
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
import com.nazareech.nutrikey.shared.domain.usecase.AnalyzeMealPhotoUseCase
import com.nazareech.nutrikey.shared.domain.usecase.AnalyzeMealTextUseCase
import com.nazareech.nutrikey.shared.domain.usecase.DeleteMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LogWeightUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LookupBarcodeMealDraftUseCase
import com.nazareech.nutrikey.shared.domain.usecase.ObserveDailySummaryUseCase
import com.nazareech.nutrikey.shared.domain.usecase.OnboardingProfileUseCase
import com.nazareech.nutrikey.shared.domain.usecase.RescheduleNotificationsUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveUserProfileUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SyncDailyActivityUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SyncPendingWidgetActionsUseCase
import com.nazareech.nutrikey.shared.domain.usecase.ToggleBurnedCaloriesUseCase
import com.nazareech.nutrikey.shared.domain.usecase.UpdateNotificationPreferencesUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WaterTrackingUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WeightTrackingUseCase
import com.nazareech.nutrikey.shared.presentation.addmeal.AddMealStep
import com.nazareech.nutrikey.shared.presentation.addmeal.AddMealViewModel
import com.nazareech.nutrikey.shared.presentation.common.PresentationAiError
import com.nazareech.nutrikey.shared.presentation.dashboard.DashboardViewModel
import com.nazareech.nutrikey.shared.presentation.launch.AppLaunchDestination
import com.nazareech.nutrikey.shared.presentation.launch.AppLaunchViewModel
import com.nazareech.nutrikey.shared.presentation.navigation.AddMealLaunchMode
import com.nazareech.nutrikey.shared.presentation.navigation.AppDeepLink
import com.nazareech.nutrikey.shared.presentation.onboarding.OnboardingViewModel
import com.nazareech.nutrikey.shared.presentation.profile.EditProfileViewModel
import com.nazareech.nutrikey.shared.presentation.progress.ProgressViewModel
import com.nazareech.nutrikey.shared.presentation.settings.BackupActionState
import com.nazareech.nutrikey.shared.presentation.settings.ConnectionTestState
import com.nazareech.nutrikey.shared.presentation.settings.SettingsViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SharedViewModelsTest {

    private class TestFixture {
        val clock = FakeDateTimeProvider()
        val localeController = FakeLocaleController(AppLanguage.EN)
        val stringsProvider = LocalizedStringsProvider()
        val secureStorage = FakeSecureKeyStorage()
        val widgetBridge = FakeWidgetBridge()
        val notificationScheduler = FakeNotificationScheduler()
        val activityTracker = FakeActivityTracker()
        val photoStorage = FakeMealPhotoStorage()
        val imageCompressor = FakeImageCompressor()
        val barcodeRemote = FakeBarcodeRemoteDataSource()

        val userProfileDao = InMemoryUserProfileDao()
        val snapshotDao = InMemoryDailyTargetSnapshotDao()
        val mealDao = InMemoryMealDao()
        val waterDao = InMemoryWaterLogDao()
        val weightDao = InMemoryWeightLogDao()
        val activityDao = InMemoryDailyActivityDao()
        val reportDao = InMemoryWeeklyReportDao()
        val providerConfigDao = InMemoryAiProviderConfigDao()
        val barcodeCacheDao = InMemoryBarcodeProductCacheDao()
        val chatDao = InMemoryChatMessageDao()
        val friendDao = InMemoryFriendDao()

        private var nextSeq = 1
        val idGenerator = IdGenerator { "id-${nextSeq++}" }
        val calculator = NutritionCalculator()

        val fakeProviders = AiProviderType.entries.associateWith { FakeAiProvider(it) }
        val aiProviderRepository = AiProviderRepository(
            configDao = providerConfigDao,
            secureKeyStorage = secureStorage,
            providerRegistry = AiProviderRegistry(fakeProviders),
        )
        val userProfileRepository = UserProfileRepository(userProfileDao, snapshotDao, DirectDatabaseTransactionRunner)
        val mealRepository = MealRepository(mealDao)
        val waterRepository = WaterRepository(waterDao)
        val weightRepository = WeightRepository(weightDao)
        val dailyActivityRepository = DailyActivityRepository(activityDao)
        val weeklyReportRepository = WeeklyReportRepository(reportDao)

        val observeDailySummary = ObserveDailySummaryUseCase(
            userProfileRepository = userProfileRepository,
            mealRepository = mealRepository,
            waterRepository = waterRepository,
            dailyActivityDao = activityDao,
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
        )
        val widgetPublisher = WidgetSnapshotPublisher(
            observeDailySummaryUseCase = observeDailySummary,
            userProfileRepository = userProfileRepository,
            localeController = localeController,
            stringsProvider = stringsProvider,
            widgetBridge = widgetBridge,
            dateTimeProvider = clock,
        )
        val rescheduleNotifications = RescheduleNotificationsUseCase(
            userProfileRepository = userProfileRepository,
            weightRepository = weightRepository,
            weeklyReportRepository = weeklyReportRepository,
            policy = NotificationSchedulingPolicy(stringsProvider),
            scheduler = notificationScheduler,
            dateTimeProvider = clock,
        )
        val languageManager = AppLanguageManager(
            userProfileDao = userProfileDao,
            localeController = localeController,
            stringsProvider = stringsProvider,
            widgetPublisher = widgetPublisher,
            notificationRescheduler = rescheduleNotifications,
        )
        val barcodeRepository = BarcodeProductRepository(
            cacheDao = barcodeCacheDao,
            remoteDataSource = barcodeRemote,
            languageManager = languageManager,
            clockEpochMs = { clock.nowEpochMs() },
        )

        val saveUserProfile = SaveUserProfileUseCase(
            userProfileRepository = userProfileRepository,
            nutritionCalculator = calculator,
            languageManager = languageManager,
            dateTimeProvider = clock,
            widgetPublisher = widgetPublisher,
            notificationRescheduler = rescheduleNotifications,
        )
        val onboardingProfile = OnboardingProfileUseCase(
            saveUserProfileUseCase = saveUserProfile,
            weightRepository = weightRepository,
            languageManager = languageManager,
            dateTimeProvider = clock,
            idGenerator = idGenerator,
            transactionRunner = DirectDatabaseTransactionRunner,
        )
        val saveMeal = SaveMealUseCase(mealRepository, photoStorage, clock, idGenerator, widgetPublisher)
        val deleteMeal = DeleteMealUseCase(mealRepository, photoStorage, widgetPublisher)
        val waterTracking = WaterTrackingUseCase(waterRepository, userProfileRepository, clock, idGenerator, widgetPublisher)
        val logWeight = LogWeightUseCase(
            weightRepository = weightRepository,
            userProfileRepository = userProfileRepository,
            nutritionCalculator = calculator,
            dateTimeProvider = clock,
            idGenerator = idGenerator,
            transactionRunner = DirectDatabaseTransactionRunner,
            widgetPublisher = widgetPublisher,
            notificationRescheduler = rescheduleNotifications,
        )
        val weightTracking = WeightTrackingUseCase(weightRepository, logWeight, clock, rescheduleNotifications)
        val syncActivity = SyncDailyActivityUseCase(activityTracker, dailyActivityRepository, clock, widgetPublisher)
        val toggleBurned = ToggleBurnedCaloriesUseCase(userProfileRepository, clock, widgetPublisher)
        val updateNotifications = UpdateNotificationPreferencesUseCase(userProfileRepository, rescheduleNotifications, clock)
        val syncPendingWidget = SyncPendingWidgetActionsUseCase(widgetBridge, waterRepository, widgetPublisher)
        val backupManager = JsonBackupManager(
            userProfileDao = userProfileDao,
            mealDao = mealDao,
            weightLogDao = weightDao,
            waterLogDao = waterDao,
            dailyActivityDao = activityDao,
            dailyTargetSnapshotDao = snapshotDao,
            chatMessageDao = chatDao,
            weeklyReportDao = reportDao,
            aiProviderConfigDao = providerConfigDao,
            barcodeProductCacheDao = barcodeCacheDao,
            friendDao = friendDao,
            transactionRunner = DirectDatabaseTransactionRunner,
            dateTimeProvider = clock,
            languageManager = languageManager,
            widgetPublisher = widgetPublisher,
            notificationRescheduler = rescheduleNotifications,
        )

        suspend fun seedProfile(language: AppLanguage = AppLanguage.UK) {
            onboardingProfile(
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
            ).getOrThrow()
        }
    }

    @Test
    fun appLaunchRoutesOnboardingToMainDrainsPendingWidgetActionsAndHandlesDeepLinks() = runTest {
        val fx = TestFixture()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        fx.widgetBridge.pendingDeltas += PendingWidgetWaterDelta(
            id = "ios-delta-1",
            date = "2026-11-29",
            amountMl = 250,
            timestampEpochMillis = fx.clock.nowEpochMs(),
        )

        val vm = AppLaunchViewModel(
            userProfileRepository = fx.userProfileRepository,
            languageManager = fx.languageManager,
            syncPendingWidgetActionsUseCase = fx.syncPendingWidget,
            notificationRescheduler = fx.rescheduleNotifications,
            widgetPublisher = fx.widgetPublisher,
            coroutineDispatcher = dispatcher,
        )
        try {
            assertEquals(AppLaunchDestination.ONBOARDING, vm.uiState.value.destination)
            assertEquals(1, vm.uiState.value.syncedWidgetWaterActionsCount)
            assertEquals(250, fx.waterRepository.getTotalMlByDate("2026-11-29"))

            assertTrue(vm.handleDeepLinkUri("nutrikey://add-meal?mode=barcode"))
            assertEquals(AppDeepLink.AddMeal(AddMealLaunchMode.BARCODE), vm.uiState.value.pendingDeepLink)
            vm.consumePendingDeepLink()
            assertNull(vm.uiState.value.pendingDeepLink)

            fx.seedProfile(AppLanguage.UK)
            assertEquals(AppLaunchDestination.MAIN, vm.uiState.value.destination)
            assertEquals(AppLanguage.UK, vm.uiState.value.activeLanguage)
        } finally {
            vm.clear()
        }
    }

    @Test
    fun onboardingViewModelComputesLivePreviewEnforcesDisclaimerAndSavesProfile() = runTest {
        val fx = TestFixture()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val vm = OnboardingViewModel(
            nutritionCalculator = fx.calculator,
            onboardingProfileUseCase = fx.onboardingProfile,
            languageManager = fx.languageManager,
            dateTimeProvider = fx.clock,
            coroutineDispatcher = dispatcher,
        )
        try {
            val initialTarget = assertNotNull(vm.uiState.value.livePreviewTargets).dailyCalorieTarget
            vm.updateNickname("Olena")
            vm.updateGender(Gender.FEMALE)
            vm.updateHeightCm(165)
            vm.updateWeightKg(62.0)
            vm.updateGoalType(GoalType.LOSE)
            vm.updateActivityLevel(ActivityLevel.LIGHT)
            vm.updateLanguage(AppLanguage.UK).join()

            val updatedTarget = assertNotNull(vm.uiState.value.livePreviewTargets).dailyCalorieTarget
            assertTrue(updatedTarget < initialTarget)
            assertFalse(vm.uiState.value.canSubmit)

            // Attempting submit without medical disclaimer must fail
            vm.completeOnboarding().join()
            assertFalse(vm.uiState.value.isCompleted)
            assertNotNull(vm.uiState.value.submissionError)

            vm.setMedicalDisclaimerAccepted(true)
            assertTrue(vm.uiState.value.canSubmit)
            vm.completeOnboarding().join()

            assertTrue(vm.uiState.value.isCompleted)
            assertEquals("Olena", fx.userProfileRepository.getProfile()?.nickname)
            assertEquals(AppLanguage.UK, fx.userProfileRepository.getProfile()?.appLanguage)
            assertEquals(62.0, fx.weightRepository.getLatest()?.weightKg)
        } finally {
            vm.clear()
        }
    }

    @Test
    fun onboardingRunsPostCommitEffectsOutsideTransactionAndSurvivesMidTransitionScopeCancel() = runTest {
        val fx = TestFixture()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)

        var activeTxDepth = 0
        var widgetPublishCalls = 0
        var widgetPublishedInsideTx = false
        var notificationRescheduleCalls = 0
        var notificationRescheduledInsideTx = false

        val trackingTxRunner = object : DatabaseTransactionRunner {
            override suspend fun <T> runInTransaction(block: suspend () -> T): T {
                activeTxDepth++
                return try {
                    block()
                } finally {
                    activeTxDepth--
                }
            }
        }
        val trackingWidgetPublisher = object : TodayWidgetPublisher {
            override suspend fun publishTodaySnapshot(): WidgetDailySnapshot? {
                if (activeTxDepth > 0) widgetPublishedInsideTx = true
                yield()
                widgetPublishCalls++
                return fx.widgetPublisher.publishTodaySnapshot()
            }
        }
        val trackingRescheduler = object : ProgressNotificationRescheduler {
            override suspend fun reschedule(): NotificationSchedulePlan {
                if (activeTxDepth > 0) notificationRescheduledInsideTx = true
                yield()
                notificationRescheduleCalls++
                return fx.rescheduleNotifications.reschedule()
            }
        }

        val profileRepo = UserProfileRepository(
            userProfileDao = fx.userProfileDao,
            dailyTargetSnapshotDao = fx.snapshotDao,
            transactionRunner = trackingTxRunner,
        )
        val saveProfile = SaveUserProfileUseCase(
            userProfileRepository = profileRepo,
            nutritionCalculator = fx.calculator,
            languageManager = fx.languageManager,
            dateTimeProvider = fx.clock,
            widgetPublisher = trackingWidgetPublisher,
            notificationRescheduler = trackingRescheduler,
        )
        val onboardingUseCase = OnboardingProfileUseCase(
            saveUserProfileUseCase = saveProfile,
            weightRepository = fx.weightRepository,
            languageManager = fx.languageManager,
            dateTimeProvider = fx.clock,
            idGenerator = fx.idGenerator,
            transactionRunner = trackingTxRunner,
        )
        val vm = OnboardingViewModel(
            nutritionCalculator = fx.calculator,
            onboardingProfileUseCase = onboardingUseCase,
            languageManager = fx.languageManager,
            dateTimeProvider = fx.clock,
            coroutineDispatcher = dispatcher,
        )

        // Simulate AppLaunchViewModel -> MainAppShell immediately clearing OnboardingViewModel
        // as soon as user_profile is persisted.
        val transitionObserver = backgroundScope.launch(dispatcher) {
            profileRepo.observeProfile().collect { profile ->
                if (profile != null) {
                    vm.clear()
                }
            }
        }

        try {
            vm.updateNickname("Nazar")
            vm.setMedicalDisclaimerAccepted(true)
            vm.completeOnboarding().join()

            assertFalse(widgetPublishedInsideTx, "WidgetSnapshotPublisher must never run inside an open SQLite transaction")
            assertFalse(notificationRescheduledInsideTx, "RescheduleNotificationsUseCase must never run inside an open SQLite transaction")
            assertEquals(1, widgetPublishCalls)
            assertEquals(1, notificationRescheduleCalls)
            assertTrue(vm.uiState.value.isCompleted)
            assertEquals("Nazar", profileRepo.getProfile()?.nickname)
            assertNotNull(fx.weightRepository.getLatest())
        } finally {
            transitionObserver.cancel()
            vm.clear()
        }
    }

    @Test
    fun dashboardViewModelHandlesDateSwitchingWaterUndoMealDeleteAndActivityPermissionBanner() = runTest {
        val fx = TestFixture()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        fx.seedProfile()

        val vm = DashboardViewModel(
            observeDailySummaryUseCase = fx.observeDailySummary,
            mealRepository = fx.mealRepository,
            deleteMealUseCase = fx.deleteMeal,
            waterTrackingUseCase = fx.waterTracking,
            syncDailyActivityUseCase = fx.syncActivity,
            weeklyReportRepository = fx.weeklyReportRepository,
            userProfileRepository = fx.userProfileRepository,
            dateTimeProvider = fx.clock,
            coroutineDispatcher = dispatcher,
        )
        try {
            assertEquals("2026-11-29", vm.uiState.value.selectedDate)
            assertTrue(vm.uiState.value.isToday)

            // Quick water +250 ml and undo
            vm.addQuickWater(250).join()
            assertEquals(250, vm.uiState.value.summary?.waterConsumedMl)
            vm.undoLastWater().join()
            assertEquals(0, vm.uiState.value.summary?.waterConsumedMl)

            // Save meal today and verify reactive list + delete
            val savedMeal = fx.saveMeal(
                MealDraft(
                    date = "2026-11-29",
                    mealType = MealType.LUNCH,
                    inputSource = MealInputSource.MANUAL,
                    dishName = "Pasta",
                    totalCalories = 520,
                    proteinGrams = 18.0,
                    fatGrams = 10.0,
                    carbsGrams = 85.0,
                ),
            ).getOrThrow()
            assertEquals(1, vm.uiState.value.meals.size)
            assertEquals(520, vm.uiState.value.summary?.caloriesConsumed)

            // Switch to previous day -> meals empty, isToday = false
            vm.selectPreviousDay()
            assertEquals("2026-11-28", vm.uiState.value.selectedDate)
            assertFalse(vm.uiState.value.isToday)
            assertTrue(vm.uiState.value.meals.isEmpty())

            // Back to today and delete meal
            vm.selectToday()
            assertEquals(1, vm.uiState.value.meals.size)
            vm.deleteMeal(savedMeal.id).join()
            assertTrue(vm.uiState.value.meals.isEmpty())

            // Activity sync permission banner: PERMISSION_REQUIRED -> banner shown; GRANTED -> hidden
            vm.syncActivity().join()
            assertEquals(ActivityPermissionStatus.PERMISSION_REQUIRED, vm.uiState.value.activityPermissionStatus)
            assertTrue(vm.uiState.value.showActivityPermissionBanner)

            fx.activityTracker.permissionStatus = ActivityPermissionStatus.GRANTED
            fx.activityTracker.nextReadResult = ActivityReadResult.Success(
                DailyActivityReading("2026-11-29", 7_200, 290, ActivitySource.HEALTH_CONNECT),
            )
            vm.syncActivity().join()
            assertFalse(vm.uiState.value.showActivityPermissionBanner)
            assertEquals(7_200, vm.uiState.value.summary?.stepsCount)
        } finally {
            vm.clear()
        }
    }

    @Test
    fun addMealViewModelSupportsAll4ModesPortionScalingWithoutDriftAndVisionNotSupported() = runTest {
        val fx = TestFixture()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        fx.seedProfile()
        fx.aiProviderRepository.saveProviderConfiguration(
            providerType = AiProviderType.GEMINI,
            selectedModel = "gemini-2.5-flash",
            supportsVision = true,
            apiKey = SecretValue("test-gemini-key"),
            activate = true,
        ).getOrThrow()
        fx.barcodeRemote.products["4820000123456"] = BarcodeProduct(
            barcode = "4820000123456",
            productName = "Greek Yogurt",
            brand = "Dairy",
            kcalPer100g = 100,
            proteinPer100g = 10.0,
            fatPer100g = 2.0,
            carbsPer100g = 4.0,
        )

        val vm = AddMealViewModel(
            analyzeMealPhotoUseCase = AnalyzeMealPhotoUseCase(
                imageCompressor = fx.imageCompressor,
                aiProviderRepository = fx.aiProviderRepository,
                languageManager = fx.languageManager,
                dateTimeProvider = fx.clock,
            ),
            analyzeMealTextUseCase = AnalyzeMealTextUseCase(
                aiProviderRepository = fx.aiProviderRepository,
                languageManager = fx.languageManager,
                dateTimeProvider = fx.clock,
            ),
            lookupBarcodeMealDraftUseCase = LookupBarcodeMealDraftUseCase(fx.barcodeRepository, fx.clock),
            barcodeProductRepository = fx.barcodeRepository,
            saveMealUseCase = fx.saveMeal,
            aiProviderRepository = fx.aiProviderRepository,
            dateTimeProvider = fx.clock,
            coroutineDispatcher = dispatcher,
        )
        try {
            // 1. PHOTO_AI mode + non-drifting portion slider 0.5x -> 1.5x -> 1.0x
            vm.analyzePhoto(byteArrayOf(1, 2, 3), commentOverride = "no sauce").join()
            assertEquals(AddMealStep.CONFIRMATION, vm.uiState.value.step)
            assertEquals(500, vm.uiState.value.draft?.totalCalories)

            vm.applyPortionMultiplier(0.5)
            assertEquals(250, vm.uiState.value.draft?.totalCalories)
            vm.applyPortionMultiplier(1.5)
            assertEquals(750, vm.uiState.value.draft?.totalCalories)
            vm.applyPortionMultiplier(1.0)
            assertEquals(500, vm.uiState.value.draft?.totalCalories)

            // 2. Ingredient addition recalculates totals & saves
            vm.addIngredient(
                MealIngredientDraft(
                    name = "Olive Oil",
                    weightGrams = 10,
                    calories = 90,
                    proteinGrams = 0.0,
                    fatGrams = 10.0,
                    carbsGrams = 0.0,
                ),
            )
            assertEquals(90, vm.uiState.value.draft?.totalCalories)
            vm.saveCurrentDraft().join()
            assertEquals(AddMealStep.SAVED, vm.uiState.value.step)
            assertNotNull(vm.uiState.value.savedMeal)

            // 3. BARCODE mode (150g -> 150 kcal)
            vm.resetForMode(MealInputSource.BARCODE)
            vm.lookupBarcode("4820000123456", weightGramsOverride = 150).join()
            assertEquals(AddMealStep.CONFIRMATION, vm.uiState.value.step)
            assertEquals(150, vm.uiState.value.draft?.totalCalories)

            // 4. MANUAL mode
            vm.startManualDraft(dishName = "Apple", totalCalories = 95, carbsGrams = 25.0)
            assertEquals(AddMealStep.CONFIRMATION, vm.uiState.value.step)
            assertEquals(MealInputSource.MANUAL, vm.uiState.value.draft?.inputSource)

            // 5. Switch active model to text-only DeepSeek -> VisionNotSupported warning + photo blocked, TEXT_AI still works!
            fx.aiProviderRepository.saveProviderConfiguration(
                providerType = AiProviderType.DEEPSEEK,
                selectedModel = "deepseek-chat",
                supportsVision = false,
                apiKey = SecretValue("test-deepseek-key"),
                activate = true,
            ).getOrThrow()

            vm.selectMode(MealInputSource.PHOTO_AI)
            val warning = assertIs<PresentationAiError.VisionNotSupported>(vm.uiState.value.visionNotSupportedWarning)
            assertEquals(AiProviderType.DEEPSEEK, warning.provider)
            assertEquals("deepseek-chat", warning.modelId)

            vm.analyzePhoto(byteArrayOf(4, 5, 6)).join()
            assertIs<PresentationAiError.VisionNotSupported>(vm.uiState.value.error)

            // TEXT_AI works seamlessly on text-only DeepSeek
            vm.analyzeText("Oatmeal 60g with banana").join()
            assertEquals(AddMealStep.CONFIRMATION, vm.uiState.value.step)
            assertEquals("Oatmeal with Banana", vm.uiState.value.draft?.dishName)
        } finally {
            vm.clear()
        }
    }

    @Test
    fun settingsAndProgressViewModelsValidateDraftKeyToggleProgressTrackingAndRunBackup() = runTest {
        val fx = TestFixture()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        fx.seedProfile(AppLanguage.EN)

        val settingsVm = SettingsViewModel(
            aiProviderRepository = fx.aiProviderRepository,
            userProfileRepository = fx.userProfileRepository,
            toggleBurnedCaloriesUseCase = fx.toggleBurned,
            updateNotificationPreferencesUseCase = fx.updateNotifications,
            languageManager = fx.languageManager,
            jsonBackupManager = fx.backupManager,
            dateTimeProvider = fx.clock,
            coroutineDispatcher = dispatcher,
        )
        val progressVm = ProgressViewModel(
            userProfileRepository = fx.userProfileRepository,
            weightTrackingUseCase = fx.weightTracking,
            weeklyReportRepository = fx.weeklyReportRepository,
            updateNotificationPreferencesUseCase = fx.updateNotifications,
            dateTimeProvider = fx.clock,
            coroutineDispatcher = dispatcher,
        )
        try {
            // 1. Validate unsaved draft key without saving to SecureKeyStorage
            settingsVm.selectProvider(AiProviderType.OPENAI)
            settingsVm.updateDraftModelId("gpt-4o-mini")
            settingsVm.updateDraftApiKeyInput("sk-draft-invalid")
            fx.fakeProviders[AiProviderType.OPENAI]!!.onValidate = {
                Result.failure(AiError.InvalidApiKey(AiProviderType.OPENAI))
            }
            settingsVm.validateDraftConnection().join()
            val failed = assertIs<ConnectionTestState.Failed>(settingsVm.uiState.value.connectionTestState)
            assertIs<PresentationAiError.InvalidApiKey>(failed.error)
            assertFalse(fx.secureStorage.hasSecret(SecretSlot.AiApiKey(AiProviderType.OPENAI)).getOrThrow())

            // Valid draft key succeeds, then save clears raw draft input while exposing hasApiKey = true
            settingsVm.updateDraftApiKeyInput("sk-draft-valid-123")
            fx.fakeProviders[AiProviderType.OPENAI]!!.onValidate = { Result.success(Unit) }
            settingsVm.validateDraftConnection().join()
            assertEquals(ConnectionTestState.Success, settingsVm.uiState.value.connectionTestState)
            assertEquals("sk-draft-valid-123", fx.fakeProviders[AiProviderType.OPENAI]!!.lastValidatedConfig?.apiKey?.reveal())

            settingsVm.saveProviderSettings(activate = true).join()
            assertEquals("", settingsVm.uiState.value.draftApiKeyInput)
            assertTrue(settingsVm.uiState.value.selectedProviderHasApiKey)
            assertTrue(settingsVm.uiState.value.selectedProviderIsActive)

            // 2. Disabling progressTrackingEnabled cancels notifications & hides Progress tab data WITHOUT deleting history
            assertEquals(1, progressVm.uiState.value.weightEntries.size)
            val cancelsBefore = fx.notificationScheduler.cancelAllCalls
            settingsVm.setProgressTrackingEnabled(false).join()

            assertFalse(settingsVm.uiState.value.progressTrackingEnabled)
            assertEquals(cancelsBefore + 1, fx.notificationScheduler.cancelAllCalls)
            assertFalse(progressVm.uiState.value.progressTrackingEnabled)
            assertTrue(progressVm.uiState.value.weightEntries.isEmpty())
            assertEquals(1, fx.weightDao.getAll().size) // History preserved!

            // Re-enabling from Progress tab restores history cleanly
            progressVm.enableProgressTracking().join()
            assertTrue(progressVm.uiState.value.progressTrackingEnabled)
            assertEquals(1, progressVm.uiState.value.weightEntries.size)

            // 3. Burned calories toggle + language switch + backup export
            settingsVm.setAddBurnedCaloriesToTarget(true).join()
            assertTrue(settingsVm.uiState.value.addBurnedCaloriesToTarget)

            settingsVm.setLanguage(AppLanguage.PL).join()
            assertEquals(AppLanguage.PL, settingsVm.uiState.value.activeLanguage)

            settingsVm.exportBackup().join()
            val exported = assertIs<BackupActionState.ExportReady>(settingsVm.uiState.value.backupState)
            assertEquals("nutrikey_backup_2026-11-29.json", exported.suggestedFileName)
            assertFalse(exported.jsonContent.contains("sk-draft-valid-123"))
        } finally {
            settingsVm.clear()
            progressVm.clear()
        }
    }

    @Test
    fun editProfileViewModelLoadsPreviewsRecalculatedTargetsSavesAndPreservesHistoricalSnapshots() = runTest {
        val fx = TestFixture()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)

        // Seed existing profile (UK, burned calories ON) and a historical snapshot for yesterday.
        fx.seedProfile(AppLanguage.UK)
        fx.userProfileRepository.updateAddBurnedCaloriesToTarget(enabled = true, updatedAtEpochMs = fx.clock.nowEpochMs())
        val historicalSnapshot = DailyTargetSnapshotEntity(
            date = "2026-11-28",
            calorieTarget = 2400,
            proteinTargetG = 175.0,
            fatTargetG = 66.0,
            carbsTargetG = 270.0,
            waterTargetMl = 2800,
        )
        fx.snapshotDao.upsert(historicalSnapshot)

        val vm = EditProfileViewModel(
            userProfileRepository = fx.userProfileRepository,
            saveUserProfileUseCase = fx.saveUserProfile,
            nutritionCalculator = fx.calculator,
            dateTimeProvider = fx.clock,
            coroutineDispatcher = dispatcher,
        )
        try {
            val loaded = vm.uiState.value
            assertFalse(loaded.isLoading)
            assertTrue(loaded.hasLoadedProfile)
            assertEquals("Oleh", loaded.nickname)
            assertEquals(180, loaded.heightCm)
            assertEquals(80.0, loaded.weightKg)
            assertEquals(GoalType.LOSE, loaded.goalType)
            val initialPreviewCalories = assertNotNull(loaded.livePreviewTargets).dailyCalorieTarget

            // Live preview updates immediately before saving
            vm.updateNickname("Nazar Updated")
            vm.updateWeightKg(84.0)
            vm.updateTargetWeightKg(88.0)
            vm.updateActivityLevel(ActivityLevel.ACTIVE)
            vm.updateGoalType(GoalType.GAIN)

            val updatedPreview = assertNotNull(vm.uiState.value.livePreviewTargets)
            assertTrue(updatedPreview.dailyCalorieTarget > initialPreviewCalories)
            assertTrue(vm.uiState.value.canSubmit)

            // Invalid blank nickname blocks submission
            vm.updateNickname("   ")
            assertFalse(vm.uiState.value.canSubmit)
            vm.updateNickname("Nazar Updated")

            val widgetReloadsBefore = fx.widgetBridge.reloadCount
            vm.saveProfile().join()

            assertTrue(vm.uiState.value.isSaved)
            assertFalse(vm.uiState.value.isSaving)

            val persisted = assertNotNull(fx.userProfileRepository.getProfile())
            assertEquals("Nazar Updated", persisted.nickname)
            assertEquals(84.0, persisted.currentWeightKg)
            assertEquals(88.0, persisted.targetWeightKg)
            assertEquals(ActivityLevel.ACTIVE, persisted.activityLevel)
            assertEquals(GoalType.GAIN, persisted.goalType)
            assertEquals(updatedPreview.dailyCalorieTarget, persisted.dailyCalorieTarget)
            // Existing preferences must remain preserved
            assertEquals(AppLanguage.UK, persisted.appLanguage)
            assertTrue(persisted.addBurnedCaloriesToTarget)

            // Today's snapshot updated, yesterday's historical snapshot untouched
            val todaySnapshot = assertNotNull(fx.userProfileRepository.getTargetSnapshotByDate("2026-11-29"))
            assertEquals(updatedPreview.dailyCalorieTarget, todaySnapshot.calorieTarget)
            val yesterdaySnapshot = assertNotNull(fx.userProfileRepository.getTargetSnapshotByDate("2026-11-28"))
            assertEquals(2400, yesterdaySnapshot.calorieTarget)

            // Widget snapshot refreshed after save
            assertTrue(fx.widgetBridge.reloadCount > widgetReloadsBefore)
            assertEquals(updatedPreview.dailyCalorieTarget, fx.widgetBridge.latestSnapshot?.caloriesTarget)

            vm.consumeSavedFlag()
            assertFalse(vm.uiState.value.isSaved)
        } finally {
            vm.clear()
        }
    }
}
