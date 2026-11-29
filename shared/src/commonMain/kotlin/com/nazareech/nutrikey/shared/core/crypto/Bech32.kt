package com.nazareech.nutrikey.shared.core.crypto

/**
 * Pure Kotlin BIP-173 Bech32 codec for Nostr NIP-19 `npub` encoding/decoding.
 */
object Bech32 {

    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private val GENERATOR = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)

    const val NPUB_HRP = "npub"

    fun encodeNpub(publicKey32: ByteArray): String {
        require(publicKey32.size == 32) { "Nostr x-only public key must be 32 bytes" }
        return encode(NPUB_HRP, convertBits(publicKey32, fromBits = 8, toBits = 5, pad = true))
    }

    fun decodeNpub(npub: String): ByteArray {
        val (hrp, words) = decode(npub)
        require(hrp == NPUB_HRP) { "Expected hrp='$NPUB_HRP', was '$hrp'" }
        val bytes = convertBits(words, fromBits = 5, toBits = 8, pad = false)
        require(bytes.size == 32) { "Decoded npub must be 32 bytes, was ${bytes.size}" }
        return bytes
    }

    fun encode(hrp: String, data5Bit: ByteArray): String {
        val normalizedHrp = hrp.lowercase()
        val checksum = createChecksum(normalizedHrp, data5Bit)
        val sb = StringBuilder(normalizedHrp.length + 1 + data5Bit.size + checksum.size)
        sb.append(normalizedHrp)
        sb.append('1')
        for (b in data5Bit) sb.append(CHARSET[b.toInt() and 0x1F])
        for (b in checksum) sb.append(CHARSET[b.toInt() and 0x1F])
        return sb.toString()
    }

    fun decode(bech32: String): Pair<String, ByteArray> {
        val trimmed = bech32.trim()
        require(trimmed.length in 8..90) { "Invalid Bech32 length" }
        val hasLower = trimmed.any { it in 'a'..'z' }
        val hasUpper = trimmed.any { it in 'A'..'Z' }
        require(!(hasLower && hasUpper)) { "Mixed case Bech32 string is invalid" }

        val lower = trimmed.lowercase()
        val sepIndex = lower.lastIndexOf('1')
        require(sepIndex >= 1 && sepIndex + 7 <= lower.length) { "Invalid Bech32 separator position" }

        val hrp = lower.substring(0, sepIndex)
        val dataPart = lower.substring(sepIndex + 1)
        val values = ByteArray(dataPart.length) { idx ->
            val pos = CHARSET.indexOf(dataPart[idx])
            require(pos >= 0) { "Invalid Bech32 character '${dataPart[idx]}'" }
            pos.toByte()
        }
        require(verifyChecksum(hrp, values)) { "Invalid Bech32 checksum" }
        return hrp to values.copyOfRange(0, values.size - 6)
    }

    private fun polymod(values: IntArray): Int {
        var chk = 1
        for (v in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0 until 5) {
                if (((top ushr i) and 1) != 0) {
                    chk = chk xor GENERATOR[i]
                }
            }
        }
        return chk
    }

    private fun hrpExpand(hrp: String): IntArray {
        val out = IntArray(hrp.length * 2 + 1)
        for (i in hrp.indices) {
            out[i] = hrp[i].code ushr 5
            out[hrp.length + 1 + i] = hrp[i].code and 31
        }
        out[hrp.length] = 0
        return out
    }

    private fun verifyChecksum(hrp: String, values: ByteArray): Boolean {
        val expanded = hrpExpand(hrp)
        val combined = IntArray(expanded.size + values.size)
        expanded.copyInto(combined)
        for (i in values.indices) combined[expanded.size + i] = values[i].toInt() and 0xFF
        return polymod(combined) == 1
    }

    private fun createChecksum(hrp: String, data: ByteArray): ByteArray {
        val expanded = hrpExpand(hrp)
        val combined = IntArray(expanded.size + data.size + 6)
        expanded.copyInto(combined)
        for (i in data.indices) combined[expanded.size + i] = data[i].toInt() and 0xFF
        val mod = polymod(combined) xor 1
        return ByteArray(6) { i -> ((mod ushr (5 * (5 - i))) and 31).toByte() }
    }

    private fun convertBits(
        data: ByteArray,
        fromBits: Int,
        toBits: Int,
        pad: Boolean,
    ): ByteArray {
        var acc = 0
        var bits = 0
        val maxv = (1 shl toBits) - 1
        val result = ArrayList<Byte>((data.size * fromBits + toBits - 1) / toBits)
        for (b in data) {
            val value = b.toInt() and 0xFF
            require((value ushr fromBits) == 0) { "Invalid input word for convertBits" }
            acc = (acc shl fromBits) or value
            bits += fromBits
            while (bits >= toBits) {
                bits -= toBits
                result.add(((acc ushr bits) and maxv).toByte())
            }
        }
        if (pad) {
            if (bits > 0) {
                result.add(((acc shl (toBits - bits)) and maxv).toByte())
            }
        } else {
            require(bits < fromBits && ((acc shl (toBits - bits)) and maxv) == 0) {
                "Invalid Bech32 padding bits"
            }
        }
        return ByteArray(result.size) { result[it] }
    }
}
