package com.nazareech.nutrikey.shared.core.crypto

/**
 * Platform cryptographic primitives (CSPRNG + AES-256-GCM).
 * - Android: `java.security.SecureRandom` + JCA `javax.crypto.Cipher("AES/GCM/NoPadding")`.
 * - iOS: `SecRandomCopyBytes` + pure-Kotlin NIST SP 800-38D [PureKotlinAes256Gcm].
 */
expect object PlatformCrypto {
    fun secureRandomBytes(size: Int): ByteArray

    fun aesGcmEncrypt(
        key32: ByteArray,
        nonce12: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray

    fun aesGcmDecrypt(
        key32: ByteArray,
        nonce12: ByteArray,
        ciphertextWithTag: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray
}
