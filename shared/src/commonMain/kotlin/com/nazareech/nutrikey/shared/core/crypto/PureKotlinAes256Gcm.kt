package com.nazareech.nutrikey.shared.core.crypto

/**
 * Pure Kotlin FIPS 197 AES-256 + NIST SP 800-38D GCM authenticated encryption (12-byte IV, 16-byte tag).
 *
 * Used directly on iOS (avoiding private CommonCrypto SPIs and native JNI binaries) and
 * cross-tested against Android's JCA `AES/GCM/NoPadding` + official NIST vectors in `commonTest`.
 */
object PureKotlinAes256Gcm {

    const val KEY_SIZE_BYTES = 32
    const val NONCE_SIZE_BYTES = 12
    const val TAG_SIZE_BYTES = 16

    private val SBOX = intArrayOf(
        0x63, 0x7c, 0x77, 0x7b, 0xf2, 0x6b, 0x6f, 0xc5, 0x30, 0x01, 0x67, 0x2b, 0xfe, 0xd7, 0xab, 0x76,
        0xca, 0x82, 0xc9, 0x7d, 0xfa, 0x59, 0x47, 0xf0, 0xad, 0xd4, 0xa2, 0xaf, 0x9c, 0xa4, 0x72, 0xc0,
        0xb7, 0xfd, 0x93, 0x26, 0x36, 0x3f, 0xf7, 0xcc, 0x34, 0xa5, 0xe5, 0xf1, 0x71, 0xd8, 0x31, 0x15,
        0x04, 0xc7, 0x23, 0xc3, 0x18, 0x96, 0x05, 0x9a, 0x07, 0x12, 0x80, 0xe2, 0xeb, 0x27, 0xb2, 0x75,
        0x09, 0x83, 0x2c, 0x1a, 0x1b, 0x6e, 0x5a, 0xa0, 0x52, 0x3b, 0xd6, 0xb3, 0x29, 0xe3, 0x2f, 0x84,
        0x53, 0xd1, 0x00, 0xed, 0x20, 0xfc, 0xb1, 0x5b, 0x6a, 0xcb, 0xbe, 0x39, 0x4a, 0x4c, 0x58, 0xcf,
        0xd0, 0xef, 0xaa, 0xfb, 0x43, 0x4d, 0x33, 0x85, 0x45, 0xf9, 0x02, 0x7f, 0x50, 0x3c, 0x9f, 0xa8,
        0x51, 0xa3, 0x40, 0x8f, 0x92, 0x9d, 0x38, 0xf5, 0xbc, 0xb6, 0xda, 0x21, 0x10, 0xff, 0xf3, 0xd2,
        0xcd, 0x0c, 0x13, 0xec, 0x5f, 0x97, 0x44, 0x17, 0xc4, 0xa7, 0x7e, 0x3d, 0x64, 0x5d, 0x19, 0x73,
        0x60, 0x81, 0x4f, 0xdc, 0x22, 0x2a, 0x90, 0x88, 0x46, 0xee, 0xb8, 0x14, 0xde, 0x5e, 0x0b, 0xdb,
        0xe0, 0x32, 0x3a, 0x0a, 0x49, 0x06, 0x24, 0x5c, 0xc2, 0xd3, 0xac, 0x62, 0x91, 0x95, 0xe4, 0x79,
        0xe7, 0xc8, 0x37, 0x6d, 0x8d, 0xd5, 0x4e, 0xa9, 0x6c, 0x56, 0xf4, 0xea, 0x65, 0x7a, 0xae, 0x08,
        0xba, 0x78, 0x25, 0x2e, 0x1c, 0xa6, 0xb4, 0xc6, 0xe8, 0xdd, 0x74, 0x1f, 0x4b, 0xbd, 0x8b, 0x8a,
        0x70, 0x3e, 0xb5, 0x66, 0x48, 0x03, 0xf6, 0x0e, 0x61, 0x35, 0x57, 0xb9, 0x86, 0xc1, 0x1d, 0x9e,
        0xe1, 0xf8, 0x98, 0x11, 0x69, 0xd9, 0x8e, 0x94, 0x9b, 0x1e, 0x87, 0xe9, 0xce, 0x55, 0x28, 0xdf,
        0x8c, 0xa1, 0x89, 0x0d, 0xbf, 0xe6, 0x42, 0x68, 0x41, 0x99, 0x2d, 0x0f, 0xb0, 0x54, 0xbb, 0x16,
    )

    private val RCON = intArrayOf(0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40)

    fun encrypt(
        key32: ByteArray,
        nonce12: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray {
        require(key32.size == KEY_SIZE_BYTES) { "AES-256 key must be 32 bytes" }
        require(nonce12.size == NONCE_SIZE_BYTES) { "GCM nonce must be 12 bytes" }

        val roundKeys = expandKey256(key32)
        val h = encryptBlock(ByteArray(16), roundKeys)

        val j0 = ByteArray(16)
        nonce12.copyInto(j0, destinationOffset = 0)
        j0[15] = 1

        val ciphertext = gctr(roundKeys, incrementCounter32(j0), plaintext)
        val authHash = ghash(h, aad, ciphertext)
        val tagMask = encryptBlock(j0, roundKeys)
        val tag = ByteArray(TAG_SIZE_BYTES) { i ->
            (authHash[i].toInt() xor tagMask[i].toInt()).toByte()
        }

        val out = ByteArray(ciphertext.size + TAG_SIZE_BYTES)
        ciphertext.copyInto(out, destinationOffset = 0)
        tag.copyInto(out, destinationOffset = ciphertext.size)
        return out
    }

    fun decrypt(
        key32: ByteArray,
        nonce12: ByteArray,
        ciphertextWithTag: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray {
        require(key32.size == KEY_SIZE_BYTES) { "AES-256 key must be 32 bytes" }
        require(nonce12.size == NONCE_SIZE_BYTES) { "GCM nonce must be 12 bytes" }
        require(ciphertextWithTag.size >= TAG_SIZE_BYTES) { "Ciphertext too short to contain GCM tag" }

        val ciphertextLen = ciphertextWithTag.size - TAG_SIZE_BYTES
        val ciphertext = ciphertextWithTag.copyOfRange(0, ciphertextLen)
        val providedTag = ciphertextWithTag.copyOfRange(ciphertextLen, ciphertextWithTag.size)

        val roundKeys = expandKey256(key32)
        val h = encryptBlock(ByteArray(16), roundKeys)

        val j0 = ByteArray(16)
        nonce12.copyInto(j0, destinationOffset = 0)
        j0[15] = 1

        val authHash = ghash(h, aad, ciphertext)
        val tagMask = encryptBlock(j0, roundKeys)
        var diff = 0
        for (i in 0 until TAG_SIZE_BYTES) {
            val expectedByte = authHash[i].toInt() xor tagMask[i].toInt()
            diff = diff or ((expectedByte and 0xFF) xor (providedTag[i].toInt() and 0xFF))
        }
        if (diff != 0) {
            throw IllegalStateException("AES-256-GCM authentication tag verification failed")
        }

        return gctr(roundKeys, incrementCounter32(j0), ciphertext)
    }

    private fun gctr(roundKeys: IntArray, initialCounter: ByteArray, input: ByteArray): ByteArray {
        if (input.isEmpty()) return ByteArray(0)
        val output = ByteArray(input.size)
        var counter = initialCounter.copyOf()
        var offset = 0
        while (offset < input.size) {
            val keystream = encryptBlock(counter, roundKeys)
            val blockLen = minOf(16, input.size - offset)
            for (i in 0 until blockLen) {
                output[offset + i] = (input[offset + i].toInt() xor keystream[i].toInt()).toByte()
            }
            offset += blockLen
            if (offset < input.size) {
                counter = incrementCounter32(counter)
            }
        }
        return output
    }

    private fun incrementCounter32(counter: ByteArray): ByteArray {
        val next = counter.copyOf()
        var carry = 1
        for (i in 15 downTo 12) {
            val sum = (next[i].toInt() and 0xFF) + carry
            next[i] = (sum and 0xFF).toByte()
            carry = sum ushr 8
        }
        return next
    }

    private fun ghash(h: ByteArray, aad: ByteArray, ciphertext: ByteArray): ByteArray {
        val y = ByteArray(16)

        fun updateBlocks(data: ByteArray) {
            var offset = 0
            while (offset < data.size) {
                val len = minOf(16, data.size - offset)
                for (i in 0 until len) {
                    y[i] = (y[i].toInt() xor data[offset + i].toInt()).toByte()
                }
                gf128Multiply(y, h).copyInto(y)
                offset += 16
            }
        }

        updateBlocks(aad)
        updateBlocks(ciphertext)

        val lenBlock = ByteArray(16)
        writeLongBigEndian(lenBlock, 0, aad.size.toLong() * 8L)
        writeLongBigEndian(lenBlock, 8, ciphertext.size.toLong() * 8L)
        for (i in 0 until 16) {
            y[i] = (y[i].toInt() xor lenBlock[i].toInt()).toByte()
        }
        return gf128Multiply(y, h)
    }

    private fun gf128Multiply(x: ByteArray, y: ByteArray): ByteArray {
        var zHi = 0UL
        var zLo = 0UL
        var vHi = readULongBigEndian(y, 0)
        var vLo = readULongBigEndian(y, 8)

        for (byteIndex in 0 until 16) {
            val curByte = x[byteIndex].toInt() and 0xFF
            for (bit in 7 downTo 0) {
                if (((curByte ushr bit) and 1) != 0) {
                    zHi = zHi xor vHi
                    zLo = zLo xor vLo
                }
                val lsb = (vLo and 1UL) != 0UL
                vLo = (vLo shr 1) or (vHi shl 63)
                vHi = vHi shr 1
                if (lsb) {
                    vHi = vHi xor 0xE100000000000000UL
                }
            }
        }

        val out = ByteArray(16)
        writeLongBigEndian(out, 0, zHi.toLong())
        writeLongBigEndian(out, 8, zLo.toLong())
        return out
    }

    private fun expandKey256(key: ByteArray): IntArray {
        // 15 round keys * 4 words = 60 words
        val w = IntArray(60)
        for (i in 0 until 8) {
            w[i] = ((key[i * 4].toInt() and 0xFF) shl 24) or
                ((key[i * 4 + 1].toInt() and 0xFF) shl 16) or
                ((key[i * 4 + 2].toInt() and 0xFF) shl 8) or
                (key[i * 4 + 3].toInt() and 0xFF)
        }
        for (i in 8 until 60) {
            var temp = w[i - 1]
            if (i % 8 == 0) {
                temp = subWord(temp.rotateLeft(8)) xor (RCON[i / 8 - 1] shl 24)
            } else if (i % 8 == 4) {
                temp = subWord(temp)
            }
            w[i] = w[i - 8] xor temp
        }
        return w
    }

    private fun subWord(word: Int): Int =
        (SBOX[(word ushr 24) and 0xFF] shl 24) or
            (SBOX[(word ushr 16) and 0xFF] shl 16) or
            (SBOX[(word ushr 8) and 0xFF] shl 8) or
            SBOX[word and 0xFF]

    private fun encryptBlock(input: ByteArray, roundKeys: IntArray): ByteArray {
        val state = IntArray(16) { input[it].toInt() and 0xFF }
        addRoundKey(state, roundKeys, 0)

        for (round in 1..13) {
            for (i in 0 until 16) state[i] = SBOX[state[i]]
            shiftRows(state)
            mixColumns(state)
            addRoundKey(state, roundKeys, round)
        }

        for (i in 0 until 16) state[i] = SBOX[state[i]]
        shiftRows(state)
        addRoundKey(state, roundKeys, 14)

        return ByteArray(16) { state[it].toByte() }
    }

    private fun addRoundKey(state: IntArray, roundKeys: IntArray, round: Int) {
        val base = round * 4
        for (col in 0 until 4) {
            val k = roundKeys[base + col]
            val c = col * 4
            state[c] = state[c] xor ((k ushr 24) and 0xFF)
            state[c + 1] = state[c + 1] xor ((k ushr 16) and 0xFF)
            state[c + 2] = state[c + 2] xor ((k ushr 8) and 0xFF)
            state[c + 3] = state[c + 3] xor (k and 0xFF)
        }
    }

    private fun shiftRows(s: IntArray) {
        // Row 1: shift left by 1 (indices 1, 5, 9, 13)
        var t = s[1]
        s[1] = s[5]
        s[5] = s[9]
        s[9] = s[13]
        s[13] = t

        // Row 2: shift left by 2 (indices 2, 6, 10, 14)
        t = s[2]
        s[2] = s[10]
        s[10] = t
        t = s[6]
        s[6] = s[14]
        s[14] = t

        // Row 3: shift left by 3 (indices 3, 7, 11, 15)
        t = s[15]
        s[15] = s[11]
        s[11] = s[7]
        s[7] = s[3]
        s[3] = t
    }

    private fun mixColumns(s: IntArray) {
        for (col in 0 until 4) {
            val c = col * 4
            val a0 = s[c]
            val a1 = s[c + 1]
            val a2 = s[c + 2]
            val a3 = s[c + 3]

            s[c] = xtime(a0) xor xtime(a1) xor a1 xor a2 xor a3
            s[c + 1] = a0 xor xtime(a1) xor xtime(a2) xor a2 xor a3
            s[c + 2] = a0 xor a1 xor xtime(a2) xor xtime(a3) xor a3
            s[c + 3] = xtime(a0) xor a0 xor a1 xor a2 xor xtime(a3)
        }
    }

    private fun xtime(b: Int): Int {
        val shifted = b shl 1
        return if ((shifted and 0x100) != 0) (shifted xor 0x11B) and 0xFF else shifted and 0xFF
    }

    private fun readULongBigEndian(src: ByteArray, offset: Int): ULong {
        var result = 0UL
        for (i in 0 until 8) {
            result = (result shl 8) or (src[offset + i].toInt() and 0xFF).toULong()
        }
        return result
    }

    private fun writeLongBigEndian(dst: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 8) {
            dst[offset + i] = ((value ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }
    }
}
