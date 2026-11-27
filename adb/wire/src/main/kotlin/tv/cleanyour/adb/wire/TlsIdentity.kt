package tv.cleanyour.adb.wire

import java.security.PrivateKey
import java.security.cert.X509Certificate

// Bloatless 1.1.0 (phones, RFC-PHONE-1): the identity a phone or tablet's Wireless debugging sees. A
// second key, apart from the TV's AdbSigner (which signs only the AUTH token): its self-signed
// certificate is the TLS client certificate, and its public key line is what pairing hands to adbd.
interface TlsIdentity {
    val certificate: X509Certificate
    val privateKey: PrivateKey
    val adbPublicKeyLine: String
    suspend fun reset()
}
