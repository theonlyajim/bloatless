package tv.cleanyour.core.flows

import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.probe.PhoneApp
import tv.cleanyour.core.probe.PhoneRoles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Bloatless 1.1.0: which user apps look like the ad source, and why.
class SuspicionTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private fun app(p: String, installer: String? = "com.android.vending", first: Long = now - 400 * day, visible: Boolean = true, draws: Boolean = false, preload: Boolean = false) =
        PhoneApp(PackageName(p), null, installer, first, visible, draws, false, preload, true, false)
    private val roles = PhoneRoles(keyboard = PackageName("com.swiftkey.keyboard"), sms = null, dialer = null, launcher = null, assistant = null)

    @Test fun suspiciousIsScoredAndRolesHaveNoActions() {
        val s = Suspicion.of(listOf(
            app("com.whatsapp"),
            app("com.puzzle.jewel.block", first = now - 3 * day, visible = false, draws = true),
            app("com.super.cleaner.pro", installer = "com.android.chrome", draws = true),
            app("com.swiftkey.keyboard", draws = true),
            app("com.facebook.katana", installer = null, preload = true),
        ), roles, now)
        assertEquals(listOf("com.puzzle.jewel.block", "com.super.cleaner.pro", "com.swiftkey.keyboard"), s.map { it.app.pkg.value }, "most reasons first; plain apps are not listed")
        assertEquals(setOf(Reason.DRAWS_OVER, Reason.HIDDEN_ICON, Reason.NEW), s[0].reasons)
        assertEquals(setOf(Reason.DRAWS_OVER, Reason.OUTSIDE_PLAY), s[1].reasons)
        assertTrue(s[2].usedByPhone)
    }
}
