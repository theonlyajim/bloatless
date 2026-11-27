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
// Android Keystore, non-exportable; signs the certificate (SHA256withRSA) and TLS 1.3's CertificateVerify
// (raw RSA, as Conscrypt does it for Keystore keys). The TV key (KeystoreAdbSigner) is untouched and
// keeps its token-only signing. Made on first use; "Reset my key" deletes it with the TV key.
class KeystoreTlsIdentity : TlsIdentity {
    @Volatile private var cached: Pair<PrivateKey, X509Certificate>? = null

    private fun load(): Pair<PrivateKey, X509Certificate> = cached ?: synchronized(this) {
        cached ?: run {
            val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
            val entry = ks.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry
            val (priv, pub) = if (entry != null) entry.privateKey to entry.certificate.publicKey else {
                val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, PROVIDER)
                // Conscrypt signs TLS 1.3's RSA-PSS CertificateVerify with a Keystore key through a raw RSA
                // operation (no digest, no padding: it pads itself), so this key allows that too (the emulator's
                // TLS failed with "RSA routines: internal error" without it). Only Wireless debugging uses it.
                kpg.initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(AdbPublicKeyCodec.KEY_BITS)
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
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
        const val ALIAS = "bloatless-phone-tls-2"   // -2: the key spec above changed
        private const val PROVIDER = "AndroidKeyStore"
    }
}
