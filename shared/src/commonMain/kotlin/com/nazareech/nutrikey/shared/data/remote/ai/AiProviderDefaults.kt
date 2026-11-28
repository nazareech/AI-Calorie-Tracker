package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.domain.model.AiProviderType

object AiProviderDefaults {

    fun defaultBaseUrl(providerType: AiProviderType): String =
        when (providerType) {
            AiProviderType.OPENAI -> "https://api.openai.com/v1"
            AiProviderType.GEMINI -> "https://generativelanguage.googleapis.com/v1beta"
            AiProviderType.CLAUDE -> "https://api.anthropic.com/v1"
            AiProviderType.KIMI -> "https://api.moonshot.ai/v1"
            AiProviderType.DEEPSEEK -> "https://api.deepseek.com/v1"
            AiProviderType.QWEN -> "https://dashscope-intl.aliyuncs.com/compatible-mode/v1"
        }

    fun recommendedModels(providerType: AiProviderType): List<AiModelSpec> =
        when (providerType) {
            AiProviderType.OPENAI -> listOf(
                AiModelSpec("gpt-4o-mini", "GPT-4o mini", supportsVision = true),
                AiModelSpec("gpt-4.1-mini", "GPT-4.1 mini", supportsVision = true),
                AiModelSpec("gpt-4o", "GPT-4o", supportsVision = true),
            )

            AiProviderType.GEMINI -> listOf(
                AiModelSpec("gemini-2.5-flash", "Gemini 2.5 Flash", supportsVision = true),
                AiModelSpec("gemini-2.5-pro", "Gemini 2.5 Pro", supportsVision = true),
            )

            AiProviderType.CLAUDE -> listOf(
                AiModelSpec("claude-sonnet-4-20250514", "Claude Sonnet 4", supportsVision = true),
                AiModelSpec("claude-3-5-haiku-20241022", "Claude 3.5 Haiku", supportsVision = true),
            )

            AiProviderType.KIMI -> listOf(
                AiModelSpec(
                    "moonshot-v1-8k-vision-preview",
                    "Kimi v1 8K Vision",
                    supportsVision = true,
                ),
                AiModelSpec("moonshot-v1-8k", "Kimi v1 8K (Text)", supportsVision = false),
            )

            AiProviderType.DEEPSEEK -> listOf(
                AiModelSpec("deepseek-chat", "DeepSeek Chat (Text)", supportsVision = false),
                AiModelSpec("deepseek-reasoner", "DeepSeek Reasoner (Text)", supportsVision = false),
            )

            AiProviderType.QWEN -> listOf(
                AiModelSpec("qwen-vl-max", "Qwen VL Max", supportsVision = true),
                AiModelSpec("qwen-vl-plus", "Qwen VL Plus", supportsVision = true),
                AiModelSpec("qwen-plus", "Qwen Plus (Text)", supportsVision = false),
            )
        }

    fun defaultModel(providerType: AiProviderType): AiModelSpec =
        recommendedModels(providerType).first()

    fun supportsVision(providerType: AiProviderType, modelId: String): Boolean {
        val known = recommendedModels(providerType).firstOrNull {
            it.id.equals(modelId, ignoreCase = true)
        }
        if (known != null) return known.supportsVision
        return providerType != AiProviderType.DEEPSEEK
    }

    val openAiCompatibleProviders: Set<AiProviderType> = setOf(
        AiProviderType.OPENAI,
        AiProviderType.KIMI,
        AiProviderType.DEEPSEEK,
        AiProviderType.QWEN,
    )
}
