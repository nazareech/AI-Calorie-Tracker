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
class GeminiAdapterTest {

    private val promptBuilder = PromptBuilder(aiLanguageNameProvider = { AppLanguage.UK.aiLanguageName })

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private fun geminiConfig(
        modelId: String = "gemini-2.5-flash",
        supportsVision: Boolean = true,
        apiKey: String = "synthetic-gemini-header-token",
    ) = ActiveAiConfig(
        providerType = AiProviderType.GEMINI,
        apiKey = SecretValue(apiKey),
        modelId = modelId,
        supportsVision = supportsVision,
    )

    @Test
    fun analyzeMealPhotoUsesHeaderAuthInlineDataAndJsonMimeType() = runTest {
        val sampleJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x11, 0x22)
        val expectedBase64 = Base64.encode(sampleJpeg)
        var capturedUrl = ""
        var capturedApiKeyHeader = ""
        var capturedBody = ""

        val engine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedApiKeyHeader = request.headers[GeminiAdapter.GEMINI_API_KEY_HEADER].orEmpty()
            capturedBody = (request.body as TextContent).text
            respond(
                content = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "role": "model",
                            "parts": [
                              {
                                "text": "{\"dishName\":\"Сирники з ягодами\",\"totalCalories\":410,\"proteinGrams\":28.0,\"fatGrams\":14.0,\"carbsGrams\":42.0,\"confidenceScore\":0.94,\"ingredients\":[{\"name\":\"Сир 5%\",\"estimatedWeightGrams\":180,\"calories\":218,\"proteinGrams\":27.0,\"fatGrams\":9.0,\"carbsGrams\":4.0}],\"aiNotes\":\"На сухій сковороді\"}"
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
        val adapter = GeminiAdapter(httpClient = client, promptBuilder = promptBuilder)

        val result = adapter.analyzeMealPhoto(
            config = geminiConfig(),
            imageJpegBytes = sampleJpeg,
            userComment = "180g cottage cheese 5%, cooked dry without oil",
            language = AppLanguage.UK,
        ).getOrThrow()

        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            capturedUrl,
        )
        assertFalse(capturedUrl.contains("key="), "Gemini API key must never be passed in query URL")
        assertEquals("synthetic-gemini-header-token", capturedApiKeyHeader)

        val parsedReq = NutriKeyJson.parseToJsonElement(capturedBody).jsonObject
        assertTrue(parsedReq.containsKey("systemInstruction"))
        val genConfig = requireNotNull(parsedReq["generationConfig"]?.jsonObject)
        assertEquals("application/json", genConfig["responseMimeType"]?.jsonPrimitive?.content)

        val parts = parsedReq["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertTrue(parts[0].jsonObject["text"]!!.jsonPrimitive.content.contains("180g cottage cheese 5%"))
        val inlineData = parts[1].jsonObject["inlineData"]!!.jsonObject
        assertEquals("image/jpeg", inlineData["mimeType"]?.jsonPrimitive?.content)
        assertEquals(expectedBase64, inlineData["data"]?.jsonPrimitive?.content)

        assertEquals("Сирники з ягодами", result.dishName)
        assertEquals(410, result.totalCalories)
        assertEquals(1, result.ingredients.size)
        client.close()
    }

    @Test
    fun analyzeMealTextRetriesOnceOnMalformedJsonAndBlocksNonVisionPhoto() = runTest {
        var requestCount = 0
        val engine = MockEngine { request ->
            requestCount++
            val reqJson = NutriKeyJson.parseToJsonElement((request.body as TextContent).text).jsonObject
            if (requestCount == 2) {
                val roles = reqJson["contents"]!!.jsonArray.map {
                    it.jsonObject["role"]?.jsonPrimitive?.content
                }
                assertEquals(listOf("user", "model", "user"), roles)
            }
            val text = if (requestCount == 1) {
                "Not valid JSON yet"
            } else {
                """{"dishName":"Omelette","totalCalories":290,"proteinGrams":21.0,"fatGrams":20.0,"carbsGrams":3.0,"confidenceScore":0.88,"ingredients":[]}"""
            }
            respond(
                content = """{"candidates":[{"content":{"role":"model","parts":[{"text":${NutriKeyJson.encodeToString(kotlinx.serialization.serializer<String>(), text)}}]}}]}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }

        val client = HttpClientFactory.createAiHttpClient(engine = engine)
        val adapter = GeminiAdapter(httpClient = client, promptBuilder = promptBuilder)

        val nonVisionPhoto = adapter.analyzeMealPhoto(
            config = geminiConfig(supportsVision = false),
            imageJpegBytes = byteArrayOf(1, 2, 3),
        )
        assertEquals(0, requestCount)
        assertTrue(nonVisionPhoto.exceptionOrNull() is AiError.VisionNotSupported)

        val meal = adapter.analyzeMealText(
            config = geminiConfig(),
            mealDescription = "3 egg omelette",
            language = AppLanguage.EN,
        ).getOrThrow()

        assertEquals(2, requestCount)
        assertEquals("Omelette", meal.dishName)
        assertEquals(290, meal.totalCalories)
        client.close()
    }

    @Test
    fun sendChatMessageUsesModelRoleFunctionDeclarationsWithoutJsonMimeType() = runTest {
        var capturedBody = ""
        val engine = MockEngine { request ->
            capturedBody = (request.body as TextContent).text
            respond(
                content = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "role": "model",
                            "parts": [
                              {
                                "text": "Записую воду та вагу!"
                              },
                              {
                                "functionCall": {
                                  "name": "log_water",
                                  "args": { "amountMl": 500 }
                                }
                              },
                              {
                                "functionCall": {
                                  "name": "log_weight",
                                  "args": { "weightKg": 79.2, "note": "After workout" }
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
        val adapter = GeminiAdapter(httpClient = client, promptBuilder = promptBuilder)

        val response = adapter.sendChatMessage(
            config = geminiConfig(),
            systemPrompt = "Coach system prompt",
            messages = listOf(
                AiMessagePayload(role = AiChatRole.USER, content = "Hi"),
                AiMessagePayload(role = AiChatRole.ASSISTANT, content = "Hello!"),
                AiMessagePayload(role = AiChatRole.USER, content = "Log 500 ml water and 79.2 kg"),
            ),
        ).getOrThrow()

        val reqObj = NutriKeyJson.parseToJsonElement(capturedBody).jsonObject
        val genConfig = reqObj["generationConfig"]!!.jsonObject
        assertFalse(
            genConfig.containsKey("responseMimeType"),
            "Gemini chat with functionDeclarations must NOT set responseMimeType",
        )
        val roles = reqObj["contents"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content }
        assertEquals(listOf("user", "model", "user"), roles)

        val declarations = reqObj["tools"]!!.jsonArray[0].jsonObject["functionDeclarations"]!!.jsonArray
        assertEquals(3, declarations.size)

        assertEquals("Записую воду та вагу!", response.textContent)
        assertEquals(2, response.toolCalls.size)
        val water = response.toolCalls[0] as AiToolCall.LogWater
        assertEquals(500, water.amountMl)
        val weight = response.toolCalls[1] as AiToolCall.LogWeight
        assertEquals(79.2, weight.weightKg, 0.001)
        assertEquals("After workout", weight.note)
        client.close()
    }

    @Test
    fun validateConnectionWeeklySummaryAndHttpErrorMappingWorkCleanly() = runTest {
        val secret = "synthetic-gemini-secret-no-leak"

        val okEngine = MockEngine { request ->
            assertFalse(request.url.toString().contains("key="))
            assertEquals(secret, request.headers[GeminiAdapter.GEMINI_API_KEY_HEADER])
            respond(
                content = """{"candidates":[{"content":{"role":"model","parts":[{"text":"# Weekly Progress\n- Solid adherence"}]}}]}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val okClient = HttpClientFactory.createAiHttpClient(engine = okEngine)
        val okAdapter = GeminiAdapter(okClient, promptBuilder)
        assertTrue(okAdapter.validateConnection(geminiConfig(apiKey = secret)).isSuccess)
        val summary = okAdapter.generateWeeklySummary(
            config = geminiConfig(apiKey = secret),
            systemPrompt = "Weekly prompt",
            weeklyStatsJson = """{"daysLogged":7}""",
        ).getOrThrow()
        assertTrue(summary.contains("# Weekly Progress"))
        okClient.close()

        val errorCases = listOf(
            HttpStatusCode.Unauthorized to { e: Throwable? -> e is AiError.InvalidApiKey },
            HttpStatusCode.Forbidden to { e: Throwable? -> e is AiError.InvalidApiKey },
            HttpStatusCode.PaymentRequired to { e: Throwable? -> e is AiError.QuotaOrBalanceExceeded },
            HttpStatusCode.TooManyRequests to { e: Throwable? -> e is AiError.QuotaOrBalanceExceeded },
            HttpStatusCode.InternalServerError to { e: Throwable? -> e is AiError.ProviderServerError },
        )

        errorCases.forEach { (status, check) ->
            val errClient = HttpClientFactory.createAiHttpClient(
                engine = MockEngine { respond("""{"error":{"message":"failed"}}""", status, jsonHeaders()) },
            )
            val result = GeminiAdapter(errClient, promptBuilder).validateConnection(geminiConfig(apiKey = secret))
            assertTrue(result.isFailure)
            assertTrue(check(result.exceptionOrNull()), "Unexpected error for $status: ${result.exceptionOrNull()}")
            assertFalse(result.exceptionOrNull().toString().contains(secret))
            errClient.close()
        }
    }
}
