package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.local.room.DatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.DirectDatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.repository.WeightRepository
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileInput
import com.nazareech.nutrikey.shared.domain.model.SaveUserProfileResult
import com.nazareech.nutrikey.shared.domain.model.WeightLogEntry
import kotlinx.coroutines.CancellationException

/**
 * Completes initial user onboarding atomically:
 * - calculates and saves `user_profile` + today's `daily_target_snapshots` via [SaveUserProfileUseCase];
 * - optionally records the initial baseline weigh-in in `weight_logs`;
 * - applies selected [com.nazareech.nutrikey.shared.core.AppLanguage] via [AppLanguageManager].
 */
class OnboardingProfileUseCase(
    private val saveUserProfileUseCase: SaveUserProfileUseCase,
    private val weightRepository: WeightRepository,
    private val languageManager: AppLanguageManager,
    private val dateTimeProvider: DateTimeProvider,
    private val idGenerator: IdGenerator,
    private val transactionRunner: DatabaseTransactionRunner = DirectDatabaseTransactionRunner,
) {
    suspend operator fun invoke(
        input: SaveUserProfileInput,
        recordInitialWeightLog: Boolean = true,
    ): Result<SaveUserProfileResult> =
        try {
            val saved = transactionRunner.runInTransaction {
                val profileResult = saveUserProfileUseCase(input)
                    .getOrElse { return@runInTransaction Result.failure(it) }

                if (recordInitialWeightLog) {
                    weightRepository.upsert(
                        WeightLogEntry(
                            id = idGenerator.nextId(),
                            date = profileResult.todaySnapshotDate,
                            weightKg = profileResult.profile.currentWeightKg,
                            note = null,
                            timestamp = dateTimeProvider.nowEpochMs(),
                        ),
                    )
                }

                Result.success(profileResult)
            }

            saved.onSuccess { result ->
                if (input.appLanguage != null) {
                    languageManager.setLanguage(
                        language = result.profile.appLanguage,
                        updatedAtEpochMs = result.profile.updatedAt,
                    )
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
}
