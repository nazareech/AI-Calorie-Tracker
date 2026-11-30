package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.presentation.addmeal.AddMealViewModel
import com.nazareech.nutrikey.shared.presentation.chat.ChatViewModel
import com.nazareech.nutrikey.shared.presentation.dashboard.DashboardViewModel
import com.nazareech.nutrikey.shared.presentation.friends.FriendsViewModel
import com.nazareech.nutrikey.shared.presentation.launch.AppLaunchViewModel
import com.nazareech.nutrikey.shared.presentation.onboarding.OnboardingViewModel
import com.nazareech.nutrikey.shared.presentation.profile.EditProfileViewModel
import com.nazareech.nutrikey.shared.presentation.progress.ProgressViewModel
import com.nazareech.nutrikey.shared.presentation.settings.SettingsViewModel
import com.nazareech.nutrikey.shared.presentation.weekly.WeeklyReportViewModel
import org.koin.core.module.Module
import org.koin.dsl.module

val sharedPresentationModule: Module = module {
    factory {
        AppLaunchViewModel(
            userProfileRepository = get(),
            languageManager = get(),
            syncPendingWidgetActionsUseCase = get(),
            notificationRescheduler = get(),
            widgetPublisher = get(),
        )
    }
    factory {
        OnboardingViewModel(
            nutritionCalculator = get(),
            onboardingProfileUseCase = get(),
            languageManager = get(),
            dateTimeProvider = get(),
        )
    }
    factory {
        EditProfileViewModel(
            userProfileRepository = get(),
            saveUserProfileUseCase = get(),
            nutritionCalculator = get(),
            dateTimeProvider = get(),
        )
    }
    factory {
        DashboardViewModel(
            observeDailySummaryUseCase = get(),
            mealRepository = get(),
            deleteMealUseCase = get(),
            waterTrackingUseCase = get(),
            syncDailyActivityUseCase = get(),
            weeklyReportRepository = get(),
            userProfileRepository = get(),
            dateTimeProvider = get(),
        )
    }
    factory {
        AddMealViewModel(
            analyzeMealPhotoUseCase = get(),
            analyzeMealTextUseCase = get(),
            lookupBarcodeMealDraftUseCase = get(),
            barcodeProductRepository = get(),
            mealRepository = get(),
            saveMealUseCase = get(),
            aiProviderRepository = get(),
            dateTimeProvider = get(),
        )
    }
    factory {
        ChatViewModel(
            chatRepository = get(),
            sendChatMessageUseCase = get(),
            undoChatActionUseCase = get(),
            aiProviderRepository = get(),
            dateTimeProvider = get(),
        )
    }
    factory {
        ProgressViewModel(
            userProfileRepository = get(),
            weightTrackingUseCase = get(),
            weeklyReportRepository = get(),
            updateNotificationPreferencesUseCase = get(),
            dateTimeProvider = get(),
        )
    }
    factory {
        WeeklyReportViewModel(
            generateWeeklyReportUseCase = get(),
            weeklyReportRepository = get(),
            logWeightUseCase = get(),
            userProfileRepository = get(),
            aiProviderRepository = get(),
            dateTimeProvider = get(),
        )
    }
    factory {
        FriendsViewModel(
            friendSyncUseCase = get(),
            dateTimeProvider = get(),
        )
    }
    factory {
        SettingsViewModel(
            aiProviderRepository = get(),
            userProfileRepository = get(),
            toggleBurnedCaloriesUseCase = get(),
            updateNotificationPreferencesUseCase = get(),
            languageManager = get(),
            jsonBackupManager = get(),
            dateTimeProvider = get(),
        )
    }
}
