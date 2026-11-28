package com.nazareech.nutrikey.shared.core.localization

import com.nazareech.nutrikey.shared.core.AppLanguage
import platform.Foundation.NSLocale
import platform.Foundation.NSUserDefaults
import platform.Foundation.preferredLanguages

class IosLocaleController : PlatformLocaleController {

    override fun getSystemLanguageTag(): String {
        val savedOverride = NSUserDefaults.standardUserDefaults.stringForKey(KEY_APP_LANGUAGE)
        if (!savedOverride.isNullOrBlank()) {
            return savedOverride
        }
        val preferred = NSLocale.preferredLanguages.firstOrNull()?.toString()
        return preferred ?: AppLanguage.EN.code
    }

    override fun applyLanguage(language: AppLanguage) {
        val defaults = NSUserDefaults.standardUserDefaults
        defaults.setObject(language.code, forKey = KEY_APP_LANGUAGE)
        defaults.setObject(listOf(language.code), forKey = KEY_APPLE_LANGUAGES)
    }

    companion object {
        const val KEY_APP_LANGUAGE = "nutrikey_app_language"
        private const val KEY_APPLE_LANGUAGES = "AppleLanguages"
    }
}
