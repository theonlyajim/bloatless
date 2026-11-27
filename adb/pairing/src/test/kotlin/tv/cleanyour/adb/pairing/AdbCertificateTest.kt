package tv.cleanyour.adb.pairing

import tv.cleanyour.adb.wire.AdbPublicKeyCodec
import java.io.File
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Bloatless 1.1.0: the phone-mode client certificate (self-signed, SHA256withRSA) over the second key.
class AdbCertificateTest {
    private val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()

    @Test fun aSelfSignedCertificateVerifiesWithItsOwnKey() {
        val cert = AdbCertificate.selfSigned(pair)
        cert.verify(pair.public)
        cert.checkValidity()
        assertEquals("SHA256withRSA", cert.sigAlgName)
        assertTrue(cert.subjectX500Principal.name.contains("CN=bloatless"))
    }

    @Test fun thePublicKeyLineMatchesTheCertificateKey() {
        val cert = AdbCertificate.selfSigned(pair)
        assertEquals(AdbPublicKeyCodec.line(pair.public as RSAPublicKey), AdbPublicKeyCodec.line(cert.publicKey as RSAPublicKey))
    }

    // The TV key keeps its narrow purpose (no general signing oracle); phone mode has its own key.
    @Test fun theTvSignerIsUntouched() {
        val src = File("../../android/platform/src/main/kotlin/tv/cleanyour/android/platform/KeystoreAdbSigner.kt").readText()
        assertTrue(".setDigests(KeyProperties.DIGEST_NONE)" in src)
        assertTrue(".setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)" in src)
        assertFalse("DIGEST_SHA256" in src)
        assertFalse("SIGNATURE_PADDING_RSA_PSS" in src)
    }
}
