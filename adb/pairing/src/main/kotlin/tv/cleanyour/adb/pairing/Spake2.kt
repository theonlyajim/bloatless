package tv.cleanyour.adb.pairing

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

// Bloatless 1.1.0: SPAKE2 as BoringSSL's crypto/curve25519/spake25519.cc (Apache-2.0) does it, which
// is what adbd uses for Wireless debugging pairing; ported from that file's logic, not its code. Alice
// (the adb client) masks with M, Bob with N; the password scalar is SHA-512(password) mod L, with
// multiples of L added until it is a multiple of eight (BoringSSL's "password scalar hack"); the key is
// SHA-512 over the length-prefixed names, messages, shared point and password hash.
class Spake2(private val role: Role, private val myName: ByteArray, private val theirName: ByteArray, private val random: SecureRandom = SecureRandom()) {
    enum class Role { ALICE, BOB }

    private var privateKey: BigInteger? = null
    private var passwordScalar: BigInteger? = null
    private var passwordHash: ByteArray? = null
    private var myMsg: ByteArray? = null

    fun generateMessage(password: ByteArray): ByteArray {
        check(myMsg == null) { "message already generated" }
        val tmp = ByteArray(64).also(random::nextBytes)
        val priv = BigInteger(1, tmp.reversedArray()).mod(Ed25519Point.L).shiftLeft(3)   // times the cofactor
        val hash = MessageDigest.getInstance("SHA-512").digest(password)
        var ps = BigInteger(1, hash.reversedArray()).mod(Ed25519Point.L)
        if (ps.testBit(0)) ps = ps.add(Ed25519Point.L)
        if (ps.testBit(1)) ps = ps.add(Ed25519Point.L.shiftLeft(1))
        if (ps.testBit(2)) ps = ps.add(Ed25519Point.L.shiftLeft(2))
        val mask = (if (role == Role.ALICE) M else N).times(ps)
        val msg = (Ed25519Point.BASE.times(priv) + mask).encode()
        privateKey = priv; passwordScalar = ps; passwordHash = hash; myMsg = msg
        return msg
    }

    // The 64-byte key, or null when their message is not a point.
    fun processMessage(theirMsg: ByteArray): ByteArray? {
        val priv = checkNotNull(privateKey) { "generate first" }
        if (theirMsg.size != 32) return null
        val qStar = Ed25519Point.decode(theirMsg) ?: return null
        val q = qStar - (if (role == Role.ALICE) N else M).times(passwordScalar!!)
        val shared = q.times(priv).encode()
        val sha = MessageDigest.getInstance("SHA-512")
        fun put(b: ByteArray) { sha.update(Ed25519Point.littleEndian(BigInteger.valueOf(b.size.toLong()), 8)); sha.update(b) }
        if (role == Role.ALICE) { put(myName); put(theirName); put(myMsg!!); put(theirMsg) }
        else { put(theirName); put(myName); put(theirMsg); put(myMsg!!) }
        put(shared); put(passwordHash!!)
        return sha.digest()
    }

    companion object {
        val M: Ed25519Point = Ed25519Point.genPoint("edwards25519 point generation seed (M)")
        val N: Ed25519Point = Ed25519Point.genPoint("edwards25519 point generation seed (N)")
        // adbd's names, sizeof() of the C literals: the NUL is part of each.
        val CLIENT_NAME: ByteArray = "adb pair client\u0000".toByteArray(Charsets.US_ASCII)
        val SERVER_NAME: ByteArray = "adb pair server\u0000".toByteArray(Charsets.US_ASCII)
    }
}
