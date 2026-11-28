package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.util.network.UnresolvedAddressException
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException

internal object AiHttpErrorMapper {

    fun mapHttpError(
        provider: AiProviderType,
        modelId: String,
        statusCode: Int,
        responseBody: String,
    ): AiError =
        when (statusCode) {
            401, 403 -> AiError.InvalidApiKey(provider = provider, httpStatus = statusCode)
            402, 429 -> AiError.QuotaOrBalanceExceeded(provider = provider, httpStatus = statusCode)
            400 -> {
                if (looksLikeVisionUnsupported(responseBody)) {
                    AiError.VisionNotSupported(provider = provider, modelId = modelId)
                } else {
                    AiError.RequestRejected(
                        provider = provider,
                        httpStatus = statusCode,
                        reason = sanitizeBodySnippet(responseBody),
                    )
                }
            }

            // Includes standard 5xx and Anthropic 529 Overloaded
            in 500..599 -> AiError.ProviderServerError(provider = provider, httpStatus = statusCode)
            else -> AiError.RequestRejected(
                provider = provider,
                httpStatus = statusCode,
                reason = sanitizeBodySnippet(responseBody),
            )
        }

    fun mapException(
        provider: AiProviderType,
        throwable: Throwable,
    ): AiError {
        if (throwable is CancellationException) throw throwable
        if (throwable is AiError) return throwable

        return when (throwable) {
            is HttpRequestTimeoutException,
            is SocketTimeoutException,
            is ConnectTimeoutException,
            -> AiError.Timeout(provider = provider, cause = throwable)

            is UnresolvedAddressException,
            is IOException,
            -> AiError.NetworkUnavailable(provider = provider, cause = throwable)

            else -> {
                val name = throwable::class.simpleName.orEmpty()
                if (name.contains("Timeout", ignoreCase = true)) {
                    AiError.Timeout(provider = provider, cause = throwable)
                } else {
                    AiError.NetworkUnavailable(provider = provider, cause = throwable)
                }
            }
        }
    }

    private fun looksLikeVisionUnsupported(body: String): Boolean {
        val lower = body.lowercase()
        val mentionsMedia = lower.contains("image") ||
            lower.contains("vision") ||
            lower.contains("multimodal") ||
            lower.contains("image_url")
        val mentionsUnsupported = lower.contains("not support") ||
            lower.contains("unsupported") ||
            lower.contains("does not support") ||
            lower.contains("invalid content type") ||
            lower.contains("unknown variant")
        return mentionsMedia && mentionsUnsupported
    }

    private fun sanitizeBodySnippet(body: String): String {
        val compact = body.replace(Regex("\\s+"), " ").trim()
        return if (compact.length > MAX_REASON_LENGTH) {
            compact.take(MAX_REASON_LENGTH) + "..."
        } else {
            compact.ifEmpty { "Empty error body" }
        }
    }

    private const val MAX_REASON_LENGTH = 200
}
