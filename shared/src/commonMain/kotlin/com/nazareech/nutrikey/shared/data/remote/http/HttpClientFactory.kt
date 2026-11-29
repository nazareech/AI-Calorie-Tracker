package com.nazareech.nutrikey.shared.data.remote.http

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.EMPTY
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json

internal expect fun createPlatformHttpEngine(): HttpClientEngine

internal object HttpClientFactory {
    const val CONNECT_TIMEOUT_MS = 15_000L
    const val SOCKET_TIMEOUT_MS = 90_000L
    const val REQUEST_TIMEOUT_MS = 90_000L

    val SENSITIVE_HEADERS: Set<String> = setOf(
        HttpHeaders.Authorization,
        "x-api-key",
        "x-goog-api-key",
    )

    fun createAiHttpClient(
        engine: HttpClientEngine = createPlatformHttpEngine(),
        logger: Logger = Logger.EMPTY,
        logLevel: LogLevel = LogLevel.HEADERS,
    ): HttpClient = HttpClient(engine) {
        expectSuccess = false

        install(ContentNegotiation) {
            json(NutriKeyJson)
        }

        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT_MS
            socketTimeoutMillis = SOCKET_TIMEOUT_MS
            requestTimeoutMillis = REQUEST_TIMEOUT_MS
        }

        install(Logging) {
            this.logger = SecretRedactingKtorLogger(logger)
            this.level = logLevel
            sanitizeHeader { header ->
                SENSITIVE_HEADERS.any { sensitive -> sensitive.equals(header, ignoreCase = true) }
            }
        }
    }

    fun createNostrWebSocketClient(
        engine: HttpClientEngine = createPlatformHttpEngine(),
    ): HttpClient = HttpClient(engine) {
        install(WebSockets) {
            pingIntervalMillis = 15_000L
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 8_000L
            socketTimeoutMillis = 12_000L
            requestTimeoutMillis = 12_000L
        }
    }
}

internal class SecretRedactingKtorLogger(
    private val delegate: Logger,
) : Logger {
    override fun log(message: String) {
        delegate.log(redactSensitiveTokens(message))
    }

    companion object {
        private val QUERY_KEY_REGEX = Regex(
            pattern = """([?&]key=)([^&\s]+)""",
            option = RegexOption.IGNORE_CASE,
        )

        fun redactSensitiveTokens(message: String): String =
            QUERY_KEY_REGEX.replace(message, "$1[REDACTED]")
    }
}
