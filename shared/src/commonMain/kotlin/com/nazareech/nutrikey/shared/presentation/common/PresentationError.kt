package com.nazareech.nutrikey.shared.presentation.common

import com.nazareech.nutrikey.shared.data.remote.ai.AiError
import com.nazareech.nutrikey.shared.data.remote.barcode.BarcodeLookupError
import com.nazareech.nutrikey.shared.domain.model.AiProviderType

/**
 * Shared SKIE-friendly typed error hierarchy for native Compose and SwiftUI presentation layers.
 * Avoids leaking Ktor, Room, or platform exception types across the Kotlin/Swift boundary.
 */
sealed interface PresentationAiError {
    data object MissingApiKey : PresentationAiError
    data class InvalidApiKey(val provider: AiProviderType) : PresentationAiError
    data class QuotaOrBalanceExceeded(val provider: AiProviderType) : PresentationAiError
    data class VisionNotSupported(val provider: AiProviderType, val modelId: String) : PresentationAiError
    data object NetworkUnavailable : PresentationAiError
    data object Timeout : PresentationAiError
    data class ProviderServerError(val provider: AiProviderType, val httpStatus: Int) : PresentationAiError
    data class InvalidAiResponse(val reason: String) : PresentationAiError
    data class BarcodeNotFound(val barcode: String) : PresentationAiError
    data class InvalidBarcode(val rawBarcode: String) : PresentationAiError
    data class ValidationError(val message: String) : PresentationAiError
    data class Unexpected(val message: String) : PresentationAiError
}

internal fun Throwable.toPresentationAiError(): PresentationAiError =
    when (this) {
        is AiError.MissingApiKey -> PresentationAiError.MissingApiKey
        is AiError.InvalidApiKey -> PresentationAiError.InvalidApiKey(provider)
        is AiError.QuotaOrBalanceExceeded -> PresentationAiError.QuotaOrBalanceExceeded(provider)
        is AiError.VisionNotSupported -> PresentationAiError.VisionNotSupported(
            provider = provider,
            modelId = modelId,
        )

        is AiError.NetworkUnavailable -> PresentationAiError.NetworkUnavailable
        is AiError.Timeout -> PresentationAiError.Timeout
        is AiError.ProviderServerError -> PresentationAiError.ProviderServerError(
            provider = provider,
            httpStatus = httpStatus,
        )

        is AiError.InvalidAiResponse -> PresentationAiError.InvalidAiResponse(reason)
        is AiError.RequestRejected -> PresentationAiError.InvalidAiResponse(reason)
        is BarcodeLookupError.ProductNotFound -> PresentationAiError.BarcodeNotFound(barcode)
        is BarcodeLookupError.InvalidBarcode -> PresentationAiError.InvalidBarcode(rawBarcode)
        is BarcodeLookupError.NetworkUnavailable -> PresentationAiError.NetworkUnavailable
        is BarcodeLookupError.Timeout -> PresentationAiError.Timeout
        is BarcodeLookupError.ServerError -> PresentationAiError.Unexpected(message)
        is BarcodeLookupError.MalformedResponse -> PresentationAiError.InvalidAiResponse(reason)
        is IllegalArgumentException -> PresentationAiError.ValidationError(message ?: "Invalid input")
        else -> PresentationAiError.Unexpected(message ?: "Unexpected error")
    }
