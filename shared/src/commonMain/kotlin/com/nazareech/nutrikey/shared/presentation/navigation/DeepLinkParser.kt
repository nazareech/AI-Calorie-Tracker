package com.nazareech.nutrikey.shared.presentation.navigation

import com.nazareech.nutrikey.shared.core.AppConfig
import com.nazareech.nutrikey.shared.domain.friends.FriendIdentityManager
import com.nazareech.nutrikey.shared.domain.model.MealInputSource

enum class AddMealLaunchMode {
    PHOTO,
    TEXT,
    BARCODE,
    MANUAL;

    fun toMealInputSource(): MealInputSource = when (this) {
        PHOTO -> MealInputSource.PHOTO_AI
        TEXT -> MealInputSource.TEXT_AI
        BARCODE -> MealInputSource.BARCODE
        MANUAL -> MealInputSource.MANUAL
    }
}

sealed interface AppDeepLink {
    data object Dashboard : AppDeepLink
    data class AddMeal(val mode: AddMealLaunchMode = AddMealLaunchMode.PHOTO) : AppDeepLink
    data object UpdateProgress : AppDeepLink
    data object WeeklyReportGenerate : AppDeepLink
    data class FriendInvite(
        val publicKeyHex: String,
        val displayName: String,
    ) : AppDeepLink
}

/**
 * Unified, pure-KMP parser for all NutriKey deep links across Android Intent filters,
 * local push notifications, home-screen widgets, and iOS `onOpenURL` / `UNUserNotificationCenter`.
 *
 * Supported routes:
 * - `nutrikey://dashboard`
 * - `nutrikey://add-meal` or `nutrikey://add-meal?mode=photo|text|barcode|manual`
 * - `nutrikey://update-progress`
 * - `nutrikey://weekly-report/generate`
 * - `nutrikey://friend?pubkey=<hex|npub>&name=<urlEncoded>` (also accepts `pub=` alias)
 */
object DeepLinkParser {

    fun parse(rawUri: String): AppDeepLink? {
        val trimmed = rawUri.trim()
        val schemeSeparator = trimmed.indexOf("://")
        if (schemeSeparator <= 0) return null

        val scheme = trimmed.substring(0, schemeSeparator).lowercase()
        if (scheme != AppConfig.DEEP_LINK_SCHEME) return null

        val withoutScheme = trimmed.substring(schemeSeparator + 3).substringBefore('#')
        val queryIndex = withoutScheme.indexOf('?')
        val authorityAndPath = if (queryIndex >= 0) {
            withoutScheme.substring(0, queryIndex)
        } else {
            withoutScheme
        }
        val queryString = if (queryIndex >= 0) {
            withoutScheme.substring(queryIndex + 1)
        } else {
            ""
        }

        val slashIndex = authorityAndPath.indexOf('/')
        val host = if (slashIndex >= 0) {
            authorityAndPath.substring(0, slashIndex).lowercase()
        } else {
            authorityAndPath.lowercase()
        }
        val normalizedPath = if (slashIndex >= 0) {
            authorityAndPath.substring(slashIndex).trimEnd('/').lowercase()
        } else {
            ""
        }

        return when (host) {
            "dashboard" -> {
                if (normalizedPath.isEmpty()) AppDeepLink.Dashboard else null
            }

            "add-meal" -> {
                if (normalizedPath.isNotEmpty()) return null
                val params = parseQueryParams(queryString)
                val rawMode = params["mode"]?.lowercase()
                val mode = when (rawMode) {
                    null, "", "photo" -> AddMealLaunchMode.PHOTO
                    "text" -> AddMealLaunchMode.TEXT
                    "barcode" -> AddMealLaunchMode.BARCODE
                    "manual" -> AddMealLaunchMode.MANUAL
                    else -> return null
                }
                AppDeepLink.AddMeal(mode = mode)
            }

            "update-progress" -> {
                if (normalizedPath.isEmpty()) AppDeepLink.UpdateProgress else null
            }

            "weekly-report" -> {
                if (normalizedPath == "/generate") AppDeepLink.WeeklyReportGenerate else null
            }

            "friend" -> {
                if (normalizedPath.isNotEmpty()) return null
                FriendIdentityManager.parseInviteLink(trimmed).getOrNull()?.let { parsed ->
                    AppDeepLink.FriendInvite(
                        publicKeyHex = parsed.publicKeyHex,
                        displayName = parsed.displayName,
                    )
                }
            }

            else -> null
        }
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        for (segment in query.split('&')) {
            if (segment.isEmpty()) continue
            val eq = segment.indexOf('=')
            if (eq <= 0) continue
            val key = segment.substring(0, eq).lowercase()
            val value = segment.substring(eq + 1)
            result[key] = value
        }
        return result
    }
}
