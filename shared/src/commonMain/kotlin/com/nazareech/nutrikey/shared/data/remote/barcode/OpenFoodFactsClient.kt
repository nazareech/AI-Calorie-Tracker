package com.nazareech.nutrikey.shared.data.remote.barcode

import com.nazareech.nutrikey.shared.core.AppLanguage
import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.domain.calculator.BarcodeNutritionCalculator
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.util.network.UnresolvedAddressException
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.roundToInt

interface BarcodeRemoteDataSource {
    suspend fun fetchProduct(
        barcode: String,
        language: AppLanguage = AppLanguage.EN,
    ): Result<BarcodeProduct>
}

internal class OpenFoodFactsClient(
    private val httpClient: HttpClient,
    private val json: Json = NutriKeyJson,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String = DEFAULT_USER_AGENT,
) : BarcodeRemoteDataSource {

    override suspend fun fetchProduct(
        barcode: String,
        language: AppLanguage,
    ): Result<BarcodeProduct> {
        val normalized = BarcodeNormalizer.normalize(barcode)
            ?: return Result.failure(BarcodeLookupError.InvalidBarcode(barcode))

        val endpoint = "${baseUrl.trimEnd('/')}/api/v2/product/$normalized.json"
        val response = try {
            httpClient.get(endpoint) {
                parameter("fields", REQUESTED_FIELDS)
                header(HttpHeaders.UserAgent, userAgent)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            }
        } catch (t: Throwable) {
            return Result.failure(mapNetworkException(t))
        }

        val statusCode = response.status.value
        val bodyText = try {
            response.bodyAsText()
        } catch (t: Throwable) {
            return Result.failure(mapNetworkException(t))
        }

        return when (statusCode) {
            200 -> parseProductResponse(
                barcode = normalized,
                bodyText = bodyText,
                language = language,
            )

            404 -> Result.failure(BarcodeLookupError.ProductNotFound(normalized))
            in 500..599 -> Result.failure(BarcodeLookupError.ServerError(statusCode))
            else -> Result.failure(
                BarcodeLookupError.MalformedResponse("Unexpected HTTP status $statusCode"),
            )
        }
    }

    private fun parseProductResponse(
        barcode: String,
        bodyText: String,
        language: AppLanguage,
    ): Result<BarcodeProduct> {
        val root = try {
            json.parseToJsonElement(bodyText) as? JsonObject
                ?: return Result.failure(BarcodeLookupError.MalformedResponse("Root JSON element is not an object"))
        } catch (e: SerializationException) {
            return Result.failure(BarcodeLookupError.MalformedResponse("Invalid JSON payload", e))
        } catch (e: IllegalArgumentException) {
            return Result.failure(BarcodeLookupError.MalformedResponse("Invalid JSON payload", e))
        }

        val statusValue = readInt(root, "status")
        if (statusValue == 0) {
            return Result.failure(BarcodeLookupError.ProductNotFound(barcode))
        }

        val productObj = root["product"] as? JsonObject
            ?: return Result.failure(BarcodeLookupError.ProductNotFound(barcode))

        val brand = readNonBlankString(productObj, "brands")
        val productName = resolveLocalizedName(productObj, language)
            ?: brand
            ?: return Result.failure(
                BarcodeLookupError.MalformedResponse("Product name is missing for barcode=$barcode"),
            )

        val nutriments = productObj["nutriments"] as? JsonObject
        val protein = BarcodeNutritionCalculator.roundTo1Decimal(
            readNonNegativeDouble(nutriments, "proteins_100g", "proteins") ?: 0.0,
        )
        val fat = BarcodeNutritionCalculator.roundTo1Decimal(
            readNonNegativeDouble(nutriments, "fat_100g", "fat") ?: 0.0,
        )
        val carbs = BarcodeNutritionCalculator.roundTo1Decimal(
            readNonNegativeDouble(nutriments, "carbohydrates_100g", "carbohydrates") ?: 0.0,
        )
        val kcal = resolveKcalPer100g(
            nutriments = nutriments,
            protein = protein,
            fat = fat,
            carbs = carbs,
        )

        val servingSize = readNonBlankString(productObj, "serving_size")
        return Result.success(
            BarcodeProduct(
                barcode = barcode,
                productName = productName,
                brand = brand,
                kcalPer100g = kcal,
                proteinPer100g = protein,
                fatPer100g = fat,
                carbsPer100g = carbs,
                servingSizeLabel = servingSize,
                cachedAtEpochMs = null,
            ),
        )
    }

    private fun resolveLocalizedName(
        productObj: JsonObject,
        language: AppLanguage,
    ): String? {
        val candidateKeys = when (language) {
            AppLanguage.UK -> listOf("product_name_uk", "product_name", "product_name_en", "product_name_pl")
            AppLanguage.PL -> listOf("product_name_pl", "product_name", "product_name_en", "product_name_uk")
            AppLanguage.EN -> listOf("product_name_en", "product_name", "product_name_uk", "product_name_pl")
        }
        return candidateKeys.firstNotNullOfOrNull { key -> readNonBlankString(productObj, key) }
    }

    private fun resolveKcalPer100g(
        nutriments: JsonObject?,
        protein: Double,
        fat: Double,
        carbs: Double,
    ): Int {
        val directKcal = readNonNegativeDouble(nutriments, "energy-kcal_100g", "energy-kcal")
        if (directKcal != null) {
            return directKcal.roundToInt()
        }

        val directKj = readNonNegativeDouble(nutriments, "energy-kj_100g", "energy-kj")
        if (directKj != null) {
            return (directKj / KJ_PER_KCAL).roundToInt()
        }

        val genericEnergy = readNonNegativeDouble(nutriments, "energy_100g", "energy")
        if (genericEnergy != null) {
            val energyUnit = readNonBlankString(nutriments, "energy_unit")
            val kcalValue = if (energyUnit.equals("kcal", ignoreCase = true)) {
                genericEnergy
            } else {
                genericEnergy / KJ_PER_KCAL
            }
            return kcalValue.roundToInt()
        }

        val derivedFromMacros = protein * 4.0 + fat * 9.0 + carbs * 4.0
        return derivedFromMacros.roundToInt()
    }

    private fun readNonBlankString(obj: JsonObject?, key: String): String? {
        val primitive = obj?.get(key) as? JsonPrimitive ?: return null
        val content = primitive.contentOrNull?.trim() ?: return null
        return content.takeIf { it.isNotEmpty() }
    }

    private fun readInt(obj: JsonObject?, key: String): Int? {
        val primitive = obj?.get(key) as? JsonPrimitive ?: return null
        val content = primitive.contentOrNull?.trim() ?: return null
        return content.toIntOrNull()
    }

    private fun readNonNegativeDouble(obj: JsonObject?, vararg keys: String): Double? {
        if (obj == null) return null
        for (key in keys) {
            val primitive = obj[key] as? JsonPrimitive ?: continue
            val raw = primitive.contentOrNull?.trim() ?: continue
            if (raw.isEmpty()) continue
            val parsed = raw.replace(',', '.').toDoubleOrNull() ?: continue
            if (parsed.isFinite() && parsed >= 0.0) {
                return parsed
            }
        }
        return null
    }

    private fun mapNetworkException(throwable: Throwable): BarcodeLookupError {
        if (throwable is CancellationException) throw throwable
        if (throwable is BarcodeLookupError) return throwable

        return when (throwable) {
            is HttpRequestTimeoutException,
            is SocketTimeoutException,
            is ConnectTimeoutException,
            -> BarcodeLookupError.Timeout(cause = throwable)

            is UnresolvedAddressException,
            is IOException,
            -> BarcodeLookupError.NetworkUnavailable(cause = throwable)

            else -> {
                val name = throwable::class.simpleName.orEmpty()
                if (name.contains("Timeout", ignoreCase = true)) {
                    BarcodeLookupError.Timeout(cause = throwable)
                } else {
                    BarcodeLookupError.NetworkUnavailable(cause = throwable)
                }
            }
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://world.openfoodfacts.org"
        const val DEFAULT_USER_AGENT = "NutriKey/1.0 (KMP)"
        const val REQUESTED_FIELDS =
            "product_name,product_name_uk,product_name_en,product_name_pl,brands,nutriments,serving_size"
        const val KJ_PER_KCAL = 4.184
    }
}
