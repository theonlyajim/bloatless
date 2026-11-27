package tv.cleanyour.adb.wire

import kotlinx.coroutines.test.runTest
import tv.cleanyour.core.model.AdbError
import tv.cleanyour.core.model.AdbException
import tv.cleanyour.core.model.Sha256
import tv.cleanyour.testing.fakeadbd.Faults
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

// Bloatless 1.1.0 (phones): a phone's Wireless debugging answers CNXN with STLS; the upgrader gets the
// device certificate pinned at pairing. TVs keep `tls = null` and the refusal they always had.
class StlsTest {
    private val pin = Sha256("ab".repeat(32))

    private class Recording : TlsUpgrader {
        var pins = mutableListOf<Sha256?>()
        override suspend fun upgrade(socket: AdbSocket, pin: Sha256?): AdbSocket { pins += pin; return socket }   // the fake speaks plain after STLS
    }

    @Test fun stlsUpgradesWithTheDevicesPin() = runTest {
        val tv = adbd(faults = Faults().apply { requireTls = true; plainAfterStls = true })
        val up = Recording()
        val conn = AdbConnection.open(tv.connect(), TestKeys.signer, up, {}, tlsPin = pin)
        assertEquals(listOf<Sha256?>(pin), up.pins)
        assertTrue("shell_v2" in conn.features)
        assertTrue(tv.events.none { it.startsWith("auth") }, "TLS authenticates, no AUTH tokens")
        conn.close()
    }

    // Review 1: a phone connection never signs an AUTH token, so a fake "phone" cannot relay a TV's token.
    @Test fun aPhoneConnectionNeverSignsAnAuthToken() = runTest {
        val tv = adbd()   // plain adbd that asks for AUTH
        val e = assertFailsWith<AdbException> { AdbConnection.open(tv.connect(), NoAuthSigner, Recording(), {}) }
        assertIs<AdbError.Auth>(e.error)
        assertTrue(tv.events.none { it == "auth: signature accepted" })
    }

    @Test fun aTvWithoutTlsStillRefusesStls() = runTest {
        val tv = adbd(faults = Faults().apply { requireTls = true })
        val e = assertFailsWith<AdbException> { tv.open() }
        assertTrue(assertIs<AdbError.Transport.Protocol>(e.error).detail.contains("TLS"))
    }
}
