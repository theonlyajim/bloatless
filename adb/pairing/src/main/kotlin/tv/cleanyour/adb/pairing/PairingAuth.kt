package tv.cleanyour.adb.pairing

import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// Bloatless 1.1.0: adbd's pairing cipher. HKDF-SHA256 (no salt, info "adb pairing_auth aes-128-gcm
// key") turns the SPAKE2 key into an AES-128-GCM key; each direction counts its own messages and the
// count, little-endian in the first 8 bytes of the 12-byte nonce, is the nonce.
class PairingAuth(spakeKey: ByteArray) {
    private val key = SecretKeySpec(hkdf(spakeKey, INFO.toByteArray(Charsets.US_ASCII), 16), "AES")
    private var encSeq = 0L
    private var decSeq = 0L

    fun encrypt(plain: ByteArray): ByteArray = cipher(Cipher.ENCRYPT_MODE, encSeq++).doFinal(plain)

    // Null when the peer's key differs (a wrong code) or the message was changed.
    fun decrypt(sealed: ByteArray): ByteArray? = runCatching { cipher(Cipher.DECRYPT_MODE, decSeq++).doFinal(sealed) }.getOrNull()

    private fun cipher(mode: Int, seq: Long) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        val nonce = ByteArray(12).also { n -> for (i in 0 until 8) n[i] = (seq ushr (8 * i)).toByte() }
        init(mode, key, GCMParameterSpec(128, nonce))
    }

    companion object {
        const val INFO = "adb pairing_auth aes-128-gcm key"

        fun hkdf(ikm: ByteArray, info: ByteArray, length: Int): ByteArray {
            val prk = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(ByteArray(32), "HmacSHA256")) }.doFinal(ikm)
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(prk, "HmacSHA256")) }
            val out = java.io.ByteArrayOutputStream(); var t = ByteArray(0); var i = 1
            while (out.size() < length) { mac.update(t); mac.update(info); mac.update(i.toByte()); t = mac.doFinal(); out.write(t); i++ }
            return out.toByteArray().copyOf(length)
        }
    }
}
