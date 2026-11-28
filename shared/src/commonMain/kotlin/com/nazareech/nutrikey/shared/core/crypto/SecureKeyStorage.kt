package com.nazareech.nutrikey.shared.core.crypto

interface SecureKeyStorage {
    suspend fun putSecret(slot: SecretSlot, value: SecretValue): Result<Unit>
    suspend fun getSecret(slot: SecretSlot): Result<SecretValue?>
    suspend fun deleteSecret(slot: SecretSlot): Result<Unit>
    suspend fun hasSecret(slot: SecretSlot): Result<Boolean>
    suspend fun clearAllSecrets(): Result<Unit>
}
