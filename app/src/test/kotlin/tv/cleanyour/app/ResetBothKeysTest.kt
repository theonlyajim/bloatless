package tv.cleanyour.app

import kotlinx.coroutines.test.runTest
import tv.cleanyour.adb.wire.AdbSigner
import tv.cleanyour.adb.wire.AuthToken
import tv.cleanyour.adb.wire.KeyBacking
import tv.cleanyour.adb.wire.TlsIdentity
import kotlin.test.Test
import kotlin.test.assertEquals

// Bloatless 1.1.0: "Reset my key" starts both keys over, the TV's and the phone mode's.
class ResetBothKeysTest {
    @Test fun resetDeletesTheTvKeyAndThePhoneKey() = runTest {
        val calls = mutableListOf<String>()
        val tv = object : AdbSigner {
            override val publicKeyLine = "k cleanyourtv"; override val fingerprint = "f"; override val backing = KeyBacking.WRAPPED_SOFTWARE
            override suspend fun sign(token: AuthToken) = ByteArray(256)
            override suspend fun reset() { calls += "tv" }
        }
        val phone = object : TlsIdentity {
            override val certificate get() = error("unused"); override val privateKey get() = error("unused"); override val adbPublicKeyLine = "p"
            override suspend fun reset() { calls += "phone" }
        }
        SignerKeyInfo(DeferredAdbSigner(backgroundScope) { tv }, phone).reset()
        assertEquals(listOf("tv", "phone"), calls)
    }
}
