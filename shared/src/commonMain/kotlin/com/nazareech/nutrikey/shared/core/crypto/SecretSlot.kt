package com.nazareech.nutrikey.shared.core.crypto

import com.nazareech.nutrikey.shared.domain.model.AiProviderType

sealed class SecretSlot(val storageKey: String) {
    data class AiApiKey(val provider: AiProviderType) :
        SecretSlot(storageKey = "$AI_KEY_PREFIX${provider.name}")

    data object FriendSyncPrivateKey :
        SecretSlot(storageKey = FRIEND_SYNC_PRIVATE_KEY)

    companion object {
        const val AI_KEY_PREFIX = "ai_key_"
        const val FRIEND_SYNC_PRIVATE_KEY = "friend_sync_privkey"

        fun allSlots(): List<SecretSlot> =
            AiProviderType.entries.map { AiApiKey(it) } + FriendSyncPrivateKey
    }
}

/**
 * Wrapper around a sensitive secret string whose [toString] is always redacted
 * to prevent accidental secret leakage into logs, crash reports, or UI strings.
 */
class SecretValue(private val rawValue: String) {
    fun reveal(): String = rawValue

    override fun equals(other: Any?): Boolean =
        other is SecretValue && rawValue == other.rawValue

    override fun hashCode(): Int = rawValue.hashCode()

    override fun toString(): String = REDACTED

    companion object {
        const val REDACTED = "[REDACTED]"
    }
}

sealed class SecureStorageError(
    val slotKey: String?,
    override val message: String,
    override val cause: Throwable? = null,
) : Exception(message, cause) {

    class KeystoreUnavailable(
        slotKey: String? = null,
        cause: Throwable? = null,
    ) : SecureStorageError(
        slotKey = slotKey,
        message = "Secure keystore unavailable for slot=${slotKey ?: "all"}",
        cause = cause,
    )

    class CorruptedEntry(
        slotKey: String,
        cause: Throwable? = null,
    ) : SecureStorageError(
        slotKey = slotKey,
        message = "Corrupted secure entry cleared for slot=$slotKey",
        cause = cause,
    )

    class StorageIoFailure(
        slotKey: String? = null,
        cause: Throwable? = null,
    ) : SecureStorageError(
        slotKey = slotKey,
        message = "Secure storage I/O failure for slot=${slotKey ?: "all"}",
        cause = cause,
    )

    final override fun toString(): String = "${this::class.simpleName}($message)"
}
