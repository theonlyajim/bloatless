package tv.cleanyour.adb.pairing

import java.math.BigInteger
import java.security.MessageDigest

// Bloatless 1.1.0: edwards25519 points in affine BigInteger form, enough for SPAKE2 (a handful of
// scalar multiplications per pairing). Encoding as RFC 8032: y little-endian, the sign of x in the
// top bit. Not constant time: the secrets here live for one pairing and never leave the phone.
data class Ed25519Point(val x: BigInteger, val y: BigInteger) {
    operator fun plus(o: Ed25519Point): Ed25519Point {
        val t = D.multiply(x).multiply(o.x).multiply(y).multiply(o.y).mod(P)
        val x3 = x.multiply(o.y).add(o.x.multiply(y)).multiply(BigInteger.ONE.add(t).modInverse(P)).mod(P)
        val y3 = y.multiply(o.y).add(x.multiply(o.x)).multiply(BigInteger.ONE.subtract(t).mod(P).modInverse(P)).mod(P)
        return Ed25519Point(x3, y3)
    }

    operator fun unaryMinus() = Ed25519Point(x.negate().mod(P), y)
    operator fun minus(o: Ed25519Point) = this + (-o)

    // The plain integer k (not reduced mod L: SPAKE2 multiplies points outside the prime-order group).
    fun times(k: BigInteger): Ed25519Point {
        var r = IDENTITY; var a = this
        for (i in 0 until k.bitLength()) { if (k.testBit(i)) r += a; a += a }
        return r
    }

    fun encode(): ByteArray {
        val out = littleEndian(y, 32)
        if (x.testBit(0)) out[31] = (out[31].toInt() or 0x80).toByte()
        return out
    }

    companion object {
        val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
        val L: BigInteger = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))
        val D: BigInteger = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
        private val SQRT_M1: BigInteger = BigInteger.TWO.modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
        val IDENTITY = Ed25519Point(BigInteger.ZERO, BigInteger.ONE)
        val BASE: Ed25519Point = decode(littleEndian(BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P), 32))!!

        // RFC 8032 5.1.3; null when the bytes are not a point.
        fun decode(b: ByteArray): Ed25519Point? {
            if (b.size != 32) return null
            val sign = (b[31].toInt() shr 7) and 1
            val yb = b.copyOf().also { it[31] = (it[31].toInt() and 0x7f).toByte() }
            val y = BigInteger(1, yb.reversedArray())
            if (y >= P) return null
            val u = y.multiply(y).subtract(BigInteger.ONE).mod(P)
            val v = D.multiply(y).multiply(y).add(BigInteger.ONE).mod(P)
            var x = u.multiply(v.modInverse(P)).mod(P).modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P)
            val vx2 = v.multiply(x).multiply(x).mod(P)
            if (vx2 != u) {
                if (vx2 != u.negate().mod(P)) return null
                x = x.multiply(SQRT_M1).mod(P)
            }
            if (x.signum() == 0 && sign == 1) return null
            if (x.testBit(0) != (sign == 1)) x = P.subtract(x)
            return Ed25519Point(x, y)
        }

        // BoringSSL's genpoint: SHA-256 of the seed, then SHA-256 again until it decodes.
        fun genPoint(seed: String): Ed25519Point {
            var v = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.US_ASCII))
            while (true) { decode(v)?.let { return it }; v = MessageDigest.getInstance("SHA-256").digest(v) }
        }

        fun littleEndian(n: BigInteger, len: Int): ByteArray {
            val be = n.toByteArray().let { if (it.size > len && it[0].toInt() == 0) it.copyOfRange(1, it.size) else it }
            require(be.size <= len) { "number too large" }
            return ByteArray(len).also { out -> for (i in be.indices) out[i] = be[be.size - 1 - i] }
        }
    }
}
