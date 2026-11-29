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
            AiProviderType.GROQ -> "https://api.groq.com/openai/v1"
        }

    fun recommendedModels(providerType: AiProviderType): List<AiModelSpec> =
        when (providerType) {
            AiProviderType.OPENAI -> listOf(
                AiModelSpec("gpt-4o-mini", "GPT-4o mini", supportsVision = true),
                AiModelSpec("gpt-4.1-mini", "GPT-4.1 mini", supportsVision = true),
                AiModelSpec("gpt-4o", "GPT-4o", supportsVision = true),
            )

            AiProviderType.GEMINI -> listOf(
                AiModelSpec("gemini-flash-latest", "Gemini Flash (Latest)", supportsVision = true),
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

            AiProviderType.GROQ -> listOf(
                AiModelSpec("qwen/qwen3.8-27b", "Qwen 3.8 27B (Vision)", supportsVision = true),
                AiModelSpec("openai/gpt-oss-120b", "GPT-OSS 120B (Text)", supportsVision = false),
                AiModelSpec("openai/gpt-oss-20b", "GPT-OSS 20B (Text)", supportsVision = false),
            )
        }

    fun defaultModel(providerType: AiProviderType): AiModelSpec =
        recommendedModels(providerType).first()

    fun supportsVision(providerType: AiProviderType, modelId: String): Boolean {
        val normalized = normalizeModelId(providerType, modelId)
        val known = recommendedModels(providerType).firstOrNull {
            it.id.equals(normalized, ignoreCase = true)
        }
        if (known != null) return known.supportsVision
        if (providerType == AiProviderType.DEEPSEEK) return false
        if (providerType == AiProviderType.GROQ) {
            val lower = normalized.lowercase()
            if (lower.startsWith("openai/gpt-oss") || lower.contains("gpt-oss")) return false
            return lower.contains("vision") ||
                lower.contains("qwen3.8") ||
                lower.contains("scout") ||
                lower.contains("maverick") ||
                lower.contains("vl")
        }
        return true
    }

    /**
     * Strips surrounding whitespace, CR/LF line breaks, and invisible clipboard characters so
     * pasted API keys never trigger OkHttp header validation errors on Android.
     */
    fun sanitizeApiKey(rawApiKey: String): String =
        rawApiKey
            .replace("\r", "")
            .replace("\n", "")
            .replace("\u200B", "")
            .replace("\uFEFF", "")
            .trim()

    fun sanitizeBaseUrl(rawBaseUrl: String): String =
        rawBaseUrl
            .replace("\r", "")
            .replace("\n", "")
            .replace("\u200B", "")
            .replace("\uFEFF", "")
            .trim()
            .trimEnd('/')

    fun normalizeModelId(
        providerType: AiProviderType,
        rawModelId: String,
    ): String {
        val cleaned = rawModelId
            .replace("\r", "")
            .replace("\n", "")
            .replace("\u200B", "")
            .replace("\uFEFF", "")
            .trim()
        if (providerType == AiProviderType.GEMINI && cleaned.startsWith(GEMINI_MODELS_PREFIX, ignoreCase = true)) {
            return cleaned.substring(GEMINI_MODELS_PREFIX.length).trim()
        }
        return cleaned
    }

    fun isValidHttpBaseUrl(baseUrl: String): Boolean {
        if (baseUrl.isBlank()) return false
        if (baseUrl.any { it.isWhitespace() }) return false
        return baseUrl.startsWith("https://", ignoreCase = true) ||
            baseUrl.startsWith("http://", ignoreCase = true)
    }

    val openAiCompatibleProviders: Set<AiProviderType> = setOf(
        AiProviderType.OPENAI,
        AiProviderType.KIMI,
        AiProviderType.DEEPSEEK,
        AiProviderType.QWEN,
        AiProviderType.GROQ,
    )

    private const val GEMINI_MODELS_PREFIX = "models/"
}
