package com.nazareech.nutrikey.shared.core.localization

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.nazareech.nutrikey.shared.core.AppLanguage
import java.util.Locale

class AndroidLocaleController : PlatformLocaleController {

    override fun getSystemLanguageTag(): String {
        val appLocales = AppCompatDelegate.getApplicationLocales()
        val firstTag = if (!appLocales.isEmpty) appLocales[0]?.toLanguageTag() else null
        return firstTag ?: Locale.getDefault().toLanguageTag()
    }

    override fun applyLanguage(language: AppLanguage) {
        AppCompatDelegate.setApplicationLocales(
            LocaleListCompat.forLanguageTags(language.code),
        )
    }
}
