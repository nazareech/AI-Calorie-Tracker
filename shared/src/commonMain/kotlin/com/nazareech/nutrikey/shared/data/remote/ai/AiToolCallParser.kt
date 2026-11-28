package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import kotlinx.serialization.Serializable

class AiToolCallParser(
    private val sanitizer: JsonResponseSanitizer = JsonResponseSanitizer(),
) {
    @Serializable
    private data class LogMealArgs(
        val mealType: String,
        val dishName: String,
        val totalCalories: Int,
        val proteinGrams: Double,
        val fatGrams: Double,
        val carbsGrams: Double,
        val ingredients: List<AnalyzedIngredient> = emptyList(),
    )

    @Serializable
    private data class LogWaterArgs(
        val amountMl: Int,
    )

    @Serializable
    private data class LogWeightArgs(
        val weightKg: Double,
        val note: String? = null,
    )

    fun parse(
        callId: String,
        toolName: String,
        argumentsJson: String,
        provider: AiProviderType,
    ): Result<AiToolCall> =
        when (toolName) {
            AiToolCall.TOOL_LOG_MEAL -> sanitizer.decode<LogMealArgs>(argumentsJson, provider).map { args ->
                AiToolCall.LogMeal(
                    callId = callId,
                    mealType = args.mealType,
                    dishName = args.dishName,
                    totalCalories = args.totalCalories,
                    proteinGrams = args.proteinGrams,
                    fatGrams = args.fatGrams,
                    carbsGrams = args.carbsGrams,
                    ingredients = args.ingredients,
                )
            }

            AiToolCall.TOOL_LOG_WATER -> sanitizer.decode<LogWaterArgs>(argumentsJson, provider).map { args ->
                AiToolCall.LogWater(
                    callId = callId,
                    amountMl = args.amountMl,
                )
            }

            AiToolCall.TOOL_LOG_WEIGHT -> sanitizer.decode<LogWeightArgs>(argumentsJson, provider).map { args ->
                AiToolCall.LogWeight(
                    callId = callId,
                    weightKg = args.weightKg,
                    note = args.note,
                )
            }

            else -> Result.failure(
                AiError.InvalidAiResponse(
                    provider = provider,
                    reason = "Unknown AI tool requested: $toolName",
                ),
            )
        }
}
