package tv.cleanyour.android.platform

import android.net.ssl.SSLSockets
import android.annotation.TargetApi
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.cleanyour.adb.pairing.TlsChannel
import tv.cleanyour.adb.wire.AdbSocket
import tv.cleanyour.adb.wire.SocketFactory
import tv.cleanyour.adb.wire.TlsIdentity
import tv.cleanyour.adb.wire.TlsUpgrader
import tv.cleanyour.core.model.AdbError
import tv.cleanyour.core.model.AdbException
import tv.cleanyour.core.model.Endpoint
import tv.cleanyour.core.model.Sha256
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

// Bloatless 1.1.0 (phones): Wireless debugging's TLS on Android. Pairing trusts any device certificate
// (the 6-digit code authenticates). On the emulator's adbd (Android 15) the connect certificate differs
// from the pairing one and changes after another pairing, so a connect pins nothing by default (pin
// null), as adb's own client does; the phone is told apart by the identity read after the handshake
// (WrongTv). A pin, when one is given, is enforced. Our side always shows the phone-mode key.

class PinnedTrust(private val pin: Sha256?) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("client side only")
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("no certificate")
        if (pin == null || sha256(leaf) != pin) throw CertificateException("not the phone this app paired with")
    }
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

class PairingTrust : X509TrustManager {
    @Volatile var seen: X509Certificate? = null
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("client side only")
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) { seen = chain?.firstOrNull() ?: throw CertificateException("no certificate") }
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

fun sha256(c: X509Certificate): Sha256 = Sha256(MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString("") { "%02x".format(it) })

// Our client certificate and key, whatever the server asks for.
private class IdentityKeys(private val id: TlsIdentity) : X509ExtendedKeyManager() {
    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
    override fun getCertificateChain(alias: String?) = arrayOf(id.certificate)
    override fun getPrivateKey(alias: String?): PrivateKey = id.privateKey
    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = null
    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = null
    companion object { const val ALIAS = "bloatless-phone" }
}

private fun tls13(id: TlsIdentity, trust: X509TrustManager): SSLContext =
    SSLContext.getInstance("TLSv1.3").apply { init(arrayOf(IdentityKeys(id)), arrayOf(trust), null) }

private suspend fun handshake(raw: Socket, host: String, port: Int, ctx: SSLContext): SSLSocket = withContext(Dispatchers.IO) {
    (ctx.socketFactory.createSocket(raw, host, port, true) as SSLSocket).apply {
        enabledProtocols = arrayOf("TLSv1.3")
        startHandshake()
    }
}

// A phone's `_adb-tls-connect` endpoint: plain TCP until adbd sends STLS.
class PhoneSocketFactory : SocketFactory {
    override suspend fun connect(endpoint: Endpoint, timeoutMs: Long): AdbSocket {
        if (endpoint !is Endpoint.Tls) throw AdbException(AdbError.Transport.Protocol("a phone is reached on its Wireless debugging port"))
        if (!PlainSocketFactory.isLiteralAddress(endpoint.host)) throw java.net.UnknownHostException("host must be an IP address")
        return withContext(Dispatchers.IO) {
            val s = Socket()
            try { s.tcpNoDelay = true; s.keepAlive = true; s.connect(InetSocketAddress(endpoint.host, endpoint.port), timeoutMs.toInt()); TcpAdbSocket(s) }
            catch (e: Exception) { runCatching { s.close() }; throw e }
        }
    }
}

class AndroidTlsUpgrader(private val identity: TlsIdentity) : TlsUpgrader {
    override suspend fun upgrade(socket: AdbSocket, pin: Sha256?): AdbSocket {
        val raw = (socket as? TcpAdbSocket)?.raw ?: throw AdbException(AdbError.Transport.Protocol("TLS needs a TCP socket"))
        val ssl = try { handshake(raw, raw.inetAddress.hostAddress ?: "", raw.port, tls13(identity, if (pin != null) PinnedTrust(pin) else PairingTrust())) }
            catch (e: javax.net.ssl.SSLException) { throw AdbException(AdbError.Transport.Protocol("TLS: ${e.message}")) }
        return TcpAdbSocket(ssl)
    }
}

// The pairing link (`_adb-tls-pairing`), with the keying-material export pairing binds the code to.
@TargetApi(29)
class AndroidTlsChannel private constructor(private val ssl: SSLSocket, private val trust: PairingTrust) : TlsChannel {
    private val input = DataInputStream(ssl.inputStream)
    private val output = ssl.outputStream
    override val peerCertificate: X509Certificate? get() = trust.seen
    override suspend fun exportKeyingMaterial(label: String, length: Int): ByteArray = SSLSockets.exportKeyingMaterial(ssl, label, null, length)
        ?: throw java.io.IOException("no keying material")
    override suspend fun readFully(n: Int): ByteArray = withContext(Dispatchers.IO) { ByteArray(n).also { input.readFully(it) } }
    override suspend fun write(b: ByteArray) = withContext(Dispatchers.IO) { output.write(b); output.flush() }
    override fun close() { runCatching { ssl.close() } }

    companion object {
        suspend fun open(host: String, port: Int, identity: TlsIdentity, timeoutMs: Int = 10_000): AndroidTlsChannel {
            if (Build.VERSION.SDK_INT < 29) throw AdbException(AdbError.Transport.Protocol("pairing needs Android 10 on this phone"))
            if (!PlainSocketFactory.isLiteralAddress(host)) throw java.net.UnknownHostException("host must be an IP address")
            val trust = PairingTrust()
            val raw = withContext(Dispatchers.IO) { Socket().apply { connect(InetSocketAddress(host, port), timeoutMs) } }
            return AndroidTlsChannel(handshake(raw, host, port, tls13(identity, trust)), trust)
        }
    }
}
