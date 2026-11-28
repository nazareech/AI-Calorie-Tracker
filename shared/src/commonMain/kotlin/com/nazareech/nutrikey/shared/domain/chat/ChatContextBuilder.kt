package com.nazareech.nutrikey.shared.domain.chat

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.time.DateTimeProvider
import com.nazareech.nutrikey.shared.data.remote.ai.AiChatRole
import com.nazareech.nutrikey.shared.data.remote.ai.AiMessagePayload
import com.nazareech.nutrikey.shared.data.repository.UserProfileRepository
import com.nazareech.nutrikey.shared.domain.model.ChatMessage
import com.nazareech.nutrikey.shared.domain.model.ChatMessageRole
import com.nazareech.nutrikey.shared.domain.model.DailyNutritionSummary
import com.nazareech.nutrikey.shared.domain.model.MealEntry
import com.nazareech.nutrikey.shared.domain.prompts.ChatUserContext
import com.nazareech.nutrikey.shared.domain.prompts.PromptBuilder
import com.nazareech.nutrikey.shared.domain.usecase.ObserveDailySummaryUseCase
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Builds compact, token-efficient system context and sliding conversation history windows
 * for AI nutrition coach requests across all 3 provider adapters.
 */
class ChatContextBuilder(
    private val observeDailySummaryUseCase: ObserveDailySummaryUseCase,
    private val userProfileRepository: UserProfileRepository,
    private val promptBuilder: PromptBuilder,
    private val dateTimeProvider: DateTimeProvider,
    private val json: Json = NutriKeyJson,
) {
    suspend fun buildUserContext(
        date: String = dateTimeProvider.todayIsoDate(),
    ): ChatUserContext {
        val summary: DailyNutritionSummary = observeDailySummaryUseCase(date).first()
        val profile = userProfileRepository.getProfile()
        val compactMeals = summary.meals.map { it.toCompactSummary() }

        return ChatUserContext(
            currentDate = summary.date,
            goalType = profile?.goalType?.name ?: DEFAULT_GOAL_TYPE,
            currentWeightKg = profile?.currentWeightKg ?: 0.0,
            effectiveCalorieTarget = summary.effectiveCalorieTarget,
            proteinTargetG = summary.proteinTargetG,
            fatTargetG = summary.fatTargetG,
            carbsTargetG = summary.carbsTargetG,
            consumedKcal = summary.caloriesConsumed,
            consumedProteinG = summary.proteinConsumedG,
            consumedFatG = summary.fatConsumedG,
            consumedCarbsG = summary.carbsConsumedG,
            remainingKcal = summary.caloriesRemaining,
            remainingProteinG = summary.proteinRemainingG,
            waterConsumedMl = summary.waterConsumedMl,
            waterTargetMl = summary.waterTargetMl,
            stepsCount = summary.stepsCount,
            activeBurnedKcal = summary.activeCaloriesBurned,
            addBurnedCaloriesToTarget = summary.addBurnedCaloriesToTarget,
            todaysMealsCompactJson = json.encodeToString(compactMeals),
        )
    }

    suspend fun buildSystemPrompt(
        date: String = dateTimeProvider.todayIsoDate(),
        language: AppLanguage? = null,
    ): String {
        val context = buildUserContext(date)
        return promptBuilder.buildChatSystemPrompt(context = context, language = language)
    }

    /**
     * Selects a sliding text-only window of the latest [maxMessages] chronological messages
     * (never sending photo payloads) and trims any leading assistant message so the sequence
     * starts with a user turn as required by Anthropic Claude and Gemini APIs.
     */
    fun buildConversationWindow(
        historyChronological: List<ChatMessage>,
        maxMessages: Int = DEFAULT_HISTORY_WINDOW_SIZE,
    ): List<AiMessagePayload> {
        require(maxMessages in 1..MAX_HISTORY_WINDOW_SIZE) {
            "maxMessages must be within 1..$MAX_HISTORY_WINDOW_SIZE, was $maxMessages"
        }
        val windowed = historyChronological
            .filter { it.content.isNotBlank() }
            .takeLast(maxMessages)
            .dropWhile { it.role != ChatMessageRole.USER }

        return windowed.map { message ->
            AiMessagePayload(
                role = when (message.role) {
                    ChatMessageRole.USER -> AiChatRole.USER
                    ChatMessageRole.ASSISTANT -> AiChatRole.ASSISTANT
                },
                content = message.content,
            )
        }
    }

    private fun MealEntry.toCompactSummary(): CompactMealForPrompt =
        CompactMealForPrompt(
            type = mealType.name,
            name = dishName,
            kcal = totalCalories,
            p = proteinGrams,
            f = fatGrams,
            c = carbsGrams,
        )

    @Serializable
    private data class CompactMealForPrompt(
        val type: String,
        val name: String,
        val kcal: Int,
        val p: Double,
        val f: Double,
        val c: Double,
    )

    companion object {
        const val DEFAULT_HISTORY_WINDOW_SIZE = 12
        const val MAX_HISTORY_WINDOW_SIZE = 15
        private const val DEFAULT_GOAL_TYPE = "MAINTAIN"
    }
}
