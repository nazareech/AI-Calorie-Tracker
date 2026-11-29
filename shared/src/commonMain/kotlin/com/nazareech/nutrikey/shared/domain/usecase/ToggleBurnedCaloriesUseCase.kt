package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.data.widget.NoOpTodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import kotlinx.coroutines.CancellationException

/**
 * Toggles `user_profile.add_burned_calories_to_target` and immediately refreshes today's
 * home-screen widget snapshot because the effective calorie target changes (`K_base + K_burned`).
 */
class ToggleBurnedCaloriesUseCase(
    private val userProfileRepository: UserProfileRepository,
    private val dateTimeProvider: DateTimeProvider,
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
) {
    suspend operator fun invoke(enabled: Boolean): Result<Boolean> =
        try {
            userProfileRepository.updateAddBurnedCaloriesToTarget(
                enabled = enabled,
                updatedAtEpochMs = dateTimeProvider.nowEpochMs(),
            )
            widgetPublisher.publishTodaySnapshot()
            Result.success(enabled)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
}
