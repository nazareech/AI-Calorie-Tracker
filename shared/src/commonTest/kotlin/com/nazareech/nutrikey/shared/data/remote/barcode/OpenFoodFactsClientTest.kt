package com.nazareech.nutrikey.shared.data.remote.barcode

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.data.remote.http.HttpClientFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenFoodFactsClientTest {

    @Test
    fun fetchesProductWithMandatoryUserAgentAndParsesCrowdsourcedStringNutriments() = runTest {
        var capturedUrl = ""
        var capturedUserAgent: String? = null
        var capturedFields: String? = null

        val engine = MockEngine { request ->
            capturedUrl = request.url.encodedPath
            capturedUserAgent = request.headers[HttpHeaders.UserAgent]
            capturedFields = request.url.parameters["fields"]

            respond(
                content = """
                    {
                      "status": 1,
                      "product": {
                        "product_name": "Default Greek Yogurt",
                        "product_name_uk": "Грецький йогурт 2%",
                        "product_name_pl": "Jogurt grecki 2%",
                        "brands": "Молокія",
                        "serving_size": "150 g",
                        "nutriments": {
                          "energy-kcal_100g": "67,4",
                          "proteins_100g": "8,56",
                          "fat_100g": 2.0,
                          "carbohydrates_100g": "3.8"
                        }
                      }
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }

        val client = OpenFoodFactsClient(httpClient = HttpClientFactory.createAiHttpClient(engine))
        val product = client.fetchProduct(" 4820001234567 ", language = AppLanguage.UK).getOrThrow()

        assertEquals("/api/v2/product/4820001234567.json", capturedUrl)
        assertEquals(OpenFoodFactsClient.DEFAULT_USER_AGENT, capturedUserAgent)
        assertEquals(OpenFoodFactsClient.REQUESTED_FIELDS, capturedFields)

        assertEquals("4820001234567", product.barcode)
        assertEquals("Грецький йогурт 2%", product.productName)
        assertEquals("Молокія", product.brand)
        assertEquals("150 g", product.servingSizeLabel)
        assertEquals(67, product.kcalPer100g)
        assertEquals(8.6, product.proteinPer100g)
        assertEquals(2.0, product.fatPer100g)
        assertEquals(3.8, product.carbsPer100g)
    }

    @Test
    fun resolvesLocalizedProductNameWithFallbackChain() = runTest {
        val jsonBody = """
            {
              "status": 1,
              "product": {
                "product_name": "Generic Oat Milk",
                "product_name_pl": "Napój owsiany",
                "nutriments": {
                  "energy-kcal_100g": 45,
                  "proteins_100g": 1.0,
                  "fat_100g": 1.5,
                  "carbohydrates_100g": 6.7
                }
              }
            }
        """.trimIndent()

        val engine = MockEngine {
            respond(
                content = jsonBody,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val client = OpenFoodFactsClient(httpClient = HttpClientFactory.createAiHttpClient(engine))

        val plProduct = client.fetchProduct("5901234567890", language = AppLanguage.PL).getOrThrow()
        assertEquals("Napój owsiany", plProduct.productName)

        // Ukrainian missing -> falls back to generic product_name before Polish.
        val ukProduct = client.fetchProduct("5901234567890", language = AppLanguage.UK).getOrThrow()
        assertEquals("Generic Oat Milk", ukProduct.productName)
        assertNull(ukProduct.brand)
    }

    @Test
    fun convertsKilojoulesToKilocaloriesWhenKcalMissing() = runTest {
        val engine = MockEngine { request ->
            val payload = when {
                request.url.encodedPath.contains("11111111") -> """
                    {
                      "status": 1,
                      "product": {
                        "product_name": "Whole Grain Bread",
                        "nutriments": {
                          "energy-kj_100g": 1046,
                          "proteins_100g": 9.0,
                          "fat_100g": 3.5,
                          "carbohydrates_100g": 45.0
                        }
                      }
                    }
                """.trimIndent()

                request.url.encodedPath.contains("22222222") -> """
                    {
                      "status": 1,
                      "product": {
                        "product_name": "Rice Cakes",
                        "nutriments": {
                          "energy_100g": "1600",
                          "proteins_100g": 7.5,
                          "fat_100g": 2.8,
                          "carbohydrates_100g": 81.0
                        }
                      }
                    }
                """.trimIndent()

                request.url.encodedPath.contains("44444444") -> """
                    {
                      "status": 1,
                      "product": {
                        "product_name": "Kcal Unit Energy Product",
                        "nutriments": {
                          "energy_100g": 215,
                          "energy_unit": "kcal",
                          "proteins_100g": 10.0,
                          "fat_100g": 5.0,
                          "carbohydrates_100g": 30.0
                        }
                      }
                    }
                """.trimIndent()

                else -> """
                    {
                      "status": 1,
                      "product": {
                        "product_name": "Protein Bar",
                        "nutriments": {
                          "proteins_100g": 30.0,
                          "fat_100g": 10.0,
                          "carbohydrates_100g": 20.0
                        }
                      }
                    }
                """.trimIndent()
            }
            respond(
                content = payload,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }

        val client = OpenFoodFactsClient(httpClient = HttpClientFactory.createAiHttpClient(engine))

        // 1046 / 4.184 = 250.0 kcal
        assertEquals(250, client.fetchProduct("11111111").getOrThrow().kcalPer100g)
        // 1600 / 4.184 = 382.409... -> 382 kcal
        assertEquals(382, client.fetchProduct("22222222").getOrThrow().kcalPer100g)
        // energy_unit == "kcal" preserves value without kJ division
        assertEquals(215, client.fetchProduct("44444444").getOrThrow().kcalPer100g)
        // Derived from macros: 30*4 + 10*9 + 20*4 = 290 kcal
        assertEquals(290, client.fetchProduct("33333333").getOrThrow().kcalPer100g)
    }

    @Test
    fun mapsNotFoundAndInvalidBarcodeWithoutUnnecessaryNetworkCalls() = runTest {
        var requestCount = 0
        val engine = MockEngine { request ->
            requestCount++
            if (request.url.encodedPath.contains("40404040")) {
                respond(
                    content = """{"status":0,"status_verbose":"product not found"}""",
                    status = HttpStatusCode.NotFound,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                respond(
                    content = """{"status":0,"status_verbose":"product not found"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        }

        val client = OpenFoodFactsClient(httpClient = HttpClientFactory.createAiHttpClient(engine))

        val invalidResult = client.fetchProduct("abc-../123")
        assertTrue(invalidResult.isFailure)
        assertIs<BarcodeLookupError.InvalidBarcode>(invalidResult.exceptionOrNull())
        assertEquals(0, requestCount)

        val statusZeroResult = client.fetchProduct("99999999")
        assertTrue(statusZeroResult.isFailure)
        assertIs<BarcodeLookupError.ProductNotFound>(statusZeroResult.exceptionOrNull())
        assertEquals(1, requestCount)

        val http404Result = client.fetchProduct("40404040")
        assertTrue(http404Result.isFailure)
        assertIs<BarcodeLookupError.ProductNotFound>(http404Result.exceptionOrNull())
        assertEquals(2, requestCount)
    }

    @Test
    fun mapsServerMalformedTimeoutAndNetworkErrors() = runTest {
        val serverErrorClient = OpenFoodFactsClient(
            httpClient = HttpClientFactory.createAiHttpClient(
                MockEngine {
                    respond("Service Unavailable", HttpStatusCode.ServiceUnavailable)
                },
            ),
        )
        val serverErr = serverErrorClient.fetchProduct("12345678").exceptionOrNull()
        assertIs<BarcodeLookupError.ServerError>(serverErr)
        assertEquals(503, serverErr.httpStatus)

        val malformedClient = OpenFoodFactsClient(
            httpClient = HttpClientFactory.createAiHttpClient(
                MockEngine {
                    respond("not-valid-json{{{", HttpStatusCode.OK)
                },
            ),
        )
        assertIs<BarcodeLookupError.MalformedResponse>(
            malformedClient.fetchProduct("12345678").exceptionOrNull(),
        )

        val timeoutClient = OpenFoodFactsClient(
            httpClient = HttpClientFactory.createAiHttpClient(
                MockEngine {
                    throw SocketTimeoutException("Simulated OFF timeout")
                },
            ),
        )
        assertIs<BarcodeLookupError.Timeout>(
            timeoutClient.fetchProduct("12345678").exceptionOrNull(),
        )

        val offlineClient = OpenFoodFactsClient(
            httpClient = HttpClientFactory.createAiHttpClient(
                MockEngine {
                    throw IOException("Offline")
                },
            ),
        )
        assertIs<BarcodeLookupError.NetworkUnavailable>(
            offlineClient.fetchProduct("12345678").exceptionOrNull(),
        )
    }
}
