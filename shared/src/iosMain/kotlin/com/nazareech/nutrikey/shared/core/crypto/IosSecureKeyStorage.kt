package com.nazareech.nutrikey.shared.core.crypto

import com.nazareech.nutrikey.shared.core.AppConfig
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosSecureKeyStorage : SecureKeyStorage {

    override suspend fun putSecret(slot: SecretSlot, value: SecretValue): Result<Unit> {
        val raw = value.reveal()
        if (raw.isBlank()) {
            return Result.failure(
                IllegalArgumentException("Secret value for slot=${slot.storageKey} must not be blank"),
            )
        }

        val deleteResult = deleteSecret(slot)
        if (deleteResult.isFailure) {
            return deleteResult
        }

        return memScoped {
            val encodedData = raw.encodeToByteArray().toNSData()
            val query = CFDictionaryCreateMutable(kCFAllocatorDefault, 5, null, null)
                ?: return@memScoped Result.failure(SecureStorageError.KeystoreUnavailable(slot.storageKey))

            val cfService = CFBridgingRetain(KEYCHAIN_SERVICE)
            val cfAccount = CFBridgingRetain(slot.storageKey)
            val cfData = CFBridgingRetain(encodedData)
            try {
                CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
                CFDictionaryAddValue(query, kSecAttrService, cfService)
                CFDictionaryAddValue(query, kSecAttrAccount, cfAccount)
                CFDictionaryAddValue(query, kSecValueData, cfData)
                CFDictionaryAddValue(
                    query,
                    kSecAttrAccessible,
                    kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
                )

                val status = SecItemAdd(query, null)
                if (status == errSecSuccess) {
                    Result.success(Unit)
                } else {
                    Result.failure(SecureStorageError.StorageIoFailure(slot.storageKey))
                }
            } finally {
                cfData?.let(::CFRelease)
                cfAccount?.let(::CFRelease)
                cfService?.let(::CFRelease)
                CFRelease(query)
            }
        }
    }

    override suspend fun getSecret(slot: SecretSlot): Result<SecretValue?> = memScoped {
        val query = CFDictionaryCreateMutable(kCFAllocatorDefault, 5, null, null)
            ?: return@memScoped Result.failure(SecureStorageError.KeystoreUnavailable(slot.storageKey))

        val cfService = CFBridgingRetain(KEYCHAIN_SERVICE)
        val cfAccount = CFBridgingRetain(slot.storageKey)
        try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, cfService)
            CFDictionaryAddValue(query, kSecAttrAccount, cfAccount)
            CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
            CFDictionaryAddValue(query, kSecMatchLimit, kSecMatchLimitOne)

            val resultRef = alloc<CFTypeRefVar>()
            val status = SecItemCopyMatching(query, resultRef.ptr)
            when (status) {
                errSecItemNotFound -> Result.success(null)
                errSecSuccess -> decodeKeychainResult(slot.storageKey, resultRef.value)
                else -> Result.failure(SecureStorageError.StorageIoFailure(slot.storageKey))
            }
        } finally {
            cfAccount?.let(::CFRelease)
            cfService?.let(::CFRelease)
            CFRelease(query)
        }
    }

    override suspend fun deleteSecret(slot: SecretSlot): Result<Unit> = memScoped {
        val query = CFDictionaryCreateMutable(kCFAllocatorDefault, 3, null, null)
            ?: return@memScoped Result.failure(SecureStorageError.KeystoreUnavailable(slot.storageKey))

        val cfService = CFBridgingRetain(KEYCHAIN_SERVICE)
        val cfAccount = CFBridgingRetain(slot.storageKey)
        try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, cfService)
            CFDictionaryAddValue(query, kSecAttrAccount, cfAccount)

            val status = SecItemDelete(query)
            if (status == errSecSuccess || status == errSecItemNotFound) {
                Result.success(Unit)
            } else {
                Result.failure(SecureStorageError.StorageIoFailure(slot.storageKey))
            }
        } finally {
            cfAccount?.let(::CFRelease)
            cfService?.let(::CFRelease)
            CFRelease(query)
        }
    }

    override suspend fun hasSecret(slot: SecretSlot): Result<Boolean> = memScoped {
        val query = CFDictionaryCreateMutable(kCFAllocatorDefault, 4, null, null)
            ?: return@memScoped Result.failure(SecureStorageError.KeystoreUnavailable(slot.storageKey))

        val cfService = CFBridgingRetain(KEYCHAIN_SERVICE)
        val cfAccount = CFBridgingRetain(slot.storageKey)
        try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, cfService)
            CFDictionaryAddValue(query, kSecAttrAccount, cfAccount)
            CFDictionaryAddValue(query, kSecMatchLimit, kSecMatchLimitOne)

            val status = SecItemCopyMatching(query, null)
            when (status) {
                errSecSuccess -> Result.success(true)
                errSecItemNotFound -> Result.success(false)
                else -> Result.failure(SecureStorageError.StorageIoFailure(slot.storageKey))
            }
        } finally {
            cfAccount?.let(::CFRelease)
            cfService?.let(::CFRelease)
            CFRelease(query)
        }
    }

    override suspend fun clearAllSecrets(): Result<Unit> = memScoped {
        val query = CFDictionaryCreateMutable(kCFAllocatorDefault, 2, null, null)
            ?: return@memScoped Result.failure(SecureStorageError.KeystoreUnavailable(null))

        val cfService = CFBridgingRetain(KEYCHAIN_SERVICE)
        try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, cfService)

            val status = SecItemDelete(query)
            if (status == errSecSuccess || status == errSecItemNotFound) {
                Result.success(Unit)
            } else {
                Result.failure(SecureStorageError.StorageIoFailure(null))
            }
        } finally {
            cfService?.let(::CFRelease)
            CFRelease(query)
        }
    }

    private fun decodeKeychainResult(
        slotKey: String,
        rawRef: CFTypeRef?,
    ): Result<SecretValue?> {
        val data = CFBridgingRelease(rawRef) as? NSData
            ?: return Result.failure(SecureStorageError.CorruptedEntry(slotKey))
        val decoded = NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
            ?: return Result.failure(SecureStorageError.CorruptedEntry(slotKey))
        return Result.success(SecretValue(decoded))
    }

    private fun ByteArray.toNSData(): NSData {
        if (isEmpty()) return NSData()
        return usePinned { pinned ->
            NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
        }
    }

    companion object {
        const val KEYCHAIN_SERVICE = "${AppConfig.APPLICATION_ID}.secure_storage"
    }
}
