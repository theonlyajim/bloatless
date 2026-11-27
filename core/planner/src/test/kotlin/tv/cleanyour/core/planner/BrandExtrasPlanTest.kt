package tv.cleanyour.core.planner

import tv.cleanyour.core.model.EnabledState
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.PackageState
import tv.cleanyour.core.model.Prior
import tv.cleanyour.core.planner.PlannerFixtures.plan
import tv.cleanyour.core.planner.PlannerFixtures.refused
import tv.cleanyour.core.planner.PlannerFixtures.snapshot
import tv.cleanyour.core.probe.PhoneRoles
import tv.cleanyour.core.spec.BundledPhoneExtras
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Bloatless 1.2.0 (brand extras): ticked packages become switch-offs, "Turn back on" a switch-on.
class BrandExtrasPlanTest {
    private val own = PackageName("com.ajim.bloatless")
    private val sms = PackageName("com.vendor.sms")
    private val roles = PhoneRoles(null, sms, null, null, null)
    private fun p(s: String) = PackageName(s)
    private val a = p("com.brand.a"); private val b = p("com.brand.b"); private val c = p("com.brand.c")
    private val x = p("com.brand.x"); private val y = p("com.brand.y")
    private val catalog = BundledPhoneExtras.parse("""
        # uad-ng abc1234 schema 1
        com.brand.a	R	BRAND	App A		a
        com.brand.b	R	ADS	App B		b
        com.brand.c	R	BRAND	App C		c
        com.brand.x	R	BRAND	X	com.brand.y	x
        com.brand.y	R	BRAND	Y		y
        com.vendor.sms	R	BRAND	SMS		sms
    """.trimIndent() + "\n")
    private fun sys(state: EnabledState) = PackageState(state, true, 1, null, false, false, null, false)
    private val phone = snapshot(extra = mapOf(a to sys(EnabledState.ENABLED), b to sys(EnabledState.ENABLED), c to sys(EnabledState.DISABLED_USER),
        x to sys(EnabledState.ENABLED), y to sys(EnabledState.ENABLED), sms to sys(EnabledState.ENABLED)))
    private fun req(off: List<PackageName> = emptyList(), on: List<PackageName> = emptyList()) = PlanRequest.BrandExtras(off, on, catalog, roles, false, own)

    @Test fun ticksBecomeDisables() {
        val steps = plan(req(off = listOf(a, b)), phone).steps
        assertEquals(listOf<Op>(Op.Disable(a), Op.Disable(b)), steps.map { it.op })
        assertTrue(steps.all { it.prior == Prior(packageState = EnabledState.ENABLED) })
    }

    @Test fun turnBackOnIsAnEnable() {
        val steps = plan(req(on = listOf(c)), phone).steps
        assertEquals(listOf<Op>(Op.Enable(c)), steps.map { it.op })
        assertEquals(Prior(packageState = EnabledState.DISABLED_USER), steps.single().prior)
    }

    @Test fun alreadyOffIsSkippedNotFailed() {
        assertEquals(emptyList(), plan(req(off = listOf(c)), phone).steps)
        assertEquals(emptyList(), plan(req(on = listOf(a)), phone).steps)
    }

    @Test fun refusalsStopThePlan() {
        assertTrue(refused(req(off = listOf(a, sms)), phone).any { "used by the phone" in it })
        assertTrue(refused(req(off = listOf(p("com.other.app"))), snapshot(extra = mapOf(p("com.other.app") to sys(EnabledState.ENABLED)))).any { "not in the brand extras list" in it })
    }

    @Test fun neededByIsRefusedUnlessBothGo() {
        assertTrue(refused(req(off = listOf(x)), phone).any { "needed by Y" in it })
        assertEquals(listOf<Op>(Op.Disable(x), Op.Disable(y)), plan(req(off = listOf(x, y)), phone).steps.map { it.op })
    }

    @Test fun persistentIsRefused() {
        val snap = snapshot(extra = mapOf(a to sys(EnabledState.ENABLED).copy(persistent = true)))
        assertTrue(refused(req(off = listOf(a)), snap).isNotEmpty())
    }

    @Test fun systemSwitchOnStaysRefusedInPhoneAction() {
        val r = PlanRequest.PhoneAction(PhoneVerb.SWITCH_ON, listOf(c), emptyList(), roles, false, own)
        assertTrue(refused(r, phone).any { "a system app (not changed in this version)" in it })
    }
}
