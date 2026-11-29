package com.nazareech.nutrikey.shared.data.widget

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.DomainMessageKey
import com.nazareech.nutrikey.shared.core.localization.LocalizedStringsProvider
import kotlinx.serialization.Serializable

@Serializable
data class WidgetLocalizedLabels(
    val remainingLabel: String,
    val overTargetLabel: String,
    val proteinLabel: String,
    val carbsLabel: String,
    val fatLabel: String = "Fat",
    val waterLabel: String,
    val addWater250Label: String,
    val addMealLabel: String,
) {
    companion object {
        fun forLanguage(
            language: AppLanguage,
            stringsProvider: LocalizedStringsProvider = LocalizedStringsProvider(),
        ): WidgetLocalizedLabels =
            WidgetLocalizedLabels(
                remainingLabel = stringsProvider.get(DomainMessageKey.WIDGET_CALORIES_REMAINING, language),
                overTargetLabel = stringsProvider.get(DomainMessageKey.WIDGET_CALORIES_OVER, language),
                proteinLabel = stringsProvider.get(DomainMessageKey.WIDGET_PROTEIN, language),
                carbsLabel = stringsProvider.get(DomainMessageKey.WIDGET_CARBS, language),
                fatLabel = stringsProvider.get(DomainMessageKey.WIDGET_FAT, language),
                waterLabel = stringsProvider.get(DomainMessageKey.WIDGET_WATER, language),
                addWater250Label = stringsProvider.get(DomainMessageKey.WIDGET_ADD_WATER_250, language),
                addMealLabel = stringsProvider.get(DomainMessageKey.WIDGET_ADD_MEAL, language),
            )
    }
}

/**
 * Lightweight serializable snapshot shared with Android Jetpack Glance and iOS WidgetKit
 * via App Group (`group.com.nazareech.nutrikey.shared`).
 *
 * [caloriesRemaining] may be negative when [caloriesConsumed] exceeds [caloriesTarget].
 */
@Serializable
data class WidgetDailySnapshot(
    val date: String,
    val caloriesConsumed: Int,
    val caloriesTarget: Int,
    val caloriesRemaining: Int,
    val proteinConsumedG: Int,
    val proteinTargetG: Int,
    val carbsConsumedG: Int,
    val carbsTargetG: Int,
    val fatConsumedG: Int,
    val fatTargetG: Int,
    val waterConsumedMl: Int,
    val waterTargetMl: Int,
    val languageCode: String,
    val labels: WidgetLocalizedLabels,
    val updatedAtEpochMillis: Long,
) {
    val language: AppLanguage
        get() = AppLanguage.fromCode(languageCode)

    /**
     * Handles midnight rollover deterministically: if this snapshot belongs to a previous date
     * (`date != todayIsoDate`), resets consumed calories, macros, and water to 0 while keeping
     * targets and localized labels intact.
     */
    fun forDate(
        todayIsoDate: String,
        nowEpochMillis: Long = updatedAtEpochMillis,
    ): WidgetDailySnapshot {
        val normalizedToday = todayIsoDate.trim()
        if (date == normalizedToday) return this
        return copy(
            date = normalizedToday,
            caloriesConsumed = 0,
            caloriesRemaining = caloriesTarget,
            proteinConsumedG = 0,
            carbsConsumedG = 0,
            fatConsumedG = 0,
            waterConsumedMl = 0,
            updatedAtEpochMillis = nowEpochMillis,
        )
    }
}

/**
 * Queued `+250 ml` tap produced inside the iOS WidgetKit extension (`AddWaterIntent`)
 * so the extension never opens Room SQLite directly (avoiding `0xdead10cc` and RAM limits).
 */
@Serializable
data class PendingWidgetWaterDelta(
    val id: String,
    val date: String,
    val amountMl: Int,
    val timestampEpochMillis: Long,
)
