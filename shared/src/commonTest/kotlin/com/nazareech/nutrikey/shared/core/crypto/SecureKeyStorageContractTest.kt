package com.nazareech.nutrikey.shared.core.crypto

import com.nazareech.nutrikey.shared.domain.model.AiProviderType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SecureKeyStorageContractTest {

    @Test
    fun secretSlotsCoverAllSevenAiProvidersAndFriendPrivateKey() {
        val providerKeys = AiProviderType.entries.map { SecretSlot.AiApiKey(it).storageKey }
        assertEquals(
            listOf(
                "ai_key_OPENAI",
                "ai_key_GEMINI",
                "ai_key_CLAUDE",
                "ai_key_KIMI",
                "ai_key_DEEPSEEK",
                "ai_key_QWEN",
                "ai_key_GROQ",
            ),
            providerKeys,
        )
        assertEquals("friend_sync_privkey", SecretSlot.FriendSyncPrivateKey.storageKey)
        assertEquals(8, SecretSlot.allSlots().size)
    }

    @Test
    fun secretValueAndStorageErrorsNeverLeakRawSecretsInToString() {
        val sensitive = "placeholder-confidential-material-98765"
        val wrapped = SecretValue(sensitive)

        assertEquals(SecretValue.REDACTED, wrapped.toString())
        assertFalse(wrapped.toString().contains(sensitive))
        assertEquals(sensitive, wrapped.reveal())

        val errors = listOf(
            SecureStorageError.KeystoreUnavailable(SecretSlot.AiApiKey(AiProviderType.GEMINI).storageKey),
            SecureStorageError.CorruptedEntry(SecretSlot.FriendSyncPrivateKey.storageKey),
            SecureStorageError.StorageIoFailure(SecretSlot.AiApiKey(AiProviderType.OPENAI).storageKey),
        )
        errors.forEach { error ->
            assertFalse(error.toString().contains(sensitive))
            assertTrue(error.toString().isNotBlank())
        }
    }

    @Test
    fun fakeSecureKeyStorageSupportsCrudOverwriteBlankRejectionAndClear() = runTest {
        val storage: SecureKeyStorage = FakeSecureKeyStorage()
        val geminiSlot = SecretSlot.AiApiKey(AiProviderType.GEMINI)
        val friendSlot = SecretSlot.FriendSyncPrivateKey

        assertFalse(storage.hasSecret(geminiSlot).getOrThrow())
        assertNull(storage.getSecret(geminiSlot).getOrThrow())

        // Blank values must be rejected cleanly.
        assertTrue(storage.putSecret(geminiSlot, SecretValue("   ")).isFailure)

        // Put & read back.
        assertTrue(storage.putSecret(geminiSlot, SecretValue("first-placeholder-val")).isSuccess)
        assertTrue(storage.hasSecret(geminiSlot).getOrThrow())
        assertEquals("first-placeholder-val", storage.getSecret(geminiSlot).getOrThrow()?.reveal())

        // Overwrite existing slot.
        assertTrue(storage.putSecret(geminiSlot, SecretValue("rotated-placeholder-val")).isSuccess)
        assertEquals("rotated-placeholder-val", storage.getSecret(geminiSlot).getOrThrow()?.reveal())

        // Store second slot independently.
        assertTrue(storage.putSecret(friendSlot, SecretValue("friend-priv-placeholder")).isSuccess)
        assertTrue(storage.hasSecret(friendSlot).getOrThrow())

        // Delete single slot leaves other slots intact.
        assertTrue(storage.deleteSecret(geminiSlot).isSuccess)
        assertFalse(storage.hasSecret(geminiSlot).getOrThrow())
        assertTrue(storage.hasSecret(friendSlot).getOrThrow())

        // Clear removes everything.
        assertTrue(storage.clearAllSecrets().isSuccess)
        assertFalse(storage.hasSecret(friendSlot).getOrThrow())
    }
}
