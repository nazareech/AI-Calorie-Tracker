package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.prompts.AiToolDefinition
import com.nazareech.nutrikey.shared.domain.prompts.PromptBuilder
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@OptIn(ExperimentalEncodingApi::class)
internal class GeminiAdapter(
    private val httpClient: HttpClient,
    private val promptBuilder: PromptBuilder,
    private val sanitizer: JsonResponseSanitizer = JsonResponseSanitizer(),
    private val toolCallParser: AiToolCallParser = AiToolCallParser(sanitizer),
    private val json: Json = NutriKeyJson,
) : AiProvider {

    override val providerType: AiProviderType = AiProviderType.GEMINI

    override suspend fun validateConnection(config: ActiveAiConfig): Result<Unit> {
        validateConfig(config)?.let { return Result.failure(it) }

        val requestPayload = buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(textContent("user", "ping"))
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("maxOutputTokens", VALIDATION_MAX_OUTPUT_TOKENS)
                },
            )
        }

        return executeGenerateContent(
            config = config,
            requestPayload = requestPayload,
            allowEmptyParts = true,
        ).map { Unit }
    }

    override suspend fun analyzeMealPhoto(
        config: ActiveAiConfig,
        imageJpegBytes: ByteArray,
        userComment: String?,
        language: AppLanguage?,
    ): Result<MealAnalysisResult> {
        validateConfig(config)?.let { return Result.failure(it) }

        if (!config.supportsVision) {
            return Result.failure(
                AiError.VisionNotSupported(
                    provider = providerType,
                    modelId = AiProviderDefaults.normalizeModelId(providerType, config.modelId),
                ),
            )
        }
        if (imageJpegBytes.isEmpty()) {
            return Result.failure(
                AiError.InvalidAiResponse(
                    provider = providerType,
                    reason = "Meal photo bytes must not be empty",
                ),
            )
        }

        val systemPrompt = promptBuilder.buildMealAnalysisSystemPrompt(language)
        val userPromptText = promptBuilder.buildMealPhotoUserPrompt(userComment)
        val encodedBase64 = Base64.encode(imageJpegBytes)

        val userContent = buildJsonObject {
            put("role", "user")
            put(
                "parts",
                buildJsonArray {
                    add(buildJsonObject { put("text", userPromptText) })
                    add(
                        buildJsonObject {
                            put(
                                "inlineData",
                                buildJsonObject {
                                    put("mimeType", "image/jpeg")
                                    put("data", encodedBase64)
                                },
                            )
                        },
                    )
                },
            )
        }

        return executeMealAnalysisWithSingleRetry(
            config = config,
            systemPrompt = systemPrompt,
            baseContents = listOf(userContent),
        )
    }

    override suspend fun analyzeMealText(
        config: ActiveAiConfig,
        mealDescription: String,
        language: AppLanguage?,
    ): Result<MealAnalysisResult> {
        validateConfig(config)?.let { return Result.failure(it) }

        val trimmedDescription = mealDescription.trim()
        if (trimmedDescription.isEmpty()) {
            return Result.failure(
                AiError.InvalidAiResponse(
                    provider = providerType,
                    reason = "Meal description must not be blank",
                ),
            )
        }

        val systemPrompt = promptBuilder.buildMealAnalysisSystemPrompt(language)
        return executeMealAnalysisWithSingleRetry(
            config = config,
            systemPrompt = systemPrompt,
            baseContents = listOf(textContent("user", trimmedDescription)),
        )
    }

    override suspend fun sendChatMessage(
        config: ActiveAiConfig,
        systemPrompt: String,
        messages: List<AiMessagePayload>,
        tools: List<AiToolDefinition>,
    ): Result<AiChatResponse> {
        validateConfig(config)?.let { return Result.failure(it) }

        // Note: Do NOT set responseMimeType = "application/json" alongside functionDeclarations.
        val requestPayload = buildJsonObject {
            put("systemInstruction", systemInstructionObject(systemPrompt))
            put("contents", JsonArray(messages.map(::encodeChatMessage)))
            put(
                "generationConfig",
                buildJsonObject {
                    put("temperature", CHAT_TEMPERATURE)
                },
            )
            if (tools.isNotEmpty()) {
                put(
                    "tools",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put(
                                    "functionDeclarations",
                                    JsonArray(tools.map(::encodeToolDeclaration)),
                                )
                            },
                        )
                    },
                )
            }
        }

        return executeGenerateContent(config, requestPayload).fold(
            onSuccess = { parts ->
                val textSegments = mutableListOf<String>()
                val parsedToolCalls = mutableListOf<AiToolCall>()

                parts.forEachIndexed { index, part ->
                    part.text?.trim()?.takeIf { it.isNotEmpty() }?.let { textSegments += it }
                    val fnCall = part.functionCall
                    if (fnCall != null) {
                        val argsJson = json.encodeToString(fnCall.args ?: JsonObject(emptyMap()))
                        val callId = "gemini_call_${index}_${fnCall.name}"
                        val parsed = toolCallParser.parse(
                            callId = callId,
                            toolName = fnCall.name,
                            argumentsJson = argsJson,
                            provider = providerType,
                        ).getOrElse { return Result.failure(it) }
                        parsedToolCalls += parsed
                    }
                }

                val textContent = textSegments.joinToString("\n").takeIf { it.isNotEmpty() }
                if (textContent == null && parsedToolCalls.isEmpty()) {
                    Result.failure(
                        AiError.InvalidAiResponse(
                            provider = providerType,
                            reason = "Gemini candidate returned neither text nor functionCall parts",
                        ),
                    )
                } else {
                    Result.success(
                        AiChatResponse(
                            textContent = textContent,
                            toolCalls = parsedToolCalls,
                        ),
                    )
                }
            },
            onFailure = { Result.failure(it) },
        )
    }

    override suspend fun generateWeeklySummary(
        config: ActiveAiConfig,
        systemPrompt: String,
        weeklyStatsJson: String,
    ): Result<String> {
        validateConfig(config)?.let { return Result.failure(it) }

        val requestPayload = buildJsonObject {
            put("systemInstruction", systemInstructionObject(systemPrompt))
            put(
                "contents",
                buildJsonArray {
                    add(textContent("user", weeklyStatsJson))
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("temperature", SUMMARY_TEMPERATURE)
                },
            )
        }

        return executeGenerateContent(config, requestPayload).fold(
            onSuccess = { parts ->
                val report = parts.mapNotNull { it.text }.joinToString("\n").trim()
                if (report.isEmpty()) {
                    Result.failure(
                        AiError.InvalidAiResponse(
                            provider = providerType,
                            reason = "Gemini weekly summary returned empty text",
                        ),
                    )
                } else {
                    Result.success(report)
                }
            },
            onFailure = { Result.failure(it) },
        )
    }

    private suspend fun executeMealAnalysisWithSingleRetry(
        config: ActiveAiConfig,
        systemPrompt: String,
        baseContents: List<JsonObject>,
    ): Result<MealAnalysisResult> {
        val firstPayload = buildMealAnalysisPayload(systemPrompt, baseContents)
        val firstRawText = executeGenerateContent(config, firstPayload).fold(
            onSuccess = { parts -> parts.mapNotNull { it.text }.joinToString("\n") },
            onFailure = { return Result.failure(it) },
        )

        val firstParsed = sanitizer.decode<MealAnalysisResult>(firstRawText, providerType)
        if (firstParsed.isSuccess) return firstParsed

        // Exactly 1 automatic retry on malformed JSON response.
        val retryContents = baseContents + listOf(
            textContent("model", firstRawText),
            textContent("user", promptBuilder.buildMealAnalysisRetryPrompt()),
        )
        val retryPayload = buildMealAnalysisPayload(systemPrompt, retryContents)
        val retryRawText = executeGenerateContent(config, retryPayload).fold(
            onSuccess = { parts -> parts.mapNotNull { it.text }.joinToString("\n") },
            onFailure = { return Result.failure(it) },
        )

        return sanitizer.decode<MealAnalysisResult>(retryRawText, providerType)
    }

    private fun buildMealAnalysisPayload(
        systemPrompt: String,
        contents: List<JsonObject>,
    ): JsonObject =
        buildJsonObject {
            put("systemInstruction", systemInstructionObject(systemPrompt))
            put("contents", JsonArray(contents))
            put(
                "generationConfig",
                buildJsonObject {
                    put("temperature", STRUCTURED_ANALYSIS_TEMPERATURE)
                    put("responseMimeType", "application/json")
                },
            )
        }

    private suspend fun executeGenerateContent(
        config: ActiveAiConfig,
        requestPayload: JsonObject,
        allowEmptyParts: Boolean = false,
    ): Result<List<GeminiPartDto>> {
        val sanitizedApiKey = AiProviderDefaults.sanitizeApiKey(config.apiKey.reveal())
        val sanitizedModelId = AiProviderDefaults.normalizeModelId(providerType, config.modelId)
        val sanitizedBaseUrl = AiProviderDefaults.sanitizeBaseUrl(config.baseUrl)

        // Auth strictly via x-goog-api-key header — never append API key as query parameter.
        val endpoint = "$sanitizedBaseUrl/models/$sanitizedModelId:generateContent"
        val httpResponse = try {
            httpClient.post(endpoint) {
                header(GEMINI_API_KEY_HEADER, sanitizedApiKey)
                contentType(ContentType.Application.Json)
                setBody(requestPayload)
            }
        } catch (t: Throwable) {
            return Result.failure(AiHttpErrorMapper.mapException(providerType, t))
        }

        if (!httpResponse.status.isSuccess()) {
            val errorBody = try {
                httpResponse.bodyAsText()
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                ""
            }
            return Result.failure(
                AiHttpErrorMapper.mapHttpError(
                    provider = providerType,
                    modelId = sanitizedModelId,
                    statusCode = httpResponse.status.value,
                    responseBody = errorBody,
                ),
            )
        }

        val responseText = try {
            httpResponse.bodyAsText()
        } catch (t: Throwable) {
            return Result.failure(AiHttpErrorMapper.mapException(providerType, t))
        }

        val envelope = try {
            json.decodeFromString<GeminiGenerateContentResponse>(responseText)
        } catch (e: Exception) {
            return Result.failure(
                AiError.InvalidAiResponse(
                    provider = providerType,
                    reason = "Failed to decode Gemini response envelope",
                    cause = e,
                ),
            )
        }

        val parts = envelope.candidates.firstOrNull()?.content?.parts.orEmpty()
        if (parts.isEmpty() && !allowEmptyParts) {
            return Result.failure(
                AiError.InvalidAiResponse(
                    provider = providerType,
                    reason = "Gemini response contained no candidate parts",
                ),
            )
        }

        return Result.success(parts)
    }

    private fun validateConfig(config: ActiveAiConfig): AiError? {
        if (config.providerType != providerType) {
            return AiError.RequestRejected(
                provider = providerType,
                httpStatus = 0,
                reason = "Config provider=${config.providerType} does not match adapter=$providerType",
            )
        }
        if (AiProviderDefaults.sanitizeApiKey(config.apiKey.reveal()).isBlank()) {
            return AiError.MissingApiKey(providerType)
        }
        if (AiProviderDefaults.normalizeModelId(providerType, config.modelId).isBlank()) {
            return AiError.RequestRejected(
                provider = providerType,
                httpStatus = 0,
                reason = "Model ID must not be blank",
            )
        }
        val sanitizedBaseUrl = AiProviderDefaults.sanitizeBaseUrl(config.baseUrl)
        if (!AiProviderDefaults.isValidHttpBaseUrl(sanitizedBaseUrl)) {
            return AiError.RequestRejected(
                provider = providerType,
                httpStatus = 0,
                reason = "Invalid Base URL format. Must start with http:// or https://",
            )
        }
        return null
    }

    private fun systemInstructionObject(systemPrompt: String): JsonObject =
        buildJsonObject {
            put(
                "parts",
                buildJsonArray {
                    add(buildJsonObject { put("text", systemPrompt) })
                },
            )
        }

    private fun textContent(role: String, text: String): JsonObject =
        buildJsonObject {
            put("role", role)
            put(
                "parts",
                buildJsonArray {
                    add(buildJsonObject { put("text", text) })
                },
            )
        }

    private fun encodeToolDeclaration(tool: AiToolDefinition): JsonObject =
        buildJsonObject {
            put("name", tool.name)
            put("description", tool.schemaDescription)
            put("parameters", tool.toParametersJsonSchema())
        }

    private fun encodeChatMessage(message: AiMessagePayload): JsonObject =
        when (message.role) {
            AiChatRole.USER -> textContent("user", message.content.orEmpty())

            AiChatRole.ASSISTANT -> buildJsonObject {
                put("role", "model")
                put(
                    "parts",
                    buildJsonArray {
                        if (!message.content.isNullOrEmpty()) {
                            add(buildJsonObject { put("text", message.content) })
                        }
                        message.toolCalls.forEach { call ->
                            add(
                                buildJsonObject {
                                    put(
                                        "functionCall",
                                        buildJsonObject {
                                            put("name", call.toolName)
                                            put("args", toolCallParser.encodeArgumentsToJsonObject(call))
                                        },
                                    )
                                },
                            )
                        }
                    },
                )
            }

            AiChatRole.TOOL -> buildJsonObject {
                put("role", "user")
                put(
                    "parts",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put(
                                    "functionResponse",
                                    buildJsonObject {
                                        put("name", message.toolName.orEmpty())
                                        put(
                                            "response",
                                            buildJsonObject {
                                                put("result", message.content.orEmpty())
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    },
                )
            }
        }

    @Serializable
    private data class GeminiGenerateContentResponse(
        val candidates: List<GeminiCandidateDto> = emptyList(),
    )

    @Serializable
    private data class GeminiCandidateDto(
        val content: GeminiContentDto? = null,
    )

    @Serializable
    private data class GeminiContentDto(
        val role: String? = null,
        val parts: List<GeminiPartDto> = emptyList(),
    )

    @Serializable
    private data class GeminiPartDto(
        val text: String? = null,
        val functionCall: GeminiFunctionCallDto? = null,
    )

    @Serializable
    private data class GeminiFunctionCallDto(
        val name: String,
        val args: JsonObject? = null,
    )

    companion object {
        const val GEMINI_API_KEY_HEADER = "x-goog-api-key"
        private const val VALIDATION_MAX_OUTPUT_TOKENS = 16
        private const val STRUCTURED_ANALYSIS_TEMPERATURE = 0.2
        private const val CHAT_TEMPERATURE = 0.5
        private const val SUMMARY_TEMPERATURE = 0.4
    }
}
