package com.nazareech.nutrikey.shared.core

enum class AppLanguage(val code: String, val aiLanguageName: String) {
    UK("uk", "Ukrainian"),
    EN("en", "English"),
    PL("pl", "Polish");

    companion object {
        fun fromCode(code: String): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: EN
    }
}
