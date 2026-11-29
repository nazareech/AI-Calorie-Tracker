package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.notifications.NoOpProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.notifications.ProgressNotificationRescheduler
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.local.room.DatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.DirectDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.data.widget.NoOpTodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.calculator.NutritionCalculator
import com.nazareech.nutrikey.shared.domain.model.DailyTargets
import com.nazareech.nutrikey.shared.domain.model.LogWeightResult
import com.nazareech.nutrikey.shared.domain.model.NutritionCalculationInput
import com.nazareech.nutrikey.shared.domain.model.WeightLogEntry
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate

/**
 * Records a weigh-in into `weight_logs` and conditionally recalculates nutrition targets:
 * - If the logged entry is the newest weight record (not backdated behind an existing newer weigh-in
 *   or behind today's onboarding profile), updates `user_profile.current_weight_kg`, recalculates
 *   calories/macros/water via [NutritionCalculator], and upserts ONLY today's `daily_target_snapshots` row.
 * - Historical `daily_target_snapshots` rows for previous dates are never overwritten.
 * - Backdated entries never overwrite the current profile weight or today's targets.
 */
class LogWeightUseCase(
    private val weightRepository: WeightRepository,
    private val userProfileRepository: UserProfileRepository,
    private val nutritionCalculator: NutritionCalculator,
    private val dateTimeProvider: DateTimeProvider,
    private val idGenerator: IdGenerator,
    private val transactionRunner: DatabaseTransactionRunner = DirectDatabaseTransactionRunner,
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
    private val notificationRescheduler: ProgressNotificationRescheduler = NoOpProgressNotificationRescheduler,
) {
    suspend operator fun invoke(
        weightKg: Double,
        date: String = dateTimeProvider.todayIsoDate(),
        note: String? = null,
        treatAsCurrentIfLatest: Boolean = false,
    ): Result<LogWeightResult> {
        val normalizedDate = validateIsoDate(date).getOrElse { return Result.failure(it) }
        if (!weightKg.isFinite() ||
            weightKg !in NutritionCalculator.MIN_WEIGHT_KG..NutritionCalculator.MAX_WEIGHT_KG
        ) {
            return Result.failure(
                IllegalArgumentException(
                    "Weight must be within ${NutritionCalculator.MIN_WEIGHT_KG}..${NutritionCalculator.MAX_WEIGHT_KG} kg, was $weightKg",
                ),
            )
        }

        return try {
            val result = transactionRunner.runInTransaction {
                val nowMs = dateTimeProvider.nowEpochMs()
                val today = dateTimeProvider.todayLocalDate()
                val todayIso = today.toString()
                val parsedEntryDate = LocalDate.parse(normalizedDate)

                val previousLatest = weightRepository.getLatest()
                val entry = WeightLogEntry(
                    id = idGenerator.nextId(),
                    date = normalizedDate,
                    weightKg = weightKg,
                    note = note?.trim()?.takeIf { it.isNotEmpty() },
                    timestamp = nowMs,
                )
                weightRepository.upsert(entry)

                val latestAfterInsert = weightRepository.getLatest()
                val isLatestInLog = latestAfterInsert?.id == entry.id
                val isBackdatedBeforeTodayWithNoPriorLogs =
                    !treatAsCurrentIfLatest && previousLatest == null && parsedEntryDate < today
                val shouldRecalculate = isLatestInLog && !isBackdatedBeforeTodayWithNoPriorLogs

                if (!shouldRecalculate) {
                    return@runInTransaction LogWeightResult(
                        entry = entry,
                        didUpdateProfileAndTodayTargets = false,
                        updatedTargets = null,
                    )
                }

                val existingProfile = userProfileRepository.getProfile()
                    ?: return@runInTransaction LogWeightResult(
                        entry = entry,
                        didUpdateProfileAndTodayTargets = false,
                        updatedTargets = null,
                    )

                val ageYears = nutritionCalculator.calculateAgeYears(
                    birthDate = LocalDate.parse(existingProfile.birthDate),
                    referenceDate = today,
                )
                val recalculatedTargets = nutritionCalculator.calculate(
                    NutritionCalculationInput(
                        gender = existingProfile.gender,
                        ageYears = ageYears,
                        heightCm = existingProfile.heightCm,
                        weightKg = entry.weightKg,
                        activityLevel = existingProfile.activityLevel,
                        goalType = existingProfile.goalType,
                    ),
                )

                val updatedProfile = existingProfile.copy(
                    currentWeightKg = entry.weightKg,
                    dailyCalorieTarget = recalculatedTargets.dailyCalorieTarget,
                    proteinTargetG = recalculatedTargets.macros.proteinGrams,
                    fatTargetG = recalculatedTargets.macros.fatGrams,
                    carbsTargetG = recalculatedTargets.macros.carbsGrams,
                    waterTargetMl = recalculatedTargets.waterTargetMl,
                    updatedAt = nowMs,
                )
                val todaySnapshot = DailyTargets(
                    date = todayIso,
                    calorieTarget = updatedProfile.dailyCalorieTarget,
                    proteinTargetG = updatedProfile.proteinTargetG,
                    fatTargetG = updatedProfile.fatTargetG,
                    carbsTargetG = updatedProfile.carbsTargetG,
                    waterTargetMl = updatedProfile.waterTargetMl,
                )

                userProfileRepository.saveProfileAndSnapshot(
                    profile = updatedProfile,
                    snapshot = todaySnapshot,
                )

                LogWeightResult(
                    entry = entry,
                    didUpdateProfileAndTodayTargets = true,
                    updatedTargets = recalculatedTargets,
                )
            }
            if (result.didUpdateProfileAndTodayTargets) {
                widgetPublisher.publishTodaySnapshot()
            }
            notificationRescheduler.reschedule()
            Result.success(result)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }
}
