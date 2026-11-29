package com.nazareech.nutrikey.shared.data.remote.nostr

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText

/**
 * Minimal WebSocket session abstraction so [NostrSyncClient] works identically over real Ktor
 * WebSockets in production and deterministic in-memory relays in `commonTest`.
 */
interface NostrRelaySession {
    suspend fun sendText(frame: String)
    suspend fun receiveTextOrNull(): String?
    suspend fun close()
}

interface NostrRelayTransport {
    suspend fun connect(relayUrl: String): NostrRelaySession
}

internal class KtorNostrRelayTransport(
    private val httpClient: HttpClient,
) : NostrRelayTransport {

    override suspend fun connect(relayUrl: String): NostrRelaySession {
        val session: WebSocketSession = httpClient.webSocketSession(urlString = relayUrl)
        return KtorNostrRelaySession(session)
    }

    private class KtorNostrRelaySession(
        private val delegate: WebSocketSession,
    ) : NostrRelaySession {

        override suspend fun sendText(frame: String) {
            delegate.send(Frame.Text(frame))
        }

        override suspend fun receiveTextOrNull(): String? {
            while (true) {
                val frame = delegate.incoming.receiveCatching().getOrNull() ?: return null
                if (frame is Frame.Text) {
                    return frame.readText()
                }
            }
        }

        override suspend fun close() {
            runCatching { delegate.close() }
        }
    }
}
