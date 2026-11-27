package tv.cleanyour.adb.pairing

// The device side of pairing, for tests: Bob in SPAKE2. Returns the client's ADB key line, or null
// when the client's peer info did not open (a wrong code); then it sends garbage, as adbd would drop.
object PairingServerForTests {
    suspend fun serve(ch: TlsChannel, code: String, guid: String): String? {
        val exported = ch.exportKeyingMaterial(PairingClient.EXPORTER_LABEL, PairingClient.EXPORTED_BYTES)
        val bob = Spake2(Spake2.Role.BOB, Spake2.SERVER_NAME, Spake2.CLIENT_NAME)
        val theirs = read(ch)
        write(ch, PairingClient.TYPE_SPAKE2, bob.generateMessage(code.toByteArray() + exported))
        val auth = PairingAuth(bob.processMessage(theirs)!!)
        val info = auth.decrypt(read(ch))
        if (info == null) { write(ch, PairingClient.TYPE_PEER_INFO, ByteArray(PeerInfo.SIZE + 16)); return null }
        write(ch, PairingClient.TYPE_PEER_INFO, auth.encrypt(PeerInfo.of(PeerInfo.TYPE_DEVICE_GUID, guid)))
        return PeerInfo.textOf(info)
    }

    private suspend fun read(ch: TlsChannel): ByteArray {
        val h = ch.readFully(6)
        val len = ((h[2].toInt() and 0xff) shl 24) or ((h[3].toInt() and 0xff) shl 16) or ((h[4].toInt() and 0xff) shl 8) or (h[5].toInt() and 0xff)
        return ch.readFully(len)
    }

    private suspend fun write(ch: TlsChannel, type: Int, p: ByteArray) =
        ch.write(byteArrayOf(1, type.toByte(), (p.size ushr 24).toByte(), (p.size ushr 16).toByte(), (p.size ushr 8).toByte(), p.size.toByte()) + p)
}
