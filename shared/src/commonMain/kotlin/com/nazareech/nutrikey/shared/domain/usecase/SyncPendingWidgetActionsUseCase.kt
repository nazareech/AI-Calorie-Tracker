package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.data.repository.WaterRepository
import com.nazareech.nutrikey.shared.data.widget.NoOpTodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.WidgetBridge
import com.nazareech.nutrikey.shared.domain.model.WaterLogEntry
import kotlinx.coroutines.CancellationException

/**
 * Drains offline `+250 ml` water taps queued by the iOS WidgetKit extension (`pending_widget_water_deltas`)
 * into Room `water_logs` using each delta's stable UUID as primary key (guaranteeing zero duplicates),
 * then republishes the authoritative [com.nazareech.nutrikey.shared.data.widget.WidgetDailySnapshot].
 */
class SyncPendingWidgetActionsUseCase(
    private val widgetBridge: WidgetBridge,
    private val waterRepository: WaterRepository,
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
) {
    suspend operator fun invoke(): Result<Int> =
        try {
            val pending = widgetBridge.readPendingWaterDeltas()
            if (pending.isEmpty()) {
                return Result.success(0)
            }

            val processedIds = mutableSetOf<String>()
            var syncedCount = 0

            for (delta in pending) {
                val trimmedId = delta.id.trim()
                if (trimmedId.isEmpty() || !processedIds.add(trimmedId)) continue

                val validDate = validateIsoDate(delta.date).getOrNull()
                val validAmount = delta.amountMl in WaterTrackingUseCase.MIN_WATER_LOG_ML..WaterTrackingUseCase.MAX_WATER_LOG_ML
                if (validDate != null && validAmount) {
                    waterRepository.upsert(
                        WaterLogEntry(
                            id = trimmedId,
                            date = validDate,
                            amountMl = delta.amountMl,
                            timestamp = delta.timestampEpochMillis,
                        ),
                    )
                    syncedCount += 1
                }
            }

            if (processedIds.isNotEmpty()) {
                widgetBridge.clearPendingWaterDeltas(processedIds)
            }
            if (syncedCount > 0) {
                widgetPublisher.publishTodaySnapshot()
            }

            Result.success(syncedCount)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
}
