package tv.cleanyour.core.ops

import tv.cleanyour.core.model.AppOpMode
import tv.cleanyour.core.model.AppOpName
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.Prior
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

// Bloatless 1.1.0 (RFC-PHONE-1): the phone-only ops. They never touch the TV's AppOpAllow or Uninstall.
class PhoneOpsTest {
    private val r = ShellRenderer()
    private val game = PackageName("com.puzzle.jewel.block")

    @Test fun setAppOpRendersAppopsSetThenGet() {
        val x = r.render(Op.SetAppOp(game, AppOpName.SYSTEM_ALERT_WINDOW, AppOpMode.IGNORE))
        assertEquals(listOf("'appops' 'set' '--user' '0' 'com.puzzle.jewel.block' 'SYSTEM_ALERT_WINDOW' 'ignore'",
            "'appops' 'get' '--user' '0' 'com.puzzle.jewel.block' 'SYSTEM_ALERT_WINDOW'"), x.lines.map { it.text })
        assertEquals(Privilege.PROFILE_STEP, x.privilege)
        assertNull(x.verify, "the get line's own output is checked")
    }

    @Test fun setAppOpInverseIsThePriorMode() {
        val op = Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.IGNORE)
        assertEquals(Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.ALLOW), r.inverse(op, Prior(settingValue = "allow")))
        assertEquals(Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.DEFAULT), r.inverse(op, Prior(settingValue = null)))
    }

    @Test fun checkReadsTheMode() {
        val op = Op.SetAppOp(game, AppOpName.SYSTEM_ALERT_WINDOW, AppOpMode.IGNORE)
        assertEquals(VerifyResult.Ok, r.check(op, "SYSTEM_ALERT_WINDOW: ignore; time=+2m ago\n", null))
        assertIs<VerifyResult.Mismatch>(r.check(op, "SYSTEM_ALERT_WINDOW: allow\n", null))
        val back = Op.SetAppOp(game, AppOpName.SYSTEM_ALERT_WINDOW, AppOpMode.DEFAULT)
        assertEquals(VerifyResult.Ok, r.check(back, "No operations.\n", null))
        assertEquals(VerifyResult.Ok, r.check(back, "SYSTEM_ALERT_WINDOW: default\n", null))
    }

    // Field test (1.1.1): on Android 13+ `appops set POST_NOTIFICATION ignore` alone read back "allow" (the
    // permission puts it back), so Mute always failed. Mute takes the permission away; Unmute gives it back.
    @Test fun muteTakesTheNotificationPermissionAway() {
        val mute = r.render(Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.IGNORE, permission = true)).lines.map { it.text }
        assertEquals(listOf(
            "'pm' 'revoke' '--user' '0' 'com.puzzle.jewel.block' 'android.permission.POST_NOTIFICATIONS'",
            "'pm' 'set-permission-flags' '--user' '0' 'com.puzzle.jewel.block' 'android.permission.POST_NOTIFICATIONS' 'user-set' 'user-fixed'",
            "'appops' 'set' '--user' '0' 'com.puzzle.jewel.block' 'POST_NOTIFICATION' 'ignore'",
            "'appops' 'get' '--user' '0' 'com.puzzle.jewel.block' 'POST_NOTIFICATION'"), mute)
        val unmute = r.render(Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.DEFAULT, permission = true)).lines.map { it.text }
        assertEquals("'pm' 'clear-permission-flags' '--user' '0' 'com.puzzle.jewel.block' 'android.permission.POST_NOTIFICATIONS' 'user-set' 'user-fixed'", unmute[0])
        assertEquals("'pm' 'grant' '--user' '0' 'com.puzzle.jewel.block' 'android.permission.POST_NOTIFICATIONS'", unmute[1])
        // Android 12 and older: no such permission, the app-op alone (as in 1.1.1).
        assertEquals(2, r.render(Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.IGNORE)).lines.size)
        assertEquals(Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.DEFAULT, permission = true),
            r.inverse(Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.IGNORE, permission = true), Prior(settingValue = "default")))
    }

    // What the Android 15 emulator printed (2026-11-27).
    @Test fun muteChecksTheUidMode() {
        val mute = Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.IGNORE)
        assertEquals(VerifyResult.Ok, r.check(mute, "Uid mode: POST_NOTIFICATION: ignore\nPOST_NOTIFICATION: allow\n", null))
        assertEquals(VerifyResult.Ok, r.check(mute, "POST_NOTIFICATION: ignore; time=+1s ago\n", null), "Android 12 and older")
        assertIs<VerifyResult.Mismatch>(r.check(mute, "POST_NOTIFICATION: allow\n", null), "put back by the permission")
        val unmute = Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.DEFAULT)
        assertEquals(VerifyResult.Ok, r.check(unmute, "POST_NOTIFICATION: allow\n", null))
        assertEquals(VerifyResult.Ok, r.check(unmute, "No operations.\nDefault mode: allow\n", null))
        assertEquals(VerifyResult.Ok, r.check(unmute, "Uid mode: POST_NOTIFICATION: ignore\nPOST_NOTIFICATION: default\n", null), "an app that never asked to notify")
        assertIs<VerifyResult.Mismatch>(r.check(unmute, "POST_NOTIFICATION: ignore\n", null))
    }

    @Test fun removeUserAppIsUser0AndHasNoInverse() {
        val op = Op.RemoveUserApp(game)
        assertEquals(listOf("'pm' 'uninstall' '--user' '0' 'com.puzzle.jewel.block'"), r.render(op).lines.map { it.text })
        assertNull(r.inverse(op, Prior(present = true)))
        assertEquals(VerifyResult.Ok, r.check(op, "package:/data/app/x/base.apk=com.other\n", null))
        assertIs<VerifyResult.Mismatch>(r.check(op, "package:/data/app/x/base.apk=com.puzzle.jewel.block\n", null))
    }

    @Test fun theProtectedPackagesAreStillRefused() {
        kotlin.test.assertFailsWith<RenderRefused> { r.render(Op.RemoveUserApp(PackageName("android"))) }
        kotlin.test.assertFailsWith<RenderRefused> { r.render(Op.SetAppOp(PackageName("android"), AppOpName.SYSTEM_ALERT_WINDOW, AppOpMode.IGNORE)) }
    }

    @Test fun theTvAppOpAllowIsUnchanged() {
        val x = r.render(Op.AppOpAllow(PackageName("com.gathin.tvhome"), AppOpName.SYSTEM_ALERT_WINDOW))
        assertEquals(listOf("'appops' 'set' 'com.gathin.tvhome' 'SYSTEM_ALERT_WINDOW' 'allow'"), x.lines.map { it.text })
    }
}
