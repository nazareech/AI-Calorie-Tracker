package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import kotlinx.coroutines.CancellationException

/**
 * Deletes a meal entry from Room (cascading to `meal_ingredients`) and removes its local photo file
 * via [MealPhotoStorage] when present.
 */
class DeleteMealUseCase(
    private val mealRepository: MealRepository,
    private val mealPhotoStorage: MealPhotoStorage,
) {
    suspend operator fun invoke(mealId: String): Result<Unit> {
        val trimmedId = mealId.trim()
        if (trimmedId.isEmpty()) {
            return Result.failure(IllegalArgumentException("mealId must not be blank"))
        }

        return try {
            val existing = mealRepository.getMealById(trimmedId)
                ?: return Result.success(Unit)

            mealRepository.deleteMealById(trimmedId)

            val photoPath = existing.photoLocalPath?.takeIf { it.isNotBlank() }
            if (photoPath != null) {
                mealPhotoStorage.deletePhoto(photoPath)
            } else {
                Result.success(Unit)
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }
}
