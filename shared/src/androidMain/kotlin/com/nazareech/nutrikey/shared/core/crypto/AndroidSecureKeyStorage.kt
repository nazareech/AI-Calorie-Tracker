package com.nazareech.nutrikey.shared.core.crypto

import android.content.Context
import android.content.SharedPreferences
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager

class AndroidSecureKeyStorage(
    context: Context,
) : SecureKeyStorage {

    private val appContext = context.applicationContext
    private val lock = Any()
    @Volatile
    private var cachedAead: Aead? = null

    private val vaultPrefs: SharedPreferences by lazy {
        appContext.getSharedPreferences(VAULT_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val delegate = TinkAeadKeyStoreBox(
        aeadProvider = ::getOrCreateAead,
        store = SharedPreferencesSecretStore(vaultPrefs),
        onKeysetCorrupted = ::resetCorruptedKeyset,
    )

    override suspend fun putSecret(slot: SecretSlot, value: SecretValue): Result<Unit> =
        delegate.putSecret(slot, value)

    override suspend fun getSecret(slot: SecretSlot): Result<SecretValue?> =
        delegate.getSecret(slot)

    override suspend fun deleteSecret(slot: SecretSlot): Result<Unit> =
        delegate.deleteSecret(slot)

    override suspend fun hasSecret(slot: SecretSlot): Result<Boolean> =
        delegate.hasSecret(slot)

    override suspend fun clearAllSecrets(): Result<Unit> =
        delegate.clearAllSecrets()

    private fun getOrCreateAead(): Aead {
        cachedAead?.let { return it }
        synchronized(lock) {
            cachedAead?.let { return it }
            ensureTinkRegistered()
            val keysetHandle = AndroidKeysetManager.Builder()
                .withKeyTemplate(KeyTemplates.get(AEAD_KEY_TEMPLATE))
                .withSharedPref(appContext, TINK_KEYSET_NAME, TINK_KEYSET_PREFS_NAME)
                .withMasterKeyUri(MASTER_KEY_URI)
                .build()
                .keysetHandle
            return keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java).also {
                cachedAead = it
            }
        }
    }

    private fun resetCorruptedKeyset() {
        synchronized(lock) {
            cachedAead = null
            appContext.getSharedPreferences(TINK_KEYSET_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
        }
    }

    private class SharedPreferencesSecretStore(
        private val prefs: SharedPreferences,
    ) : KeyValueSecretStore {
        override fun get(key: String): String? = prefs.getString(key, null)

        override fun put(key: String, value: String) {
            prefs.edit().putString(key, value).apply()
        }

        override fun remove(key: String) {
            prefs.edit().remove(key).apply()
        }

        override fun contains(key: String): Boolean = prefs.contains(key)

        override fun clear() {
            prefs.edit().clear().apply()
        }
    }

    companion object {
        const val VAULT_PREFS_NAME = "nutrikey_secure_vault"
        const val TINK_KEYSET_PREFS_NAME = "nutrikey_tink_keyset"
        private const val TINK_KEYSET_NAME = "nutrikey_master_keyset"
        private const val MASTER_KEY_URI = "android-keystore://nutrikey_master_key"
        private const val AEAD_KEY_TEMPLATE = "AES256_GCM"

        @Volatile
        private var tinkRegistered = false

        private fun ensureTinkRegistered() {
            if (!tinkRegistered) {
                synchronized(this) {
                    if (!tinkRegistered) {
                        AeadConfig.register()
                        tinkRegistered = true
                    }
                }
            }
        }
    }
}
