package com.nazareech.nutrikey.shared.core.crypto

import com.nazareech.nutrikey.shared.core.NutriKeyJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Privacy-preserving aggregated daily progress payload shared between friends over Nostr relays.
 *
 * Security & privacy invariant (AGENTS.md Section 2, FR-7):
 * Contains ONLY aggregated daily progress metrics — NEVER meal photos, dish names,
 * chat history, notes, or exact body weight in kg.
 */
@Serializable
data class FriendDailyProgressPayload(
    val v: Int = CURRENT_PAYLOAD_VERSION,
    val date: String,
    val caloriesPercent: Double,
    val proteinPercent: Double,
    val waterPercent: Double,
    val steps: Int,
    val goalAchieved: Boolean,
    val caloriesConsumed: Int? = null,
    val calorieTarget: Int? = null,
    val streakDays: Int = 0,
    val updatedAtEpochMillis: Long,
) {
    companion object {
        const val CURRENT_PAYLOAD_VERSION: Int = 1
    }
}

/**
 * End-to-end encryption for friend daily progress payloads:
 * `ECDH(myPrivKey, friendPubKey)` -> `HKDF-SHA256` -> `AES-256-GCM` with random 12-byte nonce
 * and pair-bound AAD (`min(pubA, pubB):max(pubA, pubB)`).
 */
@OptIn(ExperimentalEncodingApi::class)
class FriendPayloadCrypto(
    private val json: Json = NutriKeyJson,
    private val randomBytesProvider: (Int) -> ByteArray = PlatformCrypto::secureRandomBytes,
) {

    fun deriveSharedAesKey(
        myPrivateKey32: ByteArray,
        peerPublicKeyXOnly32: ByteArray,
    ): ByteArray {
        val sharedX = Secp256k1.computeEcdhSharedSecret(myPrivateKey32, peerPublicKeyXOnly32)
        return Sha256.hkdfSha256(
            ikm = sharedX,
            salt = HKDF_SALT,
            info = HKDF_INFO,
            outputLength = PureKotlinAes256Gcm.KEY_SIZE_BYTES,
        )
    }

    fun encrypt(
        payload: FriendDailyProgressPayload,
        senderPrivateKeyHex: String,
        recipientPublicKeyHex: String,
        nonce12: ByteArray = randomBytesProvider(PureKotlinAes256Gcm.NONCE_SIZE_BYTES),
    ): Result<String> = runCatching {
        require(nonce12.size == PureKotlinAes256Gcm.NONCE_SIZE_BYTES) {
            "AES-GCM nonce must be ${PureKotlinAes256Gcm.NONCE_SIZE_BYTES} bytes"
        }
        val senderPrivBytes = HexCodec.decode(senderPrivateKeyHex)
        val senderPubHex = HexCodec.encode(Secp256k1.derivePublicKeyXOnly(senderPrivBytes))
        val recipientPubNormalized = recipientPublicKeyHex.trim().lowercase()
        val recipientPubBytes = HexCodec.decode(recipientPubNormalized)

        val aesKey = deriveSharedAesKey(senderPrivBytes, recipientPubBytes)
        val aad = buildPairAad(senderPubHex, recipientPubNormalized)
        val plaintext = json.encodeToString(payload).encodeToByteArray()

        val ciphertextWithTag = PlatformCrypto.aesGcmEncrypt(
            key32 = aesKey,
            nonce12 = nonce12,
            plaintext = plaintext,
            aad = aad,
        )

        val wireBytes = ByteArray(nonce12.size + ciphertextWithTag.size)
        nonce12.copyInto(wireBytes, destinationOffset = 0)
        ciphertextWithTag.copyInto(wireBytes, destinationOffset = nonce12.size)

        "$ENVELOPE_PREFIX${Base64.encode(wireBytes)}"
    }

    fun decrypt(
        ciphertextEnvelope: String,
        recipientPrivateKeyHex: String,
        senderPublicKeyHex: String,
    ): Result<FriendDailyProgressPayload> = runCatching {
        val trimmed = ciphertextEnvelope.trim()
        require(trimmed.startsWith(ENVELOPE_PREFIX)) {
            "Unsupported ciphertext envelope version"
        }
        val wireBytes = Base64.decode(trimmed.removePrefix(ENVELOPE_PREFIX))
        val minSize = PureKotlinAes256Gcm.NONCE_SIZE_BYTES + PureKotlinAes256Gcm.TAG_SIZE_BYTES
        require(wireBytes.size >= minSize) { "Ciphertext envelope truncated" }

        val nonce12 = wireBytes.copyOfRange(0, PureKotlinAes256Gcm.NONCE_SIZE_BYTES)
        val ciphertextWithTag = wireBytes.copyOfRange(PureKotlinAes256Gcm.NONCE_SIZE_BYTES, wireBytes.size)

        val recipientPrivBytes = HexCodec.decode(recipientPrivateKeyHex)
        val recipientPubHex = HexCodec.encode(Secp256k1.derivePublicKeyXOnly(recipientPrivBytes))
        val senderPubNormalized = senderPublicKeyHex.trim().lowercase()
        val senderPubBytes = HexCodec.decode(senderPubNormalized)

        val aesKey = deriveSharedAesKey(recipientPrivBytes, senderPubBytes)
        val aad = buildPairAad(senderPubNormalized, recipientPubHex)

        val plaintextBytes = PlatformCrypto.aesGcmDecrypt(
            key32 = aesKey,
            nonce12 = nonce12,
            ciphertextWithTag = ciphertextWithTag,
            aad = aad,
        )
        json.decodeFromString<FriendDailyProgressPayload>(plaintextBytes.decodeToString())
    }

    private fun buildPairAad(pubKeyHexA: String, pubKeyHexB: String): ByteArray {
        val a = pubKeyHexA.lowercase()
        val b = pubKeyHexB.lowercase()
        val canonical = if (a <= b) "$a:$b" else "$b:$a"
        return "$AAD_DOMAIN:$canonical".encodeToByteArray()
    }

    companion object {
        const val ENVELOPE_PREFIX: String = "v1:"
        private const val AAD_DOMAIN: String = "nutrikey:e2ee:v1"
        private val HKDF_SALT: ByteArray = "nutrikey-e2ee-v1".encodeToByteArray()
        private val HKDF_INFO: ByteArray = "friend-daily-progress-aes-256-gcm".encodeToByteArray()
    }
}
