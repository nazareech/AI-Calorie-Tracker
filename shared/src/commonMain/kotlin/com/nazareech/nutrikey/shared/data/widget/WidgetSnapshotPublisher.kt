package com.nazareech.nutrikey.shared.data.widget

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.LocalizedStringsProvider
import com.nazareech.nutrikey.shared.core.localization.PlatformLocaleController
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.domain.usecase.ObserveDailySummaryUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

interface TodayWidgetPublisher {
    suspend fun publishTodaySnapshot(): WidgetDailySnapshot?
}

object NoOpTodayWidgetPublisher : TodayWidgetPublisher {
    override suspend fun publishTodaySnapshot(): WidgetDailySnapshot? = null
}

/**
 * Builds today's [WidgetDailySnapshot] from [ObserveDailySummaryUseCase] and publishes it
 * to the native home-screen widget via [WidgetBridge].
 */
class WidgetSnapshotPublisher(
    private val observeDailySummaryUseCase: ObserveDailySummaryUseCase,
    private val userProfileRepository: UserProfileRepository,
    private val localeController: PlatformLocaleController,
    private val stringsProvider: LocalizedStringsProvider,
    private val widgetBridge: WidgetBridge,
    private val dateTimeProvider: DateTimeProvider,
) : TodayWidgetPublisher {

    override suspend fun publishTodaySnapshot(): WidgetDailySnapshot? =
        try {
            val todayIso = dateTimeProvider.todayIsoDate()
            val summary = observeDailySummaryUseCase(todayIso).first()
            val profile = userProfileRepository.getProfile()
            val language = profile?.appLanguage
                ?: AppLanguage.fromCode(localeController.getSystemLanguageTag())

            val snapshot = WidgetDailySnapshot(
                date = summary.date,
                caloriesConsumed = summary.caloriesConsumed,
                caloriesTarget = summary.effectiveCalorieTarget,
                caloriesRemaining = summary.caloriesRemaining,
                proteinConsumedG = summary.proteinConsumedG.roundToInt(),
                proteinTargetG = summary.proteinTargetG.roundToInt(),
                carbsConsumedG = summary.carbsConsumedG.roundToInt(),
                carbsTargetG = summary.carbsTargetG.roundToInt(),
                fatConsumedG = summary.fatConsumedG.roundToInt(),
                fatTargetG = summary.fatTargetG.roundToInt(),
                waterConsumedMl = summary.waterConsumedMl,
                waterTargetMl = summary.waterTargetMl,
                languageCode = language.code,
                labels = WidgetLocalizedLabels.forLanguage(language, stringsProvider),
                updatedAtEpochMillis = dateTimeProvider.nowEpochMs(),
            )

            widgetBridge.writeSnapshot(snapshot)
            widgetBridge.triggerWidgetReload()
            snapshot
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            null
        }
}
