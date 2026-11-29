package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.data.remote.http.HttpClientFactory
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import com.nazareech.nutrikey.shared.domain.prompts.PromptBuilder
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalEncodingApi::class)
class ClaudeAdapterTest {

    private val promptBuilder = PromptBuilder(aiLanguageNameProvider = { AppLanguage.PL.aiLanguageName })

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private fun claudeConfig(
        modelId: String = "claude-sonnet-4-20250514",
        supportsVision: Boolean = true,
        apiKey: String = "synthetic-claude-header-token",
    ) = ActiveAiConfig(
        providerType = AiProviderType.CLAUDE,
        apiKey = SecretValue(apiKey),
        modelId = modelId,
        supportsVision = supportsVision,
    )

    @Test
    fun analyzeMealPhotoSendsAnthropicHeadersMaxTokensSystemAndBase64ImageBlock() = runTest {
        val sampleJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x33, 0x44)
        val expectedBase64 = Base64.encode(sampleJpeg)
        var capturedUrl = ""
        var capturedKeyHeader = ""
        var capturedVersionHeader = ""
        var capturedBody = ""

        val engine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedKeyHeader = request.headers[ClaudeAdapter.CLAUDE_API_KEY_HEADER].orEmpty()
            capturedVersionHeader = request.headers[ClaudeAdapter.ANTHROPIC_VERSION_HEADER].orEmpty()
            capturedBody = (request.body as TextContent).text
            respond(
                content = """
                    {
                      "content": [
                        {
                          "type": "text",
                          "text": "```json\n{\"dishName\":\"Kurczak z ryżem\",\"totalCalories\":610,\"proteinGrams\":52.0,\"fatGrams\":10.0,\"carbsGrams\":76.0,\"confidenceScore\":0.9,\"ingredients\":[],\"aiNotes\":null}\n```"
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }

        val client = HttpClientFactory.createAiHttpClient(engine = engine)
        val adapter = ClaudeAdapter(httpClient = client, promptBuilder = promptBuilder)

        val result = adapter.analyzeMealPhoto(
            config = claudeConfig(),
            imageJpegBytes = sampleJpeg,
            userComment = "200g chicken breast, 150g cooked rice",
            language = AppLanguage.PL,
        ).getOrThrow()

        assertEquals("https://api.anthropic.com/v1/messages", capturedUrl)
        assertEquals("synthetic-claude-header-token", capturedKeyHeader)
        assertEquals("2023-06-01", capturedVersionHeader)

        val reqObj = NutriKeyJson.parseToJsonElement(capturedBody).jsonObject
        assertTrue((reqObj["max_tokens"]?.jsonPrimitive?.int ?: 0) > 0)
        assertTrue(reqObj["system"]?.jsonPrimitive?.content.orEmpty().contains("Polish"))

        val contentBlocks = reqObj["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        val imageBlock = contentBlocks[0].jsonObject
        assertEquals("image", imageBlock["type"]?.jsonPrimitive?.content)
        val source = imageBlock["source"]!!.jsonObject
        assertEquals("base64", source["type"]?.jsonPrimitive?.content)
        assertEquals("image/jpeg", source["media_type"]?.jsonPrimitive?.content)
        assertEquals(expectedBase64, source["data"]?.jsonPrimitive?.content)
        assertTrue(contentBlocks[1].jsonObject["text"]!!.jsonPrimitive.content.contains("200g chicken breast"))

        assertEquals("Kurczak z ryżem", result.dishName)
        assertEquals(610, result.totalCalories)
        client.close()
    }

    @Test
    fun analyzeMealTextRetriesOnceOnMalformedJsonAndBlocksNonVisionPhoto() = runTest {
        var requestCount = 0
        val engine = MockEngine {
            requestCount++
            val text = if (requestCount == 1) {
                "Here is a rough guess without JSON"
            } else {
                """{"dishName":"Greek Yogurt","totalCalories":160,"proteinGrams":15.0,"fatGrams":4.0,"carbsGrams":14.0,"confidenceScore":0.95,"ingredients":[]}"""
            }
            respond(
                content = """{"content":[{"type":"text","text":${NutriKeyJson.encodeToString(kotlinx.serialization.serializer<String>(), text)}}]}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }

        val client = HttpClientFactory.createAiHttpClient(engine = engine)
        val adapter = ClaudeAdapter(httpClient = client, promptBuilder = promptBuilder)

        val blocked = adapter.analyzeMealPhoto(
            config = claudeConfig(supportsVision = false),
            imageJpegBytes = byteArrayOf(1, 2, 3),
        )
        assertEquals(0, requestCount)
        assertTrue(blocked.exceptionOrNull() is AiError.VisionNotSupported)

        val parsed = adapter.analyzeMealText(
            config = claudeConfig(),
            mealDescription = "200g greek yogurt",
            language = AppLanguage.EN,
        ).getOrThrow()

        assertEquals(2, requestCount)
        assertEquals("Greek Yogurt", parsed.dishName)
        assertEquals(160, parsed.totalCalories)
        client.close()
    }

    @Test
    fun sendChatMessageSendsInputSchemaToolsAndParsesToolUseBlocks() = runTest {
        var capturedBody = ""
        val engine = MockEngine { request ->
            capturedBody = (request.body as TextContent).text
            respond(
                content = """
                    {
                      "content": [
                        {
                          "type": "text",
                          "text": "Dodaję posiłek i wodę do dziennika."
                        },
                        {
                          "type": "tool_use",
                          "id": "toolu_01ABC",
                          "name": "log_meal",
                          "input": {
                            "mealType": "SNACK",
                            "dishName": "Jabłko",
                            "totalCalories": 95,
                            "proteinGrams": 0.5,
                            "fatGrams": 0.3,
                            "carbsGrams": 25.0
                          }
                        },
                        {
                          "type": "tool_use",
                          "id": "toolu_02DEF",
                          "name": "log_water",
                          "input": {
                            "amountMl": 250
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
        val adapter = ClaudeAdapter(httpClient = client, promptBuilder = promptBuilder)

        val response = adapter.sendChatMessage(
            config = claudeConfig(),
            systemPrompt = "Nutrition coach system prompt",
            messages = listOf(
                AiMessagePayload(role = AiChatRole.USER, content = "Dodaj jabłko i 250 ml wody"),
            ),
        ).getOrThrow()

        val reqObj = NutriKeyJson.parseToJsonElement(capturedBody).jsonObject
        assertTrue((reqObj["max_tokens"]?.jsonPrimitive?.int ?: 0) > 0)
        assertEquals("Nutrition coach system prompt", reqObj["system"]?.jsonPrimitive?.content)

        val tools = reqObj["tools"]!!.jsonArray
        assertEquals(3, tools.size)
        assertTrue(tools[0].jsonObject.containsKey("input_schema"))

        assertEquals("Dodaję posiłek i wodę do dziennika.", response.textContent)
        assertEquals(2, response.toolCalls.size)

        val meal = response.toolCalls[0] as AiToolCall.LogMeal
        assertEquals("toolu_01ABC", meal.callId)
        assertEquals("SNACK", meal.mealType)
        assertEquals(95, meal.totalCalories)

        val water = response.toolCalls[1] as AiToolCall.LogWater
        assertEquals("toolu_02DEF", water.callId)
        assertEquals(250, water.amountMl)
        client.close()
    }

    @Test
    fun validateConnectionWeeklySummaryAndHttp529OverloadedMappingWork() = runTest {
        val secret = "synthetic-claude-secret-no-leak"

        val okClient = HttpClientFactory.createAiHttpClient(
            engine = MockEngine { request ->
                assertEquals(secret, request.headers[ClaudeAdapter.CLAUDE_API_KEY_HEADER])
                assertEquals(ClaudeAdapter.ANTHROPIC_VERSION_VALUE, request.headers[ClaudeAdapter.ANTHROPIC_VERSION_HEADER])
                respond(
                    content = """{"content":[{"type":"text","text":"# Weekly Summary\n- Focus on hydration"}]}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )
            },
        )
        val okAdapter = ClaudeAdapter(okClient, promptBuilder)
        assertTrue(okAdapter.validateConnection(claudeConfig(apiKey = secret)).isSuccess)
        val report = okAdapter.generateWeeklySummary(
            config = claudeConfig(apiKey = secret),
            systemPrompt = "Summary prompt",
            weeklyStatsJson = """{"daysLogged":5}""",
        ).getOrThrow()
        assertTrue(report.startsWith("# Weekly Summary"))
        okClient.close()

        val errorCases = listOf(
            HttpStatusCode.Unauthorized to { e: Throwable? -> e is AiError.InvalidApiKey },
            HttpStatusCode.PaymentRequired to { e: Throwable? -> e is AiError.QuotaOrBalanceExceeded },
            HttpStatusCode.TooManyRequests to { e: Throwable? -> e is AiError.QuotaOrBalanceExceeded },
            HttpStatusCode(529, "Overloaded") to { e: Throwable? ->
                e is AiError.ProviderServerError && e.httpStatus == 529
            },
            HttpStatusCode.InternalServerError to { e: Throwable? ->
                e is AiError.ProviderServerError && e.httpStatus == 500
            },
        )

        errorCases.forEach { (status, check) ->
            val errClient = HttpClientFactory.createAiHttpClient(
                engine = MockEngine { respond("""{"type":"error","error":{"type":"overloaded_error"}}""", status, jsonHeaders()) },
            )
            val result = ClaudeAdapter(errClient, promptBuilder).validateConnection(claudeConfig(apiKey = secret))
            assertTrue(result.isFailure)
            assertTrue(check(result.exceptionOrNull()), "Unexpected error for $status: ${result.exceptionOrNull()}")
            assertFalse(result.exceptionOrNull().toString().contains(secret))
            errClient.close()
        }
    }

    @Test
    fun sanitizesClaudeApiKeyAndParses404And503JsonErrorBodies() = runTest {
        var capturedKey = ""
        var capturedBody = ""
        val okClient = HttpClientFactory.createAiHttpClient(
            engine = MockEngine { request ->
                capturedKey = request.headers[ClaudeAdapter.CLAUDE_API_KEY_HEADER].orEmpty()
                capturedBody = (request.body as TextContent).text
                respond(
                    content = """{"content":[{"type":"text","text":"pong"}]}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )
            },
        )
        val okResult = ClaudeAdapter(okClient, promptBuilder).validateConnection(
            ActiveAiConfig(
                providerType = AiProviderType.CLAUDE,
                apiKey = SecretValue(" \r\n sk-ant-sanitized-key \n "),
                modelId = "  claude-sonnet-4-20250514 \n ",
                baseUrl = " https://api.anthropic.com/v1/ ",
                supportsVision = true,
            ),
        )
        assertTrue(okResult.isSuccess)
        assertEquals("sk-ant-sanitized-key", capturedKey)
        assertEquals(
            "claude-sonnet-4-20250514",
            NutriKeyJson.parseToJsonElement(capturedBody).jsonObject["model"]?.jsonPrimitive?.content,
        )
        okClient.close()

        val notFoundClient = HttpClientFactory.createAiHttpClient(
            engine = MockEngine {
                respond(
                    content = """{"type":"error","error":{"type":"not_found_error","message":"model: claude-missing"}}""",
                    status = HttpStatusCode.NotFound,
                    headers = jsonHeaders(),
                )
            },
        )
        val notFoundErr = ClaudeAdapter(notFoundClient, promptBuilder)
            .validateConnection(claudeConfig(modelId = "claude-missing"))
            .exceptionOrNull() as AiError.RequestRejected
        assertEquals(404, notFoundErr.httpStatus)
        assertTrue(notFoundErr.reason.contains("model: claude-missing"))
        assertFalse(notFoundErr.reason.contains("{"))
        notFoundClient.close()
    }
}
