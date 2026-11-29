package com.nazareech.nutrikey.shared.data.remote.nostr

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import com.nazareech.nutrikey.shared.core.crypto.HexCodec
import com.nazareech.nutrikey.shared.core.crypto.PlatformCrypto
import com.nazareech.nutrikey.shared.core.crypto.Secp256k1
import com.nazareech.nutrikey.shared.core.crypto.Sha256
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * NIP-01 / NIP-78 event builder, BIP-340 Schnorr signer & verifier, and WebSocket JSON frame codec.
 */
object NostrEventSigner {

    private val compactJson: Json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        encodeDefaults = true
        explicitNulls = false
    }

    fun buildNutriKeyDTag(
        date: String,
        recipientPublicKeyHex: String,
    ): String {
        val prefix = recipientPublicKeyHex.trim().lowercase().take(16)
        return "nutrikey:v1:${date.trim()}:$prefix"
    }

    fun buildProgressTags(
        date: String,
        recipientPublicKeyHex: String,
    ): List<List<String>> {
        val normalizedRecipient = recipientPublicKeyHex.trim().lowercase()
        return listOf(
            listOf("d", buildNutriKeyDTag(date, normalizedRecipient)),
            listOf("p", normalizedRecipient),
        )
    }

    /**
     * Computes NIP-01 canonical event ID: `SHA256([0, pubkey, created_at, kind, tags, content])`.
     */
    fun computeEventIdHex(
        pubkeyHex: String,
        createdAt: Long,
        kind: Int,
        tags: List<List<String>>,
        content: String,
    ): String {
        val canonicalArray = buildJsonArray {
            add(JsonPrimitive(0))
            add(JsonPrimitive(pubkeyHex.lowercase()))
            add(JsonPrimitive(createdAt))
            add(JsonPrimitive(kind))
            add(
                buildJsonArray {
                    for (tag in tags) {
                        add(
                            buildJsonArray {
                                for (element in tag) {
                                    add(JsonPrimitive(element))
                                }
                            },
                        )
                    }
                },
            )
            add(JsonPrimitive(content))
        }
        val serialized = compactJson.encodeToString(JsonArray.serializer(), canonicalArray)
        return HexCodec.encode(Sha256.hash(serialized.encodeToByteArray()))
    }

    fun createSignedEvent(
        privateKeyHex: String,
        kind: Int,
        tags: List<List<String>>,
        content: String,
        createdAtEpochSeconds: Long,
        auxRand32: ByteArray = PlatformCrypto.secureRandomBytes(32),
    ): NostrEvent {
        val privBytes = HexCodec.decode(privateKeyHex)
        val pubkeyHex = HexCodec.encode(Secp256k1.derivePublicKeyXOnly(privBytes))
        val idHex = computeEventIdHex(
            pubkeyHex = pubkeyHex,
            createdAt = createdAtEpochSeconds,
            kind = kind,
            tags = tags,
            content = content,
        )
        val sigBytes = Secp256k1.signBip340(
            msg32 = HexCodec.decode(idHex),
            privKey32 = privBytes,
            auxRand32 = auxRand32,
        )
        return NostrEvent(
            id = idHex,
            pubkey = pubkeyHex,
            createdAt = createdAtEpochSeconds,
            kind = kind,
            tags = tags,
            content = content,
            sig = HexCodec.encode(sigBytes),
        )
    }

    /**
     * Verifies both NIP-01 event ID hash integrity and BIP-340 Schnorr signature validity.
     */
    fun verifyEvent(event: NostrEvent): Boolean {
        if (!HexCodec.isValidHex(event.id, 32) ||
            !HexCodec.isValidHex(event.pubkey, Secp256k1.PUBLIC_KEY_X_ONLY_SIZE) ||
            !HexCodec.isValidHex(event.sig, Secp256k1.SIGNATURE_SIZE)
        ) {
            return false
        }
        val expectedId = computeEventIdHex(
            pubkeyHex = event.pubkey,
            createdAt = event.createdAt,
            kind = event.kind,
            tags = event.tags,
            content = event.content,
        )
        if (!expectedId.equals(event.id, ignoreCase = true)) {
            return false
        }
        return runCatching {
            Secp256k1.verifyBip340(
                msg32 = HexCodec.decode(expectedId),
                pubKeyXOnly32 = HexCodec.decode(event.pubkey),
                sig64 = HexCodec.decode(event.sig),
            )
        }.getOrDefault(false)
    }

    fun encodeEventClientFrame(event: NostrEvent): String {
        val frame = buildJsonArray {
            add(JsonPrimitive("EVENT"))
            add(compactJson.encodeToJsonElement(event))
        }
        return compactJson.encodeToString(JsonArray.serializer(), frame)
    }

    fun encodeReqClientFrame(
        subscriptionId: String,
        filter: NostrFilter,
    ): String {
        val filterObj = buildJsonObject {
            if (filter.kinds.isNotEmpty()) {
                put(
                    "kinds",
                    buildJsonArray { filter.kinds.forEach { add(JsonPrimitive(it)) } },
                )
            }
            filter.authors?.takeIf { it.isNotEmpty() }?.let { authors ->
                put(
                    "authors",
                    buildJsonArray { authors.forEach { add(JsonPrimitive(it.lowercase())) } },
                )
            }
            filter.recipientPubkeys?.takeIf { it.isNotEmpty() }?.let { recipients ->
                put(
                    "#p",
                    buildJsonArray { recipients.forEach { add(JsonPrimitive(it.lowercase())) } },
                )
            }
            filter.dTags?.takeIf { it.isNotEmpty() }?.let { dTags ->
                put(
                    "#d",
                    buildJsonArray { dTags.forEach { add(JsonPrimitive(it)) } },
                )
            }
            filter.sinceEpochSeconds?.let { since ->
                put("since", since)
            }
            filter.limit?.let { limit ->
                put("limit", limit)
            }
        }
        val frame = buildJsonArray {
            add(JsonPrimitive("REQ"))
            add(JsonPrimitive(subscriptionId))
            add(filterObj)
        }
        return compactJson.encodeToString(JsonArray.serializer(), frame)
    }

    fun encodeCloseClientFrame(subscriptionId: String): String {
        val frame = buildJsonArray {
            add(JsonPrimitive("CLOSE"))
            add(JsonPrimitive(subscriptionId))
        }
        return compactJson.encodeToString(JsonArray.serializer(), frame)
    }

    fun decodeRelayFrame(
        rawText: String,
        json: Json = NutriKeyJson,
    ): RelayIncomingFrame {
        val array = runCatching { json.parseToJsonElement(rawText).jsonArray }.getOrNull()
            ?: return RelayIncomingFrame.UnknownFrame(rawText)
        if (array.isEmpty()) return RelayIncomingFrame.UnknownFrame(rawText)

        val messageType = array[0].jsonPrimitive.contentOrNull ?: return RelayIncomingFrame.UnknownFrame(rawText)
        return when (messageType) {
            "EVENT" -> {
                if (array.size < 3) return RelayIncomingFrame.UnknownFrame(rawText)
                val subId = array[1].jsonPrimitive.contentOrNull ?: return RelayIncomingFrame.UnknownFrame(rawText)
                val event = runCatching { json.decodeFromJsonElement<NostrEvent>(array[2]) }.getOrNull()
                    ?: return RelayIncomingFrame.UnknownFrame(rawText)
                RelayIncomingFrame.EventFrame(subscriptionId = subId, event = event)
            }

            "OK" -> {
                if (array.size < 3) return RelayIncomingFrame.UnknownFrame(rawText)
                val eventId = array[1].jsonPrimitive.contentOrNull ?: return RelayIncomingFrame.UnknownFrame(rawText)
                val accepted = array[2].jsonPrimitive.booleanOrNull ?: false
                val msg = if (array.size >= 4) array[3].jsonPrimitive.contentOrNull.orEmpty() else ""
                RelayIncomingFrame.OkFrame(eventId = eventId, accepted = accepted, message = msg)
            }

            "EOSE" -> {
                if (array.size < 2) return RelayIncomingFrame.UnknownFrame(rawText)
                val subId = array[1].jsonPrimitive.contentOrNull ?: return RelayIncomingFrame.UnknownFrame(rawText)
                RelayIncomingFrame.EoseFrame(subscriptionId = subId)
            }

            "NOTICE" -> {
                val msg = if (array.size >= 2) array[1].jsonPrimitive.contentOrNull.orEmpty() else ""
                RelayIncomingFrame.NoticeFrame(message = msg)
            }

            else -> RelayIncomingFrame.UnknownFrame(rawText)
        }
    }
}
