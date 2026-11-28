package com.nazareech.nutrikey.shared.core

object AppConfig {
    const val APP_NAME = "NutriKey"
    const val APPLICATION_ID = "com.nazareech.nutrikey"
    const val APP_GROUP_ID = "group.com.nazareech.nutrikey.shared"
    const val DEEP_LINK_SCHEME = "nutrikey"
}

expect fun platformName(): String

object PlatformInfo {
    fun name(): String = platformName()
}
