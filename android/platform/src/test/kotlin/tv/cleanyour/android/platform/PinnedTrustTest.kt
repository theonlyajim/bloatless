package tv.cleanyour.android.platform

import tv.cleanyour.adb.pairing.AdbCertificate
import tv.cleanyour.core.model.Sha256
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.cert.CertificateException
import kotlin.test.Test
import kotlin.test.assertFailsWith

// Bloatless 1.1.0: a phone's TLS connect trusts exactly the certificate it saw at pairing.
class PinnedTrustTest {
    private fun cert() = AdbCertificate.selfSigned(KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair())
    private fun sha(c: java.security.cert.X509Certificate) = Sha256(MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString("") { "%02x".format(it) })

    @Test fun theRightPinPasses() {
        val c = cert()
        PinnedTrust(sha(c)).checkServerTrusted(arrayOf(c), "RSA")
    }

    @Test fun aServerCertWithAnotherHashIsRefused() {
        assertFailsWith<CertificateException> { PinnedTrust(sha(cert())).checkServerTrusted(arrayOf(cert()), "RSA") }
    }

    @Test fun noPinIsRefused() {
        assertFailsWith<CertificateException> { PinnedTrust(null).checkServerTrusted(arrayOf(cert()), "RSA") }
    }

    @Test fun pairingTrustsAnyCertificateAndRemembersIt() {
        val c = cert(); val t = PairingTrust()
        t.checkServerTrusted(arrayOf(c), "RSA")
        kotlin.test.assertEquals(c, t.seen)
    }
}
