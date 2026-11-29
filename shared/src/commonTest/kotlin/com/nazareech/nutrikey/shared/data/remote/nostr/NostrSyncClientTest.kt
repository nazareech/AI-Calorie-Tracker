package com.nazareech.nutrikey.shared.data.remote.nostr

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.crypto.HexCodec
import com.nazareech.nutrikey.shared.core.crypto.Secp256k1
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NostrSyncClientTest {

    private class FakeRelaySession(
        private val onClientFrame: suspend (String, MutableList<String>) -> Unit,
    ) : NostrRelaySession {
        val sentFrames = mutableListOf<String>()
        private val incomingQueue = ArrayDeque<String>()
        var closed = false

        override suspend fun sendText(frame: String) {
            sentFrames += frame
            val responses = mutableListOf<String>()
            onClientFrame(frame, responses)
            incomingQueue.addAll(responses)
        }

        override suspend fun receiveTextOrNull(): String? =
            incomingQueue.removeFirstOrNull()

        override suspend fun close() {
            closed = true
        }
    }

    @Test
    fun nostrEventSignerEncodesDecodesFramesAndRejectsForgedSignature() {
        val privHex = HexCodec.encode(Secp256k1.generatePrivateKey())
        val recipientPub = HexCodec.encode(Secp256k1.derivePublicKeyXOnly(Secp256k1.generatePrivateKey()))

        val event = NostrEventSigner.createSignedEvent(
            privateKeyHex = privHex,
            kind = NostrDefaults.KIND_APP_SPECIFIC_DATA,
            tags = NostrEventSigner.buildProgressTags("2026-11-29", recipientPub),
            content = "v1:encryptedPayloadBase64",
            createdAtEpochSeconds = 1_795_950_000L,
        )

        assertTrue(NostrEventSigner.verifyEvent(event))
        assertEquals("nutrikey:v1:2026-11-29:${recipientPub.take(16)}", event.dTagValue())
        assertEquals(listOf(recipientPub), event.recipientPubkeys())

        // Tampered content or signature must fail verification
        assertFalse(NostrEventSigner.verifyEvent(event.copy(content = "v1:tampered")))
        assertFalse(NostrEventSigner.verifyEvent(event.copy(sig = "00".repeat(64))))

        // Frame codec round-trips
        val eventClientFrame = NostrEventSigner.encodeEventClientFrame(event)
        assertTrue(eventClientFrame.startsWith("""["EVENT",""".dropLast(1)))

        val reqFrame = NostrEventSigner.encodeReqClientFrame(
            subscriptionId = "sub-1",
            filter = NostrFilter(
                kinds = listOf(NostrDefaults.KIND_APP_SPECIFIC_DATA),
                authors = listOf(event.pubkey),
                recipientPubkeys = listOf(recipientPub),
                sinceEpochSeconds = 1_795_900_000L,
            ),
        )
        assertTrue(reqFrame.contains(""""REQ","sub-1""""))
        assertTrue(reqFrame.contains(""""#p":["$recipientPub"]"""))

        val okFrame = assertIs<RelayIncomingFrame.OkFrame>(
            NostrEventSigner.decodeRelayFrame("""["OK","${event.id}",true,""]"""),
        )
        assertEquals(event.id, okFrame.eventId)
        assertTrue(okFrame.accepted)

        val eoseFrame = assertIs<RelayIncomingFrame.EoseFrame>(
            NostrEventSigner.decodeRelayFrame("""["EOSE","sub-1"]"""),
        )
        assertEquals("sub-1", eoseFrame.subscriptionId)
    }

    @Test
    fun nostrSyncClientIsolatesRelayFailuresVerifiesSignaturesAndKeepsNewestReplaceableEvent() = runTest {
        val alicePriv = HexCodec.encode(Secp256k1.generatePrivateKey())
        val bobPub = HexCodec.encode(Secp256k1.derivePublicKeyXOnly(Secp256k1.generatePrivateKey()))
        val tags = NostrEventSigner.buildProgressTags("2026-11-29", bobPub)

        val olderEvent = NostrEventSigner.createSignedEvent(
            privateKeyHex = alicePriv,
            kind = NostrDefaults.KIND_APP_SPECIFIC_DATA,
            tags = tags,
            content = "v1:olderCiphertext",
            createdAtEpochSeconds = 1_795_940_000L,
        )
        val newerEvent = NostrEventSigner.createSignedEvent(
            privateKeyHex = alicePriv,
            kind = NostrDefaults.KIND_APP_SPECIFIC_DATA,
            tags = tags,
            content = "v1:newerCiphertext",
            createdAtEpochSeconds = 1_795_950_000L,
        )
        val forgedEvent = newerEvent.copy(
            content = "v1:forgedPayload",
            createdAt = 1_795_960_000L,
        )

        val transport = object : NostrRelayTransport {
            override suspend fun connect(relayUrl: String): NostrRelaySession = when (relayUrl) {
                "wss://failing.relay" -> throw IllegalStateException("Connection refused")
                "wss://slow.relay" -> object : NostrRelaySession {
                    override suspend fun sendText(frame: String) = Unit
                    override suspend fun receiveTextOrNull(): String? {
                        delay(5_000L)
                        return null
                    }
                    override suspend fun close() = Unit
                }

                "wss://healthy.relay" -> FakeRelaySession { frame, out ->
                    when {
                        frame.startsWith("""["EVENT"""") -> {
                            out += """["OK","${newerEvent.id}",true,"accepted"]"""
                        }

                        frame.startsWith("""["REQ"""") -> {
                            val subId = NutriKeyJson.parseToJsonElement(frame).jsonArray[1].jsonPrimitive.content
                            val olderJson = NutriKeyJson.encodeToString(olderEvent)
                            val newerJson = NutriKeyJson.encodeToString(newerEvent)
                            val forgedJson = NutriKeyJson.encodeToString(forgedEvent)
                            out += """["EVENT","$subId",$olderJson]"""
                            out += """["EVENT","$subId",$forgedJson]"""
                            out += """["EVENT","$subId",$newerJson]"""
                            out += """["EOSE","$subId"]"""
                        }
                    }
                }

                else -> throw IllegalArgumentException("Unexpected relay $relayUrl")
            }
        }

        val relays = listOf("wss://failing.relay", "wss://slow.relay", "wss://healthy.relay")
        val client = NostrSyncClient(
            transport = transport,
            defaultRelays = relays,
            relayTimeoutMillis = 250L,
        )

        // Publish: healthy relay succeeds despite failing + slow relays
        val publishResults = client.publishEvent(newerEvent)
        assertEquals(3, publishResults.size)
        assertEquals(1, publishResults.count { it.accepted })
        assertTrue(publishResults.first { it.relayUrl == "wss://healthy.relay" }.accepted)
        assertFalse(publishResults.first { it.relayUrl == "wss://failing.relay" }.accepted)
        assertFalse(publishResults.first { it.relayUrl == "wss://slow.relay" }.accepted)

        // Fetch: forged event rejected, older replaced by newer, failed relays reported cleanly
        val fetched = client.fetchVerifiedEvents(
            filter = NostrFilter(
                kinds = listOf(NostrDefaults.KIND_APP_SPECIFIC_DATA),
                authors = listOf(newerEvent.pubkey),
                recipientPubkeys = listOf(bobPub),
            ),
        )
        assertEquals(listOf("wss://healthy.relay"), fetched.succeededRelays)
        assertEquals(2, fetched.failedRelays.size)
        assertEquals(1, fetched.events.size)
        assertEquals(newerEvent.id, fetched.events.single().id)
        assertEquals("v1:newerCiphertext", fetched.events.single().content)
    }
}
