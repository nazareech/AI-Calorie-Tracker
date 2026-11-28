package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.prompts.AiToolDefinition
import com.nazareech.nutrikey.shared.domain.prompts.ToolDefinitions

interface AiProvider {
    val providerType: AiProviderType

    suspend fun validateConnection(config: ActiveAiConfig): Result<Unit>

    suspend fun analyzeMealPhoto(
        config: ActiveAiConfig,
        imageJpegBytes: ByteArray,
        userComment: String? = null,
        language: AppLanguage? = null,
    ): Result<MealAnalysisResult>

    suspend fun analyzeMealText(
        config: ActiveAiConfig,
        mealDescription: String,
        language: AppLanguage? = null,
    ): Result<MealAnalysisResult>

    suspend fun sendChatMessage(
        config: ActiveAiConfig,
        systemPrompt: String,
        messages: List<AiMessagePayload>,
        tools: List<AiToolDefinition> = ToolDefinitions.defaultTools,
    ): Result<AiChatResponse>

    suspend fun generateWeeklySummary(
        config: ActiveAiConfig,
        systemPrompt: String,
        weeklyStatsJson: String,
    ): Result<String>
}
