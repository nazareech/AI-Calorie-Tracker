package com.nazareech.nutrikey.shared.core.crypto

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

@OptIn(ExperimentalForeignApi::class)
actual object PlatformCrypto {

    actual fun secureRandomBytes(size: Int): ByteArray {
        require(size >= 0) { "size must be non-negative" }
        if (size == 0) return ByteArray(0)
        val bytes = ByteArray(size)
        val status = bytes.usePinned { pinned ->
            SecRandomCopyBytes(kSecRandomDefault, size.toULong(), pinned.addressOf(0))
        }
        check(status == errSecSuccess) { "SecRandomCopyBytes failed with status=$status" }
        return bytes
    }

    actual fun aesGcmEncrypt(
        key32: ByteArray,
        nonce12: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray,
    ): ByteArray = PureKotlinAes256Gcm.encrypt(
        key32 = key32,
        nonce12 = nonce12,
        plaintext = plaintext,
        aad = aad,
    )

    actual fun aesGcmDecrypt(
        key32: ByteArray,
        nonce12: ByteArray,
        ciphertextWithTag: ByteArray,
        aad: ByteArray,
    ): ByteArray = PureKotlinAes256Gcm.decrypt(
        key32 = key32,
        nonce12 = nonce12,
        ciphertextWithTag = ciphertextWithTag,
        aad = aad,
    )
}
