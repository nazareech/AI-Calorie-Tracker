package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.domain.model.AiProviderType

/**
 * Typed AI error hierarchy returned via [Result.failure] from all [AiProvider] adapters.
 * Raw API keys or authorization headers must never be passed into error messages.
 */
sealed class AiError(
    val provider: AiProviderType,
    override val message: String,
    override val cause: Throwable? = null,
) : Exception(message, cause) {

    class MissingApiKey(
        provider: AiProviderType,
    ) : AiError(
        provider = provider,
        message = "API key is missing for provider=$provider",
    )

    class InvalidApiKey(
        provider: AiProviderType,
        val httpStatus: Int? = null,
    ) : AiError(
        provider = provider,
        message = "Invalid or unauthorized API key for provider=$provider (httpStatus=${httpStatus ?: "unknown"})",
    )

    class QuotaOrBalanceExceeded(
        provider: AiProviderType,
        val httpStatus: Int? = null,
    ) : AiError(
        provider = provider,
        message = "Quota or balance exceeded for provider=$provider (httpStatus=${httpStatus ?: "unknown"})",
    )

    class VisionNotSupported(
        provider: AiProviderType,
        val modelId: String,
    ) : AiError(
        provider = provider,
        message = "Model '$modelId' on provider=$provider does not support image analysis",
    )

    class NetworkUnavailable(
        provider: AiProviderType,
        cause: Throwable? = null,
    ) : AiError(
        provider = provider,
        message = "Network unavailable while calling provider=$provider",
        cause = cause,
    )

    class Timeout(
        provider: AiProviderType,
        cause: Throwable? = null,
    ) : AiError(
        provider = provider,
        message = "Request timed out while calling provider=$provider",
        cause = cause,
    )

    class InvalidAiResponse(
        provider: AiProviderType,
        val reason: String,
        cause: Throwable? = null,
    ) : AiError(
        provider = provider,
        message = "Invalid AI response from provider=$provider: $reason",
        cause = cause,
    )

    class ProviderServerError(
        provider: AiProviderType,
        val httpStatus: Int,
        val reason: String? = null,
    ) : AiError(
        provider = provider,
        message = buildString {
            append("Provider server error from provider=$provider (httpStatus=$httpStatus)")
            if (!reason.isNullOrBlank()) {
                append(": ")
                append(reason)
            }
        },
    )

    class RequestRejected(
        provider: AiProviderType,
        val httpStatus: Int,
        val reason: String,
    ) : AiError(
        provider = provider,
        message = "Request rejected by provider=$provider (httpStatus=$httpStatus): $reason",
    )

    final override fun toString(): String = "${this::class.simpleName}($message)"
}
