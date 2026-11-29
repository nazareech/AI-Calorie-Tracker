package com.nazareech.nutrikey.shared.data.remote.nostr

import com.nazareech.nutrikey.shared.core.time.IdGenerator
import com.nazareech.nutrikey.shared.core.time.UuidIdGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout

/**
 * Multi-relay NIP-78 Nostr WebSocket client with per-relay timeouts and failure isolation:
 * - A slow, unreachable, or failing relay never cancels or blocks synchronization on healthy relays.
 * - Every incoming `EVENT` frame is strictly validated (NIP-01 SHA-256 ID + BIP-340 Schnorr signature)
 *   BEFORE being returned to callers or passed to decryption.
 * - Replaceable NIP-78 events (`kind: 30078`) with matching `(pubkey, d-tag)` are deduplicated to
 *   keep only the newest `created_at` event.
 */
class NostrSyncClient(
    private val transport: NostrRelayTransport,
    private val defaultRelays: List<String> = NostrDefaults.DEFAULT_RELAYS,
    private val relayTimeoutMillis: Long = NostrDefaults.DEFAULT_RELAY_TIMEOUT_MS,
    private val idGenerator: IdGenerator = UuidIdGenerator(),
) {

    suspend fun publishEvent(
        event: NostrEvent,
        relays: List<String> = defaultRelays,
    ): List<RelayPublishResult> = coroutineScope {
        val targetRelays = relays.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val encodedFrame = NostrEventSigner.encodeEventClientFrame(event)

        targetRelays.map { relayUrl ->
            async {
                publishToSingleRelay(
                    relayUrl = relayUrl,
                    eventId = event.id,
                    encodedFrame = encodedFrame,
                )
            }
        }.awaitAll()
    }

    suspend fun fetchVerifiedEvents(
        filter: NostrFilter,
        relays: List<String> = defaultRelays,
    ): NostrFetchResult = coroutineScope {
        val targetRelays = relays.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val subscriptionId = "nk-${idGenerator.nextId().take(12)}"
        val reqFrame = NostrEventSigner.encodeReqClientFrame(subscriptionId, filter)
        val closeFrame = NostrEventSigner.encodeCloseClientFrame(subscriptionId)

        val relayOutcomes = targetRelays.map { relayUrl ->
            async {
                fetchFromSingleRelay(
                    relayUrl = relayUrl,
                    subscriptionId = subscriptionId,
                    reqFrame = reqFrame,
                    closeFrame = closeFrame,
                )
            }
        }.awaitAll()

        val succeeded = mutableListOf<String>()
        val failed = mutableMapOf<String, String>()
        val bestByLogicalKey = linkedMapOf<String, NostrEvent>()

        for (outcome in relayOutcomes) {
            if (outcome.errorMessage != null) {
                failed[outcome.relayUrl] = outcome.errorMessage
            } else {
                succeeded += outcome.relayUrl
            }
            for (event in outcome.verifiedEvents) {
                val dTag = event.dTagValue()
                val logicalKey = if (event.kind == NostrDefaults.KIND_APP_SPECIFIC_DATA && dTag != null) {
                    "${event.pubkey.lowercase()}:$dTag"
                } else {
                    event.id.lowercase()
                }
                val existing = bestByLogicalKey[logicalKey]
                if (existing == null || event.createdAt > existing.createdAt) {
                    bestByLogicalKey[logicalKey] = event
                }
            }
        }

        NostrFetchResult(
            events = bestByLogicalKey.values.sortedByDescending { it.createdAt },
            succeededRelays = succeeded,
            failedRelays = failed,
        )
    }

    private suspend fun publishToSingleRelay(
        relayUrl: String,
        eventId: String,
        encodedFrame: String,
    ): RelayPublishResult {
        var session: NostrRelaySession? = null
        return try {
            withTimeout(relayTimeoutMillis) {
                val activeSession = transport.connect(relayUrl)
                session = activeSession
                activeSession.sendText(encodedFrame)

                var outcome: RelayPublishResult? = null
                while (outcome == null) {
                    val raw = activeSession.receiveTextOrNull()
                    if (raw == null) {
                        outcome = RelayPublishResult(
                            relayUrl = relayUrl,
                            accepted = false,
                            message = "Relay closed connection before OK acknowledgement",
                        )
                        break
                    }
                    when (val frame = NostrEventSigner.decodeRelayFrame(raw)) {
                        is RelayIncomingFrame.OkFrame -> {
                            if (frame.eventId.equals(eventId, ignoreCase = true)) {
                                outcome = RelayPublishResult(
                                    relayUrl = relayUrl,
                                    accepted = frame.accepted,
                                    message = frame.message.ifBlank { null },
                                )
                            }
                        }

                        is RelayIncomingFrame.NoticeFrame -> {
                            outcome = RelayPublishResult(
                                relayUrl = relayUrl,
                                accepted = false,
                                message = frame.message.ifBlank { "Relay notice received" },
                            )
                        }

                        else -> Unit
                    }
                }
                outcome ?: RelayPublishResult(
                    relayUrl = relayUrl,
                    accepted = false,
                    message = "Relay closed connection before OK acknowledgement",
                )
            }
        } catch (e: TimeoutCancellationException) {
            RelayPublishResult(
                relayUrl = relayUrl,
                accepted = false,
                message = "Relay timed out after ${relayTimeoutMillis}ms",
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            RelayPublishResult(
                relayUrl = relayUrl,
                accepted = false,
                message = t.message ?: "Relay publish failed",
            )
        } finally {
            session?.close()
        }
    }

    private data class SingleRelayFetchOutcome(
        val relayUrl: String,
        val verifiedEvents: List<NostrEvent>,
        val errorMessage: String?,
    )

    private suspend fun fetchFromSingleRelay(
        relayUrl: String,
        subscriptionId: String,
        reqFrame: String,
        closeFrame: String,
    ): SingleRelayFetchOutcome {
        var session: NostrRelaySession? = null
        val collected = mutableListOf<NostrEvent>()
        return try {
            withTimeout(relayTimeoutMillis) {
                val activeSession = transport.connect(relayUrl)
                session = activeSession
                activeSession.sendText(reqFrame)

                while (true) {
                    val raw = activeSession.receiveTextOrNull() ?: break
                    when (val frame = NostrEventSigner.decodeRelayFrame(raw)) {
                        is RelayIncomingFrame.EventFrame -> {
                            if (frame.subscriptionId == subscriptionId &&
                                NostrEventSigner.verifyEvent(frame.event)
                            ) {
                                collected += frame.event
                            }
                        }

                        is RelayIncomingFrame.EoseFrame -> {
                            if (frame.subscriptionId == subscriptionId) {
                                break
                            }
                        }

                        else -> Unit
                    }
                }

                runCatching { activeSession.sendText(closeFrame) }
            }
            SingleRelayFetchOutcome(
                relayUrl = relayUrl,
                verifiedEvents = collected,
                errorMessage = null,
            )
        } catch (e: TimeoutCancellationException) {
            SingleRelayFetchOutcome(
                relayUrl = relayUrl,
                verifiedEvents = collected,
                errorMessage = "Relay timed out after ${relayTimeoutMillis}ms",
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            SingleRelayFetchOutcome(
                relayUrl = relayUrl,
                verifiedEvents = collected,
                errorMessage = t.message ?: "Relay fetch failed",
            )
        } finally {
            session?.close()
        }
    }
}
