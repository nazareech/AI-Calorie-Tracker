package com.nazareech.nutrikey.shared.data.remote.ai

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.URLParserException
import io.ktor.util.network.UnresolvedAddressException
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal object AiHttpErrorMapper {

    fun mapHttpError(
        provider: AiProviderType,
        modelId: String,
        statusCode: Int,
        responseBody: String,
    ): AiError {
        val readableDetail = extractReadableErrorMessage(responseBody)
        return when (statusCode) {
            401, 403 -> AiError.InvalidApiKey(provider = provider, httpStatus = statusCode)
            402, 429 -> AiError.QuotaOrBalanceExceeded(provider = provider, httpStatus = statusCode)
            400 -> {
                if (looksLikeVisionUnsupported(responseBody)) {
                    AiError.VisionNotSupported(provider = provider, modelId = modelId)
                } else {
                    AiError.RequestRejected(
                        provider = provider,
                        httpStatus = statusCode,
                        reason = readableDetail.ifEmpty {
                            "Invalid request for model '$modelId' (HTTP 400). Check Model ID and Base URL."
                        },
                    )
                }
            }

            404 -> AiError.RequestRejected(
                provider = provider,
                httpStatus = statusCode,
                reason = buildNotFoundMessage(modelId = modelId, parsedDetail = readableDetail),
            )

            // Includes standard 5xx (500/502/503/504) and Anthropic 529 Overloaded
            in 500..599 -> AiError.ProviderServerError(
                provider = provider,
                httpStatus = statusCode,
                reason = readableDetail.ifEmpty { null },
            )

            else -> AiError.RequestRejected(
                provider = provider,
                httpStatus = statusCode,
                reason = readableDetail.ifEmpty { "Request rejected by provider (HTTP $statusCode)" },
            )
        }
    }

    fun mapException(
        provider: AiProviderType,
        throwable: Throwable,
    ): AiError {
        if (throwable is CancellationException) throw throwable
        if (throwable is AiError) return throwable

        val causeChain = generateSequence(throwable) { it.cause }.take(MAX_CAUSE_DEPTH).toList()

        // Check timeout FIRST: SocketTimeoutException and OkHttp InterruptedIOException("timeout")
        // are subclasses of IOException on JVM/Android and must never be misclassified as offline.
        if (causeChain.any(::isTimeoutThrowable)) {
            return AiError.Timeout(provider = provider, cause = throwable)
        }

        // Check local input / URL / header validation failures (e.g. OkHttp IllegalArgumentException
        // on malformed headers or Ktor URLParserException on bad Base URL / Model ID).
        val validationCause = causeChain.firstOrNull(::isInputOrUrlValidationThrowable)
        if (validationCause != null) {
            return AiError.RequestRejected(
                provider = provider,
                httpStatus = 0,
                reason = sanitizeValidationExceptionMessage(validationCause),
            )
        }

        if (causeChain.any(::isNetworkThrowable)) {
            return AiError.NetworkUnavailable(provider = provider, cause = throwable)
        }

        return AiError.RequestRejected(
            provider = provider,
            httpStatus = 0,
            reason = sanitizeValidationExceptionMessage(throwable),
        )
    }

    internal fun extractReadableErrorMessage(responseBody: String): String {
        val trimmed = responseBody.trim()
        if (trimmed.isEmpty()) return ""

        val extractedFromJson = runCatching {
            val root = NutriKeyJson.parseToJsonElement(trimmed)
            extractMessageFromJsonElement(root)
        }.getOrNull()

        if (!extractedFromJson.isNullOrBlank()) {
            return compactSnippet(extractedFromJson)
        }

        // Never surface raw JSON blobs directly to users when no message key could be extracted.
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return ""
        }
        return compactSnippet(trimmed)
    }

    private fun extractMessageFromJsonElement(element: JsonElement): String? =
        when (element) {
            is JsonObject -> {
                val errorNode = element["error"]
                val fromErrorNode = when (errorNode) {
                    is JsonObject -> {
                        errorNode.stringField("message")
                            ?: errorNode.stringField("detail")
                            ?: errorNode.stringField("status")
                            ?: errorNode.stringField("type")
                    }

                    is JsonPrimitive -> errorNode.contentOrNull?.takeIf { it.isNotBlank() }
                    else -> null
                }
                fromErrorNode
                    ?: element.stringField("message")
                    ?: element.stringField("detail")
                    ?: element.stringField("error_description")
            }

            is JsonArray -> element.firstOrNull()?.let(::extractMessageFromJsonElement)
            else -> null
        }

    private fun JsonObject.stringField(key: String): String? =
        (this[key] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun buildNotFoundMessage(
        modelId: String,
        parsedDetail: String,
    ): String {
        val baseHint = "Model '$modelId' or endpoint was not found (HTTP 404). Check Model ID and Base URL."
        return if (parsedDetail.isEmpty()) {
            baseHint
        } else {
            "$baseHint $parsedDetail"
        }
    }

    private fun isTimeoutThrowable(t: Throwable): Boolean {
        if (t is HttpRequestTimeoutException ||
            t is SocketTimeoutException ||
            t is ConnectTimeoutException
        ) {
            return true
        }
        val name = t::class.simpleName.orEmpty()
        if (name.contains("Timeout", ignoreCase = true)) {
            return true
        }
        if (name.equals("InterruptedIOException", ignoreCase = true)) {
            val msg = t.message.orEmpty()
            if (msg.contains("timeout", ignoreCase = true) || msg.contains("timed out", ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    private fun isInputOrUrlValidationThrowable(t: Throwable): Boolean {
        if (t is IllegalArgumentException || t is URLParserException) {
            return true
        }
        val name = t::class.simpleName.orEmpty()
        return name.contains("URLParser", ignoreCase = true) ||
            name.contains("MalformedURL", ignoreCase = true) ||
            name.contains("URISyntax", ignoreCase = true) ||
            name.contains("InvalidHeader", ignoreCase = true)
    }

    private fun isNetworkThrowable(t: Throwable): Boolean {
        if (t is UnresolvedAddressException || t is IOException) {
            return true
        }
        val name = t::class.simpleName.orEmpty()
        return name.contains("UnknownHost", ignoreCase = true) ||
            name.contains("ConnectException", ignoreCase = true) ||
            name.contains("Socket", ignoreCase = true) ||
            name.contains("SSL", ignoreCase = true) ||
            name.contains("Handshake", ignoreCase = true) ||
            name.contains("EOFException", ignoreCase = true) ||
            name.contains("DarwinHttpRequestException", ignoreCase = true)
    }

    private fun sanitizeValidationExceptionMessage(t: Throwable): String {
        val raw = t.message.orEmpty()
        val lower = raw.lowercase()
        val mentionsSensitiveHeader = lower.contains("x-goog-api-key") ||
            lower.contains("x-api-key") ||
            lower.contains("authorization") ||
            lower.contains("unexpected char") ||
            lower.contains("header")
        if (mentionsSensitiveHeader) {
            return "Invalid API key, Model ID, or Base URL format. Remove spaces or line breaks and try again."
        }
        val mentionsUrl = t is URLParserException ||
            lower.contains("url") ||
            lower.contains("scheme") ||
            lower.contains("host")
        if (mentionsUrl) {
            return "Invalid Base URL or Model ID format. Check your provider settings and try again."
        }
        return compactSnippet(raw).ifEmpty {
            "Invalid provider request configuration. Check API key, Model ID, and Base URL."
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

    private fun compactSnippet(text: String): String {
        val compact = text.replace(Regex("\\s+"), " ").trim()
        return if (compact.length > MAX_REASON_LENGTH) {
            compact.take(MAX_REASON_LENGTH) + "..."
        } else {
            compact
        }
    }

    private const val MAX_REASON_LENGTH = 240
    private const val MAX_CAUSE_DEPTH = 8
}
