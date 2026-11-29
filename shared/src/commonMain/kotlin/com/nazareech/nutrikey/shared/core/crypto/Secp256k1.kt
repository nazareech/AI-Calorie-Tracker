package com.nazareech.nutrikey.shared.core.crypto

/**
 * Pure Kotlin secp256k1 elliptic curve implementation for Nostr (NIP-01 / BIP-340 / ECDH):
 * - Private key generation & validation (`1 <= d < n`)
 * - BIP-340 x-only public key derivation (32 bytes)
 * - BIP-340 Schnorr signature generation & verification (64 bytes)
 * - Symmetric x-only ECDH shared secret (`(d * liftX(peerPubX)).x`, 32 bytes)
 *
 * Zero JNI / native `.dll` dependencies — runs identically on Android, iOS, and Windows JVM tests.
 */
@OptIn(ExperimentalUnsignedTypes::class)
object Secp256k1 {

    const val PRIVATE_KEY_SIZE = 32
    const val PUBLIC_KEY_X_ONLY_SIZE = 32
    const val SIGNATURE_SIZE = 64

    private const val MASK32: ULong = 0xFFFFFFFFUL
    private const val SECP_P_LOW_REDUCTION: ULong = 977UL

    // Field prime p = 2^256 - 2^32 - 977
    private val P = U256.fromHex("fffffffffffffffffffffffffffffffffffffffffffffffffffffffefffffc2f")

    // p - 2 (Fermat modular inverse exponent)
    private val P_MINUS_2 = U256.fromHex("fffffffffffffffffffffffffffffffffffffffffffffffffffffffefffffc2d")

    // (p + 1) / 4 (modular square root exponent since p ≡ 3 mod 4)
    private val P_PLUS_1_DIV_4 = U256.fromHex("3fffffffffffffffffffffffffffffffffffffffffffffffffffffffbfffff0c")

    // Curve order n
    private val N = U256.fromHex("fffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364141")

    private val ZERO = U256.zero()
    private val ONE = U256.of(1UL)
    private val SEVEN = U256.of(7UL)

    // Generator point G
    private val GX = U256.fromHex("79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798")
    private val GY = U256.fromHex("483ada7726a3c4655da4fbfc0e1108a8fd17b448a68554199c47d08ffb10d4b8")
    private val G = JacPoint(GX, GY, ONE, isInfinity = false)

    fun generatePrivateKey(
        randomBytesProvider: (Int) -> ByteArray = PlatformCrypto::secureRandomBytes,
    ): ByteArray {
        while (true) {
            val candidate = randomBytesProvider(PRIVATE_KEY_SIZE)
            if (isValidPrivateKey(candidate)) {
                return candidate
            }
        }
    }

    fun isValidPrivateKey(privKey32: ByteArray): Boolean {
        if (privKey32.size != PRIVATE_KEY_SIZE) return false
        val d = U256.fromBytes(privKey32)
        return !d.isZero() && d < N
    }

    fun isValidXOnlyPublicKey(pubKey32: ByteArray): Boolean {
        if (pubKey32.size != PUBLIC_KEY_X_ONLY_SIZE) return false
        return liftX(pubKey32) != null
    }

    fun derivePublicKeyXOnly(privKey32: ByteArray): ByteArray {
        val d = parseValidPrivateScalar(privKey32)
        val point = scalarMultiply(d, G).toAffine()
            ?: throw IllegalStateException("Derived point at infinity")
        return point.x.toBytes()
    }

    /**
     * Computes symmetric 32-byte ECDH shared x-coordinate between [myPrivKey32] and a peer's
     * 32-byte x-only Nostr public key [peerPubKeyXOnly32].
     *
     * Because `liftX(pubX) = ±d_peer * G`, `x(d_my * liftX(pub_peer)) == x(d_peer * liftX(pub_my))`
     * regardless of y-parity.
     */
    fun computeEcdhSharedSecret(
        myPrivKey32: ByteArray,
        peerPubKeyXOnly32: ByteArray,
    ): ByteArray {
        val d = parseValidPrivateScalar(myPrivKey32)
        val peerAffine = liftX(peerPubKeyXOnly32)
            ?: throw IllegalArgumentException("Invalid secp256k1 x-only public key")
        val shared = scalarMultiply(d, peerAffine.toJacobian()).toAffine()
            ?: throw IllegalStateException("ECDH resulted in point at infinity")
        return shared.x.toBytes()
    }

    /**
     * Generates a 64-byte BIP-340 Schnorr signature for a 32-byte message hash [msg32].
     */
    fun signBip340(
        msg32: ByteArray,
        privKey32: ByteArray,
        auxRand32: ByteArray = PlatformCrypto.secureRandomBytes(32),
    ): ByteArray {
        require(msg32.size == 32) { "BIP-340 message must be 32 bytes" }
        require(auxRand32.size == 32) { "BIP-340 auxRand must be 32 bytes" }

        val dPrime = parseValidPrivateScalar(privKey32)
        val pPoint = scalarMultiply(dPrime, G).toAffine()
            ?: throw IllegalStateException("Public key point at infinity")

        val d = if (pPoint.y.isEven()) dPrime else modSubN(N, dPrime)
        val pxBytes = pPoint.x.toBytes()
        val dBytes = d.toBytes()

        val auxHash = Sha256.taggedHash("BIP0340/aux", auxRand32)
        val t = ByteArray(32) { i -> (dBytes[i].toInt() xor auxHash[i].toInt()).toByte() }
        val rand = Sha256.taggedHash("BIP0340/nonce", t, pxBytes, msg32)

        val kPrime = reduceModN(U256.fromBytes(rand))
        if (kPrime.isZero()) {
            throw IllegalStateException("BIP-340 derived zero nonce k'")
        }

        val rPoint = scalarMultiply(kPrime, G).toAffine()
            ?: throw IllegalStateException("Nonce point at infinity")
        val k = if (rPoint.y.isEven()) kPrime else modSubN(N, kPrime)
        val rxBytes = rPoint.x.toBytes()

        val e = reduceModN(
            U256.fromBytes(Sha256.taggedHash("BIP0340/challenge", rxBytes, pxBytes, msg32)),
        )
        val s = modAddN(k, modMulN(e, d))

        val sig = ByteArray(SIGNATURE_SIZE)
        rxBytes.copyInto(sig, destinationOffset = 0)
        s.toBytes().copyInto(sig, destinationOffset = 32)
        return sig
    }

    /**
     * Verifies a 64-byte BIP-340 Schnorr signature [sig64] against a 32-byte message hash [msg32]
     * and 32-byte x-only public key [pubKeyXOnly32].
     */
    fun verifyBip340(
        msg32: ByteArray,
        pubKeyXOnly32: ByteArray,
        sig64: ByteArray,
    ): Boolean {
        if (msg32.size != 32 || pubKeyXOnly32.size != PUBLIC_KEY_X_ONLY_SIZE || sig64.size != SIGNATURE_SIZE) {
            return false
        }

        val pPoint = liftX(pubKeyXOnly32) ?: return false
        val rBytes = sig64.copyOfRange(0, 32)
        val sBytes = sig64.copyOfRange(32, 64)

        val r = U256.fromBytes(rBytes)
        val s = U256.fromBytes(sBytes)
        if (r >= P || s >= N) return false

        val e = reduceModN(
            U256.fromBytes(Sha256.taggedHash("BIP0340/challenge", rBytes, pubKeyXOnly32, msg32)),
        )

        val sG = scalarMultiply(s, G)
        val rJac = if (e.isZero()) {
            sG
        } else {
            val negE = modSubN(N, e)
            val negEP = scalarMultiply(negE, pPoint.toJacobian())
            pointAdd(sG, negEP)
        }

        val rAffine = rJac.toAffine() ?: return false
        if (!rAffine.y.isEven()) return false
        return rAffine.x == r
    }

    private fun parseValidPrivateScalar(privKey32: ByteArray): U256 {
        require(privKey32.size == PRIVATE_KEY_SIZE) { "Private key must be 32 bytes" }
        val d = U256.fromBytes(privKey32)
        require(!d.isZero() && d < N) { "Private key scalar out of valid range [1, n-1]" }
        return d
    }

    private fun liftX(xBytes32: ByteArray): AffinePoint? {
        if (xBytes32.size != 32) return null
        val x = U256.fromBytes(xBytes32)
        if (x >= P) return null

        val x2 = modMulP(x, x)
        val x3 = modMulP(x2, x)
        val c = modAddP(x3, SEVEN)
        val yCandidate = modPowP(c, P_PLUS_1_DIV_4)
        if (modMulP(yCandidate, yCandidate) != c) return null

        val yEven = if (yCandidate.isEven()) yCandidate else modSubP(P, yCandidate)
        return AffinePoint(x, yEven)
    }

    // --- Elliptic curve point operations in Jacobian coordinates (y^2 = x^3 + 7) ---

    private data class AffinePoint(val x: U256, val y: U256) {
        fun toJacobian(): JacPoint = JacPoint(x, y, ONE, isInfinity = false)
    }

    private data class JacPoint(
        val x: U256,
        val y: U256,
        val z: U256,
        val isInfinity: Boolean,
    ) {
        fun toAffine(): AffinePoint? {
            if (isInfinity || z.isZero()) return null
            val zInv = modInvP(z)
            val zInv2 = modMulP(zInv, zInv)
            val zInv3 = modMulP(zInv2, zInv)
            return AffinePoint(
                x = modMulP(x, zInv2),
                y = modMulP(y, zInv3),
            )
        }

        companion object {
            val INFINITY = JacPoint(ZERO, ZERO, ZERO, isInfinity = true)
        }
    }

    private fun pointDouble(p: JacPoint): JacPoint {
        if (p.isInfinity || p.y.isZero()) return JacPoint.INFINITY

        val a = modMulP(p.x, p.x)
        val b = modMulP(p.y, p.y)
        val c = modMulP(b, b)

        val xPlusB = modAddP(p.x, b)
        val dHalf = modSubP(modSubP(modMulP(xPlusB, xPlusB), a), c)
        val d = modAddP(dHalf, dHalf)

        val e = modAddP(modAddP(a, a), a)
        val f = modMulP(e, e)

        val twoD = modAddP(d, d)
        val x3 = modSubP(f, twoD)

        val twoC = modAddP(c, c)
        val fourC = modAddP(twoC, twoC)
        val eightC = modAddP(fourC, fourC)
        val y3 = modSubP(modMulP(e, modSubP(d, x3)), eightC)

        val yz = modMulP(p.y, p.z)
        val z3 = modAddP(yz, yz)

        return JacPoint(x3, y3, z3, isInfinity = false)
    }

    private fun pointAdd(p1: JacPoint, p2: JacPoint): JacPoint {
        if (p1.isInfinity) return p2
        if (p2.isInfinity) return p1

        val z1Sq = modMulP(p1.z, p1.z)
        val z2Sq = modMulP(p2.z, p2.z)
        val u1 = modMulP(p1.x, z2Sq)
        val u2 = modMulP(p2.x, z1Sq)
        val s1 = modMulP(p1.y, modMulP(p2.z, z2Sq))
        val s2 = modMulP(p2.y, modMulP(p1.z, z1Sq))

        if (u1 == u2) {
            return if (s1 == s2) pointDouble(p1) else JacPoint.INFINITY
        }

        val h = modSubP(u2, u1)
        val r = modSubP(s2, s1)
        val h2 = modMulP(h, h)
        val h3 = modMulP(h, h2)
        val v = modMulP(u1, h2)

        val twoV = modAddP(v, v)
        val x3 = modSubP(modSubP(modMulP(r, r), h3), twoV)
        val y3 = modSubP(modMulP(r, modSubP(v, x3)), modMulP(s1, h3))
        val z3 = modMulP(h, modMulP(p1.z, p2.z))

        return JacPoint(x3, y3, z3, isInfinity = false)
    }

    private fun scalarMultiply(scalar: U256, base: JacPoint): JacPoint {
        if (scalar.isZero() || base.isInfinity) return JacPoint.INFINITY
        var result = JacPoint.INFINITY
        var addend = base
        for (bitIndex in 0 until 256) {
            if (scalar.testBit(bitIndex)) {
                result = pointAdd(result, addend)
            }
            addend = pointDouble(addend)
        }
        return result
    }

    // --- Field F_p arithmetic ---

    private fun modAddP(a: U256, b: U256): U256 {
        val (sum, carry) = rawAdd(a, b)
        return if (carry > 0UL || sum >= P) rawSubIgnoringBorrow(sum, P) else sum
    }

    private fun modSubP(a: U256, b: U256): U256 =
        if (a >= b) rawSubIgnoringBorrow(a, b) else rawSubIgnoringBorrow(P, rawSubIgnoringBorrow(b, a))

    private fun modMulP(a: U256, b: U256): U256 {
        val prod = ULongArray(16)
        for (i in 0 until 8) {
            val ai = a.w[i]
            var carry = 0UL
            for (j in 0 until 8) {
                val t = prod[i + j] + ai * b.w[j] + carry
                prod[i + j] = t and MASK32
                carry = t shr 32
            }
            prod[i + 8] = carry
        }
        return reduceModP(prod)
    }

    private fun reduceModP(prod16: ULongArray): U256 {
        val t = ULongArray(10)
        var carry = 0UL
        for (i in 0 until 8) {
            val h = prod16[i + 8]
            val prevH = if (i > 0) prod16[i + 7] else 0UL
            val sum = prod16[i] + h * SECP_P_LOW_REDUCTION + prevH + carry
            t[i] = sum and MASK32
            carry = sum shr 32
        }
        val sum8 = prod16[15] + carry
        t[8] = sum8 and MASK32
        t[9] = sum8 shr 32

        val out = ULongArray(8)
        var c = 0UL
        var s = t[0] + t[8] * SECP_P_LOW_REDUCTION
        out[0] = s and MASK32
        c = s shr 32

        s = t[1] + t[8] + t[9] * SECP_P_LOW_REDUCTION + c
        out[1] = s and MASK32
        c = s shr 32

        s = t[2] + t[9] + c
        out[2] = s and MASK32
        c = s shr 32

        for (i in 3 until 8) {
            s = t[i] + c
            out[i] = s and MASK32
            c = s shr 32
        }

        while (c > 0UL) {
            val fold = c
            c = 0UL
            var x = out[0] + fold * SECP_P_LOW_REDUCTION
            out[0] = x and MASK32
            var cc = x shr 32

            x = out[1] + fold + cc
            out[1] = x and MASK32
            cc = x shr 32

            for (i in 2 until 8) {
                if (cc == 0UL) break
                x = out[i] + cc
                out[i] = x and MASK32
                cc = x shr 32
            }
            c = cc
        }

        var result = U256(out)
        while (result >= P) {
            result = rawSubIgnoringBorrow(result, P)
        }
        return result
    }

    private fun modPowP(base: U256, exp: U256): U256 {
        var result = ONE
        var cur = base
        for (bitIndex in 0 until 256) {
            if (exp.testBit(bitIndex)) {
                result = modMulP(result, cur)
            }
            cur = modMulP(cur, cur)
        }
        return result
    }

    private fun modInvP(a: U256): U256 = modPowP(a, P_MINUS_2)

    // --- Scalar field F_n arithmetic ---

    private fun reduceModN(a: U256): U256 =
        if (a >= N) rawSubIgnoringBorrow(a, N) else a

    private fun modAddN(a: U256, b: U256): U256 {
        val (sum, carry) = rawAdd(a, b)
        return if (carry > 0UL || sum >= N) rawSubIgnoringBorrow(sum, N) else sum
    }

    private fun modSubN(a: U256, b: U256): U256 =
        if (a >= b) rawSubIgnoringBorrow(a, b) else rawSubIgnoringBorrow(N, rawSubIgnoringBorrow(b, a))

    private fun modMulN(a: U256, b: U256): U256 {
        var result = ZERO
        var cur = reduceModN(a)
        val multiplier = reduceModN(b)
        for (bitIndex in 0 until 256) {
            if (multiplier.testBit(bitIndex)) {
                result = modAddN(result, cur)
            }
            cur = modAddN(cur, cur)
        }
        return result
    }

    // --- Raw 256-bit unsigned integer helpers ---

    private fun rawAdd(a: U256, b: U256): Pair<U256, ULong> {
        val out = ULongArray(8)
        var carry = 0UL
        for (i in 0 until 8) {
            val s = a.w[i] + b.w[i] + carry
            out[i] = s and MASK32
            carry = s shr 32
        }
        return U256(out) to carry
    }

    private fun rawSubIgnoringBorrow(a: U256, b: U256): U256 {
        val out = ULongArray(8)
        var borrow = 0UL
        for (i in 0 until 8) {
            val ai = a.w[i]
            val bi = b.w[i] + borrow
            if (ai >= bi) {
                out[i] = ai - bi
                borrow = 0UL
            } else {
                out[i] = ((1UL shl 32) + ai) - bi
                borrow = 1UL
            }
        }
        return U256(out)
    }

    private class U256(val w: ULongArray) : Comparable<U256> {

        fun isZero(): Boolean {
            for (i in 0 until 8) {
                if (w[i] != 0UL) return false
            }
            return true
        }

        fun isEven(): Boolean = (w[0] and 1UL) == 0UL

        fun testBit(bitIndex: Int): Boolean {
            val limb = bitIndex ushr 5
            val offset = bitIndex and 31
            return ((w[limb] shr offset) and 1UL) != 0UL
        }

        fun toBytes(): ByteArray {
            val out = ByteArray(32)
            for (i in 0 until 8) {
                val limb = w[7 - i]
                val base = i * 4
                out[base] = ((limb shr 24) and 0xFFUL).toByte()
                out[base + 1] = ((limb shr 16) and 0xFFUL).toByte()
                out[base + 2] = ((limb shr 8) and 0xFFUL).toByte()
                out[base + 3] = (limb and 0xFFUL).toByte()
            }
            return out
        }

        override fun compareTo(other: U256): Int {
            for (i in 7 downTo 0) {
                if (w[i] != other.w[i]) {
                    return if (w[i] > other.w[i]) 1 else -1
                }
            }
            return 0
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is U256) return false
            return compareTo(other) == 0
        }

        override fun hashCode(): Int = w.contentHashCode()

        companion object {
            fun zero(): U256 = U256(ULongArray(8))

            fun of(v: ULong): U256 = U256(ULongArray(8)).apply {
                w[0] = v and MASK32
                w[1] = v shr 32
            }

            fun fromBytes(bytes: ByteArray): U256 {
                require(bytes.size == 32) { "Expected 32 bytes for U256" }
                val limbs = ULongArray(8)
                for (i in 0 until 8) {
                    val base = (7 - i) * 4
                    limbs[i] = ((bytes[base].toInt() and 0xFF).toULong() shl 24) or
                        ((bytes[base + 1].toInt() and 0xFF).toULong() shl 16) or
                        ((bytes[base + 2].toInt() and 0xFF).toULong() shl 8) or
                        (bytes[base + 3].toInt() and 0xFF).toULong()
                }
                return U256(limbs)
            }

            fun fromHex(hex: String): U256 = fromBytes(HexCodec.decode(hex))
        }
    }
}
