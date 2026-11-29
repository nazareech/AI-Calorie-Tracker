package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.notifications.NoOpProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.domain.model.LogWeightResult
import com.nazareech.nutrikey.shared.domain.model.WeightLogEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

class WeightTrackingUseCase(
    private val weightRepository: WeightRepository,
    private val logWeightUseCase: LogWeightUseCase,
    private val dateTimeProvider: DateTimeProvider,
    private val notificationRescheduler: ProgressNotificationRescheduler = NoOpProgressNotificationRescheduler,
) {
    fun observeAllWeights(): Flow<List<WeightLogEntry>> =
        weightRepository.observeAll()

    fun observeWeightsInRange(
        startDate: String,
        endDate: String,
    ): Flow<List<WeightLogEntry>> =
        weightRepository.observeByDateRange(startDate, endDate)

    suspend fun logWeight(
        weightKg: Double,
        date: String = dateTimeProvider.todayIsoDate(),
        note: String? = null,
    ): Result<LogWeightResult> =
        logWeightUseCase(weightKg = weightKg, date = date, note = note)

    suspend fun deleteWeightLog(logId: String): Result<Unit> {
        val trimmed = logId.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Weight log id must not be blank"))
        }
        return try {
            weightRepository.deleteById(trimmed)
            notificationRescheduler.reschedule()
            Result.success(Unit)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }
}
