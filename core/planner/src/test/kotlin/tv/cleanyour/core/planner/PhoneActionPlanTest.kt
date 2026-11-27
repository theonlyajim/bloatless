package tv.cleanyour.core.planner

import tv.cleanyour.core.model.AppOpMode
import tv.cleanyour.core.model.AppOpName
import tv.cleanyour.core.model.EnabledState
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.PackageState
import tv.cleanyour.core.model.Prior
import tv.cleanyour.core.planner.PlannerFixtures.change
import tv.cleanyour.core.planner.PlannerFixtures.plan
import tv.cleanyour.core.planner.PlannerFixtures.refused
import tv.cleanyour.core.planner.PlannerFixtures.snapshot
import tv.cleanyour.core.probe.PhoneApp
import tv.cleanyour.core.probe.PhoneRoles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Bloatless 1.1.0 (phones): the app actions and the rules that keep a phone working.
class PhoneActionPlanTest {
    private val own = PackageName("com.ajim.bloatless")
    private val game = PackageName("com.puzzle.jewel.block")
    private val fb = PackageName("com.facebook.katana")
    private val kb = PackageName("com.swiftkey.keyboard")
    private fun app(p: PackageName, preload: Boolean = false, drawsOver: Boolean = false, enabled: Boolean = true, muted: Boolean = false, installs: Boolean = false) =
        PhoneApp(p, null, if (preload) null else "com.android.vending", 0, true, drawsOver, installs, preload, enabled, muted)
    private val apps = listOf(app(game, drawsOver = true), app(fb, preload = true), app(kb))
    private val roles = PhoneRoles(keyboard = kb, sms = PackageName("com.google.android.apps.messaging"), dialer = null, launcher = PackageName("com.miui.home"), assistant = null)
    private val phone = snapshot(extra = mapOf(game to PackageState(EnabledState.ENABLED, false, 3, null, false, false, "Block Puzzle", true),
        fb to PackageState(EnabledState.ENABLED, false, 1, null, false, false, "Facebook", true)))
    private fun act(verb: PhoneVerb, p: List<PackageName>, self: Boolean = false, list: List<PhoneApp> = apps) = PlanRequest.PhoneAction(verb, p, list, roles, self, own)

    @Test fun switchOffIsADisableWithPrior() {
        val p = plan(act(PhoneVerb.SWITCH_OFF, listOf(game)), phone)
        assertEquals(listOf<Op>(Op.Disable(game)), p.steps.map { it.op })
        assertEquals(Prior(packageState = EnabledState.ENABLED), p.steps.single().prior)
        assertEquals(PlanKind.PHONE_ACTION, p.kind)
    }

    @Test fun removeIsUser0AndRefusedForAPreload() {
        assertEquals(listOf<Op>(Op.RemoveUserApp(game)), plan(act(PhoneVerb.REMOVE, listOf(game)), phone).steps.map { it.op })
        assertTrue(refused(act(PhoneVerb.REMOVE, listOf(fb)), phone).any { "came with the phone" in it })
        assertEquals(listOf<Op>(Op.Disable(fb)), plan(act(PhoneVerb.SWITCH_OFF, listOf(fb)), phone).steps.map { it.op }, "a preload may be switched off")
    }

    @Test fun stopDrawingSetsSystemAlertWindowIgnoreWithThePriorMode() {
        val s = plan(act(PhoneVerb.STOP_DRAWING, listOf(game)), phone).steps.single()
        assertEquals(Op.SetAppOp(game, AppOpName.SYSTEM_ALERT_WINDOW, AppOpMode.IGNORE), s.op)
        assertEquals(Prior(settingValue = "allow"), s.prior)
    }

    @Test fun muteSetsPostNotificationIgnore() {
        assertEquals(listOf<Op>(Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.IGNORE)), plan(act(PhoneVerb.MUTE, listOf(game)), phone).steps.map { it.op })
    }

    // 1.1.2 (field test): on Android 13+ mute also takes the notification permission away.
    @Test fun muteOnAndroid13TakesThePermission() {
        val p13 = phone.copy(facts = phone.facts.copy(sdk = 33))
        assertEquals(listOf<Op>(Op.SetAppOp(game, AppOpName.POST_NOTIFICATION, AppOpMode.IGNORE, permission = true)), plan(act(PhoneVerb.MUTE, listOf(game)), p13).steps.map { it.op })
        assertEquals(false, (plan(act(PhoneVerb.STOP_DRAWING, listOf(game), list = listOf(app(game, drawsOver = true))), p13).steps.single().op as Op.SetAppOp).permission, "only notifications")
        assertEquals(false, (plan(act(PhoneVerb.MUTE, listOf(game)), phone.copy(facts = phone.facts.copy(sdk = 32))).steps.single().op as Op.SetAppOp).permission)
    }

    @Test fun blockSideloadDeniesRequestInstallPackagesForTheAppsNamed() {
        val chrome = PackageName("com.android.chrome"); val wa = PackageName("com.whatsapp")
        val ops = plan(act(PhoneVerb.BLOCK_SIDELOAD, listOf(chrome, wa)), phone).steps.map { it.op }
        assertEquals(listOf<Op>(Op.SetAppOp(chrome, AppOpName.REQUEST_INSTALL_PACKAGES, AppOpMode.DENY), Op.SetAppOp(wa, AppOpName.REQUEST_INSTALL_PACKAGES, AppOpMode.DENY)), ops,
            "a system browser may lose the install permission: it is only an app-op, put back by Undo")
    }

    @Test fun rolesAreNeverActedOn() {
        assertTrue(refused(act(PhoneVerb.SWITCH_OFF, listOf(kb)), phone).any { "used by the phone" in it })
        assertTrue(refused(act(PhoneVerb.STOP_DRAWING, listOf(PackageName("com.miui.home"))), phone).any { "used by the phone" in it })
    }

    // Review 5: without the roles read, nothing that could be the keyboard or SMS app is switched off or removed.
    @Test fun unknownRolesRefuseTheRiskyVerbs() {
        val unknown = PhoneRoles(null, null, null, null, null, known = false)
        for (v in listOf(PhoneVerb.SWITCH_OFF, PhoneVerb.REMOVE, PhoneVerb.MUTE))
            assertTrue(refused(PlanRequest.PhoneAction(v, listOf(game), apps, unknown, false, own), phone).any { "relies on" in it }, v.name)
        assertEquals(1, plan(PlanRequest.PhoneAction(PhoneVerb.STOP_DRAWING, listOf(game), apps, unknown, false, own), phone).steps.size)
    }

    // Review 6: a protected app among the sideloaders is left out; the others still lose the permission.
    @Test fun sideloadSkipsProtectedAppsInsteadOfRefusingAll() {
        val sms = PackageName("com.google.android.apps.messaging"); val chrome = PackageName("com.android.chrome")
        val ops = plan(act(PhoneVerb.BLOCK_SIDELOAD, listOf(sms, chrome)), phone).steps.map { it.op }
        assertEquals(listOf<Op>(Op.SetAppOp(chrome, AppOpName.REQUEST_INSTALL_PACKAGES, AppOpMode.DENY)), ops)
    }

    @Test fun systemAppsAreRefused() {
        assertTrue(refused(act(PhoneVerb.SWITCH_OFF, listOf(PackageName("com.miui.msa.global"))), phone).any { "system app" in it })
    }

    @Test fun selfModeNeverTargetsItsOwnConnection() {
        assertTrue(refused(act(PhoneVerb.SWITCH_OFF, listOf(own)), phone).any { "Bloatless" in it })
        assertTrue(refused(act(PhoneVerb.SWITCH_OFF, listOf(PackageName("com.android.settings")), self = true), phone).any { "connection" in it })
        // The sideload switch leaves them out instead (review 6): nothing is planned for them.
        assertEquals(emptyList(), plan(act(PhoneVerb.BLOCK_SIDELOAD, listOf(PackageName("com.android.settings"), PackageName("com.android.shell")), self = true), phone).steps)
    }

    @Test fun undoEverythingPutsAppOpsBack() {
        val records = listOf(change(0, Op.SetAppOp(game, AppOpName.SYSTEM_ALERT_WINDOW, AppOpMode.IGNORE), Prior(settingValue = "allow")),
            change(1, Op.Disable(fb), Prior(packageState = EnabledState.ENABLED)))
        val after = snapshot(extra = mapOf(game to PackageState(EnabledState.ENABLED, false, 3, null, false, false, "Block Puzzle", true),
            fb to PackageState(EnabledState.DISABLED_USER, false, 1, null, false, false, "Facebook", true)))
        val ops = plan(PlanRequest.UndoEverything(records, removeLauncher = false), after).steps.map { it.op }
        assertTrue(Op.SetAppOp(game, AppOpName.SYSTEM_ALERT_WINDOW, AppOpMode.ALLOW) in ops, ops.toString())
        assertTrue(ops.any { it is Op.Enable && it.pkg == fb } || ops.any { it is Op.DefaultState && it.pkg == fb }, ops.toString())
    }

    @Test fun nothingIsPlannedForAPhoneWhenTheAppAlreadyHasThatState() {
        assertEquals(emptyList(), plan(act(PhoneVerb.SWITCH_OFF, listOf(game), list = listOf(app(game, enabled = false))), phone).steps)
        assertEquals(emptyList(), plan(act(PhoneVerb.STOP_DRAWING, listOf(game), list = listOf(app(game, drawsOver = false))), phone).steps)
        assertEquals(emptyList(), plan(act(PhoneVerb.MUTE, listOf(game), list = listOf(app(game, muted = true))), phone).steps)
    }
}
