package com.nazareech.nutrikey.shared.core.crypto

class FakeSecureKeyStorage : SecureKeyStorage {
    private val entries = mutableMapOf<String, SecretValue>()

    override suspend fun putSecret(slot: SecretSlot, value: SecretValue): Result<Unit> {
        if (value.reveal().isBlank()) {
            return Result.failure(
                IllegalArgumentException("Secret value for slot=${slot.storageKey} must not be blank"),
            )
        }
        entries[slot.storageKey] = value
        return Result.success(Unit)
    }

    override suspend fun getSecret(slot: SecretSlot): Result<SecretValue?> =
        Result.success(entries[slot.storageKey])

    override suspend fun deleteSecret(slot: SecretSlot): Result<Unit> {
        entries.remove(slot.storageKey)
        return Result.success(Unit)
    }

    override suspend fun hasSecret(slot: SecretSlot): Result<Boolean> =
        Result.success(entries.containsKey(slot.storageKey))

    override suspend fun clearAllSecrets(): Result<Unit> {
        entries.clear()
        return Result.success(Unit)
    }
}
