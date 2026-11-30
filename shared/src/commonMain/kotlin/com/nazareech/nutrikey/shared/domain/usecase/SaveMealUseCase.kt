package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.media.MealPhotoStorage
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.data.local.room.DatabaseTransactionRunner
import com.nazareech.nutrikey.shared.data.local.room.DirectDatabaseTransactionRunner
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
 * Persists a confirmed [MealDraft] from any of the 4 input sources (`PHOTO_AI`, `TEXT_AI`, `BARCODE`, `MANUAL`),
 * or atomically updates an existing logged meal (`draft.existingMealId != null`) in a single Room
 * transaction on `Dispatchers.IO` while preserving immutable original metadata (`photoLocalPath`,
 * `date`, `timestamp`, `inputSource`).
 *
 * When [MealDraft.compressedJpegBytes] is present, saves the JPEG file via [MealPhotoStorage] first and
 * rolls back (deletes) that newly written photo if Room persistence fails.
 *
 * Post-commit side effects (`WidgetSnapshotPublisher.publishTodaySnapshot`) run strictly AFTER the
 * SQLite transaction commits and inside [NonCancellable].
 */
class SaveMealUseCase(
    private val mealRepository: MealRepository,
    private val mealPhotoStorage: MealPhotoStorage,
    private val dateTimeProvider: DateTimeProvider,
    private val idGenerator: IdGenerator,
    private val widgetPublisher: TodayWidgetPublisher = NoOpTodayWidgetPublisher,
    private val transactionRunner: DatabaseTransactionRunner = DirectDatabaseTransactionRunner,
) {
    suspend operator fun invoke(draft: MealDraft): Result<MealEntry> {
        val normalizedDate = validateIsoDate(draft.date).getOrElse { return Result.failure(it) }
        val trimmedDishName = draft.dishName.trim()
        if (trimmedDishName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Dish name must not be blank"))
        }
        validateDraftNutrition(draft).onFailure { return Result.failure(it) }

        var newlySavedPhotoPath: String? = null
        if (draft.compressedJpegBytes != null) {
            newlySavedPhotoPath = mealPhotoStorage.savePhoto(draft.compressedJpegBytes)
                .getOrElse { return Result.failure(it) }
        }

        return try {
            val savedEntry = withContext(NonCancellable) {
                val (entry, existingMeal) = transactionRunner.runInTransaction {
                    val existing = draft.existingMealId?.let { mealRepository.getMealById(it) }
                    val mealId = draft.existingMealId ?: idGenerator.nextId()
                    val preservedDate = existing?.date ?: normalizedDate
                    val preservedTimestamp = existing?.timestamp ?: dateTimeProvider.nowEpochMs()
                    val preservedSource = existing?.inputSource ?: draft.inputSource
                    val effectivePhotoPath = newlySavedPhotoPath
                        ?: existing?.photoLocalPath
                        ?: draft.existingPhotoLocalPath
                    val effectiveComment = draft.userComment?.trim()?.takeIf { it.isNotEmpty() }
                        ?: existing?.userComment

                    val builtEntry = MealEntry(
                        id = mealId,
                        date = preservedDate,
                        timestamp = preservedTimestamp,
                        mealType = draft.mealType,
                        inputSource = preservedSource,
                        dishName = trimmedDishName,
                        userComment = effectiveComment,
                        photoLocalPath = effectivePhotoPath,
                        totalCalories = draft.totalCalories,
                        proteinGrams = roundToOneDecimal(draft.proteinGrams),
                        fatGrams = roundToOneDecimal(draft.fatGrams),
                        carbsGrams = roundToOneDecimal(draft.carbsGrams),
                        isManuallyEdited = if (existing != null) true else draft.isManuallyEdited,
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
                    mealRepository.saveMeal(builtEntry)
                    builtEntry to existing
                }

                // Best-effort cleanup of replaced photo strictly after commit.
                val previousPhotoPath = existingMeal?.photoLocalPath
                if (newlySavedPhotoPath != null &&
                    previousPhotoPath != null &&
                    previousPhotoPath != newlySavedPhotoPath
                ) {
                    mealPhotoStorage.deletePhoto(previousPhotoPath)
                }

                // Publish widget snapshot strictly after transaction commit.
                val today = dateTimeProvider.todayIsoDate()
                if (entry.date == today || existingMeal?.date == today) {
                    widgetPublisher.publishTodaySnapshot()
                }

                entry
            }

            Result.success(savedEntry)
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
