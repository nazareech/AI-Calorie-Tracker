package com.nazareech.nutrikey.shared.presentation.launch

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.usecase.SyncPendingWidgetActionsUseCase
import com.nazareech.nutrikey.shared.presentation.navigation.AppDeepLink
import com.nazareech.nutrikey.shared.presentation.navigation.DeepLinkParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppLaunchDestination {
    LOADING,
    ONBOARDING,
    MAIN,
}

data class AppLaunchUiState(
    val destination: AppLaunchDestination = AppLaunchDestination.LOADING,
    val activeLanguage: AppLanguage = AppLanguage.EN,
    val syncedWidgetWaterActionsCount: Int = 0,
    val pendingDeepLink: AppDeepLink? = null,
)

/**
 * Root launch StateHolder routing between Onboarding and Main tabs based on `user_profile`
 * presence, syncing offline iOS widget taps (`SyncPendingWidgetActionsUseCase`), refreshing
 * today's widget snapshot, and reconciling local weekly notifications on startup/foreground.
 */
class AppLaunchViewModel(
    private val userProfileRepository: UserProfileRepository,
    private val languageManager: AppLanguageManager,
    private val syncPendingWidgetActionsUseCase: SyncPendingWidgetActionsUseCase,
    private val notificationRescheduler: ProgressNotificationRescheduler,
    private val widgetPublisher: TodayWidgetPublisher,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    private val _uiState = MutableStateFlow(
        AppLaunchUiState(activeLanguage = languageManager.currentLanguage.value),
    )
    val uiState: StateFlow<AppLaunchUiState> = _uiState.asStateFlow()

    init {
        observeProfileRoute()
        observeLanguage()
        runStartupMaintenance()
    }

    fun onAppForegrounded(): Job = runStartupMaintenance()

    fun handleDeepLinkUri(rawUri: String): Boolean {
        val parsed = DeepLinkParser.parse(rawUri) ?: return false
        _uiState.update { it.copy(pendingDeepLink = parsed) }
        return true
    }

    fun consumePendingDeepLink() {
        _uiState.update { it.copy(pendingDeepLink = null) }
    }

    fun clear() {
        scope.cancel()
    }

    private fun observeProfileRoute() {
        scope.launch {
            userProfileRepository.observeProfile().collect { profile ->
                val target = if (profile != null) {
                    AppLaunchDestination.MAIN
                } else {
                    AppLaunchDestination.ONBOARDING
                }
                _uiState.update { it.copy(destination = target) }
            }
        }
    }

    private fun observeLanguage() {
        scope.launch {
            languageManager.currentLanguage.collect { lang ->
                _uiState.update { it.copy(activeLanguage = lang) }
            }
        }
    }

    private fun runStartupMaintenance(): Job = scope.launch {
        languageManager.syncFromProfile()
        val drainedCount = syncPendingWidgetActionsUseCase().getOrDefault(0)
        if (drainedCount > 0) {
            _uiState.update { it.copy(syncedWidgetWaterActionsCount = it.syncedWidgetWaterActionsCount + drainedCount) }
        }
        val hasProfile = userProfileRepository.getProfile() != null
        if (hasProfile) {
            widgetPublisher.publishTodaySnapshot()
            notificationRescheduler.reschedule()
        }
    }
}
