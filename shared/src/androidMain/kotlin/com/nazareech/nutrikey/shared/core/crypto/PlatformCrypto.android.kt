package com.nazareech.nutrikey.shared.core.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

actual object PlatformCrypto {

    private val secureRandom: SecureRandom = SecureRandom()

    actual fun secureRandomBytes(size: Int): ByteArray {
        require(size >= 0) { "size must be non-negative" }
        return ByteArray(size).also(secureRandom::nextBytes)
    }

    actual fun aesGcmEncrypt(
        key32: ByteArray,
        nonce12: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        require(key32.size == PureKotlinAes256Gcm.KEY_SIZE_BYTES) { "AES-256 key must be 32 bytes" }
        require(nonce12.size == PureKotlinAes256Gcm.NONCE_SIZE_BYTES) { "GCM nonce must be 12 bytes" }

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key32, "AES"),
            GCMParameterSpec(PureKotlinAes256Gcm.TAG_SIZE_BYTES * 8, nonce12),
        )
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(plaintext)
    }

    actual fun aesGcmDecrypt(
        key32: ByteArray,
        nonce12: ByteArray,
        ciphertextWithTag: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        require(key32.size == PureKotlinAes256Gcm.KEY_SIZE_BYTES) { "AES-256 key must be 32 bytes" }
        require(nonce12.size == PureKotlinAes256Gcm.NONCE_SIZE_BYTES) { "GCM nonce must be 12 bytes" }
        require(ciphertextWithTag.size >= PureKotlinAes256Gcm.TAG_SIZE_BYTES) {
            "Ciphertext too short to contain GCM tag"
        }

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key32, "AES"),
            GCMParameterSpec(PureKotlinAes256Gcm.TAG_SIZE_BYTES * 8, nonce12),
        )
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertextWithTag)
    }
}
