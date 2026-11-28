package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.media.ImageCompressor
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.remote.ai.AiError
import com.nazareech.nutrikey.shared.data.remote.ai.MealAnalysisResult
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealIngredientDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType
import com.nazareech.nutrikey.shared.domain.model.roundToOneDecimal
import kotlinx.datetime.LocalDate

/**
 * Compresses raw meal photo bytes and runs AI Vision analysis through the single active provider.
 * Returns an editable [MealDraft] without persisting anything to Room or disk until user confirmation.
 */
class AnalyzeMealPhotoUseCase(
    private val imageCompressor: ImageCompressor,
    private val aiProviderRepository: AiProviderRepository,
    private val languageManager: AppLanguageManager,
    private val dateTimeProvider: DateTimeProvider,
) {
    suspend operator fun invoke(
        rawImageBytes: ByteArray,
        userComment: String? = null,
        mealType: MealType = MealType.LUNCH,
        date: String = dateTimeProvider.todayIsoDate(),
        language: AppLanguage? = null,
    ): Result<MealDraft> {
        val normalizedDate = validateIsoDate(date).getOrElse { return Result.failure(it) }
        if (rawImageBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Meal photo bytes must not be empty"))
        }

        val resolved = aiProviderRepository.resolveActiveProvider()
            .getOrElse { return Result.failure(it) }

        if (!resolved.config.supportsVision) {
            return Result.failure(
                AiError.VisionNotSupported(
                    provider = resolved.config.providerType,
                    modelId = resolved.config.modelId,
                ),
            )
        }

        val compressedBytes = imageCompressor.compressToJpeg(rawImageBytes)
            .getOrElse { return Result.failure(it) }

        val trimmedComment = userComment?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveLanguage = language ?: languageManager.currentLanguage.value
        val analysis = resolved.provider.analyzeMealPhoto(
            config = resolved.config,
            imageJpegBytes = compressedBytes,
            userComment = trimmedComment,
            language = effectiveLanguage,
        ).getOrElse { return Result.failure(it) }

        return Result.success(
            analysis.toMealDraft(
                date = normalizedDate,
                mealType = mealType,
                inputSource = MealInputSource.PHOTO_AI,
                userComment = trimmedComment,
                compressedJpegBytes = compressedBytes,
            ),
        )
    }
}

internal fun MealAnalysisResult.toMealDraft(
    date: String,
    mealType: MealType,
    inputSource: MealInputSource,
    userComment: String?,
    compressedJpegBytes: ByteArray?,
): MealDraft =
    MealDraft(
        date = date,
        mealType = mealType,
        inputSource = inputSource,
        dishName = dishName.trim(),
        userComment = userComment,
        totalCalories = totalCalories.coerceAtLeast(0),
        proteinGrams = roundToOneDecimal(proteinGrams.coerceAtLeast(0.0)),
        fatGrams = roundToOneDecimal(fatGrams.coerceAtLeast(0.0)),
        carbsGrams = roundToOneDecimal(carbsGrams.coerceAtLeast(0.0)),
        ingredients = ingredients.map { ingredient ->
            MealIngredientDraft(
                name = ingredient.name.trim(),
                weightGrams = ingredient.estimatedWeightGrams.coerceAtLeast(0),
                calories = ingredient.calories.coerceAtLeast(0),
                proteinGrams = roundToOneDecimal(ingredient.proteinGrams.coerceAtLeast(0.0)),
                fatGrams = roundToOneDecimal(ingredient.fatGrams.coerceAtLeast(0.0)),
                carbsGrams = roundToOneDecimal(ingredient.carbsGrams.coerceAtLeast(0.0)),
            )
        },
        confidenceScore = confidenceScore.coerceIn(0.0, 1.0),
        aiNotes = aiNotes?.trim()?.takeIf { it.isNotEmpty() },
        compressedJpegBytes = compressedJpegBytes,
        isManuallyEdited = false,
    )

internal fun validateIsoDate(raw: String): Result<String> {
    val trimmed = raw.trim()
    return try {
        Result.success(LocalDate.parse(trimmed).toString())
    } catch (e: IllegalArgumentException) {
        Result.failure(IllegalArgumentException("Invalid ISO date format (expected YYYY-MM-DD): '$raw'", e))
    }
}
