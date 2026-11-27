package tv.cleanyour.adb.pairing

import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import tv.cleanyour.adb.wire.TlsIdentity
import java.security.KeyPairGenerator
import java.security.cert.X509Certificate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

// Bloatless 1.1.0: the pairing exchange against a fake device that plays adbd's server side
// (header version 1, SPAKE2 messages, then AES-128-GCM peer info; the code bound to the TLS exporter).
class PairingClientTest {
    private val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
    private val identity = object : TlsIdentity {
        override val certificate: X509Certificate = AdbCertificate.selfSigned(pair)
        override val privateKey = pair.private
        override val adbPublicKeyLine = "QAAAAKEY= cleanyourtv"
        override suspend fun reset() {}
    }
    private val deviceCert = AdbCertificate.selfSigned(KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair())

    // Two in-memory channels joined back to back; both ends export the same keying material.
    private class Pipe(val exported: ByteArray, val peer: X509Certificate) {
        val a2b = Channel<Byte>(Channel.UNLIMITED); val b2a = Channel<Byte>(Channel.UNLIMITED)
        fun end(client: Boolean) = object : TlsChannel {
            override suspend fun exportKeyingMaterial(label: String, length: Int) = exported.copyOf(length)
            override val peerCertificate: X509Certificate? = if (client) peer else null
            override suspend fun readFully(n: Int): ByteArray = ByteArray(n) { (if (client) b2a else a2b).receive() }
            override suspend fun write(b: ByteArray) { for (x in b) (if (client) a2b else b2a).send(x) }
            override fun close() {}
        }
    }

    private suspend fun fakeDevice(ch: TlsChannel, code: String): String? = PairingServerForTests.serve(ch, code, guid = "adb-GUID123")

    @Test fun aPairingWithTheRightCodeReturnsTheDeviceCert() = runTest {
        val pipe = Pipe(ByteArray(64) { 7 }, deviceCert)
        val dev = async { fakeDevice(pipe.end(false), "482913") }
        val r = PairingClient(identity).pair(pipe.end(true), "482913")
        val paired = assertIs<PairingResult.Paired>(r)
        assertEquals(tv.cleanyour.core.model.Sha256(java.security.MessageDigest.getInstance("SHA-256").digest(deviceCert.encoded).joinToString("") { "%02x".format(it) }), paired.deviceCertSha256)
        assertEquals("QAAAAKEY= cleanyourtv", dev.await(), "peer info carries our ADB key line")
    }

    @Test fun aWrongCodeFailsCleanly() = runTest {
        val pipe = Pipe(ByteArray(64) { 7 }, deviceCert)
        async { fakeDevice(pipe.end(false), "482913") }
        assertEquals(PairingResult.WrongCode, PairingClient(identity).pair(pipe.end(true), "000000"))
    }

    @Test fun aCodeOfTheWrongShapeIsRefusedBeforeConnecting() = runTest {
        var touched = false
        val ch = object : TlsChannel {
            override suspend fun exportKeyingMaterial(label: String, length: Int): ByteArray { touched = true; return ByteArray(length) }
            override val peerCertificate: X509Certificate? = null
            override suspend fun readFully(n: Int): ByteArray { touched = true; return ByteArray(n) }
            override suspend fun write(b: ByteArray) { touched = true }
            override fun close() {}
        }
        assertIs<PairingResult.Failed>(PairingClient(identity).pair(ch, "12a456"))
        assertTrue(!touched)
    }
}
