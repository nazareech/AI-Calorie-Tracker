package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import kotlinx.serialization.Serializable

data class AiModelSpec(
    val id: String,
    val displayName: String,
    val supportsVision: Boolean,
)

data class ActiveAiConfig(
    val providerType: AiProviderType,
    val apiKey: SecretValue,
    val modelId: String,
    val baseUrl: String = AiProviderDefaults.defaultBaseUrl(providerType),
    val supportsVision: Boolean = AiProviderDefaults.supportsVision(providerType, modelId),
)

@Serializable
data class MealAnalysisResult(
    val dishName: String,
    val totalCalories: Int,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
    val confidenceScore: Double,
    val ingredients: List<AnalyzedIngredient> = emptyList(),
    val aiNotes: String? = null,
)

@Serializable
data class AnalyzedIngredient(
    val name: String,
    val estimatedWeightGrams: Int,
    val calories: Int,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
)

@Serializable
sealed class AiToolCall {
    abstract val callId: String
    abstract val toolName: String

    @Serializable
    data class LogMeal(
        override val callId: String,
        val mealType: String,
        val dishName: String,
        val totalCalories: Int,
        val proteinGrams: Double,
        val fatGrams: Double,
        val carbsGrams: Double,
        val ingredients: List<AnalyzedIngredient> = emptyList(),
    ) : AiToolCall() {
        override val toolName: String get() = TOOL_LOG_MEAL
    }

    @Serializable
    data class LogWater(
        override val callId: String,
        val amountMl: Int,
    ) : AiToolCall() {
        override val toolName: String get() = TOOL_LOG_WATER
    }

    @Serializable
    data class LogWeight(
        override val callId: String,
        val weightKg: Double,
        val note: String? = null,
    ) : AiToolCall() {
        override val toolName: String get() = TOOL_LOG_WEIGHT
    }

    companion object {
        const val TOOL_LOG_MEAL = "log_meal"
        const val TOOL_LOG_WATER = "log_water"
        const val TOOL_LOG_WEIGHT = "log_weight"
    }
}

enum class AiChatRole {
    USER,
    ASSISTANT,
    TOOL,
}

data class AiMessagePayload(
    val role: AiChatRole,
    val content: String? = null,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolCalls: List<AiToolCall> = emptyList(),
)

data class AiChatResponse(
    val textContent: String?,
    val toolCalls: List<AiToolCall> = emptyList(),
)
