package com.nazareech.nutrikey.shared.core.localization

import android.os.Handler
import android.os.Looper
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
        val locales = LocaleListCompat.forLanguageTags(language.code)
        val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
        if (mainLooper != null && Looper.myLooper() != mainLooper) {
            Handler(mainLooper).post {
                AppCompatDelegate.setApplicationLocales(locales)
            }
        } else {
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }
}
