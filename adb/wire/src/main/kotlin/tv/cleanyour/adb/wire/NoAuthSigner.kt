package tv.cleanyour.adb.wire

import tv.cleanyour.core.model.AdbError
import tv.cleanyour.core.model.AdbException

// Bloatless 1.1.0 (phones): the signer of phone connections. A phone's Wireless debugging authenticates by
// TLS (STLS); a peer that asks for an AUTH token instead is refused, so a fake "phone" on the network can
// never get a token from the user's TV signed with the TV key (no signing oracle through the phone path).
object NoAuthSigner : AdbSigner {
    override val publicKeyLine: String get() = throw AdbException(AdbError.Auth.Denied)
    override val fingerprint: String get() = ""
    override val backing: KeyBacking get() = KeyBacking.WRAPPED_SOFTWARE
    override suspend fun sign(token: AuthToken): ByteArray = throw AdbException(AdbError.Auth.Denied)
    override suspend fun reset() {}
}
