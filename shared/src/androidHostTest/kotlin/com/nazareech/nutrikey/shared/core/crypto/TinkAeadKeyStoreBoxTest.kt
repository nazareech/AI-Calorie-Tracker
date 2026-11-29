package com.nazareech.nutrikey.shared.core.crypto

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.security.GeneralSecurityException

class TinkAeadKeyStoreBoxTest {

    private class InMemorySecretStore : KeyValueSecretStore {
        val backingMap = mutableMapOf<String, String>()
        override fun get(key: String): String? = backingMap[key]
        override fun put(key: String, value: String) {
            backingMap[key] = value
        }

        override fun remove(key: String) {
            backingMap.remove(key)
        }

        override fun contains(key: String): Boolean = backingMap.containsKey(key)
        override fun clear() {
            backingMap.clear()
        }
    }

    private fun newAead(): Aead =
        KeysetHandle.newBuilder()
            .addEntry(
                KeysetHandle.generateEntryFromParameters(PredefinedAeadParameters.AES256_GCM)
                    .withRandomId()
                    .makePrimary(),
            )
            .build()
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)

    @Test
    fun encryptsAndDecryptsAllSecretSlotsWithoutPlaintextStorage() = runTest {
        val aead = newAead()
        val store = InMemorySecretStore()
        val box = TinkAeadKeyStoreBox(
            aeadProvider = { aead },
            store = store,
            ioDispatcher = Dispatchers.Unconfined,
        )

        SecretSlot.allSlots().forEachIndexed { index, slot ->
            val raw = "synthetic-secret-entry-$index"
            assertTrue(box.putSecret(slot, SecretValue(raw)).isSuccess)
            assertTrue(box.hasSecret(slot).getOrThrow())

            val rawStored = requireNotNull(store.backingMap[slot.storageKey])
            assertNotEquals(raw, rawStored)
            assertFalse("Stored ciphertext must never contain raw secret", rawStored.contains(raw))

            val decrypted = box.getSecret(slot).getOrThrow()
            assertEquals(raw, decrypted?.reveal())
        }

        val openaiSlot = SecretSlot.AiApiKey(AiProviderType.OPENAI)
        assertTrue(box.putSecret(openaiSlot, SecretValue("synthetic-updated-value")).isSuccess)
        assertEquals("synthetic-updated-value", box.getSecret(openaiSlot).getOrThrow()?.reveal())

        assertTrue(box.deleteSecret(openaiSlot).isSuccess)
        assertNull(box.getSecret(openaiSlot).getOrThrow())

        assertTrue(box.clearAllSecrets().isSuccess)
        assertTrue(store.backingMap.isEmpty())
    }

    @Test
    fun associatedDataPreventsCiphertextSwapBetweenSlots() = runTest {
        val aead = newAead()
        val store = InMemorySecretStore()
        val box = TinkAeadKeyStoreBox(
            aeadProvider = { aead },
            store = store,
            ioDispatcher = Dispatchers.Unconfined,
        )

        val claudeSlot = SecretSlot.AiApiKey(AiProviderType.CLAUDE)
        val deepSeekSlot = SecretSlot.AiApiKey(AiProviderType.DEEPSEEK)

        assertTrue(box.putSecret(claudeSlot, SecretValue("synthetic-claude-val")).isSuccess)
        // Copy ciphertext encrypted for CLAUDE into DEEPSEEK slot -> AAD mismatch must fail cleanly.
        store.backingMap[deepSeekSlot.storageKey] = requireNotNull(store.backingMap[claudeSlot.storageKey])

        val readResult = box.getSecret(deepSeekSlot)
        assertTrue(readResult.isFailure)
        assertTrue(readResult.exceptionOrNull() is SecureStorageError.CorruptedEntry)
        assertFalse("Corrupted slot entry must be purged after failure", store.contains(deepSeekSlot.storageKey))
        // Original CLAUDE slot remains valid.
        assertEquals("synthetic-claude-val", box.getSecret(claudeSlot).getOrThrow()?.reveal())
    }

    @Test
    fun corruptedBase64OrWrongKeysetFailsGracefullyWithoutCrash() = runTest {
        val store = InMemorySecretStore()
        val firstAead = newAead()
        val secondAead = newAead()
        var activeAead = firstAead

        val box = TinkAeadKeyStoreBox(
            aeadProvider = { activeAead },
            store = store,
            ioDispatcher = Dispatchers.Unconfined,
        )
        val kimiSlot = SecretSlot.AiApiKey(AiProviderType.KIMI)
        val qwenSlot = SecretSlot.AiApiKey(AiProviderType.QWEN)

        // 1. Corrupt Base64 payload
        store.backingMap[kimiSlot.storageKey] = "!!!not-valid-base64!!!"
        val invalidBase64Result = box.getSecret(kimiSlot)
        assertTrue(invalidBase64Result.isFailure)
        assertTrue(invalidBase64Result.exceptionOrNull() is SecureStorageError.CorruptedEntry)
        assertFalse(store.contains(kimiSlot.storageKey))

        // 2. Keyset rotated / invalidated externally -> decryption fails cleanly & clears corrupted entry
        assertTrue(box.putSecret(qwenSlot, SecretValue("synthetic-qwen-val")).isSuccess)
        activeAead = secondAead
        val keyMismatchResult = box.getSecret(qwenSlot)
        assertTrue(keyMismatchResult.isFailure)
        assertTrue(keyMismatchResult.exceptionOrNull() is SecureStorageError.CorruptedEntry)
        assertFalse(store.contains(qwenSlot.storageKey))
    }

    @Test
    fun keysetInitializationFailureTriggersRecoveryAndFallsBackGracefully() = runTest {
        val store = InMemorySecretStore()
        store.backingMap["stale_key"] = "stale_value"
        var recoveryCalls = 0
        val freshAead = newAead()

        // First call throws GeneralSecurityException simulating corrupted AndroidKeysetManager; recovery fixes it.
        var shouldFailOnce = true
        val recoverableBox = TinkAeadKeyStoreBox(
            aeadProvider = {
                if (shouldFailOnce) {
                    shouldFailOnce = false
                    throw GeneralSecurityException("Simulated corrupted keyset")
                }
                freshAead
            },
            store = store,
            onKeysetCorrupted = { recoveryCalls++ },
            ioDispatcher = Dispatchers.Unconfined,
        )

        val slot = SecretSlot.FriendSyncPrivateKey
        assertTrue(recoverableBox.putSecret(slot, SecretValue("synthetic-recovered-privkey")).isSuccess)
        assertEquals(1, recoveryCalls)
        assertFalse("Stale encrypted entries must be cleared during keyset recovery", store.contains("stale_key"))
        assertEquals("synthetic-recovered-privkey", recoverableBox.getSecret(slot).getOrThrow()?.reveal())

        // Persistent Keystore failure returns typed KeystoreUnavailable without throwing uncaught exceptions.
        val unavailableBox = TinkAeadKeyStoreBox(
            aeadProvider = { throw GeneralSecurityException("Keystore permanently unavailable") },
            store = InMemorySecretStore(),
            ioDispatcher = Dispatchers.Unconfined,
        )
        val failureResult = unavailableBox.putSecret(slot, SecretValue("synthetic-value"))
        assertTrue(failureResult.isFailure)
        assertTrue(failureResult.exceptionOrNull() is SecureStorageError.KeystoreUnavailable)
    }

    companion object {
        @JvmStatic
        @BeforeClass
        fun registerTink() {
            AeadConfig.register()
        }
    }
}
