package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

class JsonResponseSanitizer(
    private val json: Json = NutriKeyJson,
) {

    fun extractJsonObject(raw: String): String? {
        val unwrapped = stripMarkdownCodeFences(raw).trim()
        if (unwrapped.isEmpty()) return null

        val startIndex = unwrapped.indexOf('{')
        if (startIndex == -1) return null

        var depth = 0
        var inString = false
        var escaped = false

        for (index in startIndex until unwrapped.length) {
            val ch = unwrapped[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return unwrapped.substring(startIndex, index + 1)
                    }
                }
            }
        }
        return null
    }

    fun <T> decodeObject(
        raw: String,
        deserializer: KSerializer<T>,
        provider: AiProviderType,
    ): Result<T> {
        val candidate = extractJsonObject(raw)
            ?: return Result.failure(
                AiError.InvalidAiResponse(
                    provider = provider,
                    reason = "No balanced JSON object found in LLM response",
                ),
            )
        return try {
            Result.success(json.decodeFromString(deserializer, candidate))
        } catch (e: SerializationException) {
            Result.failure(
                AiError.InvalidAiResponse(
                    provider = provider,
                    reason = "Failed to deserialize JSON payload",
                    cause = e,
                ),
            )
        } catch (e: IllegalArgumentException) {
            Result.failure(
                AiError.InvalidAiResponse(
                    provider = provider,
                    reason = "Malformed JSON payload",
                    cause = e,
                ),
            )
        }
    }

    inline fun <reified T> decode(
        raw: String,
        provider: AiProviderType,
    ): Result<T> = decodeObject(raw, serializer<T>(), provider)

    private fun stripMarkdownCodeFences(raw: String): String {
        val fencedMatch = CODE_FENCE_REGEX.find(raw)
        if (fencedMatch != null) {
            return fencedMatch.groupValues[1]
        }
        return raw
    }

    companion object {
        private val CODE_FENCE_REGEX = Regex(
            pattern = """```(?:json|JSON)?\s*([\s\S]*?)```""",
        )
    }
}
