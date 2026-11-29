package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.data.remote.http.HttpClientFactory
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.prompts.PromptBuilder
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalEncodingApi::class)
class OpenAiCompatibleAdapterTest {

    private val promptBuilder = PromptBuilder(aiLanguageNameProvider = { AppLanguage.UK.aiLanguageName })

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private fun testConfig(
        provider: AiProviderType = AiProviderType.OPENAI,
        modelId: String = AiProviderDefaults.defaultModel(provider).id,
        supportsVision: Boolean = AiProviderDefaults.supportsVision(provider, modelId),
        apiKey: String = "synthetic-provider-token-placeholder",
    ) = ActiveAiConfig(
        providerType = provider,
        apiKey = SecretValue(apiKey),
        modelId = modelId,
        supportsVision = supportsVision,
    )

    @Test
    fun analyzeMealPhotoSendsBase64ImageAndCommentAndParsesMarkdownJson() = runTest {
        val sampleImageBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x42)
        val expectedBase64 = Base64.encode(sampleImageBytes)
        var capturedUrl = ""
        var capturedAuth = ""
        var capturedBody = ""

        val engine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedAuth = request.headers[HttpHeaders.Authorization].orEmpty()
            capturedBody = (request.body as TextContent).text
            respond(
                content = """
                    {
                      "choices": [
                        {
                          "message": {
                            "role": "assistant",
                            "content": "```json\n{\"dishName\":\"Гречка з куркою\",\"totalCalories\":540,\"proteinGrams\":45.0,\"fatGrams\":11.5,\"carbsGrams\":62.0,\"confidenceScore\":0.92,\"ingredients\":[{\"name\":\"Гречка\",\"estimatedWeightGrams\":200,\"calories\":240,\"proteinGrams\":8.0,\"fatGrams\":2.0,\"carbsGrams\":48.0}],\"aiNotes\":\"Без олії\"}\n```"
                          }
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }

        val client = HttpClientFactory.createAiHttpClient(engine = engine)
        val adapter = OpenAiCompatibleAdapter(
            providerType = AiProviderType.OPENAI,
            httpClient = client,
            promptBuilder = promptBuilder,
        )

        val result = adapter.analyzeMealPhoto(
            config = testConfig(AiProviderType.OPENAI),
            imageJpegBytes = sampleImageBytes,
            userComment = "200g buckwheat, grilled chicken without oil",
            language = AppLanguage.UK,
        ).getOrThrow()

        assertEquals("https://api.openai.com/v1/chat/completions", capturedUrl)
        assertEquals("Bearer synthetic-provider-token-placeholder", capturedAuth)
        assertTrue(capturedBody.contains("data:image/jpeg;base64,$expectedBase64"))
        assertTrue(capturedBody.contains("200g buckwheat, grilled chicken without oil"))
        assertEquals("Гречка з куркою", result.dishName)
        assertEquals(540, result.totalCalories)
        assertEquals(1, result.ingredients.size)
        client.close()
    }

    @Test
    fun analyzeMealPhotoBlocksNonVisionModelBeforeSendingNetworkRequest() = runTest {
        var requestCount = 0
        val engine = MockEngine {
            requestCount++
            respond("{}", HttpStatusCode.OK, jsonHeaders())
        }

        val client = HttpClientFactory.createAiHttpClient(engine = engine)
        val adapter = OpenAiCompatibleAdapter(
            providerType = AiProviderType.DEEPSEEK,
            httpClient = client,
            promptBuilder = promptBuilder,
        )

        val deepSeekConfig = testConfig(
            provider = AiProviderType.DEEPSEEK,
            modelId = "deepseek-chat",
            supportsVision = false,
        )
        val result = adapter.analyzeMealPhoto(
            config = deepSeekConfig,
            imageJpegBytes = byteArrayOf(1, 2, 3),
            userComment = "Lunch",
            language = AppLanguage.EN,
        )

        assertEquals(0, requestCount)
        assertTrue(result.isFailure)
        val error = result.exceptionOrNull() as AiError.VisionNotSupported
        assertEquals(AiProviderType.DEEPSEEK, error.provider)
        assertEquals("deepseek-chat", error.modelId)
        client.close()
    }

    @Test
    fun analyzeMealTextWorksForDeepSeekAndRetriesOnceOnMalformedJson() = runTest {
        var requestCount = 0
        val engine = MockEngine { request ->
            requestCount++
            assertEquals("https://api.deepseek.com/v1/chat/completions", request.url.toString())
            val content = if (requestCount == 1) {
                "Sorry, here is an estimate: oatmeal is roughly 350 kcal."
            } else {
                """{"dishName":"Oatmeal","totalCalories":350,"proteinGrams":12.0,"fatGrams":7.0,"carbsGrams":58.0,"confidenceScore":0.85,"ingredients":[]}"""
            }
            respond(
                content = """{"choices":[{"message":{"role":"assistant","content":${NutriKeyJson.encodeToString(kotlinx.serialization.serializer<String>(), content)}}}]}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }

        val client = HttpClientFactory.createAiHttpClient(engine = engine)
        val adapter = OpenAiCompatibleAdapter(
            providerType = AiProviderType.DEEPSEEK,
            httpClient = client,
            promptBuilder = promptBuilder,
        )

        val result = adapter.analyzeMealText(
            config = testConfig(AiProviderType.DEEPSEEK),
            mealDescription = "60g dry oatmeal with water",
            language = AppLanguage.EN,
        ).getOrThrow()

        assertEquals(2, requestCount)
        assertEquals("Oatmeal", result.dishName)
        assertEquals(350, result.totalCalories)
        client.close()
    }

    @Test
    fun sendChatMessageSerializesToolsAndParsesFunctionToolCalls() = runTest {
        var capturedRequestBody = ""
        val engine = MockEngine { request ->
            capturedRequestBody = (request.body as TextContent).text
            respond(
                content = """
                    {
                      "choices": [
                        {
                          "message": {
                            "role": "assistant",
                            "content": null,
                            "tool_calls": [
                              {
                                "id": "call_meal_1",
                                "type": "function",
                                "function": {
                                  "name": "log_meal",
                                  "arguments": "{\"mealType\":\"DINNER\",\"dishName\":\"Кисломолочний сир 5%\",\"totalCalories\":242,\"proteinGrams\":36.0,\"fatGrams\":10.0,\"carbsGrams\":4.0}"
                                }
                              },
                              {
                                "id": "call_water_2",
                                "type": "function",
                                "function": {
                                  "name": "log_water",
                                  "arguments": "{\"amountMl\":300}"
                                }
                              },
                              {
                                "id": "call_weight_3",
                                "type": "function",
                                "function": {
                                  "name": "log_weight",
                                  "arguments": "{\"weightKg\":78.4,\"note\":\"Morning\"}"
                                }
                              }
                            ]
                          }
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }

        val client = HttpClientFactory.createAiHttpClient(engine = engine)
        val adapter = OpenAiCompatibleAdapter(
            providerType = AiProviderType.KIMI,
            httpClient = client,
            promptBuilder = promptBuilder,
        )

        val response = adapter.sendChatMessage(
            config = testConfig(AiProviderType.KIMI),
            systemPrompt = "System coach prompt",
            messages = listOf(
                AiMessagePayload(
                    role = AiChatRole.USER,
                    content = "Додай 200г сиру 5%, 300 мл води та вагу 78.4 кг",
                ),
            ),
        ).getOrThrow()

        val parsedReq = NutriKeyJson.parseToJsonElement(capturedRequestBody).jsonObject
        val toolsArray = requireNotNull(parsedReq["tools"]?.jsonArray)
        assertEquals(3, toolsArray.size)

        assertNull(response.textContent)
        assertEquals(3, response.toolCalls.size)

        val mealCall = response.toolCalls[0] as AiToolCall.LogMeal
        assertEquals("call_meal_1", mealCall.callId)
        assertEquals("DINNER", mealCall.mealType)
        assertEquals(242, mealCall.totalCalories)

        val waterCall = response.toolCalls[1] as AiToolCall.LogWater
        assertEquals("call_water_2", waterCall.callId)
        assertEquals(300, waterCall.amountMl)

        val weightCall = response.toolCalls[2] as AiToolCall.LogWeight
        assertEquals("call_weight_3", weightCall.callId)
        assertEquals(78.4, weightCall.weightKg, 0.001)
        assertEquals("Morning", weightCall.note)
        client.close()
    }

    @Test
    fun generateWeeklySummaryAndValidateConnectionSucceed() = runTest {
        val engine = MockEngine { request ->
            assertEquals("https://dashscope-intl.aliyuncs.com/compatible-mode/v1/chat/completions", request.url.toString())
            respond(
                content = """{"choices":[{"message":{"role":"assistant","content":"# Weekly Review\n- Great protein consistency!"}}]}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }

        val client = HttpClientFactory.createAiHttpClient(engine = engine)
        val adapter = OpenAiCompatibleAdapter(
            providerType = AiProviderType.QWEN,
            httpClient = client,
            promptBuilder = promptBuilder,
        )
        val qwenConfig = testConfig(AiProviderType.QWEN)

        assertTrue(adapter.validateConnection(qwenConfig).isSuccess)
        val markdown = adapter.generateWeeklySummary(
            config = qwenConfig,
            systemPrompt = "Generate weekly markdown summary",
            weeklyStatsJson = """{"daysLogged":6,"avgCalories":2150}""",
        ).getOrThrow()
        assertTrue(markdown.startsWith("# Weekly Review"))
        client.close()
    }

    @Test
    fun mapsHttpErrorsAndNetworkFailuresWithoutLeakingApiKey() = runTest {
        val secret = "synthetic-super-secret-token-xyz"
        val statusToExpectedType: List<Pair<HttpStatusCode, (Throwable?) -> Boolean>> = listOf(
            HttpStatusCode.Unauthorized to { it is AiError.InvalidApiKey },
            HttpStatusCode.Forbidden to { it is AiError.InvalidApiKey },
            HttpStatusCode.PaymentRequired to { it is AiError.QuotaOrBalanceExceeded },
            HttpStatusCode.TooManyRequests to { it is AiError.QuotaOrBalanceExceeded },
            HttpStatusCode.InternalServerError to { it is AiError.ProviderServerError },
            HttpStatusCode.ServiceUnavailable to { it is AiError.ProviderServerError },
        )

        statusToExpectedType.forEach { (status, matcher) ->
            val engine = MockEngine {
                respond("""{"error":{"message":"provider failure"}}""", status, jsonHeaders())
            }
            val client = HttpClientFactory.createAiHttpClient(engine = engine)
            val adapter = OpenAiCompatibleAdapter(
                providerType = AiProviderType.OPENAI,
                httpClient = client,
                promptBuilder = promptBuilder,
            )

            val result = adapter.validateConnection(testConfig(apiKey = secret))
            assertTrue(result.isFailure, "Expected failure for status=$status")
            val error = result.exceptionOrNull()
            assertTrue(matcher(error), "Unexpected error type $error for status=$status")
            assertFalse(error.toString().contains(secret))
            client.close()
        }

        // Blank API key returns MissingApiKey without hitting network.
        var called = false
        val unusedEngine = MockEngine {
            called = true
            respond("{}", HttpStatusCode.OK, jsonHeaders())
        }
        val missingKeyClient = HttpClientFactory.createAiHttpClient(engine = unusedEngine)
        val missingKeyAdapter = OpenAiCompatibleAdapter(
            providerType = AiProviderType.OPENAI,
            httpClient = missingKeyClient,
            promptBuilder = promptBuilder,
        )
        val missingResult = missingKeyAdapter.validateConnection(testConfig(apiKey = "   "))
        assertFalse(called)
        assertTrue(missingResult.exceptionOrNull() is AiError.MissingApiKey)
        missingKeyClient.close()

        // Timeout & Network exceptions map cleanly.
        val timeoutClient = HttpClientFactory.createAiHttpClient(
            engine = MockEngine { throw HttpRequestTimeoutException("https://api.openai.com/v1/chat/completions", 90_000L) },
        )
        val timeoutResult = OpenAiCompatibleAdapter(AiProviderType.OPENAI, timeoutClient, promptBuilder)
            .validateConnection(testConfig(apiKey = secret))
        assertTrue(timeoutResult.exceptionOrNull() is AiError.Timeout)
        assertFalse(timeoutResult.exceptionOrNull().toString().contains(secret))
        timeoutClient.close()

        val offlineClient = HttpClientFactory.createAiHttpClient(
            engine = MockEngine { throw IOException("No network route") },
        )
        val offlineResult = OpenAiCompatibleAdapter(AiProviderType.OPENAI, offlineClient, promptBuilder)
            .validateConnection(testConfig(apiKey = secret))
        assertTrue(offlineResult.exceptionOrNull() is AiError.NetworkUnavailable)
        offlineClient.close()
    }

    @Test
    fun ktorLoggingRedactsSensitiveHeadersAndQueryKeyParameter() = runTest {
        val capturedLogs = mutableListOf<String>()
        val recordingLogger = object : Logger {
            override fun log(message: String) {
                capturedLogs += message
            }
        }
        val engine = MockEngine {
            respond("ok", HttpStatusCode.OK)
        }
        val client = HttpClientFactory.createAiHttpClient(
            engine = engine,
            logger = recordingLogger,
            logLevel = LogLevel.HEADERS,
        )

        val bearerSecret = "synthetic-bearer-val-111"
        val claudeSecret = "synthetic-claude-val-222"
        val geminiHeaderSecret = "synthetic-gemini-hdr-333"
        val geminiQuerySecret = "synthetic-gemini-query-444"

        client.get("https://generativelanguage.googleapis.com/v1beta/models?key=$geminiQuerySecret&alt=json") {
            header(HttpHeaders.Authorization, "Bearer $bearerSecret")
            header("x-api-key", claudeSecret)
            header("x-goog-api-key", geminiHeaderSecret)
        }
        client.close()

        val combinedLogs = capturedLogs.joinToString("\n")
        assertTrue(combinedLogs.isNotBlank())
        assertFalse(combinedLogs.contains(bearerSecret), "Authorization header leaked in Ktor logs")
        assertFalse(combinedLogs.contains(claudeSecret), "x-api-key header leaked in Ktor logs")
        assertFalse(combinedLogs.contains(geminiHeaderSecret), "x-goog-api-key header leaked in Ktor logs")
        assertFalse(combinedLogs.contains(geminiQuerySecret), "Query key parameter leaked in Ktor logs")
        assertTrue(combinedLogs.contains("key=[REDACTED]"))
    }

    @Test
    fun sanitizesApiKeyModelIdAndBaseUrlAndParsesJsonErrorMessageOn404And503() = runTest {
        var capturedAuth = ""
        var capturedUrl = ""
        var capturedBody = ""
        val okClient = HttpClientFactory.createAiHttpClient(
            engine = MockEngine { request ->
                capturedUrl = request.url.toString()
                capturedAuth = request.headers[HttpHeaders.Authorization].orEmpty()
                capturedBody = (request.body as TextContent).text
                respond(
                    content = """{"choices":[{"message":{"role":"assistant","content":"pong"}}]}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )
            },
        )
        val adapter = OpenAiCompatibleAdapter(AiProviderType.OPENAI, okClient, promptBuilder)
        val okResult = adapter.validateConnection(
            ActiveAiConfig(
                providerType = AiProviderType.OPENAI,
                apiKey = SecretValue(" \n sk-test-sanitized-key\r\n "),
                modelId = "  gpt-4o-mini \n",
                baseUrl = " https://api.openai.com/v1/ \r\n ",
                supportsVision = true,
            ),
        )
        assertTrue(okResult.isSuccess)
        assertEquals("https://api.openai.com/v1/chat/completions", capturedUrl)
        assertEquals("Bearer sk-test-sanitized-key", capturedAuth)
        assertEquals("gpt-4o-mini", NutriKeyJson.parseToJsonElement(capturedBody).jsonObject["model"]?.jsonPrimitive?.content)
        okClient.close()

        val notFoundClient = HttpClientFactory.createAiHttpClient(
            engine = MockEngine {
                respond(
                    content = """{"error":{"message":"The model 'gpt-invalid' does not exist","type":"invalid_request_error"}}""",
                    status = HttpStatusCode.NotFound,
                    headers = jsonHeaders(),
                )
            },
        )
        val notFoundErr = OpenAiCompatibleAdapter(AiProviderType.OPENAI, notFoundClient, promptBuilder)
            .validateConnection(testConfig(modelId = "gpt-invalid"))
            .exceptionOrNull() as AiError.RequestRejected
        assertEquals(404, notFoundErr.httpStatus)
        assertTrue(notFoundErr.reason.contains("The model 'gpt-invalid' does not exist"))
        assertFalse(notFoundErr.reason.contains("{"))
        notFoundClient.close()

        val unavailableClient = HttpClientFactory.createAiHttpClient(
            engine = MockEngine {
                respond(
                    content = """{"error":{"message":"Service temporarily overloaded"}}""",
                    status = HttpStatusCode.ServiceUnavailable,
                    headers = jsonHeaders(),
                )
            },
        )
        val unavailableErr = OpenAiCompatibleAdapter(AiProviderType.OPENAI, unavailableClient, promptBuilder)
            .validateConnection(testConfig())
            .exceptionOrNull() as AiError.ProviderServerError
        assertEquals(503, unavailableErr.httpStatus)
        assertEquals("Service temporarily overloaded", unavailableErr.reason)
        unavailableClient.close()
    }

    @Test
    fun groqVisionWorksWithQwen38AndBlocksPhotoOnGptOssTextOnlyModels() = runTest {
        var requestCount = 0
        var capturedUrl = ""
        var capturedModel = ""
        val engine = MockEngine { request ->
            requestCount++
            capturedUrl = request.url.toString()
            capturedModel = NutriKeyJson.parseToJsonElement((request.body as TextContent).text)
                .jsonObject["model"]?.jsonPrimitive?.content.orEmpty()
            respond(
                content = """
                    {
                      "choices": [
                        {
                          "message": {
                            "role": "assistant",
                            "content": "{\"dishName\":\"Grilled Salmon\",\"totalCalories\":460,\"proteinGrams\":42.0,\"fatGrams\":24.0,\"carbsGrams\":16.0,\"confidenceScore\":0.91,\"ingredients\":[]}"
                          }
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }

        val client = HttpClientFactory.createAiHttpClient(engine = engine)
        val adapter = OpenAiCompatibleAdapter(
            providerType = AiProviderType.GROQ,
            httpClient = client,
            promptBuilder = promptBuilder,
        )

        // Text-only Groq model (openai/gpt-oss-120b) must be blocked locally before hitting network.
        val blockedResult = adapter.analyzeMealPhoto(
            config = testConfig(
                provider = AiProviderType.GROQ,
                modelId = "openai/gpt-oss-120b",
            ),
            imageJpegBytes = byteArrayOf(1, 2, 3),
            userComment = "Lunch",
            language = AppLanguage.EN,
        )
        assertEquals(0, requestCount)
        assertTrue(blockedResult.exceptionOrNull() is AiError.VisionNotSupported)

        // Default Groq Vision model (qwen/qwen3.8-27b) sends multimodal request to api.groq.com.
        val visionResult = adapter.analyzeMealPhoto(
            config = testConfig(provider = AiProviderType.GROQ),
            imageJpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01),
            userComment = "200g salmon",
            language = AppLanguage.EN,
        ).getOrThrow()

        assertEquals(1, requestCount)
        assertEquals("https://api.groq.com/openai/v1/chat/completions", capturedUrl)
        assertEquals("qwen/qwen3.8-27b", capturedModel)
        assertEquals("Grilled Salmon", visionResult.dishName)
        assertEquals(460, visionResult.totalCalories)
        client.close()
    }
}
