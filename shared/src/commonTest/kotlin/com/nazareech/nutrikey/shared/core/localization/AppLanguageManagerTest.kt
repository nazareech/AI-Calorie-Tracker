package com.nazareech.nutrikey.shared.core.localization

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.data.local.dao.UserProfileDao
import com.nazareech.nutrikey.shared.data.local.entity.UserProfileEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppLanguageManagerTest {

    private class FakeLocaleController(
        var systemTag: String = "en-US",
    ) : PlatformLocaleController {
        val appliedLanguages = mutableListOf<AppLanguage>()

        override fun getSystemLanguageTag(): String = systemTag

        override fun applyLanguage(language: AppLanguage) {
            appliedLanguages += language
        }
    }

    private class FakeUserProfileDao(
        initialProfile: UserProfileEntity? = null,
    ) : UserProfileDao {
        private val profileFlow = MutableStateFlow(initialProfile)
        var lastUpdatedLanguageCode: String? = null
        var lastUpdatedTimestamp: Long? = null

        override fun observeProfile(id: Int): Flow<UserProfileEntity?> = profileFlow

        override suspend fun getProfile(id: Int): UserProfileEntity? = profileFlow.value

        override suspend fun upsert(profile: UserProfileEntity) {
            profileFlow.value = profile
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

        override suspend fun updateAppLanguage(languageCode: String, updatedAt: Long, id: Int) {
            lastUpdatedLanguageCode = languageCode
            lastUpdatedTimestamp = updatedAt
            profileFlow.value = profileFlow.value?.copy(
                appLanguage = languageCode,
                updatedAt = updatedAt,
            )
        }

        override suspend fun updateAddBurnedCaloriesToTarget(enabled: Boolean, updatedAt: Long, id: Int) = Unit

        override suspend fun deleteAll() {
            profileFlow.value = null
        }
    }

    @Test
    fun appLanguageFromCodeParsesSimpleAndRegionalTagsWithEnglishFallback() {
        assertEquals(AppLanguage.UK, AppLanguage.fromCode("uk"))
        assertEquals(AppLanguage.UK, AppLanguage.fromCode("uk-UA"))
        assertEquals(AppLanguage.UK, AppLanguage.fromCode("UK_ua"))
        assertEquals(AppLanguage.EN, AppLanguage.fromCode("en"))
        assertEquals(AppLanguage.EN, AppLanguage.fromCode("en-US"))
        assertEquals(AppLanguage.PL, AppLanguage.fromCode("pl"))
        assertEquals(AppLanguage.PL, AppLanguage.fromCode("pl-PL"))
        assertEquals(AppLanguage.PL, AppLanguage.fromCode(" pl_PL "))

        // Unsupported or blank locales fall back safely to English.
        assertEquals(AppLanguage.EN, AppLanguage.fromCode("de-DE"))
        assertEquals(AppLanguage.EN, AppLanguage.fromCode("fr"))
        assertEquals(AppLanguage.EN, AppLanguage.fromCode(""))
        assertEquals(AppLanguage.EN, AppLanguage.fromCode(null))
    }

    @Test
    fun localizedStringsProviderCoversAllDomainKeysAcrossAllThreeLanguages() {
        val provider = LocalizedStringsProvider()

        AppLanguage.entries.forEach { language ->
            DomainMessageKey.entries.forEach { key ->
                val text = provider.get(key, language)
                assertTrue(text.isNotBlank(), "Missing translation for $key in $language")
            }
        }

        assertEquals(
            "Час оновити ваші дані",
            provider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REMINDER_TITLE, AppLanguage.UK),
        )
        assertEquals(
            "Підсумки тижня чекають на вас",
            provider.get(DomainMessageKey.NOTIFICATION_WEEKLY_REPORT_TITLE, AppLanguage.UK),
        )
    }

    @Test
    fun syncFromProfileUsesPersistedLanguageOrFallsBackToSystemLocale() = runTest {
        // Without profile, resolves from system tag (unsupported "de-DE" -> EN fallback).
        val noProfileDao = FakeUserProfileDao(initialProfile = null)
        val localeController = FakeLocaleController(systemTag = "de-DE")
        val manager = AppLanguageManager(noProfileDao, localeController)

        assertEquals(AppLanguage.EN, manager.syncFromProfile())
        assertEquals(AppLanguage.EN, manager.currentLanguage.value)
        assertEquals("English", manager.currentAiLanguageName())

        // System tag "uk-UA" without profile resolves to UK.
        localeController.systemTag = "uk-UA"
        assertEquals(AppLanguage.UK, manager.syncFromProfile())
        assertEquals("Ukrainian", manager.currentAiLanguageName())

        // Persisted user_profile.app_language overrides system locale and applies platform locale.
        val profileDao = FakeUserProfileDao(initialProfile = sampleProfile(appLanguage = "pl"))
        val managerWithProfile = AppLanguageManager(profileDao, localeController)

        assertEquals(AppLanguage.PL, managerWithProfile.syncFromProfile())
        assertEquals(AppLanguage.PL, managerWithProfile.currentLanguage.value)
        assertEquals("Polish", managerWithProfile.currentAiLanguageName())
        assertEquals(listOf(AppLanguage.PL), localeController.appliedLanguages)
    }

    @Test
    fun setLanguageUpdatesStatePersistsProfileAndNotifiesPlatformController() = runTest {
        val profileDao = FakeUserProfileDao(initialProfile = sampleProfile(appLanguage = "en"))
        val localeController = FakeLocaleController(systemTag = "en-US")
        val manager = AppLanguageManager(profileDao, localeController)

        manager.setLanguage(AppLanguage.UK, updatedAtEpochMs = 1_795_870_000L)
        assertEquals(AppLanguage.UK, manager.currentLanguage.value)
        assertEquals("Ukrainian", manager.currentAiLanguageName())
        assertEquals("uk", profileDao.lastUpdatedLanguageCode)
        assertEquals(1_795_870_000L, profileDao.lastUpdatedTimestamp)
        assertEquals("Білки", manager.getMessage(DomainMessageKey.WIDGET_PROTEIN))

        manager.setLanguage(AppLanguage.PL, updatedAtEpochMs = 1_795_870_500L)
        assertEquals(AppLanguage.PL, manager.currentLanguage.value)
        assertEquals("Polish", manager.currentAiLanguageName())
        assertEquals("pl", profileDao.lastUpdatedLanguageCode)
        assertEquals("Białko", manager.getMessage(DomainMessageKey.WIDGET_PROTEIN))

        assertEquals(listOf(AppLanguage.UK, AppLanguage.PL), localeController.appliedLanguages)
    }

    private fun sampleProfile(appLanguage: String) = UserProfileEntity(
        nickname = "TestUser",
        gender = "MALE",
        birthDate = "1995-01-01",
        heightCm = 180,
        currentWeightKg = 78.0,
        activityLevel = "MODERATE",
        goalType = "MAINTAIN",
        dailyCalorieTarget = 2500,
        proteinTargetG = 156.0,
        fatTargetG = 83.0,
        carbsTargetG = 281.0,
        waterTargetMl = 2550,
        appLanguage = appLanguage,
        updatedAt = 1_000L,
    )
}
