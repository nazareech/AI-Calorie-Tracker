package com.nazareech.nutrikey.shared.domain.friends

import com.nazareech.nutrikey.shared.core.AppConfig
import com.nazareech.nutrikey.shared.core.crypto.Bech32
import com.nazareech.nutrikey.shared.core.crypto.HexCodec
import com.nazareech.nutrikey.shared.core.crypto.PlatformCrypto
import com.nazareech.nutrikey.shared.core.crypto.Secp256k1
import com.nazareech.nutrikey.shared.core.crypto.SecretSlot
import com.nazareech.nutrikey.shared.core.crypto.SecretValue
import com.nazareech.nutrikey.shared.core.crypto.SecureKeyStorage
import kotlinx.coroutines.CancellationException

data class FriendIdentity(
    val publicKeyHex: String,
    val npub: String,
)

data class FriendInviteLink(
    val publicKeyHex: String,
    val displayName: String,
)

/**
 * Manages the user's local secp256k1 friend-sync identity stored exclusively in [SecureKeyStorage]
 * (`SecretSlot.FriendSyncPrivateKey`) and builds/parses strictly validated `nutrikey://friend`
 * invite deep links (FR-7).
 */
class FriendIdentityManager(
    private val secureKeyStorage: SecureKeyStorage,
    private val randomBytesProvider: (Int) -> ByteArray = PlatformCrypto::secureRandomBytes,
) {

    suspend fun getOrCreateIdentity(): Result<FriendIdentity> =
        getOrCreatePrivateKeyHex().mapCatching { privHex ->
            val pubBytes = Secp256k1.derivePublicKeyXOnly(HexCodec.decode(privHex))
            FriendIdentity(
                publicKeyHex = HexCodec.encode(pubBytes),
                npub = Bech32.encodeNpub(pubBytes),
            )
        }

    internal suspend fun getOrCreatePrivateKeyHex(): Result<String> =
        try {
            val existing = secureKeyStorage.getSecret(SecretSlot.FriendSyncPrivateKey)
                .getOrElse { return Result.failure(it) }
                ?.reveal()
                ?.trim()
                ?.lowercase()

            if (existing != null &&
                HexCodec.isValidHex(existing, Secp256k1.PRIVATE_KEY_SIZE) &&
                Secp256k1.isValidPrivateKey(HexCodec.decode(existing))
            ) {
                Result.success(existing)
            } else {
                val generatedBytes = Secp256k1.generatePrivateKey(randomBytesProvider)
                val generatedHex = HexCodec.encode(generatedBytes)
                secureKeyStorage.putSecret(
                    slot = SecretSlot.FriendSyncPrivateKey,
                    value = SecretValue(generatedHex),
                ).getOrElse { return Result.failure(it) }
                Result.success(generatedHex)
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        }

    suspend fun buildInviteLink(displayName: String): Result<String> {
        val cleanedName = sanitizeDisplayName(displayName)
            ?: return Result.failure(IllegalArgumentException("Display name must be 1..$MAX_DISPLAY_NAME_LENGTH visible characters"))
        return getOrCreateIdentity().map { identity ->
            buildInviteLink(publicKeyHex = identity.publicKeyHex, displayName = cleanedName)
        }
    }

    companion object {
        const val MAX_DISPLAY_NAME_LENGTH: Int = 64
        const val INVITE_HOST: String = "friend"

        fun buildInviteLink(publicKeyHex: String, displayName: String): String {
            val normalizedPub = normalizePublicKeyHex(publicKeyHex).getOrThrow()
            val cleanedName = sanitizeDisplayName(displayName)
                ?: throw IllegalArgumentException("Display name must be 1..$MAX_DISPLAY_NAME_LENGTH visible characters")
            return "${AppConfig.DEEP_LINK_SCHEME}://$INVITE_HOST?pubkey=$normalizedPub&name=${percentEncodeUtf8(cleanedName)}"
        }

        fun normalizePublicKeyHex(rawKey: String): Result<String> = runCatching {
            val trimmed = rawKey.trim()
            val pubBytes = if (trimmed.lowercase().startsWith("${Bech32.NPUB_HRP}1")) {
                Bech32.decodeNpub(trimmed)
            } else {
                require(HexCodec.isValidHex(trimmed, Secp256k1.PUBLIC_KEY_X_ONLY_SIZE)) {
                    "Public key must be 64-character hex or valid npub"
                }
                HexCodec.decode(trimmed)
            }
            require(Secp256k1.isValidXOnlyPublicKey(pubBytes)) {
                "Public key is not a valid secp256k1 x-only point"
            }
            HexCodec.encode(pubBytes)
        }

        /**
         * Strictly parses `nutrikey://friend?pubkey=<hex|npub>&name=<urlEncodedName>`
         * (also accepting legacy `pub=` query alias from FR-7).
         */
        fun parseInviteLink(rawUri: String): Result<FriendInviteLink> = runCatching {
            val trimmed = rawUri.trim()
            val schemeSeparator = trimmed.indexOf("://")
            require(schemeSeparator > 0) { "Invite link missing scheme" }

            val scheme = trimmed.substring(0, schemeSeparator).lowercase()
            require(scheme == AppConfig.DEEP_LINK_SCHEME) {
                "Unsupported invite URI scheme '$scheme'"
            }

            val remainder = trimmed.substring(schemeSeparator + 3)
            val queryIndex = remainder.indexOf('?')
            require(queryIndex > 0) { "Invite link missing query parameters" }

            val authorityPath = remainder.substring(0, queryIndex).trimEnd('/').lowercase()
            require(authorityPath == INVITE_HOST) {
                "Unsupported invite URI host '$authorityPath'"
            }

            val queryString = remainder.substring(queryIndex + 1).substringBefore('#')
            val params = parseQueryParams(queryString)

            val rawPubkey = params["pubkey"] ?: params["pub"]
                ?: throw IllegalArgumentException("Invite link missing 'pubkey' parameter")
            val normalizedPubkey = normalizePublicKeyHex(rawPubkey).getOrThrow()

            val rawName = params["name"]
                ?: throw IllegalArgumentException("Invite link missing 'name' parameter")
            val decodedName = percentDecodeUtf8(rawName)
            val cleanedName = sanitizeDisplayName(decodedName)
                ?: throw IllegalArgumentException("Invite link 'name' must be 1..$MAX_DISPLAY_NAME_LENGTH visible characters")

            FriendInviteLink(
                publicKeyHex = normalizedPubkey,
                displayName = cleanedName,
            )
        }

        private fun sanitizeDisplayName(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_DISPLAY_NAME_LENGTH) return null
            if (trimmed.any { it.isISOControl() }) return null
            return trimmed
        }

        private fun parseQueryParams(query: String): Map<String, String> {
            val result = mutableMapOf<String, String>()
            for (segment in query.split('&')) {
                if (segment.isEmpty()) continue
                val eqIndex = segment.indexOf('=')
                if (eqIndex <= 0) continue
                val key = segment.substring(0, eqIndex).lowercase()
                val value = segment.substring(eqIndex + 1)
                result[key] = value
            }
            return result
        }

        internal fun percentEncodeUtf8(input: String): String {
            val bytes = input.encodeToByteArray()
            val hex = "0123456789ABCDEF"
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) {
                val code = b.toInt() and 0xFF
                val isUnreserved = (code in 'A'.code..'Z'.code) ||
                    (code in 'a'.code..'z'.code) ||
                    (code in '0'.code..'9'.code) ||
                    code == '-'.code || code == '_'.code || code == '.'.code || code == '~'.code
                if (isUnreserved) {
                    sb.append(code.toChar())
                } else {
                    sb.append('%')
                    sb.append(hex[code ushr 4])
                    sb.append(hex[code and 0x0F])
                }
            }
            return sb.toString()
        }

        internal fun percentDecodeUtf8(encoded: String): String {
            val bytes = ArrayList<Byte>(encoded.length)
            var i = 0
            while (i < encoded.length) {
                when (val ch = encoded[i]) {
                    '+' -> {
                        bytes.add(' '.code.toByte())
                        i += 1
                    }
                    '%' -> {
                        require(i + 2 < encoded.length) { "Truncated percent-encoding in invite link" }
                        val hi = hexNibble(encoded[i + 1])
                        val lo = hexNibble(encoded[i + 2])
                        bytes.add(((hi shl 4) or lo).toByte())
                        i += 3
                    }
                    else -> {
                        for (b in ch.toString().encodeToByteArray()) {
                            bytes.add(b)
                        }
                        i += 1
                    }
                }
            }
            return ByteArray(bytes.size) { bytes[it] }.decodeToString()
        }

        private fun hexNibble(ch: Char): Int = when (ch) {
            in '0'..'9' -> ch - '0'
            in 'a'..'f' -> ch - 'a' + 10
            in 'A'..'F' -> ch - 'A' + 10
            else -> throw IllegalArgumentException("Invalid percent-encoding hex char '$ch'")
        }
    }
}
