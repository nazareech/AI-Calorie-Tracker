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
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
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
internal class OpenAiCompatibleAdapter(
    override val providerType: AiProviderType,
    private val httpClient: HttpClient,
    private val promptBuilder: PromptBuilder,
    private val sanitizer: JsonResponseSanitizer = JsonResponseSanitizer(),
    private val toolCallParser: AiToolCallParser = AiToolCallParser(sanitizer),
    private val json: Json = NutriKeyJson,
) : AiProvider {

    init {
        require(providerType in AiProviderDefaults.openAiCompatibleProviders) {
            "OpenAiCompatibleAdapter does not support provider=$providerType"
        }
    }

    override suspend fun validateConnection(config: ActiveAiConfig): Result<Unit> {
        validateConfig(config)?.let { return Result.failure(it) }
        val sanitizedModelId = AiProviderDefaults.normalizeModelId(providerType, config.modelId)

        val requestPayload = buildJsonObject {
            put("model", sanitizedModelId)
            put("max_tokens", 1)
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

        return executeCompletion(config, requestPayload).map { Unit }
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
        val imageDataUrl = "data:image/jpeg;base64,$encodedBase64"

        val baseMessages = listOf(
            buildJsonObject {
                put("role", "system")
                put("content", systemPrompt)
            },
            buildJsonObject {
                put("role", "user")
                put(
                    "content",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("type", "text")
                                put("text", userPromptText)
                            },
                        )
                        add(
                            buildJsonObject {
                                put("type", "image_url")
                                put(
                                    "image_url",
                                    buildJsonObject {
                                        put("url", imageDataUrl)
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )

        return executeMealAnalysisWithSingleRetry(config, baseMessages)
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
        val baseMessages = listOf(
            buildJsonObject {
                put("role", "system")
                put("content", systemPrompt)
            },
            buildJsonObject {
                put("role", "user")
                put("content", trimmedDescription)
            },
        )

        return executeMealAnalysisWithSingleRetry(config, baseMessages)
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
            put("temperature", CHAT_TEMPERATURE)
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put("content", systemPrompt)
                        },
                    )
                    messages.forEach { message ->
                        add(encodeChatMessage(message))
                    }
                },
            )
            if (tools.isNotEmpty()) {
                put("tools", JsonArray(tools.map(::encodeToolDefinition)))
                put("tool_choice", "auto")
            }
        }

        return executeCompletion(config, requestPayload).fold(
            onSuccess = { responseMessage ->
                val parsedToolCalls = mutableListOf<AiToolCall>()
                for (rawToolCall in responseMessage.toolCalls.orEmpty()) {
                    val function = rawToolCall.function
                    val parsed = toolCallParser.parse(
                        callId = rawToolCall.id,
                        toolName = function.name,
                        argumentsJson = function.arguments,
                        provider = providerType,
                    ).getOrElse { return Result.failure(it) }
                    parsedToolCalls += parsed
                }

                val textContent = responseMessage.content?.trim()?.takeIf { it.isNotEmpty() }
                if (textContent == null && parsedToolCalls.isEmpty()) {
                    Result.failure(
                        AiError.InvalidAiResponse(
                            provider = providerType,
                            reason = "Assistant returned neither text content nor tool calls",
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
            put("temperature", SUMMARY_TEMPERATURE)
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "system")
                            put("content", systemPrompt)
                        },
                    )
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("content", weeklyStatsJson)
                        },
                    )
                },
            )
        }

        return executeCompletion(config, requestPayload).fold(
            onSuccess = { message ->
                val report = message.content?.trim()
                if (report.isNullOrEmpty()) {
                    Result.failure(
                        AiError.InvalidAiResponse(
                            provider = providerType,
                            reason = "Weekly summary response content is empty",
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
        baseMessages: List<JsonObject>,
    ): Result<MealAnalysisResult> {
        val sanitizedModelId = AiProviderDefaults.normalizeModelId(providerType, config.modelId)
        val firstPayload = buildMealAnalysisPayload(sanitizedModelId, baseMessages)
        val firstRawText = executeCompletion(config, firstPayload).fold(
            onSuccess = { it.content.orEmpty() },
            onFailure = { return Result.failure(it) },
        )

        val firstParsed = sanitizer.decode<MealAnalysisResult>(firstRawText, providerType)
        if (firstParsed.isSuccess) return firstParsed

        // Exactly 1 automatic retry on malformed JSON response per spec.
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
        val retryPayload = buildMealAnalysisPayload(sanitizedModelId, retryMessages)
        val retryRawText = executeCompletion(config, retryPayload).fold(
            onSuccess = { it.content.orEmpty() },
            onFailure = { return Result.failure(it) },
        )

        return sanitizer.decode<MealAnalysisResult>(retryRawText, providerType)
    }

    private fun buildMealAnalysisPayload(
        modelId: String,
        messages: List<JsonObject>,
    ): JsonObject =
        buildJsonObject {
            put("model", modelId)
            put("temperature", STRUCTURED_ANALYSIS_TEMPERATURE)
            put("messages", JsonArray(messages))
        }

    private suspend fun executeCompletion(
        config: ActiveAiConfig,
        requestPayload: JsonObject,
    ): Result<OpenAiMessageDto> {
        val sanitizedApiKey = AiProviderDefaults.sanitizeApiKey(config.apiKey.reveal())
        val sanitizedModelId = AiProviderDefaults.normalizeModelId(providerType, config.modelId)
        val sanitizedBaseUrl = AiProviderDefaults.sanitizeBaseUrl(config.baseUrl)

        val endpoint = "$sanitizedBaseUrl/chat/completions"
        val httpResponse = try {
            httpClient.post(endpoint) {
                header(HttpHeaders.Authorization, "Bearer $sanitizedApiKey")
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

        val completion = try {
            json.decodeFromString<OpenAiChatCompletionResponse>(responseText)
        } catch (e: Exception) {
            return Result.failure(
                AiError.InvalidAiResponse(
                    provider = providerType,
                    reason = "Failed to decode OpenAI-compatible response envelope",
                    cause = e,
                ),
            )
        }

        val message = completion.choices.firstOrNull()?.message
            ?: return Result.failure(
                AiError.InvalidAiResponse(
                    provider = providerType,
                    reason = "OpenAI-compatible response contained no choices",
                ),
            )

        return Result.success(message)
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
            put("type", "function")
            put(
                "function",
                buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.schemaDescription)
                    put("parameters", tool.toParametersJsonSchema())
                },
            )
        }

    private fun encodeChatMessage(message: AiMessagePayload): JsonObject =
        buildJsonObject {
            put(
                "role",
                when (message.role) {
                    AiChatRole.USER -> "user"
                    AiChatRole.ASSISTANT -> "assistant"
                    AiChatRole.TOOL -> "tool"
                },
            )
            if (message.content != null) {
                put("content", message.content)
            } else if (message.role != AiChatRole.ASSISTANT) {
                put("content", "")
            }
            if (message.role == AiChatRole.TOOL && message.toolCallId != null) {
                put("tool_call_id", message.toolCallId)
            }
            if (message.role == AiChatRole.ASSISTANT && message.toolCalls.isNotEmpty()) {
                put(
                    "tool_calls",
                    JsonArray(message.toolCalls.map(::encodeAssistantToolCall)),
                )
            }
        }

    private fun encodeAssistantToolCall(call: AiToolCall): JsonObject {
        val argumentsJson: String = when (call) {
            is AiToolCall.LogMeal -> json.encodeToString(
                buildJsonObject {
                    put("mealType", call.mealType)
                    put("dishName", call.dishName)
                    put("totalCalories", call.totalCalories)
                    put("proteinGrams", call.proteinGrams)
                    put("fatGrams", call.fatGrams)
                    put("carbsGrams", call.carbsGrams)
                    put(
                        "ingredients",
                        json.encodeToJsonElement(
                            kotlinx.serialization.builtins.ListSerializer(AnalyzedIngredient.serializer()),
                            call.ingredients,
                        ),
                    )
                },
            )

            is AiToolCall.LogWater -> json.encodeToString(
                buildJsonObject {
                    put("amountMl", call.amountMl)
                },
            )

            is AiToolCall.LogWeight -> json.encodeToString(
                buildJsonObject {
                    put("weightKg", call.weightKg)
                    if (call.note != null) put("note", call.note)
                },
            )
        }

        return buildJsonObject {
            put("id", call.callId)
            put("type", "function")
            put(
                "function",
                buildJsonObject {
                    put("name", call.toolName)
                    put("arguments", argumentsJson)
                },
            )
        }
    }

    @Serializable
    private data class OpenAiChatCompletionResponse(
        val choices: List<OpenAiChoiceDto> = emptyList(),
    )

    @Serializable
    private data class OpenAiChoiceDto(
        val message: OpenAiMessageDto? = null,
    )

    @Serializable
    private data class OpenAiMessageDto(
        val role: String? = null,
        val content: String? = null,
        @SerialName("tool_calls")
        val toolCalls: List<OpenAiToolCallDto>? = null,
    )

    @Serializable
    private data class OpenAiToolCallDto(
        val id: String,
        val type: String = "function",
        val function: OpenAiToolFunctionDto,
    )

    @Serializable
    private data class OpenAiToolFunctionDto(
        val name: String,
        val arguments: String,
    )

    companion object {
        private const val STRUCTURED_ANALYSIS_TEMPERATURE = 0.2
        private const val CHAT_TEMPERATURE = 0.5
        private const val SUMMARY_TEMPERATURE = 0.4
    }
}
