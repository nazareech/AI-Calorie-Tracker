package com.nazareech.nutrikey.shared.core.crypto

import com.google.crypto.tink.Aead
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.GeneralSecurityException
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal interface KeyValueSecretStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
    fun contains(key: String): Boolean
    fun clear()
}

@OptIn(ExperimentalEncodingApi::class)
internal class TinkAeadKeyStoreBox(
    private val aeadProvider: () -> Aead,
    private val store: KeyValueSecretStore,
    private val onKeysetCorrupted: () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SecureKeyStorage {

    override suspend fun putSecret(slot: SecretSlot, value: SecretValue): Result<Unit> =
        withContext(ioDispatcher) {
            val raw = value.reveal()
            if (raw.isBlank()) {
                return@withContext Result.failure(
                    IllegalArgumentException("Secret value for slot=${slot.storageKey} must not be blank"),
                )
            }
            val aead = resolveAead(slot.storageKey).getOrElse { return@withContext Result.failure(it) }
            try {
                val ciphertext = aead.encrypt(
                    raw.encodeToByteArray(),
                    slot.storageKey.encodeToByteArray(),
                )
                store.put(slot.storageKey, Base64.encode(ciphertext))
                Result.success(Unit)
            } catch (e: GeneralSecurityException) {
                Result.failure(SecureStorageError.KeystoreUnavailable(slot.storageKey, e))
            } catch (e: IOException) {
                Result.failure(SecureStorageError.StorageIoFailure(slot.storageKey, e))
            }
        }

    override suspend fun getSecret(slot: SecretSlot): Result<SecretValue?> =
        withContext(ioDispatcher) {
            val encoded = try {
                store.get(slot.storageKey)
            } catch (e: IOException) {
                return@withContext Result.failure(SecureStorageError.StorageIoFailure(slot.storageKey, e))
            } ?: return@withContext Result.success(null)

            val ciphertext = try {
                Base64.decode(encoded)
            } catch (e: IllegalArgumentException) {
                store.remove(slot.storageKey)
                return@withContext Result.failure(SecureStorageError.CorruptedEntry(slot.storageKey, e))
            }

            val aead = resolveAead(slot.storageKey).getOrElse { return@withContext Result.failure(it) }
            try {
                val plaintext = aead.decrypt(
                    ciphertext,
                    slot.storageKey.encodeToByteArray(),
                )
                Result.success(SecretValue(plaintext.decodeToString()))
            } catch (e: GeneralSecurityException) {
                store.remove(slot.storageKey)
                Result.failure(SecureStorageError.CorruptedEntry(slot.storageKey, e))
            }
        }

    override suspend fun deleteSecret(slot: SecretSlot): Result<Unit> =
        withContext(ioDispatcher) {
            try {
                store.remove(slot.storageKey)
                Result.success(Unit)
            } catch (e: IOException) {
                Result.failure(SecureStorageError.StorageIoFailure(slot.storageKey, e))
            }
        }

    override suspend fun hasSecret(slot: SecretSlot): Result<Boolean> =
        withContext(ioDispatcher) {
            try {
                Result.success(store.contains(slot.storageKey))
            } catch (e: IOException) {
                Result.failure(SecureStorageError.StorageIoFailure(slot.storageKey, e))
            }
        }

    override suspend fun clearAllSecrets(): Result<Unit> =
        withContext(ioDispatcher) {
            try {
                store.clear()
                Result.success(Unit)
            } catch (e: IOException) {
                Result.failure(SecureStorageError.StorageIoFailure(null, e))
            }
        }

    private fun resolveAead(slotKey: String): Result<Aead> {
        return try {
            Result.success(aeadProvider())
        } catch (_: GeneralSecurityException) {
            recoverAead(slotKey)
        } catch (_: IOException) {
            recoverAead(slotKey)
        }
    }

    private fun recoverAead(slotKey: String): Result<Aead> {
        return try {
            onKeysetCorrupted()
            store.clear()
            Result.success(aeadProvider())
        } catch (e: GeneralSecurityException) {
            Result.failure(SecureStorageError.KeystoreUnavailable(slotKey, e))
        } catch (e: IOException) {
            Result.failure(SecureStorageError.KeystoreUnavailable(slotKey, e))
        }
    }
}
