package tv.cleanyour.core.flows

import kotlinx.coroutines.test.runTest
import tv.cleanyour.core.discovery.DiscoveryEvent
import tv.cleanyour.core.discovery.DiscoverySource
import tv.cleanyour.core.discovery.FoundTv
import tv.cleanyour.core.discovery.ServiceRef
import tv.cleanyour.core.engine.RunStatus
import tv.cleanyour.core.model.DeviceKind
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.TvId
import tv.cleanyour.core.planner.PlanKind
import tv.cleanyour.core.planner.PlanRequest
import tv.cleanyour.core.planner.PlanResult
import tv.cleanyour.core.planner.PhoneVerb
import tv.cleanyour.core.probe.InFront
import tv.cleanyour.core.probe.PhoneApp
import tv.cleanyour.core.probe.PhoneProbe
import tv.cleanyour.core.probe.PhoneRoles
import tv.cleanyour.core.session.TvSession
import tv.cleanyour.testing.fixtures.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Bloatless 1.1.0: pairing a phone, and Manage phone (baseline, suspicious apps, who showed that ad, actions).
class PhoneMachinesTest {
    private val own = PackageName("com.ajim.bloatless")
    private val game = PackageName("com.puzzle.jewel.block")
    private val wa = PackageName("com.whatsapp")
    private val now = Samples.NOW_MS

    private class FakePhoneProbe(var apps: List<PhoneApp>, var front: List<InFront> = emptyList()) : PhoneProbe {
        override suspend fun apps(s: TvSession) = apps
        override suspend fun roles(s: TvSession) = PhoneRoles(null, null, null, PackageName("com.miui.home"), null)
        override suspend fun recentlyInFront(s: TvSession, sinceMs: Long, nowMs: Long) = front
        override suspend fun sideloaders(s: TvSession) = listOf(PackageName("com.android.chrome"), PackageName("com.whatsapp"))
    }
    private fun app(p: PackageName, draws: Boolean = false) = PhoneApp(p, null, "com.android.vending", now - 400L * 86_400_000L, true, draws, false, false, true, false)

    private fun harness(pair: PairResult = PairResult.Paired("adb-X")): Pair<Harness, PhoneAccess> {
        val h = Harness()
        val phones = PhoneRepository(h.documents)
        val access = PhoneAccess(h.sessions, h.discovery, phones, h.clock, h.prober, { _ -> DeviceKind.PHONE }, { _, _, _ -> pair }, searchMs = 50)
        return h to access
    }
    private var self = false
    private var appScope: kotlinx.coroutines.CoroutineScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
    private fun deps(h: Harness, access: PhoneAccess, probe: PhoneProbe, brand: String = "Google") = PhoneDeps(
        phones = access.phones, access = access, probe = probe, runner = h.runner, engine = h.engine, ledger = h.ledger, snapshots = h.snapshots,
        blockAds = BlockAds(h.runner, h.engine, h.ledger, FlowLog { h.logLines += it }), clock = h.clock, log = FlowLog { h.logLines += it }, ownPkg = own, isSelf = { self }, prober = h.prober, appScope = appScope)

    private val pairing = ServiceRef("adb-X", HOST, 37001)
    private val connect = ServiceRef("adb-X", HOST, 37000)

    @Test fun aWrongCodeLeavesNoDevice() = runTest {
        val (h, access) = harness(PairResult.WrongCode)
        val m = PhoneConnectMachine(access, h.discovery, backgroundScope, self = false)
        m.dispatch(PhoneConnectIntent.Pick(pairing, connect)); settle()
        m.dispatch(PhoneConnectIntent.Code("000000")); settle()
        assertEquals(PairFail.WRONG_CODE, assertIs<PhoneConnectState.Failed>(m.state.value).fail)
        assertEquals(emptyList(), access.phones.tvs.value)
    }

    @Test fun pairingSavesThePhoneWithItsKind() = runTest {
        val (h, access) = harness()
        val m = PhoneConnectMachine(access, h.discovery, backgroundScope, self = false)
        m.dispatch(PhoneConnectIntent.Pick(pairing, connect)); settle()
        assertIs<PhoneConnectState.NeedsCode>(m.state.value)
        m.dispatch(PhoneConnectIntent.Code("482913")); settle()
        val done = assertIs<PhoneConnectState.Done>(m.state.value)
        assertEquals(DeviceKind.PHONE, access.phones.tvs.value.single { it.id == done.id }.kind)
    }

    @Test fun selfModeUsesTheOwnPairingService() = runTest {
        val (h, access) = harness()
        val m = PhoneConnectMachine(access, h.discovery, backgroundScope, self = true, ownHosts = { setOf(HOST) })
        h.discovery.emit(DiscoveryEvent.Found(FoundTv("192.0.2.99", null, null, setOf(DiscoverySource.ADB_TLS_PAIRING), null, ServiceRef("other", "192.0.2.99", 1), null, now)))
        h.discovery.emit(DiscoveryEvent.Found(FoundTv(HOST, null, null, setOf(DiscoverySource.ADB_TLS_PAIRING), null, pairing, connect, now)))
        settle()
        assertEquals(pairing, assertIs<PhoneConnectState.NeedsCode>(m.state.value).pairing, "the phone's own service, not another phone's")
    }

    // Field test (2026-11-27): the code typed into the notification before mDNS found the phone's own
    // pairing service was dropped, and the screen waited for ever. It is kept and used once the service shows.
    @Test fun selfModeKeepsACodeTypedBeforeTheServiceIsFound() = runTest {
        val (h, access) = harness()
        val m = PhoneConnectMachine(access, h.discovery, backgroundScope, self = true, ownHosts = { setOf(HOST) })
        m.dispatch(PhoneConnectIntent.Code("482913")); settle()
        assertEquals("482913", assertIs<PhoneConnectState.Choosing>(m.state.value).held)
        h.discovery.emit(DiscoveryEvent.Found(FoundTv(HOST, null, null, setOf(DiscoverySource.ADB_TLS_PAIRING), null, pairing, connect, now)))
        settle()
        assertIs<PhoneConnectState.Done>(m.state.value)
    }

    @Test fun selfModeSaysSoWhenNothingIsFound() = runTest {
        val (h, access) = harness()
        val m = PhoneConnectMachine(access, h.discovery, backgroundScope, self = true, ownHosts = { setOf(HOST) })
        settle()
        assertEquals(false, assertIs<PhoneConnectState.Choosing>(m.state.value).slow)
        settle(PhoneConnectMachine.SLOW_MS)
        assertEquals(true, assertIs<PhoneConnectState.Choosing>(m.state.value).slow, "after a while the screen tells the person what to check")
    }

    // 1.3.0 (field test: the 6 digits are tedious): another phone can scan a QR code instead. Android's
    // "Pair device with QR code" reads WIFI:T:ADB;S:<name>;P:<password>;; and then publishes its pairing
    // service under that name; Bloatless pairs with the password.
    @Test fun qrPairingFindsThePhoneByTheNameInTheCode() = runTest {
        val (h, access) = harness()
        val m = PhoneConnectMachine(access, h.discovery, backgroundScope, self = false, random = { "abc123" })
        m.dispatch(PhoneConnectIntent.UseQr); settle()
        val qr = assertIs<PhoneConnectState.ShowingQr>(m.state.value)
        assertEquals("WIFI:T:ADB;S:bloatless-abc123;P:abc123abc123;;", qr.payload)
        h.discovery.emit(DiscoveryEvent.Found(FoundTv("192.0.2.40", null, null, setOf(DiscoverySource.ADB_TLS_PAIRING), null, ServiceRef("adb-other", "192.0.2.40", 1), null, now)))
        settle()
        assertIs<PhoneConnectState.ShowingQr>(m.state.value, "another phone's pairing service is not ours")
        h.discovery.emit(DiscoveryEvent.Found(FoundTv(HOST, null, null, setOf(DiscoverySource.ADB_TLS_PAIRING), null, ServiceRef("bloatless-abc123", HOST, 41000), connect, now)))
        settle()
        assertIs<PhoneConnectState.Done>(m.state.value)
        m.dispatch(PhoneConnectIntent.UseCode); settle()
        assertIs<PhoneConnectState.Done>(m.state.value, "nothing after Done")
    }

    @Test fun qrCanGoBackToTheCodeWay() = runTest {
        val (h, access) = harness()
        val m = PhoneConnectMachine(access, h.discovery, backgroundScope, self = false, random = { "abc123" })
        m.dispatch(PhoneConnectIntent.UseQr); settle()
        m.dispatch(PhoneConnectIntent.UseCode); settle()
        assertIs<PhoneConnectState.Choosing>(m.state.value)
    }

    // Emulator run: each "Pair with code" dialog has a new port and mDNS may first report an older one;
    // the screen must follow the newest port for the same service, or pairing hits a closed port.
    @Test fun aNewerPortForTheSameServiceIsFollowed() = runTest {
        val (h, access) = harness()
        val m = PhoneConnectMachine(access, h.discovery, backgroundScope, self = true, ownHosts = { setOf(HOST) })
        h.discovery.emit(DiscoveryEvent.Found(FoundTv(HOST, null, null, setOf(DiscoverySource.ADB_TLS_PAIRING), null, ServiceRef("adb-X", HOST, 39543), null, now)))
        settle()
        h.discovery.emit(DiscoveryEvent.Updated(FoundTv(HOST, null, null, setOf(DiscoverySource.ADB_TLS_PAIRING), null, ServiceRef("adb-X", HOST, 40931), connect, now)))
        settle()
        val s = assertIs<PhoneConnectState.NeedsCode>(m.state.value)
        assertEquals(40931, s.pairing.port)
        assertEquals(connect, s.connect)
    }

    private suspend fun kotlinx.coroutines.test.TestScope.paired(h: Harness, access: PhoneAccess): TvId =
        assertIs<PairOutcome.Saved>(access.pairAndSave(pairing, connect, "482913", self = false)).phone.id

    @Test fun firstConnectTakesABaselineAndWritesNothing() = runTest {
        val (h, access) = harness(); val id = paired(h, access)
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(game, draws = true), app(wa)))), backgroundScope, id); settle()
        assertTrue(h.snapshots.baseline(id) != null, "a baseline to put back to")
        assertTrue(h.engine.calls.none { it is tv.cleanyour.testing.fixtures.FakeEngine.Call.Start })
        assertEquals(listOf(game), m.state.value.suspicious.map { it.app.pkg })
    }

    @Test fun removeAsksFirstAndNamesTheApp() = runTest {
        val (h, access) = harness(); val id = paired(h, access)
        h.planner.respond = { r, _ -> PlanResult.Ok(h.plan(if (r is PlanRequest.PhoneAction) listOf(Op.RemoveUserApp(game)) else emptyList(), kind = PlanKind.PHONE_ACTION, id = "01FAKEPHONE000000000000001")) }
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(game, draws = true)))), backgroundScope, id); settle()
        m.dispatch(PhoneManageIntent.Act(PhoneVerb.REMOVE, game)); settle()
        assertEquals(game, m.state.value.confirmRemove)
        assertTrue(h.planner.requests.none { it is PlanRequest.PhoneAction }, "nothing before the confirm")
        m.dispatch(PhoneManageIntent.ConfirmRemove(game)); settle()
        assertEquals(PhoneVerb.REMOVE, h.planner.requests.filterIsInstance<PlanRequest.PhoneAction>().single().verb)
        assertNull(m.state.value.confirmRemove)
    }

    @Test fun whoShowedThatAdIsTheNewestUserAppInFront() = runTest {
        val (h, access) = harness(); val id = paired(h, access)
        val front = listOf(InFront(game, now, wa, overlay = true), InFront(PackageName("com.miui.home"), now - 10, null, false), InFront(wa, now - 20, null, false))
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(game, draws = true), app(wa)), front)), backgroundScope, id); settle()
        assertEquals(game, m.state.value.who?.pkg)
        assertEquals(wa, m.state.value.who?.over)
    }

    @Test fun blockAdsWorksOnAPhone() = runTest {
        val (h, access) = harness(); val id = paired(h, access)
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(wa)))), backgroundScope, id); settle()
        m.dispatch(PhoneManageIntent.SetBlockAds(true)); settle()
        assertTrue(h.planner.requests.any { it is PlanRequest.BlockAds && it.on })
        // Emulator run: the switch stayed off after turning it on, so the next tap asked for "on" again.
        assertEquals(BlockAdsTile.ON, m.state.value.blockAds, "the switch shows what the tap did")
    }

    @Test fun bloatlessItselfIsNeverListedAsSuspicious() = runTest {
        val (h, access) = harness(); val id = paired(h, access)
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(own, draws = true), app(game, draws = true)))), backgroundScope, id); settle()
        assertEquals(listOf(game), m.state.value.suspicious.map { it.app.pkg })
    }

    @Test fun blockingSideloadNamesEveryAppThatMayInstall() = runTest {
        val (h, access) = harness(); val id = paired(h, access)
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(wa)))), backgroundScope, id); settle()
        m.dispatch(PhoneManageIntent.SetSideload(blocked = true)); settle()
        val r = h.planner.requests.filterIsInstance<PlanRequest.PhoneAction>().single()
        assertEquals(PhoneVerb.BLOCK_SIDELOAD, r.verb)
        assertEquals(listOf(PackageName("com.android.chrome"), wa), r.pkgs)
    }

    @Test fun leavingTurnsDebuggingOff() = runTest {
        val (h, access) = harness(); val id = paired(h, access)
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(wa)))), backgroundScope, id); settle()
        m.dispatch(PhoneManageIntent.Leave); settle()
        assertTrue(h.planner.requests.any { it == PlanRequest.DebugOff })
    }

    // Review 2: Done on this phone itself keeps Wireless debugging on (the spec's self-mode rule).
    @Test fun leavingThisPhoneKeepsDebuggingOn() = runTest {
        self = true
        val (h, access) = harness(); val id = paired(h, access)
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(wa)))), backgroundScope, id); settle()
        m.dispatch(PhoneManageIntent.Leave); settle()
        assertTrue(h.planner.requests.none { it == PlanRequest.DebugOff })
    }

    // Review 2: Done on another phone switches debugging off in the app's scope, so leaving the screen does not cancel it.
    @Test fun leavingRunsInTheAppScope() = runTest {
        appScope = backgroundScope
        val (h, access) = harness(); val id = paired(h, access)
        val screen = kotlinx.coroutines.CoroutineScope(backgroundScope.coroutineContext + kotlinx.coroutines.SupervisorJob(backgroundScope.coroutineContext[kotlinx.coroutines.Job]))
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(wa)))), screen, id); settle()
        m.dispatch(PhoneManageIntent.Leave); screen.coroutineContext[kotlinx.coroutines.Job]!!.cancel(); settle()
        assertTrue(h.planner.requests.any { it == PlanRequest.DebugOff })
    }

    // Review 3: a run left open (the app died, or an earlier Done was cut off) is abandoned on connect.
    @Test fun anOpenRunIsAbandonedOnConnect() = runTest {
        val (h, access) = harness(); val id = paired(h, access)
        val stuck = h.plan(listOf(Op.Disable(game)), kind = PlanKind.PHONE_ACTION, id = "01FAKESTUCK000000000000001")
        h.engine.emit(id, tv.cleanyour.core.engine.RunState.Paused(stuck, 0, tv.cleanyour.core.engine.PauseReason.CONNECTION_LOST, tv.cleanyour.core.model.AdbError.Transport.Closed))
        PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(wa)))), backgroundScope, id); settle()
        assertTrue(h.engine.calls.any { it is tv.cleanyour.testing.fixtures.FakeEngine.Call.Abandon })
    }

    // Review 4: a refusal and a skipped step are shown, not read as success.
    @Test fun failuresAreShown() = runTest {
        val (h, access) = harness(); val id = paired(h, access)
        h.planner.respond = { r, _ -> if (r is PlanRequest.PhoneAction) PlanResult.Refused(listOf("com.x: used by the phone")) else PlanResult.Ok(h.plan(emptyList(), kind = PlanKind.PHONE_ACTION, id = "01FAKEPHONE000000000000009")) }
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(game, draws = true)))), backgroundScope, id); settle()
        m.dispatch(PhoneManageIntent.Act(PhoneVerb.SWITCH_OFF, game)); settle()
        assertEquals(PhoneResult.REFUSED, m.state.value.lastResult)
        assertEquals("com.x: used by the phone", m.state.value.lastReason)
        h.planner.respond = { r, _ -> PlanResult.Ok(h.plan(if (r is PlanRequest.PhoneAction) listOf(Op.Disable(game)) else emptyList(), kind = PlanKind.PHONE_ACTION, id = "01FAKEPHONE000000000000008")) }
        h.engine.onStart = { p -> if (p.kind == PlanKind.PHONE_ACTION) emit(p.tvId, tv.cleanyour.core.engine.RunState.Finished(p, RunStatus.COMPLETED_WITH_SKIPS, p.steps, null)) else finish(p, RunStatus.COMPLETED) }
        m.dispatch(PhoneManageIntent.Act(PhoneVerb.SWITCH_OFF, game)); settle()
        assertEquals(PhoneResult.FAILED, m.state.value.lastResult, "the one app's step was skipped")
    }

    @Test fun aXiaomiRefusalShowsTheSecuritySettingsNote() = runTest {
        val (h, access) = harness(); val id = paired(h, access)
        access.phones.upsert(access.phones.tvs.value.single().let { it.copy(facts = it.facts.copy(brand = "Redmi")) })
        h.planner.respond = { r, _ -> PlanResult.Ok(h.plan(if (r is PlanRequest.PhoneAction) listOf(Op.Disable(game)) else emptyList(), kind = PlanKind.PHONE_ACTION, id = "01FAKEPHONE000000000000002")) }
        h.engine.onStart = { p -> if (p.kind == PlanKind.PHONE_ACTION) emit(p.tvId, tv.cleanyour.core.engine.RunState.Finished(p, RunStatus.COMPLETED_WITH_SKIPS, p.steps, null)) else finish(p, RunStatus.COMPLETED) }
        val m = PhoneManageMachine(deps(h, access, FakePhoneProbe(listOf(app(game, draws = true)))), backgroundScope, id); settle()
        m.dispatch(PhoneManageIntent.Act(PhoneVerb.SWITCH_OFF, game)); settle()
        assertTrue(m.state.value.securitySettingsNeeded)
    }
}
