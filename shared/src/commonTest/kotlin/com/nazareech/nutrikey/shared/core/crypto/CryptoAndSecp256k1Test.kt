package com.nazareech.nutrikey.shared.core.crypto

import com.nazareech.nutrikey.shared.domain.friends.FriendIdentityManager
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CryptoAndSecp256k1Test {

    @Test
    fun sha256AndHkdfMatchOfficialVectors() {
        // FIPS 180-4 SHA-256("abc")
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            HexCodec.encode(Sha256.hash("abc".encodeToByteArray())),
        )
        // SHA-256("")
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            HexCodec.encode(Sha256.hash(ByteArray(0))),
        )

        // RFC 5869 HKDF-SHA256 Test Case 1
        val ikm = HexCodec.decode("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b")
        val salt = HexCodec.decode("000102030405060708090a0b0c")
        val info = HexCodec.decode("f0f1f2f3f4f5f6f7f8f9")
        val okm = Sha256.hkdfSha256(ikm = ikm, salt = salt, info = info, outputLength = 42)
        assertEquals(
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
            HexCodec.encode(okm),
        )
    }

    @Test
    fun aes256GcmMatchesNistSp80038dAndCrossPlatformInterops() {
        // NIST SP 800-38D GCM Test Case 13 (256-bit zero key, 96-bit zero IV, empty plaintext)
        val zeroKey = ByteArray(32)
        val zeroIv = ByteArray(12)
        val pureEmptyTag = PureKotlinAes256Gcm.encrypt(zeroKey, zeroIv, ByteArray(0))
        assertEquals("530f8afbc74536b9a963b4f1c4cb738b", HexCodec.encode(pureEmptyTag))

        // NIST SP 800-38D GCM Test Case 14 (256-bit zero key, 96-bit zero IV, 16-byte zero plaintext)
        val pureZeroBlock = PureKotlinAes256Gcm.encrypt(zeroKey, zeroIv, ByteArray(16))
        assertEquals(
            "cea7403d4d606b6e074ec5d3baf39d18d0d1c8a799996bf0265b98b5d48ab919",
            HexCodec.encode(pureZeroBlock),
        )

        // Cross-platform compatibility: Android JCA (PlatformCrypto) <-> PureKotlinAes256Gcm (iOS)
        val key = Sha256.hash("nutrikey-cross-platform-key".encodeToByteArray())
        val nonce = HexCodec.decode("0102030405060708090a0b0c")
        val aad = "nutrikey:e2ee:v1:alice:bob".encodeToByteArray()
        val plaintext = """{"date":"2026-11-29","caloriesPercent":82.5,"steps":10420}""".encodeToByteArray()

        val encryptedByPlatform = PlatformCrypto.aesGcmEncrypt(key, nonce, plaintext, aad)
        val encryptedByPure = PureKotlinAes256Gcm.encrypt(key, nonce, plaintext, aad)
        assertContentEquals(encryptedByPlatform, encryptedByPure)

        assertContentEquals(plaintext, PureKotlinAes256Gcm.decrypt(key, nonce, encryptedByPlatform, aad))
        assertContentEquals(plaintext, PlatformCrypto.aesGcmDecrypt(key, nonce, encryptedByPure, aad))

        // Tampered tag or wrong AAD must fail
        val tampered = encryptedByPure.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 0x01).toByte() }
        assertFailsWith<IllegalStateException> {
            PureKotlinAes256Gcm.decrypt(key, nonce, tampered, aad)
        }
        assertFailsWith<IllegalStateException> {
            PureKotlinAes256Gcm.decrypt(key, nonce, encryptedByPure, "wrong-aad".encodeToByteArray())
        }
    }

    @Test
    fun secp256k1Bip340MatchesOfficialBitcoinTestVectorsAndRejectsForgeries() {
        // BIP-340 Official Test Vector #0
        val sk0 = HexCodec.decode("0000000000000000000000000000000000000000000000000000000000000003")
        val pk0Expected = "f9308a019258c31049344f85f89d5229b531c845836f99b08601f113bce036f9"
        val aux0 = HexCodec.decode("0000000000000000000000000000000000000000000000000000000000000000")
        val msg0 = HexCodec.decode("0000000000000000000000000000000000000000000000000000000000000000")
        val sig0Expected =
            "e907831f80848d1069a5371b402410364bdf1c5f8307b0084c55f1ce2dca8215" +
                "25f66a4a85ea8b71e482a74f382d2ce5ebeee8fdb2172f477df4900d310536c0"

        val pk0 = Secp256k1.derivePublicKeyXOnly(sk0)
        assertEquals(pk0Expected, HexCodec.encode(pk0))

        val sig0 = Secp256k1.signBip340(msg32 = msg0, privKey32 = sk0, auxRand32 = aux0)
        assertEquals(sig0Expected, HexCodec.encode(sig0))
        assertTrue(Secp256k1.verifyBip340(msg0, pk0, sig0))

        // BIP-340 Official Test Vector #1 (exercises odd-y private key negation)
        val sk1 = HexCodec.decode("b7e151628aed2a6abf7158809cf4f3c762e7160f38b4da56a784d9045190cfef")
        val pk1Expected = "dff1d77f2a671c5f36183726db2341be58feae1da2deced843240f7b502ba659"
        val aux1 = HexCodec.decode("0000000000000000000000000000000000000000000000000000000000000001")
        val msg1 = HexCodec.decode("243f6a8885a308d313198a2e03707344a4093822299f31d0082efa98ec4e6c89")
        val sig1Expected =
            "6896bd60eeae296db48a229ff71dfe071bde413e6d43f917dc8dcf8c78de3341" +
                "8906d11ac976abccb20b091292bff4ea897efcb639ea871cfa95f6de339e4b0a"

        val pk1 = Secp256k1.derivePublicKeyXOnly(sk1)
        assertEquals(pk1Expected, HexCodec.encode(pk1))
        val sig1 = Secp256k1.signBip340(msg32 = msg1, privKey32 = sk1, auxRand32 = aux1)
        assertEquals(sig1Expected, HexCodec.encode(sig1))
        assertTrue(Secp256k1.verifyBip340(msg1, pk1, sig1))

        // Forgery checks: flipped signature byte, altered message, wrong public key
        val forgedSig = sig1.copyOf().apply { this[10] = (this[10].toInt() xor 0x80).toByte() }
        assertFalse(Secp256k1.verifyBip340(msg1, pk1, forgedSig))
        assertFalse(Secp256k1.verifyBip340(msg0, pk1, sig1))
        assertFalse(Secp256k1.verifyBip340(msg1, pk0, sig1))
    }

    @Test
    fun ecdhAndFriendPayloadCryptoRoundTripBetweenAliceAndBobBlocksThirdParty() {
        val alicePriv = Secp256k1.generatePrivateKey()
        val alicePub = Secp256k1.derivePublicKeyXOnly(alicePriv)
        val bobPriv = Secp256k1.generatePrivateKey()
        val bobPub = Secp256k1.derivePublicKeyXOnly(bobPriv)
        val evePriv = Secp256k1.generatePrivateKey()

        // ECDH symmetry regardless of y-parity
        val sharedAB = Secp256k1.computeEcdhSharedSecret(alicePriv, bobPub)
        val sharedBA = Secp256k1.computeEcdhSharedSecret(bobPriv, alicePub)
        assertContentEquals(sharedAB, sharedBA)

        val crypto = FriendPayloadCrypto()
        val payload = FriendDailyProgressPayload(
            date = "2026-11-29",
            caloriesPercent = 86.4,
            proteinPercent = 94.0,
            waterPercent = 75.0,
            steps = 9_450,
            goalAchieved = true,
            caloriesConsumed = 1815,
            calorieTarget = 2100,
            streakDays = 7,
            updatedAtEpochMillis = 1_795_950_000_000L,
        )

        val alicePrivHex = HexCodec.encode(alicePriv)
        val alicePubHex = HexCodec.encode(alicePub)
        val bobPrivHex = HexCodec.encode(bobPriv)
        val bobPubHex = HexCodec.encode(bobPub)
        val evePrivHex = HexCodec.encode(evePriv)

        val envelope = crypto.encrypt(
            payload = payload,
            senderPrivateKeyHex = alicePrivHex,
            recipientPublicKeyHex = bobPubHex,
        ).getOrThrow()

        assertTrue(envelope.startsWith(FriendPayloadCrypto.ENVELOPE_PREFIX))
        assertFalse(envelope.contains("1815"))
        assertFalse(envelope.contains("9450"))

        val decryptedByBob = crypto.decrypt(
            ciphertextEnvelope = envelope,
            recipientPrivateKeyHex = bobPrivHex,
            senderPublicKeyHex = alicePubHex,
        ).getOrThrow()
        assertEquals(payload, decryptedByBob)

        // Third party (Eve) cannot decrypt
        val eveAttempt = crypto.decrypt(
            ciphertextEnvelope = envelope,
            recipientPrivateKeyHex = evePrivHex,
            senderPublicKeyHex = alicePubHex,
        )
        assertTrue(eveAttempt.isFailure)
    }

    @Test
    fun bech32NpubAndFriendInviteDeepLinkValidation() {
        // Official NIP-19 npub vector
        val pubHex = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
        val expectedNpub = "npub180cvv07tjdrrgpa0j7j7tmnyl2yr6yr7l8j4s3evf6u64th6gkwsyjh6w6"
        assertEquals(expectedNpub, Bech32.encodeNpub(HexCodec.decode(pubHex)))
        assertEquals(pubHex, HexCodec.encode(Bech32.decodeNpub(expectedNpub)))

        // Invite link round-trip with Unicode names (uk & pl)
        val ukLink = FriendIdentityManager.buildInviteLink(pubHex, "Олег Коваленко")
        val parsedUk = FriendIdentityManager.parseInviteLink(ukLink).getOrThrow()
        assertEquals(pubHex, parsedUk.publicKeyHex)
        assertEquals("Олег Коваленко", parsedUk.displayName)

        // Legacy `pub=` alias + npub format also supported
        val npubLink = "nutrikey://friend?pub=$expectedNpub&name=%C5%81ukasz"
        val parsedPl = FriendIdentityManager.parseInviteLink(npubLink).getOrThrow()
        assertEquals(pubHex, parsedPl.publicKeyHex)
        assertEquals("Łukasz", parsedPl.displayName)

        // Invalid links strictly rejected
        assertTrue(FriendIdentityManager.parseInviteLink("https://evil.example/friend?pubkey=$pubHex&name=Bob").isFailure)
        assertTrue(FriendIdentityManager.parseInviteLink("nutrikey://dashboard?pubkey=$pubHex&name=Bob").isFailure)
        assertTrue(FriendIdentityManager.parseInviteLink("nutrikey://friend?pubkey=deadbeef&name=Bob").isFailure)
        assertTrue(FriendIdentityManager.parseInviteLink("nutrikey://friend?pubkey=$pubHex&name=%20%20").isFailure)
        assertTrue(FriendIdentityManager.parseInviteLink("nutrikey://friend?pubkey=$pubHex").isFailure)
    }
}
