package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.core.crypto.FriendPayloadCrypto
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.data.backup.JsonBackupManager
import com.nazareech.nutrikey.shared.data.remote.http.HttpClientFactory
import com.nazareech.nutrikey.shared.data.remote.nostr.KtorNostrRelayTransport
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrRelayTransport
import com.nazareech.nutrikey.shared.data.remote.nostr.NostrSyncClient
import com.nazareech.nutrikey.shared.data.repository.ChatRepository
import com.nazareech.nutrikey.shared.data.repository.DailyActivityRepository
import com.nazareech.nutrikey.shared.data.repository.FriendRepository
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WaterRepository
import com.nazareech.nutrikey.shared.data.repository.WeeklyReportRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.WidgetSnapshotPublisher
import com.nazareech.nutrikey.shared.domain.chat.AiToolExecutor
import com.nazareech.nutrikey.shared.domain.chat.ChatContextBuilder
import com.nazareech.nutrikey.shared.domain.friends.FriendIdentityManager
import com.nazareech.nutrikey.shared.domain.usecase.AnalyzeMealPhotoUseCase
import com.nazareech.nutrikey.shared.domain.usecase.AnalyzeMealTextUseCase
import com.nazareech.nutrikey.shared.domain.usecase.DeleteMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.FriendSyncUseCase
import com.nazareech.nutrikey.shared.domain.usecase.GenerateWeeklyReportUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LogWeightUseCase
import com.nazareech.nutrikey.shared.domain.usecase.LookupBarcodeMealDraftUseCase
import com.nazareech.nutrikey.shared.domain.usecase.ObserveDailySummaryUseCase
import com.nazareech.nutrikey.shared.domain.usecase.OnboardingProfileUseCase
import com.nazareech.nutrikey.shared.domain.usecase.RescheduleNotificationsUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveMealUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SaveUserProfileUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SendChatMessageUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SyncDailyActivityUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SyncPendingWidgetActionsUseCase
import com.nazareech.nutrikey.shared.domain.usecase.ToggleBurnedCaloriesUseCase
import com.nazareech.nutrikey.shared.domain.usecase.UndoChatActionUseCase
import com.nazareech.nutrikey.shared.domain.usecase.UpdateNotificationPreferencesUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WaterTrackingUseCase
import com.nazareech.nutrikey.shared.domain.usecase.WeightTrackingUseCase
import com.nazareech.nutrikey.shared.domain.weekly.WeeklyStatsAggregator
import com.nazareech.nutrikey.shared.presentation.weekly.WeeklyReportViewModel
import org.koin.core.module.Module
import org.koin.dsl.bind
import org.koin.dsl.module

val sharedDomainModule: Module = module {
    // Repositories
    single { MealRepository(get()) }
    single { WaterRepository(get()) }
    single { WeightRepository(get()) }
    single { UserProfileRepository(get(), get(), get()) }
    single { ChatRepository(get(), get()) }
    single { WeeklyReportRepository(get(), get()) }
    single { DailyActivityRepository(get()) }

    // Daily Summary, Widget Snapshot & Local Notifications (Phase 5.2)
    factory { ObserveDailySummaryUseCase(get(), get(), get(), get(), get(), get()) }
    single { WidgetSnapshotPublisher(get(), get(), get(), get(), get(), get()) } bind TodayWidgetPublisher::class
    single { RescheduleNotificationsUseCase(get(), get(), get(), get(), get(), get()) } bind ProgressNotificationRescheduler::class
    factory { UpdateNotificationPreferencesUseCase(get(), get(), get()) }
    factory { SyncPendingWidgetActionsUseCase(get(), get(), get()) }
    factory { ToggleBurnedCaloriesUseCase(get(), get(), get()) }

    // Meal UseCases (4 input modes + Save/Delete)
    factory { AnalyzeMealPhotoUseCase(get(), get(), get(), get()) }
    factory { AnalyzeMealTextUseCase(get(), get(), get()) }
    factory { LookupBarcodeMealDraftUseCase(get(), get()) }
    factory { SaveMealUseCase(get(), get(), get(), get(), get()) }
    factory { DeleteMealUseCase(get(), get(), get()) }

    // Water, Weight & Profile UseCases
    factory { WaterTrackingUseCase(get(), get(), get(), get(), get()) }
    factory { SaveUserProfileUseCase(get(), get(), get(), get(), get(), get()) }
    factory { OnboardingProfileUseCase(get(), get(), get(), get(), get(), get()) }
    factory { LogWeightUseCase(get(), get(), get(), get(), get(), get(), get(), get()) }
    factory { WeightTrackingUseCase(get(), get(), get(), get()) }

    // AI Chat & Function Calling (Phase 4.1)
    factory { ChatContextBuilder(get(), get(), get(), get(), get()) }
    factory {
        AiToolExecutor(
            saveMealUseCase = get(),
            deleteMealUseCase = get(),
            waterTrackingUseCase = get(),
            logWeightUseCase = get(),
            weightRepository = get(),
            userProfileRepository = get(),
            nutritionCalculator = get(),
            dateTimeProvider = get(),
            idGenerator = get(),
            transactionRunner = get(),
            json = get(),
            widgetPublisher = get(),
            notificationRescheduler = get(),
        )
    }
    factory { SendChatMessageUseCase(get(), get(), get(), get(), get(), get(), get()) }
    factory { UndoChatActionUseCase(get(), get()) }

    // Weekly Stats & Foreground Digest (Phase 4.2)
    factory { WeeklyStatsAggregator(get(), get(), get(), get(), get(), get(), get(), get()) }
    factory { GenerateWeeklyReportUseCase(get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    factory { WeeklyReportViewModel(get(), get(), get(), get(), get(), get()) }

    // Fitness / Activity Sync (Phase 5.1)
    factory { SyncDailyActivityUseCase(get(), get(), get(), get()) }

    // Local JSON Backup & E2EE Nostr Friends Sync (Phase 5.3)
    single { FriendRepository(get()) }
    single { FriendPayloadCrypto(get()) }
    single { FriendIdentityManager(get()) }
    single<NostrRelayTransport> {
        KtorNostrRelayTransport(HttpClientFactory.createNostrWebSocketClient())
    }
    single { NostrSyncClient(transport = get(), idGenerator = get()) }
    factory { FriendSyncUseCase(get(), get(), get(), get(), get(), get(), get(), get()) }
    single {
        JsonBackupManager(
            userProfileDao = get(),
            mealDao = get(),
            weightLogDao = get(),
            waterLogDao = get(),
            dailyActivityDao = get(),
            dailyTargetSnapshotDao = get(),
            chatMessageDao = get(),
            weeklyReportDao = get(),
            aiProviderConfigDao = get(),
            barcodeProductCacheDao = get(),
            friendDao = get(),
            transactionRunner = get(),
            dateTimeProvider = get(),
            languageManager = get(),
            widgetPublisher = get(),
            notificationRescheduler = get(),
            json = get(),
        )
    }
}
