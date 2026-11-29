package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WaterRepository
import com.nazareech.nutrikey.shared.data.widget.NoOpTodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.model.DailyWaterSummary
import com.nazareech.nutrikey.shared.domain.model.WaterLogEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

class WaterTrackingUseCase(
    private val waterRepository: WaterRepository,
    private val userProfileRepository: UserProfileRepository,
    private val dateTimeProvider: DateTimeProvider,
    private val idGenerator: IdGenerator,
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
) {
    suspend fun addWater(
        amountMl: Int,
        date: String = dateTimeProvider.todayIsoDate(),
    ): Result<WaterLogEntry> {
        val normalizedDate = validateIsoDate(date).getOrElse { return Result.failure(it) }
        if (amountMl !in MIN_WATER_LOG_ML..MAX_WATER_LOG_ML) {
            return Result.failure(
                IllegalArgumentException(
                    "Water amount must be within $MIN_WATER_LOG_ML..$MAX_WATER_LOG_ML ml, was $amountMl",
                ),
            )
        }

        return try {
            val entry = WaterLogEntry(
                id = idGenerator.nextId(),
                date = normalizedDate,
                amountMl = amountMl,
                timestamp = dateTimeProvider.nowEpochMs(),
            )
            waterRepository.upsert(entry)
            if (normalizedDate == dateTimeProvider.todayIsoDate()) {
                widgetPublisher.publishTodaySnapshot()
            }
            Result.success(entry)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    suspend fun addQuickGlass(
        date: String = dateTimeProvider.todayIsoDate(),
    ): Result<WaterLogEntry> = addWater(amountMl = QUICK_GLASS_ML, date = date)

    suspend fun deleteWaterLog(logId: String): Result<Unit> {
        val trimmed = logId.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Water log id must not be blank"))
        }
        return try {
            waterRepository.deleteById(trimmed)
            widgetPublisher.publishTodaySnapshot()
            Result.success(Unit)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    suspend fun undoLastWaterLog(
        date: String = dateTimeProvider.todayIsoDate(),
    ): Result<WaterLogEntry?> {
        val normalizedDate = validateIsoDate(date).getOrElse { return Result.failure(it) }
        return try {
            val latest = waterRepository.getLatestForDate(normalizedDate)
                ?: return Result.success(null)
            waterRepository.deleteById(latest.id)
            if (normalizedDate == dateTimeProvider.todayIsoDate()) {
                widgetPublisher.publishTodaySnapshot()
            }
            Result.success(latest)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    fun observeDailyWater(
        date: String = dateTimeProvider.todayIsoDate(),
    ): Flow<DailyWaterSummary> =
        combine(
            waterRepository.observeLogsByDate(date),
            userProfileRepository.observeTargetSnapshotOnOrBefore(date),
            userProfileRepository.observeProfile(),
        ) { logs, snapshot, profile ->
            val consumedMl = logs.sumOf { it.amountMl }
            val targetMl = snapshot?.waterTargetMl ?: profile?.waterTargetMl ?: 0
            DailyWaterSummary(
                date = date,
                consumedMl = consumedMl,
                targetMl = targetMl,
                remainingMl = (targetMl - consumedMl).coerceAtLeast(0),
                logs = logs,
            )
        }.distinctUntilChanged()

    companion object {
        const val MIN_WATER_LOG_ML = 1
        const val MAX_WATER_LOG_ML = 5_000
        const val QUICK_GLASS_ML = 250
    }
}
