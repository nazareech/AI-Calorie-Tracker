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
internal class ClaudeAdapter(
    private val httpClient: HttpClient,
    private val promptBuilder: PromptBuilder,
    private val sanitizer: JsonResponseSanitizer = JsonResponseSanitizer(),
    private val toolCallParser: AiToolCallParser = AiToolCallParser(sanitizer),
    private val json: Json = NutriKeyJson,
) : AiProvider {

    override val providerType: AiProviderType = AiProviderType.CLAUDE

    override suspend fun validateConnection(config: ActiveAiConfig): Result<Unit> {
        validateConfig(config)?.let { return Result.failure(it) }
        val sanitizedModelId = AiProviderDefaults.normalizeModelId(providerType, config.modelId)

        val requestPayload = buildJsonObject {
            put("model", sanitizedModelId)
            put("max_tokens", VALIDATION_MAX_TOKENS)
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", "ping")
                        },
                    )
                },
            )
        }

        return executeMessages(config, requestPayload).map { Unit }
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

        val userMessage = buildJsonObject {
            put("role", "user")
            put(
                "content",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "image")
                            put(
                                "source",
                                buildJsonObject {
                                    put("type", "base64")
                                    put("media_type", "image/jpeg")
                                    put("data", encodedBase64)
                                },
                            )
                        },
                    )
                    add(
                        buildJsonObject {
                            put("type", "text")
                            put("text", userPromptText)
                        },
                    )
                },
            )
        }

        return executeMealAnalysisWithSingleRetry(
            config = config,
            systemPrompt = systemPrompt,
            baseMessages = listOf(userMessage),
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
        val userMessage = buildJsonObject {
            put("role", "user")
            put("content", trimmedDescription)
        }

        return executeMealAnalysisWithSingleRetry(
            config = config,
            systemPrompt = systemPrompt,
            baseMessages = listOf(userMessage),
        )
    }

    override suspend fun sendChatMessage(
        config: ActiveAiConfig,
        systemPrompt: String,
        messages: List<AiMessagePayload>,
        tools: List<AiToolDefinition>,
    ): Result<AiChatResponse> {
        validateConfig(config)?.let { return Result.failure(it) }

        val sanitizedModelId = AiProviderDefaults.normalizeModelId(providerType, config.modelId)
        val requestPayload = buildJsonObject {
            put("model", sanitizedModelId)
            put("max_tokens", CHAT_MAX_TOKENS)
            put("temperature", CHAT_TEMPERATURE)
            put("system", systemPrompt)
            put("messages", JsonArray(messages.map(::encodeChatMessage)))
            if (tools.isNotEmpty()) {
                put("tools", JsonArray(tools.map(::encodeToolDefinition)))
            }
        }

        return executeMessages(config, requestPayload).fold(
            onSuccess = { blocks ->
                val textSegments = mutableListOf<String>()
                val parsedToolCalls = mutableListOf<AiToolCall>()

                blocks.forEach { block ->
                    when (block.type) {
                        "text" -> block.text?.trim()?.takeIf { it.isNotEmpty() }?.let { textSegments += it }
                        "tool_use" -> {
                            val callId = block.id.orEmpty()
                            val toolName = block.name.orEmpty()
                            if (callId.isEmpty() || toolName.isEmpty()) {
                                return Result.failure(
                                    AiError.InvalidAiResponse(
                                        provider = providerType,
                                        reason = "Claude tool_use block missing id or name",
                                    ),
                                )
                            }
                            val inputJson = json.encodeToString(block.input ?: JsonObject(emptyMap()))
                            val parsed = toolCallParser.parse(
                                callId = callId,
                                toolName = toolName,
                                argumentsJson = inputJson,
                                provider = providerType,
                            ).getOrElse { return Result.failure(it) }
                            parsedToolCalls += parsed
                        }
                    }
                }

                val textContent = textSegments.joinToString("\n").takeIf { it.isNotEmpty() }
                if (textContent == null && parsedToolCalls.isEmpty()) {
                    Result.failure(
                        AiError.InvalidAiResponse(
                            provider = providerType,
                            reason = "Claude response contained neither text nor tool_use blocks",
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

        val sanitizedModelId = AiProviderDefaults.normalizeModelId(providerType, config.modelId)
        val requestPayload = buildJsonObject {
            put("model", sanitizedModelId)
            put("max_tokens", SUMMARY_MAX_TOKENS)
            put("temperature", SUMMARY_TEMPERATURE)
            put("system", systemPrompt)
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", weeklyStatsJson)
                        },
                    )
                },
            )
        }

        return executeMessages(config, requestPayload).fold(
            onSuccess = { blocks ->
                val report = blocks
                    .filter { it.type == "text" }
                    .mapNotNull { it.text }
                    .joinToString("\n")
                    .trim()
                if (report.isEmpty()) {
                    Result.failure(
                        AiError.InvalidAiResponse(
                            provider = providerType,
                            reason = "Claude weekly summary returned empty text",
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
        baseMessages: List<JsonObject>,
    ): Result<MealAnalysisResult> {
        val sanitizedModelId = AiProviderDefaults.normalizeModelId(providerType, config.modelId)
        val firstPayload = buildMealAnalysisPayload(sanitizedModelId, systemPrompt, baseMessages)
        val firstRawText = executeMessages(config, firstPayload).fold(
            onSuccess = { blocks -> blocks.filter { it.type == "text" }.mapNotNull { it.text }.joinToString("\n") },
            onFailure = { return Result.failure(it) },
        )

        val firstParsed = sanitizer.decode<MealAnalysisResult>(firstRawText, providerType)
        if (firstParsed.isSuccess) return firstParsed

        // Exactly 1 automatic retry on malformed JSON response.
        val retryMessages = baseMessages + listOf(
            buildJsonObject {
                put("role", "assistant")
                put("content", firstRawText)
            },
            buildJsonObject {
                put("role", "user")
                put("content", promptBuilder.buildMealAnalysisRetryPrompt())
            },
        )
        val retryPayload = buildMealAnalysisPayload(sanitizedModelId, systemPrompt, retryMessages)
        val retryRawText = executeMessages(config, retryPayload).fold(
            onSuccess = { blocks -> blocks.filter { it.type == "text" }.mapNotNull { it.text }.joinToString("\n") },
            onFailure = { return Result.failure(it) },
        )

        return sanitizer.decode<MealAnalysisResult>(retryRawText, providerType)
    }

    private fun buildMealAnalysisPayload(
        modelId: String,
        systemPrompt: String,
        messages: List<JsonObject>,
    ): JsonObject =
        buildJsonObject {
            put("model", modelId)
            put("max_tokens", MEAL_ANALYSIS_MAX_TOKENS)
            put("temperature", STRUCTURED_ANALYSIS_TEMPERATURE)
            put("system", systemPrompt)
            put("messages", JsonArray(messages))
        }

    private suspend fun executeMessages(
        config: ActiveAiConfig,
        requestPayload: JsonObject,
    ): Result<List<ClaudeContentBlockDto>> {
        val sanitizedApiKey = AiProviderDefaults.sanitizeApiKey(config.apiKey.reveal())
        val sanitizedModelId = AiProviderDefaults.normalizeModelId(providerType, config.modelId)
        val sanitizedBaseUrl = AiProviderDefaults.sanitizeBaseUrl(config.baseUrl)

        val endpoint = "$sanitizedBaseUrl/messages"
        val httpResponse = try {
            httpClient.post(endpoint) {
                header(CLAUDE_API_KEY_HEADER, sanitizedApiKey)
                header(ANTHROPIC_VERSION_HEADER, ANTHROPIC_VERSION_VALUE)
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
            json.decodeFromString<ClaudeMessagesResponse>(responseText)
        } catch (e: Exception) {
            return Result.failure(
                AiError.InvalidAiResponse(
                    provider = providerType,
                    reason = "Failed to decode Claude Messages response envelope",
                    cause = e,
                ),
            )
        }

        if (envelope.content.isEmpty()) {
            return Result.failure(
                AiError.InvalidAiResponse(
                    provider = providerType,
                    reason = "Claude response contained no content blocks",
                ),
            )
        }

        return Result.success(envelope.content)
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

    private fun encodeToolDefinition(tool: AiToolDefinition): JsonObject =
        buildJsonObject {
            put("name", tool.name)
            put("description", tool.schemaDescription)
            put("input_schema", tool.toParametersJsonSchema())
        }

    private fun encodeChatMessage(message: AiMessagePayload): JsonObject =
        when (message.role) {
            AiChatRole.USER -> buildJsonObject {
                put("role", "user")
                put("content", message.content.orEmpty())
            }

            AiChatRole.ASSISTANT -> buildJsonObject {
                put("role", "assistant")
                if (message.toolCalls.isEmpty()) {
                    put("content", message.content.orEmpty())
                } else {
                    put(
                        "content",
                        buildJsonArray {
                            if (!message.content.isNullOrEmpty()) {
                                add(
                                    buildJsonObject {
                                        put("type", "text")
                                        put("text", message.content)
                                    },
                                )
                            }
                            message.toolCalls.forEach { call ->
                                add(
                                    buildJsonObject {
                                        put("type", "tool_use")
                                        put("id", call.callId)
                                        put("name", call.toolName)
                                        put("input", toolCallParser.encodeArgumentsToJsonObject(call))
                                    },
                                )
                            }
                        },
                    )
                }
            }

            AiChatRole.TOOL -> buildJsonObject {
                put("role", "user")
                put(
                    "content",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("type", "tool_result")
                                put("tool_use_id", message.toolCallId.orEmpty())
                                put("content", message.content.orEmpty())
                            },
                        )
                    },
                )
            }
        }

    @Serializable
    private data class ClaudeMessagesResponse(
        val content: List<ClaudeContentBlockDto> = emptyList(),
    )

    @Serializable
    private data class ClaudeContentBlockDto(
        val type: String,
        val text: String? = null,
        val id: String? = null,
        val name: String? = null,
        val input: JsonObject? = null,
    )

    companion object {
        const val CLAUDE_API_KEY_HEADER = "x-api-key"
        const val ANTHROPIC_VERSION_HEADER = "anthropic-version"
        const val ANTHROPIC_VERSION_VALUE = "2023-06-01"

        private const val VALIDATION_MAX_TOKENS = 1
        private const val MEAL_ANALYSIS_MAX_TOKENS = 2048
        private const val CHAT_MAX_TOKENS = 2048
        private const val SUMMARY_MAX_TOKENS = 4096

        private const val STRUCTURED_ANALYSIS_TEMPERATURE = 0.2
        private const val CHAT_TEMPERATURE = 0.5
        private const val SUMMARY_TEMPERATURE = 0.4
    }
}
