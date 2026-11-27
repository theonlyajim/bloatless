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
