package com.nazareech.nutrikey.shared.data.remote.barcode

import kotlinx.serialization.Serializable

@Serializable
data class BarcodeProduct(
    val barcode: String,
    val productName: String,
    val brand: String? = null,
    val kcalPer100g: Int,
    val proteinPer100g: Double,
    val fatPer100g: Double,
    val carbsPer100g: Double,
    val servingSizeLabel: String? = null,
    val cachedAtEpochMs: Long? = null,
)

@Serializable
data class ScaledBarcodeNutrition(
    val weightGrams: Int,
    val calories: Int,
    val proteinGrams: Double,
    val fatGrams: Double,
    val carbsGrams: Double,
)

/**
 * Typed error hierarchy for barcode validation, Open Food Facts lookups, and cache persistence.
 */
sealed class BarcodeLookupError(
    override val message: String,
    override val cause: Throwable? = null,
) : Exception(message, cause) {

    class InvalidBarcode(
        val rawBarcode: String,
    ) : BarcodeLookupError(
        message = "Invalid barcode format: '$rawBarcode'",
    )

    class ProductNotFound(
        val barcode: String,
    ) : BarcodeLookupError(
        message = "Product not found in Open Food Facts for barcode=$barcode",
    )

    class NetworkUnavailable(
        cause: Throwable? = null,
    ) : BarcodeLookupError(
        message = "Network unavailable while querying Open Food Facts",
        cause = cause,
    )

    class Timeout(
        cause: Throwable? = null,
    ) : BarcodeLookupError(
        message = "Request timed out while querying Open Food Facts",
        cause = cause,
    )

    class MalformedResponse(
        val reason: String,
        cause: Throwable? = null,
    ) : BarcodeLookupError(
        message = "Malformed Open Food Facts response: $reason",
        cause = cause,
    )

    class ServerError(
        val httpStatus: Int,
    ) : BarcodeLookupError(
        message = "Open Food Facts server error (httpStatus=$httpStatus)",
    )

    final override fun toString(): String = "${this::class.simpleName}($message)"
}

object BarcodeNormalizer {
    private val VALID_BARCODE_REGEX = Regex("^[0-9]{4,20}$")

    fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        return trimmed.takeIf { VALID_BARCODE_REGEX.matches(it) }
    }
}
