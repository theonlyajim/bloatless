package tv.cleanyour.android.platform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import tv.cleanyour.adb.pairing.AdbCertificate
import tv.cleanyour.adb.wire.AdbPublicKeyCodec
import tv.cleanyour.adb.wire.TlsIdentity
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey

// Bloatless 1.1.0 (phones, RFC-PHONE-1): the second key, for Wireless debugging only. RSA-2048 in the
// Android Keystore, non-exportable, SIGN with SHA-256 and PKCS#1 or PSS padding (the certificate's
// SHA256withRSA and TLS 1.3's CertificateVerify). The TV key (KeystoreAdbSigner) is untouched and
// keeps its token-only signing. Made on first use; "Reset my key" deletes it with the TV key.
class KeystoreTlsIdentity : TlsIdentity {
    @Volatile private var cached: Pair<PrivateKey, X509Certificate>? = null

    private fun load(): Pair<PrivateKey, X509Certificate> = cached ?: synchronized(this) {
        cached ?: run {
            val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
            val entry = ks.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry
            val (priv, pub) = if (entry != null) entry.privateKey to entry.certificate.publicKey else {
                val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, PROVIDER)
                kpg.initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setKeySize(AdbPublicKeyCodec.KEY_BITS)
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                    .build())
                kpg.generateKeyPair().let { it.private to it.public }
            }
            (priv to AdbCertificate.selfSigned(pub, priv)).also { cached = it }
        }
    }

    override val certificate: X509Certificate get() = load().second
    override val privateKey: PrivateKey get() = load().first
    override val adbPublicKeyLine: String get() = AdbPublicKeyCodec.line(certificate.publicKey as RSAPublicKey)

    override suspend fun reset() {
        synchronized(this) {
            runCatching { KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(ALIAS) }
            cached = null
        }
    }

    companion object {
        const val ALIAS = "bloatless-phone-tls"
        private const val PROVIDER = "AndroidKeyStore"
    }
}
