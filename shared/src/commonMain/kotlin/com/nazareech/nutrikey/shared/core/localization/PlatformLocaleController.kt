package com.nazareech.nutrikey.shared.core.localization

import com.nazareech.nutrikey.shared.core.AppLanguage

interface PlatformLocaleController {
    fun getSystemLanguageTag(): String
    fun applyLanguage(language: AppLanguage)
}
