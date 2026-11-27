package tv.cleanyour.adb.pairing

import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.DERNull
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date

// Bloatless 1.1.0: the self-signed client certificate for Wireless debugging (adbd matches it by its
// public key, the one pairing sent). Built from bcprov's ASN.1 classes and signed through
// java.security.Signature, so an Android Keystore key that never leaves the TEE can sign it.
object AdbCertificate {
    private const val YEARS = 10L
    private val SHA256_RSA = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)

    fun selfSigned(keyPair: KeyPair, signer: PrivateKey = keyPair.private): X509Certificate = selfSigned(keyPair.public, signer)

    fun selfSigned(publicKey: PublicKey, signer: PrivateKey, nowMs: Long = System.currentTimeMillis()): X509Certificate {
        val name = X500Name("CN=bloatless")
        val tbs = V3TBSCertificateGenerator().apply {
            setSerialNumber(ASN1Integer(BigInteger(63, SecureRandom()).add(BigInteger.ONE)))
            setIssuer(name); setSubject(name)
            setStartDate(Time(Date(nowMs - 86_400_000L)))
            setEndDate(Time(Date(nowMs + YEARS * 365L * 86_400_000L)))
            setSignature(SHA256_RSA)
            setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(publicKey.encoded))
        }.generateTBSCertificate()
        val sig = Signature.getInstance("SHA256withRSA").apply { initSign(signer); update(tbs.encoded) }.sign()
        val cert = DERSequence(ASN1EncodableVector().apply { add(tbs); add(SHA256_RSA); add(DERBitString(sig)) })
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(cert.encoded)) as X509Certificate
    }
}
