package com.nazareech.nutrikey.shared.core.crypto

/**
 * Pure Kotlin FIPS 180-4 SHA-256, RFC 2104 HMAC-SHA256, RFC 5869 HKDF-SHA256,
 * and BIP-340 tagged hash — zero platform/JNI dependencies.
 */
object Sha256 {

    private val K = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(),
        0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3,
        0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc,
        0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(),
        0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
        0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(),
        0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5,
        0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(),
        0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
    )

    private const val BLOCK_SIZE = 64
    private const val DIGEST_SIZE = 32

    fun hash(data: ByteArray): ByteArray {
        val totalLen = data.size
        val bitLen = totalLen.toLong() * 8L
        val padLen = ((56 - (totalLen + 1) % 64) + 64) % 64
        val padded = ByteArray(totalLen + 1 + padLen + 8)
        data.copyInto(padded)
        padded[totalLen] = 0x80.toByte()
        for (i in 0 until 8) {
            padded[padded.size - 1 - i] = ((bitLen ushr (i * 8)) and 0xFFL).toByte()
        }

        var h0 = 0x6a09e667
        var h1 = 0xbb67ae85.toInt()
        var h2 = 0x3c6ef372
        var h3 = 0xa54ff53a.toInt()
        var h4 = 0x510e527f
        var h5 = 0x9b05688c.toInt()
        var h6 = 0x1f83d9ab
        var h7 = 0x5be0cd19

        val w = IntArray(64)
        var offset = 0
        while (offset < padded.size) {
            for (i in 0 until 16) {
                val base = offset + i * 4
                w[i] = ((padded[base].toInt() and 0xFF) shl 24) or
                    ((padded[base + 1].toInt() and 0xFF) shl 16) or
                    ((padded[base + 2].toInt() and 0xFF) shl 8) or
                    (padded[base + 3].toInt() and 0xFF)
            }
            for (i in 16 until 64) {
                val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
                val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }

            var a = h0
            var b = h1
            var c = h2
            var d = h3
            var e = h4
            var f = h5
            var g = h6
            var h = h7

            for (i in 0 until 64) {
                val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
                val ch = (e and f) xor (e.inv() and g)
                val temp1 = h + s1 + ch + K[i] + w[i]
                val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val temp2 = s0 + maj

                h = g
                g = f
                f = e
                e = d + temp1
                d = c
                c = b
                b = a
                a = temp1 + temp2
            }

            h0 += a
            h1 += b
            h2 += c
            h3 += d
            h4 += e
            h5 += f
            h6 += g
            h7 += h

            offset += BLOCK_SIZE
        }

        val out = ByteArray(DIGEST_SIZE)
        writeIntBigEndian(out, 0, h0)
        writeIntBigEndian(out, 4, h1)
        writeIntBigEndian(out, 8, h2)
        writeIntBigEndian(out, 12, h3)
        writeIntBigEndian(out, 16, h4)
        writeIntBigEndian(out, 20, h5)
        writeIntBigEndian(out, 24, h6)
        writeIntBigEndian(out, 28, h7)
        return out
    }

    fun hashConcat(vararg parts: ByteArray): ByteArray {
        val total = parts.sumOf { it.size }
        val combined = ByteArray(total)
        var pos = 0
        for (part in parts) {
            part.copyInto(combined, destinationOffset = pos)
            pos += part.size
        }
        return hash(combined)
    }

    fun taggedHash(tag: String, vararg parts: ByteArray): ByteArray {
        val tagHash = hash(tag.encodeToByteArray())
        val total = tagHash.size * 2 + parts.sumOf { it.size }
        val buffer = ByteArray(total)
        tagHash.copyInto(buffer, destinationOffset = 0)
        tagHash.copyInto(buffer, destinationOffset = tagHash.size)
        var pos = tagHash.size * 2
        for (part in parts) {
            part.copyInto(buffer, destinationOffset = pos)
            pos += part.size
        }
        return hash(buffer)
    }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val normalizedKey = if (key.size > BLOCK_SIZE) hash(key) else key
        val kPad = ByteArray(BLOCK_SIZE)
        normalizedKey.copyInto(kPad)

        val oKeyPad = ByteArray(BLOCK_SIZE) { i -> (kPad[i].toInt() xor 0x5c).toByte() }
        val iKeyPad = ByteArray(BLOCK_SIZE) { i -> (kPad[i].toInt() xor 0x36).toByte() }

        val inner = hashConcat(iKeyPad, data)
        return hashConcat(oKeyPad, inner)
    }

    fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        outputLength: Int = DIGEST_SIZE,
    ): ByteArray {
        require(outputLength in 1..(255 * DIGEST_SIZE)) {
            "HKDF outputLength must be in 1..${255 * DIGEST_SIZE}, was $outputLength"
        }
        val effectiveSalt = if (salt.isEmpty()) ByteArray(DIGEST_SIZE) else salt
        val prk = hmacSha256(effectiveSalt, ikm)

        val okm = ByteArray(outputLength)
        var previousBlock = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < outputLength) {
            val input = ByteArray(previousBlock.size + info.size + 1)
            previousBlock.copyInto(input, destinationOffset = 0)
            info.copyInto(input, destinationOffset = previousBlock.size)
            input[input.lastIndex] = counter.toByte()
            previousBlock = hmacSha256(prk, input)

            val toCopy = minOf(DIGEST_SIZE, outputLength - offset)
            previousBlock.copyInto(okm, destinationOffset = offset, startIndex = 0, endIndex = toCopy)
            offset += toCopy
            counter += 1
        }
        return okm
    }

    private fun writeIntBigEndian(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = (value ushr 24).toByte()
        dst[offset + 1] = (value ushr 16).toByte()
        dst[offset + 2] = (value ushr 8).toByte()
        dst[offset + 3] = value.toByte()
    }
}

object HexCodec {
    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    fun encode(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return out.concatToString()
    }

    fun decode(hex: String): ByteArray {
        val cleaned = hex.trim()
        require(cleaned.length % 2 == 0) { "Hex string length must be even, was ${cleaned.length}" }
        val result = ByteArray(cleaned.length / 2)
        for (i in result.indices) {
            val hi = hexDigit(cleaned[i * 2])
            val lo = hexDigit(cleaned[i * 2 + 1])
            result[i] = ((hi shl 4) or lo).toByte()
        }
        return result
    }

    fun isValidHex(hex: String, expectedBytes: Int): Boolean {
        val cleaned = hex.trim()
        if (cleaned.length != expectedBytes * 2) return false
        return cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> throw IllegalArgumentException("Invalid hex character: '$c'")
    }
}
