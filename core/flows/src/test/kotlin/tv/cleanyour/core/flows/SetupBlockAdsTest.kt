package tv.cleanyour.core.flows

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import tv.cleanyour.core.discovery.DiscoveryEvent
import tv.cleanyour.core.model.Level
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.SettingKey
import tv.cleanyour.core.model.WizardDraft
import tv.cleanyour.core.planner.BlockAdsSpec
import tv.cleanyour.core.planner.PlanKind
import tv.cleanyour.core.planner.PlanRequest
import tv.cleanyour.core.planner.PlanResult
import tv.cleanyour.testing.fixtures.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

// Bloatless 1.0.9: "Block ads" on the Customise sheet, off by default, run after the clean-up.
@OptIn(ExperimentalCoroutinesApi::class)
class SetupBlockAdsTest {
    private suspend fun TestScope.toFound(h: Harness, m: SetupMachine) {
        h.discovery.emit(DiscoveryEvent.Found(miTvFound))
        settle()
        m.dispatch(SetupIntent.Start)
        settle()
        h.discovery.open5555[HOST] = true
        settle(2_100)
        settle(700)
    }

    private fun harness(sdk: Int = 30): Harness = Harness().apply {
        sessions.allowPromptFor[HOST] = "AB:CD:7F:2A"
        prober.facts = Samples.miTvFacts().copy(sdk = sdk)
        prober.snapshotFor = { r -> Samples.miTvSnapshot(reason = r).let { it.copy(facts = it.facts.copy(sdk = sdk)) }.let { it.copy(contentHash = tv.cleanyour.core.store.SnapshotCodec.hash(it)) } }
        val base = planner.respond
        planner.respond = { request, snap ->
            if (request is PlanRequest.BlockAds) PlanResult.Ok(plan(listOf(Op.SettingsPut(SettingKey.PRIVATE_DNS_SPECIFIER, BlockAdsSpec.HOST),
                Op.SettingsPut(SettingKey.PRIVATE_DNS_MODE, "hostname"), Op.CheckDns(BlockAdsSpec.PROBE_HOST)), kind = PlanKind.BLOCK_ADS, id = "01FAKEBLOCKADS000000000001"))
            else base(request, snap)
        }
    }

    private fun Harness.machine(scope: kotlinx.coroutines.CoroutineScope) =
        SetupMachine(setupDeps(blockAds = BlockAds(runner, engine, ledger, FlowLog { logLines += it })), scope, SetupStart.Fresh)

    @Test fun offByDefault() = runTest(timeout = 30.seconds) {
        val h = harness(); val m = h.machine(backgroundScope)
        toFound(h, m)
        assertTrue(m.extras.value.blockAdsOffered)
        assertEquals(false, h.tvs.tvs.value.single().wizard?.blockAds ?: false)
        m.dispatch(SetupIntent.MakeItClean); settle(); settle(1_000)
        assertIs<SetupState.Done>(m.state.value)
        assertTrue(h.planner.requests.none { it is PlanRequest.BlockAds })
        assertNull(m.extras.value.doneBlockAds)
    }

    @Test fun onRunsAfterTheCleanUp() = runTest(timeout = 30.seconds) {
        val h = harness(); val m = h.machine(backgroundScope)
        toFound(h, m)
        m.dispatch(SetupIntent.BlockAds(true)); settle()
        assertEquals(true, h.tvs.tvs.value.single().wizard?.blockAds)
        m.dispatch(SetupIntent.MakeItClean); settle(); settle(1_000)
        assertIs<SetupState.Done>(m.state.value)
        val kinds = h.planner.requests.map { it::class.simpleName }
        assertTrue(kinds.indexOf("Setup") < kinds.indexOf("BlockAds"), kinds.toString())
        assertEquals(BlockAdsResult.ON, m.extras.value.doneBlockAds)
    }

    @Test fun finishWaitsWhileItRuns() = runTest(timeout = 30.seconds) {
        val h = harness(); val m = h.machine(backgroundScope)
        h.engine.onStart = { p -> if (p.kind != PlanKind.BLOCK_ADS) finish(p, tv.cleanyour.core.engine.RunStatus.COMPLETED) }   // Block ads still running
        toFound(h, m)
        m.dispatch(SetupIntent.BlockAds(true)); settle()
        m.dispatch(SetupIntent.MakeItClean); settle(); settle(1_000)
        assertIs<SetupState.Done>(m.state.value)
        assertTrue(m.extras.value.blockAdsBusy)
        m.dispatch(SetupIntent.Finish); settle()
        assertNull(m.extras.value.finishing, "Finish switches debugging off, so it waits")
    }

    // Review 4: Done shows before the restore point and the screenshot; Finish waits from that moment, not only once Block ads starts.
    @Test fun finishWaitsFromTheMomentDoneShows() = runTest(timeout = 30.seconds) {
        val h = harness(); val m = h.machine(backgroundScope)
        h.engine.onStart = { p -> if (p.kind != PlanKind.WRITE_RESTORE_POINT) finish(p, tv.cleanyour.core.engine.RunStatus.COMPLETED) }   // the restore point still going
        toFound(h, m)
        m.dispatch(SetupIntent.BlockAds(true)); settle()
        m.dispatch(SetupIntent.MakeItClean); settle(); settle(1_000)
        assertIs<SetupState.Done>(m.state.value)
        assertTrue(h.planner.requests.none { it is PlanRequest.BlockAds }, "Block ads has not started yet")
        assertTrue(m.extras.value.blockAdsBusy)
        m.dispatch(SetupIntent.Finish); settle()
        assertNull(m.extras.value.finishing)
    }

    @Test fun notOfferedBelowAndroid9() = runTest(timeout = 30.seconds) {
        val h = harness(sdk = 27); val m = h.machine(backgroundScope)
        toFound(h, m)
        assertFalse(m.extras.value.blockAdsOffered)
        m.dispatch(SetupIntent.BlockAds(true)); settle()
        assertEquals(false, h.tvs.tvs.value.single().wizard?.blockAds ?: false)
        m.dispatch(SetupIntent.MakeItClean); settle(); settle(1_000)
        assertTrue(h.planner.requests.none { it is PlanRequest.BlockAds })
    }

    @Test fun theChoiceSurvivesARestartWithTheDraft() {
        val tv = Samples.tv().copy(wizard = WizardDraft(3, Level.SIMPLE, emptySet(), emptySet(), null, null, false, null, 5, blockAds = true))
        assertEquals(tv, TvJson.decode(TvJson.encode(tv)))
        val old = TvJson.encode(tv).decodeToString().replace(",\"block_ads\":true", "")
        assertEquals(false, TvJson.decode(old.encodeToByteArray()).wizard?.blockAds, "a draft from before 1.0.9 has it off")
    }
}
