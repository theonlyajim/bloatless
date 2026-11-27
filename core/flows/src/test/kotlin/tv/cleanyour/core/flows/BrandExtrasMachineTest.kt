package tv.cleanyour.core.flows

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import tv.cleanyour.core.discovery.ServiceRef
import tv.cleanyour.core.engine.RunStatus
import tv.cleanyour.core.model.DeviceKind
import tv.cleanyour.core.model.EnabledState
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.PackageState
import tv.cleanyour.core.model.SnapshotReason
import tv.cleanyour.core.model.TvId
import tv.cleanyour.core.planner.PlanKind
import tv.cleanyour.core.planner.PlanRequest
import tv.cleanyour.core.planner.PlanResult
import tv.cleanyour.core.probe.InFront
import tv.cleanyour.core.probe.PhoneApp
import tv.cleanyour.core.probe.PhoneProbe
import tv.cleanyour.core.probe.PhoneRoles
import tv.cleanyour.core.session.TvSession
import tv.cleanyour.core.spec.BundledPhoneExtras
import tv.cleanyour.core.spec.ExtraGroup
import tv.cleanyour.testing.fixtures.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

// Bloatless 1.2.0 (brand extras): Manage phone lists, ticks, cleans and turns back on.
class BrandExtrasMachineTest {
    private val own = PackageName("com.ajim.bloatless")
    private fun p(s: String) = PackageName(s)
    private val a = p("com.brand.ads"); private val b = p("com.brand.adv"); private val c = p("com.brand.off"); private val d2 = p("com.brand.ads2")
    private val catalog = BundledPhoneExtras.parse("""
        # uad-ng abc1234 schema 1
        com.brand.ads	R	ADS	Ads		a
        com.brand.ads2	R	ADS	Ads 2		a2
        com.brand.adv	A	BRAND	Adv		b
        com.brand.off	R	BRAND	Off		c
        com.brand.x	R	BRAND	X	com.brand.y	needs y
        com.brand.y	R	BRAND	Y		y
    """.trimIndent() + "\n")

    private class Probe(val used: Map<PackageName, Long> = emptyMap()) : PhoneProbe {
        override suspend fun lastUsed(s: TvSession) = used
        override suspend fun apps(s: TvSession) = emptyList<PhoneApp>()
        override suspend fun roles(s: TvSession) = PhoneRoles(null, null, null, PackageName("com.miui.home"), null)
        override suspend fun recentlyInFront(s: TvSession, sinceMs: Long, nowMs: Long) = emptyList<InFront>()
        override suspend fun sideloaders(s: TvSession) = emptyList<PackageName>()
    }

    private fun sys(on: Boolean) = PackageState(if (on) EnabledState.ENABLED else EnabledState.DISABLED_USER, true, 1, null, false, false, null, false)

    private suspend fun TestScope.setUp(packages: Map<PackageName, PackageState>, brand: String = "Google"): Triple<Harness, PhoneAccess, TvId> {
        val h = Harness()
        val phones = PhoneRepository(h.documents)
        val access = PhoneAccess(h.sessions, h.discovery, phones, h.clock, h.prober, { _ -> DeviceKind.PHONE }, { _, _, _ -> PairResult.Paired("adb-X") }, searchMs = 50)
        val id = assertIs<PairOutcome.Saved>(access.pairAndSave(ServiceRef("adb-X", HOST, 37001), ServiceRef("adb-X", HOST, 37000), "482913", self = false)).phone.id
        if (brand != "Google") access.phones.upsert(access.phones.tvs.value.single().let { it.copy(facts = it.facts.copy(brand = brand)) })
        // Samples.snapshot works out the content hash (the store keys snapshots by it; copy() would keep the old one).
        h.prober.snapshotFor = { r: SnapshotReason -> Samples.snapshot(tvId = id, packages = packages, reason = r, takenAtMs = Samples.NOW_MS + 1_000) }
        h.snapshots.save(Samples.snapshot(tvId = id, packages = packages, takenAtMs = Samples.NOW_MS + 1_000))
        return Triple(h, access, id)
    }

    private fun machine(h: Harness, access: PhoneAccess, id: TvId, scope: kotlinx.coroutines.CoroutineScope, probe: PhoneProbe = Probe()) = PhoneManageMachine(PhoneDeps(
        phones = access.phones, access = access, probe = probe, runner = h.runner, engine = h.engine, ledger = h.ledger, snapshots = h.snapshots,
        blockAds = null, clock = h.clock, log = FlowLog { h.logLines += it }, ownPkg = own, isSelf = { false }, prober = h.prober, appScope = scope,
        extras = catalog), scope, id)

    private val phone = mapOf(p("com.brand.ads") to sys(true), p("com.brand.ads2") to sys(true), p("com.brand.adv") to sys(true), p("com.brand.off") to sys(false))

    @Test fun loadListsAndTicksRecommended() = runTest {
        val (h, access, id) = setUp(phone)
        val m = machine(h, access, id, backgroundScope); settle()
        val s = m.state.value
        assertEquals(setOf(a, d2), s.extras.main.flatMap { it.rows }.map { it.entry.pkg }.toSet())
        assertEquals(setOf(b), s.extras.more.flatMap { it.rows }.map { it.entry.pkg }.toSet())
        assertEquals(setOf(a, d2), s.extrasTicks)
        assertEquals(listOf(c), s.extras.switchedOff.map { it.pkg })
    }

    // 1.3.0: an ad app the person opened this month is listed but not ticked; one from months ago is ticked.
    @Test fun anAppUsedThisMonthIsNotTicked() = runTest {
        val (h, access, id) = setUp(phone)
        val now = h.clock.nowMs()
        val m = machine(h, access, id, backgroundScope, Probe(mapOf(a to now - 2L * 86_400_000L, d2 to now - 90L * 86_400_000L))); settle()
        assertEquals(setOf(d2), m.state.value.extrasTicks)
        assertTrue(m.state.value.extras.main.flatMap { it.rows }.single { it.entry.pkg == a }.used)
    }

    @Test fun noExtrasNoCard() = runTest {
        val (h, access, id) = setUp(mapOf(p("com.unrelated") to sys(true)))
        val m = machine(h, access, id, backgroundScope); settle()
        assertTrue(m.state.value.extras.listed.isEmpty())
        assertTrue(m.state.value.extrasTicks.isEmpty())
    }

    @Test fun toggleExtraAndGroup() = runTest {
        val (h, access, id) = setUp(phone)
        val m = machine(h, access, id, backgroundScope); settle()
        m.dispatch(PhoneManageIntent.ToggleExtra(a)); settle()
        assertEquals(setOf(d2), m.state.value.extrasTicks)
        m.dispatch(PhoneManageIntent.ToggleGroup(ExtraGroup.ADS, more = false)); settle()
        assertEquals(setOf(a, d2), m.state.value.extrasTicks, "one was off: the group comes on")
        m.dispatch(PhoneManageIntent.ToggleGroup(ExtraGroup.ADS, more = false)); settle()
        assertEquals(emptySet(), m.state.value.extrasTicks, "all were on: the group goes off")
        m.dispatch(PhoneManageIntent.ToggleExtra(b)); settle()
        assertEquals(setOf(b), m.state.value.extrasTicks, "an Advanced one can be ticked by hand")
    }

    @Test fun cleanSendsTheTickedOnes() = runTest {
        val (h, access, id) = setUp(phone)
        val m = machine(h, access, id, backgroundScope); settle()
        m.dispatch(PhoneManageIntent.ToggleExtra(d2)); settle()
        m.dispatch(PhoneManageIntent.CleanExtras); settle()
        val r = h.planner.requests.filterIsInstance<PlanRequest.BrandExtras>().single()
        assertEquals(listOf(a), r.off)
        assertEquals(emptyList(), r.on)
    }

    @Test fun turnBackOnSendsOne() = runTest {
        val (h, access, id) = setUp(phone)
        val m = machine(h, access, id, backgroundScope); settle()
        m.dispatch(PhoneManageIntent.TurnBackOn(c)); settle()
        val r = h.planner.requests.filterIsInstance<PlanRequest.BrandExtras>().single()
        assertEquals(emptyList(), r.off)
        assertEquals(listOf(c), r.on)
    }

    // Final review 2: unticking the app that needs X drops X too (it is blocked again).
    @Test fun untickingTheNeederDropsTheNeeded() = runTest {
        val x = p("com.brand.x"); val y = p("com.brand.y")
        val (h, access, id) = setUp(mapOf(x to sys(true), y to sys(true)))
        val m = machine(h, access, id, backgroundScope); settle()
        assertEquals(emptySet(), m.state.value.extrasTicks, "brand apps are not ticked by default (1.3.0)")
        m.dispatch(PhoneManageIntent.ToggleExtra(y)); settle()
        m.dispatch(PhoneManageIntent.ToggleExtra(x)); settle()
        assertEquals(setOf(x, y), m.state.value.extrasTicks)
        m.dispatch(PhoneManageIntent.ToggleExtra(y)); settle()
        assertEquals(emptySet(), m.state.value.extrasTicks, "X is blocked once Y stays on")
        m.dispatch(PhoneManageIntent.ToggleGroup(ExtraGroup.BRAND, more = true)); settle()
        assertTrue(x !in m.state.value.extrasTicks, "a group tick leaves blocked rows out")
    }

    // Final review 3: a later visit reads the phone again, not the last stored snapshot.
    @Test fun aLaterVisitReadsThePhoneAgain() = runTest {
        val (h, access, id) = setUp(phone)
        val newer = phone + (c to sys(true))   // an OTA turned Off back on
        h.prober.snapshotFor = { r: SnapshotReason -> Samples.snapshot(tvId = id, packages = newer, reason = r, takenAtMs = Samples.NOW_MS + 5_000) }
        val m = machine(h, access, id, backgroundScope); settle()
        assertTrue(m.state.value.extras.switchedOff.isEmpty())
        assertTrue(c in m.state.value.extras.listed)
    }

    // Final review 4: what the person unticked stays unticked after a reload (Turn back on reloads).
    @Test fun anUntickSurvivesAReload() = runTest {
        val (h, access, id) = setUp(phone)
        val m = machine(h, access, id, backgroundScope); settle()
        m.dispatch(PhoneManageIntent.ToggleExtra(a)); settle()
        h.planner.respond = { r, _ -> PlanResult.Ok(h.plan(if (r is PlanRequest.BrandExtras) listOf(Op.Enable(c)) else emptyList(), kind = PlanKind.PHONE_ACTION, id = "01FAKEPHONE000000000000072")) }
        m.dispatch(PhoneManageIntent.TurnBackOn(c)); settle()
        assertEquals(PhoneResult.DONE, m.state.value.lastResult, "the run happened, and the page loaded again")
        assertTrue(a !in m.state.value.extrasTicks)
        assertTrue(d2 in m.state.value.extrasTicks)
    }

    @Test fun xiaomiRefusalShowsTheNoteOnExtras() = runTest {
        val (h, access, id) = setUp(phone, brand = "Xiaomi")
        h.planner.respond = { r, _ -> PlanResult.Ok(h.plan(if (r is PlanRequest.BrandExtras) listOf(Op.Disable(a)) else emptyList(), kind = PlanKind.PHONE_ACTION, id = "01FAKEPHONE000000000000071")) }
        h.engine.onStart = { pl -> if (pl.kind == PlanKind.PHONE_ACTION) emit(pl.tvId, tv.cleanyour.core.engine.RunState.Finished(pl, RunStatus.COMPLETED_WITH_SKIPS, pl.steps, null)) else finish(pl, RunStatus.COMPLETED) }
        val m = machine(h, access, id, backgroundScope); settle()
        m.dispatch(PhoneManageIntent.CleanExtras); settle()
        assertEquals(PhoneResult.FAILED, m.state.value.lastResult)
        assertTrue(m.state.value.securitySettingsNeeded)
    }
}
