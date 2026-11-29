package com.nazareech.nutrikey.shared.di

import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.usecase.RescheduleNotificationsUseCase
import com.nazareech.nutrikey.shared.domain.usecase.SyncPendingWidgetActionsUseCase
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
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.mp.KoinPlatformTools
import kotlin.concurrent.Volatile

object KoinHelper {
    @Volatile
    private var koinApp: KoinApplication? = null

    fun start() {
        if (koinApp == null && KoinPlatformTools.defaultContext().getOrNull() == null) {
            koinApp = initKoin()
        }
    }

    private fun resolveKoin(): Koin? =
        koinApp?.koin ?: KoinPlatformTools.defaultContext().getOrNull()

    private fun requireKoin(): Koin {
        start()
        return requireNotNull(resolveKoin()) { "Koin failed to initialize" }
    }

    // --- SwiftUI ViewModel Factories ---

    fun createAppLaunchViewModel(): AppLaunchViewModel = requireKoin().get()

    fun createOnboardingViewModel(): OnboardingViewModel = requireKoin().get()

    fun createDashboardViewModel(): DashboardViewModel = requireKoin().get()

    fun createAddMealViewModel(): AddMealViewModel = requireKoin().get()

    fun createChatViewModel(): ChatViewModel = requireKoin().get()

    fun createProgressViewModel(): ProgressViewModel = requireKoin().get()

    fun createWeeklyReportViewModel(): WeeklyReportViewModel = requireKoin().get()

    fun createFriendsViewModel(): FriendsViewModel = requireKoin().get()

    fun createSettingsViewModel(): SettingsViewModel = requireKoin().get()

    fun createEditProfileViewModel(): EditProfileViewModel = requireKoin().get()

    // --- App Lifecycle Helpers ---

    suspend fun syncPendingWidgetActions(): Int {
        val koin = resolveKoin() ?: return 0
        val useCase = koin.getOrNull<SyncPendingWidgetActionsUseCase>() ?: return 0
        return useCase().getOrDefault(0)
    }

    suspend fun refreshWidgetSnapshot() {
        val koin = resolveKoin() ?: return
        val publisher = koin.getOrNull<TodayWidgetPublisher>() ?: return
        publisher.publishTodaySnapshot()
    }

    suspend fun rescheduleNotifications() {
        val koin = resolveKoin() ?: return
        val useCase = koin.getOrNull<RescheduleNotificationsUseCase>() ?: return
        useCase()
    }
}
