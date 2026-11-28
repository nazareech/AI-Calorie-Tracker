package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class AiToolCallParser(
    private val sanitizer: JsonResponseSanitizer = JsonResponseSanitizer(),
    private val json: Json = NutriKeyJson,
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

    fun encodeArgumentsToJsonObject(call: AiToolCall): JsonObject =
        when (call) {
            is AiToolCall.LogMeal -> buildJsonObject {
                put("mealType", call.mealType)
                put("dishName", call.dishName)
                put("totalCalories", call.totalCalories)
                put("proteinGrams", call.proteinGrams)
                put("fatGrams", call.fatGrams)
                put("carbsGrams", call.carbsGrams)
                put(
                    "ingredients",
                    json.encodeToJsonElement(
                        ListSerializer(AnalyzedIngredient.serializer()),
                        call.ingredients,
                    ),
                )
            }

            is AiToolCall.LogWater -> buildJsonObject {
                put("amountMl", call.amountMl)
            }

            is AiToolCall.LogWeight -> buildJsonObject {
                put("weightKg", call.weightKg)
                if (call.note != null) put("note", call.note)
            }
        }
}
