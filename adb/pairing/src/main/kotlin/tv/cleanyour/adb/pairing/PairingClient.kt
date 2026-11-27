package tv.cleanyour.adb.pairing

import tv.cleanyour.adb.wire.TlsIdentity
import tv.cleanyour.core.model.Sha256
import java.security.MessageDigest
import java.security.cert.X509Certificate

// Bloatless 1.1.0: the TLS link to a phone's `_adb-tls-pairing` service, as PairingClient needs it.
// The Android implementation (android/platform) wraps an SSLSocket and SSLSockets.exportKeyingMaterial.
interface TlsChannel : AutoCloseable {
    suspend fun exportKeyingMaterial(label: String, length: Int): ByteArray
    val peerCertificate: X509Certificate?
    suspend fun readFully(n: Int): ByteArray
    suspend fun write(b: ByteArray)
}

sealed interface PairingResult {
    data class Paired(val deviceCertSha256: Sha256, val deviceGuid: String?) : PairingResult
    data object WrongCode : PairingResult
    data class Failed(val reason: String) : PairingResult
}

// The client side of adbd's pairing (system/core adb/pairing_connection): header {version 1, type,
// 4-byte big-endian length}; SPAKE2 messages (type 0) with the password = the 6-digit code followed by
// 64 bytes of TLS exported keying material; then each side's PeerInfo (type 1), 8192 bytes sealed
// with PairingAuth: ours carries our ADB public key line, theirs the device's GUID.
class PairingClient(private val identity: TlsIdentity, private val exporterLabel: String = EXPORTER_LABEL) {

    suspend fun pair(channel: TlsChannel, code: String): PairingResult {
        if (!CODE_RE.matches(code)) return PairingResult.Failed("the code is six digits")
        return try {
            val exported = channel.exportKeyingMaterial(exporterLabel, EXPORTED_BYTES)
            val spake = Spake2(Spake2.Role.ALICE, Spake2.CLIENT_NAME, Spake2.SERVER_NAME)
            writePacket(channel, TYPE_SPAKE2, spake.generateMessage(code.toByteArray(Charsets.US_ASCII) + exported))
            val theirs = readPacket(channel, TYPE_SPAKE2) ?: return PairingResult.Failed("the phone sent no pairing message")
            val key = spake.processMessage(theirs) ?: return PairingResult.Failed("the phone's pairing message is not valid")
            val auth = PairingAuth(key)
            writePacket(channel, TYPE_PEER_INFO, auth.encrypt(PeerInfo.adbKey(identity.adbPublicKeyLine)))
            val sealed = readPacket(channel, TYPE_PEER_INFO) ?: return PairingResult.WrongCode
            val info = auth.decrypt(sealed) ?: return PairingResult.WrongCode
            val cert = channel.peerCertificate
            val sha = cert?.let { Sha256(MessageDigest.getInstance("SHA-256").digest(it.encoded).joinToString("") { b -> "%02x".format(b) }) }
                ?: return PairingResult.Failed("the phone showed no certificate")
            PairingResult.Paired(sha, PeerInfo.guidOf(info))
        } catch (e: java.io.IOException) {
            PairingResult.WrongCode   // adbd drops the link when the peer info does not open
        } finally {
            runCatching { channel.close() }
        }
    }

    private suspend fun writePacket(ch: TlsChannel, type: Int, payload: ByteArray) {
        val h = byteArrayOf(VERSION.toByte(), type.toByte(), (payload.size ushr 24).toByte(), (payload.size ushr 16).toByte(), (payload.size ushr 8).toByte(), payload.size.toByte())
        ch.write(h + payload)
    }

    private suspend fun readPacket(ch: TlsChannel, type: Int): ByteArray? {
        val h = ch.readFully(6)
        if (h[0].toInt() != VERSION || h[1].toInt() != type) return null
        val len = ((h[2].toInt() and 0xff) shl 24) or ((h[3].toInt() and 0xff) shl 16) or ((h[4].toInt() and 0xff) shl 8) or (h[5].toInt() and 0xff)
        if (len <= 0 || len > MAX_PAYLOAD) return null
        return ch.readFully(len)
    }

    companion object {
        const val VERSION = 1
        const val TYPE_SPAKE2 = 0
        const val TYPE_PEER_INFO = 1
        const val MAX_PAYLOAD = 2 * PeerInfo.SIZE
        const val EXPORTED_BYTES = 64
        // adbd: SSL_export_keying_material with "adb-label\0" and sizeof (so its NUL is part of the label).
        const val EXPORTER_LABEL = "adb-label\u0000"
        val CODE_RE = Regex("^[0-9]{6}$")
    }
}

// adbd's PeerInfo: one type byte and 8191 bytes of NUL-padded data.
object PeerInfo {
    const val SIZE = 8192
    const val TYPE_RSA_PUB_KEY = 0
    const val TYPE_DEVICE_GUID = 1

    fun adbKey(line: String): ByteArray = of(TYPE_RSA_PUB_KEY, line)

    fun of(type: Int, text: String): ByteArray {
        val data = text.toByteArray(Charsets.US_ASCII)
        require(data.size < SIZE - 1) { "peer info too long" }
        return ByteArray(SIZE).also { it[0] = type.toByte(); data.copyInto(it, 1) }
    }

    fun textOf(info: ByteArray): String = String(info, 1, (1 until info.size).firstOrNull { info[it].toInt() == 0 }?.minus(1) ?: (info.size - 1), Charsets.US_ASCII)

    fun guidOf(info: ByteArray): String? = if (info.size == SIZE && info[0].toInt() == TYPE_DEVICE_GUID) textOf(info) else null
}
