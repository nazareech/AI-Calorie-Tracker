package com.nazareech.nutrikey.shared.core.localization

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.notifications.NoOpProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.data.local.dao.UserProfileDao
import com.nazareech.nutrikey.shared.data.widget.NoOpTodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppLanguageManager(
    private val userProfileDao: UserProfileDao,
    private val localeController: PlatformLocaleController,
    private val stringsProvider: LocalizedStringsProvider = LocalizedStringsProvider(),
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
    private val notificationRescheduler: ProgressNotificationRescheduler = NoOpProgressNotificationRescheduler,
) {
    private val _currentLanguage = MutableStateFlow(
        AppLanguage.fromCode(localeController.getSystemLanguageTag()),
    )
    val currentLanguage: StateFlow<AppLanguage> = _currentLanguage.asStateFlow()

    suspend fun syncFromProfile(): AppLanguage {
        val persistedCode = userProfileDao.getProfile()?.appLanguage
        val resolved = if (persistedCode != null) {
            AppLanguage.fromCode(persistedCode)
        } else {
            AppLanguage.fromCode(localeController.getSystemLanguageTag())
        }
        _currentLanguage.value = resolved
        if (persistedCode != null) {
            localeController.applyLanguage(resolved)
        }
        return resolved
    }

    suspend fun setLanguage(
        language: AppLanguage,
        updatedAtEpochMs: Long,
    ) {
        _currentLanguage.value = language
        userProfileDao.updateAppLanguage(
            languageCode = language.code,
            updatedAt = updatedAtEpochMs,
        )
        localeController.applyLanguage(language)
        widgetPublisher.publishTodaySnapshot()
        notificationRescheduler.reschedule()
    }

    internal fun applyResolvedLanguage(language: AppLanguage) {
        _currentLanguage.value = language
        localeController.applyLanguage(language)
    }

    fun currentAiLanguageName(): String = currentLanguage.value.aiLanguageName

    fun getMessage(key: DomainMessageKey): String =
        stringsProvider.get(key, currentLanguage.value)
}
