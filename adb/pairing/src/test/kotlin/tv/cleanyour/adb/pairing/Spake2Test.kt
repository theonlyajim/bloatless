package tv.cleanyour.adb.pairing

import java.math.BigInteger
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

// Bloatless 1.1.0: SPAKE2 over edwards25519 as BoringSSL's spake25519 does it (adbd's pairing).
// Checked against BoringSSL's own numbers: the M and N points from their seeds, and every entry of
// its precomputation tables (k*M and k*N for 15 large k), which exercises the curve arithmetic.
class Spake2Test {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun theFixedPointsComeFromTheirSeeds() {
        assertEquals("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e", Ed25519Point.genPoint("edwards25519 point generation seed (M)").encode().toHex())
        assertEquals("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778", Ed25519Point.genPoint("edwards25519 point generation seed (N)").encode().toHex())
        assertEquals(BigInteger("31406539342727633121250288103050113562375374900226415211311216773867585644232"), Spake2.M.x)
        assertEquals(BigInteger("54629554431565467720832445949441049581317094546788069926228343916274969994000"), Spake2.N.y)
    }

    @Test fun matchesBoringSslPrecomputedMultiples() {
        for ((name, p) in listOf("M" to Spake2.M, "N" to Spake2.N)) {
            val lines = javaClass.getResource("/spake2/precomp-$name.txt")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
            assertEquals(15, lines.size)
            for (line in lines) {
                val (i, x, y) = line.split(" ").let { Triple(it[0].toInt(), it[1], it[2]) }
                val k = listOf(3 to 192, 2 to 128, 1 to 64, 0 to 0).fold(BigInteger.ZERO) { acc, (bit, shift) -> if ((i shr bit) and 1 == 1) acc.setBit(shift) else acc }
                val q = p.times(k)
                assertEquals(BigInteger(1, hex(x).reversedArray()), q.x, "$name entry $i x")
                assertEquals(BigInteger(1, hex(y).reversedArray()), q.y, "$name entry $i y")
            }
        }
    }

    @Test fun bothSidesAgreeOnTheKey() {
        val pw = "123456".toByteArray() + ByteArray(64) { it.toByte() }
        val alice = Spake2(Spake2.Role.ALICE, Spake2.CLIENT_NAME, Spake2.SERVER_NAME)
        val bob = Spake2(Spake2.Role.BOB, Spake2.SERVER_NAME, Spake2.CLIENT_NAME)
        val a = alice.generateMessage(pw); val b = bob.generateMessage(pw)
        assertEquals(32, a.size)
        val ka = alice.processMessage(b)!!; val kb = bob.processMessage(a)!!
        assertEquals(64, ka.size)
        assertContentEquals(ka, kb)
    }

    @Test fun differentPasswordsGiveDifferentKeys() {
        val alice = Spake2(Spake2.Role.ALICE, Spake2.CLIENT_NAME, Spake2.SERVER_NAME)
        val bob = Spake2(Spake2.Role.BOB, Spake2.SERVER_NAME, Spake2.CLIENT_NAME)
        val a = alice.generateMessage("123456".toByteArray()); val b = bob.generateMessage("654321".toByteArray())
        assertFalse(alice.processMessage(b)!!.contentEquals(bob.processMessage(a)!!))
    }

    @Test fun aPointOffTheCurveIsRefused() {
        val alice = Spake2(Spake2.Role.ALICE, Spake2.CLIENT_NAME, Spake2.SERVER_NAME)
        alice.generateMessage("123456".toByteArray())
        // y = 2 has no x on edwards25519.
        assertNull(alice.processMessage(ByteArray(32).also { it[0] = 2 }))
    }

    @Test fun theNamesIncludeTheirNul() {
        assertEquals(16, Spake2.CLIENT_NAME.size); assertEquals(0, Spake2.CLIENT_NAME.last().toInt())
        assertContentEquals("adb pair server\u0000".toByteArray(), Spake2.SERVER_NAME)
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    @Suppress("unused") private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
}
