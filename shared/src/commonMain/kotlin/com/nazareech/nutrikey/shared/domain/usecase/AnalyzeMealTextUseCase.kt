package com.nazareech.nutrikey.shared.domain.usecase

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.localization.AppLanguageManager
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.repository.AiProviderRepository
import com.nazareech.nutrikey.shared.domain.model.MealDraft
import com.nazareech.nutrikey.shared.domain.model.MealInputSource
import com.nazareech.nutrikey.shared.domain.model.MealType

/**
 * Analyzes a free-text meal description via the active AI provider (works across all 6 providers,
 * including text-only models such as DeepSeek). Returns an editable [MealDraft] without saving.
 */
class AnalyzeMealTextUseCase(
    private val aiProviderRepository: AiProviderRepository,
    private val languageManager: AppLanguageManager,
    private val dateTimeProvider: DateTimeProvider,
) {
    suspend operator fun invoke(
        mealDescription: String,
        mealType: MealType = MealType.LUNCH,
        date: String = dateTimeProvider.todayIsoDate(),
        language: AppLanguage? = null,
    ): Result<MealDraft> {
        val normalizedDate = validateIsoDate(date).getOrElse { return Result.failure(it) }
        val trimmedDescription = mealDescription.trim()
        if (trimmedDescription.isEmpty()) {
            return Result.failure(IllegalArgumentException("Meal description must not be blank"))
        }

        val resolved = aiProviderRepository.resolveActiveProvider()
            .getOrElse { return Result.failure(it) }

        val effectiveLanguage = language ?: languageManager.currentLanguage.value
        val analysis = resolved.provider.analyzeMealText(
            config = resolved.config,
            mealDescription = trimmedDescription,
            language = effectiveLanguage,
        ).getOrElse { return Result.failure(it) }

        return Result.success(
            analysis.toMealDraft(
                date = normalizedDate,
                mealType = mealType,
                inputSource = MealInputSource.TEXT_AI,
                userComment = trimmedDescription,
                compressedJpegBytes = null,
            ),
        )
    }
}
