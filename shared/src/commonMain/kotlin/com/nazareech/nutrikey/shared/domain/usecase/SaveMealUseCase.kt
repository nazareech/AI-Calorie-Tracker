package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.repository.MealRepository
import com.nazareech.nutrikey.shared.data.widget.NoOpTodayWidgetPublisher
import com.nazareech.nutrikey.shared.data.widget.TodayWidgetPublisher
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealEntry
import com.nazareech.nutrikey.shared.domain.model.MealIngredient
import com.nazareech.nutrikey.shared.domain.model.roundToOneDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Persists a confirmed [MealDraft] from any of the 4 input sources (`PHOTO_AI`, `TEXT_AI`, `BARCODE`, `MANUAL`).
 *
 * When [MealDraft.compressedJpegBytes] is present, saves the JPEG file via [MealPhotoStorage] first and
 * rolls back (deletes) that newly written photo if Room persistence fails.
 */
class SaveMealUseCase(
    private val mealRepository: MealRepository,
    private val mealPhotoStorage: MealPhotoStorage,
    private val dateTimeProvider: DateTimeProvider,
    private val idGenerator: IdGenerator,
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
) {
    suspend operator fun invoke(draft: MealDraft): Result<MealEntry> {
        val normalizedDate = validateIsoDate(draft.date).getOrElse { return Result.failure(it) }
        val trimmedDishName = draft.dishName.trim()
        if (trimmedDishName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Dish name must not be blank"))
        }
        validateDraftNutrition(draft).onFailure { return Result.failure(it) }

        val existingMeal = draft.existingMealId?.let { mealRepository.getMealById(it) }
        val mealId = draft.existingMealId ?: idGenerator.nextId()
        val timestamp = existingMeal?.timestamp ?: dateTimeProvider.nowEpochMs()

        var newlySavedPhotoPath: String? = null
        val effectivePhotoPath = if (draft.compressedJpegBytes != null) {
            val savedPath = mealPhotoStorage.savePhoto(draft.compressedJpegBytes)
                .getOrElse { return Result.failure(it) }
            newlySavedPhotoPath = savedPath
            savedPath
        } else {
            draft.existingPhotoLocalPath ?: existingMeal?.photoLocalPath
        }

        val entry = MealEntry(
            id = mealId,
            date = normalizedDate,
            timestamp = timestamp,
            mealType = draft.mealType,
            inputSource = draft.inputSource,
            dishName = trimmedDishName,
            userComment = draft.userComment?.trim()?.takeIf { it.isNotEmpty() },
            photoLocalPath = effectivePhotoPath,
            totalCalories = draft.totalCalories,
            proteinGrams = roundToOneDecimal(draft.proteinGrams),
            fatGrams = roundToOneDecimal(draft.fatGrams),
            carbsGrams = roundToOneDecimal(draft.carbsGrams),
            isManuallyEdited = draft.isManuallyEdited,
            ingredients = draft.ingredients.map { ingredient ->
                MealIngredient(
                    id = ingredient.id ?: idGenerator.nextId(),
                    mealEntryId = mealId,
                    name = ingredient.name.trim(),
                    weightGrams = ingredient.weightGrams,
                    calories = ingredient.calories,
                    proteinGrams = roundToOneDecimal(ingredient.proteinGrams),
                    fatGrams = roundToOneDecimal(ingredient.fatGrams),
                    carbsGrams = roundToOneDecimal(ingredient.carbsGrams),
                )
            },
        )

        return try {
            mealRepository.saveMeal(entry)

            // Best-effort cleanup of replaced photo when editing an existing meal with a new photo.
            val previousPhotoPath = existingMeal?.photoLocalPath
            if (newlySavedPhotoPath != null &&
                previousPhotoPath != null &&
                previousPhotoPath != newlySavedPhotoPath
            ) {
                mealPhotoStorage.deletePhoto(previousPhotoPath)
            }

            if (entry.date == dateTimeProvider.todayIsoDate() ||
                existingMeal?.date == dateTimeProvider.todayIsoDate()
            ) {
                widgetPublisher.publishTodaySnapshot()
            }

            Result.success(entry)
        } catch (t: Throwable) {
            if (newlySavedPhotoPath != null) {
                withContext(NonCancellable) {
                    mealPhotoStorage.deletePhoto(newlySavedPhotoPath)
                }
            }
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    private fun validateDraftNutrition(draft: MealDraft): Result<Unit> {
        if (draft.totalCalories < 0) {
            return Result.failure(IllegalArgumentException("totalCalories must be non-negative"))
        }
        if (!draft.proteinGrams.isFinite() || draft.proteinGrams < 0.0 ||
            !draft.fatGrams.isFinite() || draft.fatGrams < 0.0 ||
            !draft.carbsGrams.isFinite() || draft.carbsGrams < 0.0
        ) {
            return Result.failure(IllegalArgumentException("Macros must be finite and non-negative"))
        }
        for (ingredient in draft.ingredients) {
            if (ingredient.name.trim().isEmpty()) {
                return Result.failure(IllegalArgumentException("Ingredient name must not be blank"))
            }
            if (ingredient.weightGrams < 0 || ingredient.calories < 0) {
                return Result.failure(IllegalArgumentException("Ingredient weight and calories must be non-negative"))
            }
            if (!ingredient.proteinGrams.isFinite() || ingredient.proteinGrams < 0.0 ||
                !ingredient.fatGrams.isFinite() || ingredient.fatGrams < 0.0 ||
                !ingredient.carbsGrams.isFinite() || ingredient.carbsGrams < 0.0
            ) {
                return Result.failure(IllegalArgumentException("Ingredient macros must be finite and non-negative"))
            }
        }
        return Result.success(Unit)
    }
}
