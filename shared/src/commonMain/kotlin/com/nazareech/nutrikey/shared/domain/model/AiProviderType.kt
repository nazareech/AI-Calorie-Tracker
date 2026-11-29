package com.nazareech.nutrikey.shared.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AiProviderType {
    OPENAI,
    GEMINI,
    CLAUDE,
    KIMI,
    DEEPSEEK,
    QWEN,
    GROQ,
}
