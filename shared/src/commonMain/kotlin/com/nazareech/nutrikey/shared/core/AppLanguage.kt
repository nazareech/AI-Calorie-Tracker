package com.nazareech.nutrikey.shared.core

enum class AppLanguage(
    val code: String,
    val aiLanguageName: String,
    val nativeDisplayName: String,
) {
    UK(code = "uk", aiLanguageName = "Ukrainian", nativeDisplayName = "Українська"),
    EN(code = "en", aiLanguageName = "English", nativeDisplayName = "English"),
    PL(code = "pl", aiLanguageName = "Polish", nativeDisplayName = "Polski");

    companion object {
        fun fromCode(code: String?): AppLanguage {
            val primaryTag = code
                ?.trim()
                ?.substringBefore('-')
                ?.substringBefore('_')
                ?.lowercase()
                ?: return EN
            return entries.firstOrNull { it.code == primaryTag } ?: EN
        }
    }
}
