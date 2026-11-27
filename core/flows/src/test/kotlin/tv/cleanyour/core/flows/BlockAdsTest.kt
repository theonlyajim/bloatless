package tv.cleanyour.core.flows

import kotlinx.coroutines.test.runTest
import tv.cleanyour.core.engine.PauseReason
import tv.cleanyour.core.engine.RunState
import tv.cleanyour.core.engine.RunStatus
import tv.cleanyour.core.model.AdbError
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.SettingKey
import tv.cleanyour.core.planner.BlockAdsSpec
import tv.cleanyour.core.planner.PlanKind
import tv.cleanyour.core.planner.PlanRequest
import tv.cleanyour.core.planner.PlanResult
import tv.cleanyour.testing.fixtures.FakeEngine
import tv.cleanyour.testing.fixtures.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Bloatless 1.0.9 (Block ads): running the BlockAds plan, and the fallback when the TV cannot
// resolve names afterwards. The planner and engine are the harness fakes, so these pin the order of
// plans and engine calls; the settings each plan writes are BlockAdsPlanTest's.
class BlockAdsTest {
    private val onOps = listOf(Op.SettingsPut(SettingKey.PRIVATE_DNS_SPECIFIER, BlockAdsSpec.HOST), Op.SettingsPut(SettingKey.PRIVATE_DNS_MODE, "hostname"), Op.CheckDns(BlockAdsSpec.PROBE_HOST))
    private val offOps = listOf(Op.SettingsPut(SettingKey.PRIVATE_DNS_MODE, null), Op.SettingsPut(SettingKey.PRIVATE_DNS_SPECIFIER, null))

    private fun harness(onSteps: List<Op> = onOps, offSteps: List<Op> = offOps): Harness = Harness().apply {
        planner.respond = { request, _ ->
            when (request) {
                is PlanRequest.BlockAds -> PlanResult.Ok(plan(if (request.on) onSteps else offSteps, kind = PlanKind.BLOCK_ADS,
                    id = if (request.on) "01FAKEBLOCKADSON0000000001" else "01FAKEBLOCKADSOFF000000001"))
                else -> PlanResult.Refused(listOf("not in this test"))
            }
        }
    }

    private fun blockAds(h: Harness) = BlockAds(h.runner, h.engine, h.ledger, FlowLog { h.logLines += it })

    @Test fun onWithWorkingDnsIsOn() = runTest {
        val h = harness(); val tv = h.knownTv()
        assertEquals(BlockAdsResult.ON, blockAds(h).set(tv, h.session, on = true))
        assertEquals(listOf(true), h.planner.requests.filterIsInstance<PlanRequest.BlockAds>().map { it.on })
        assertTrue(h.logLines.contains("block ads: on"))
    }

    @Test fun theTvIsReadAgainAfterTheChange() = runTest {
        val h = harness(); val tv = h.knownTv()
        var reads = 0
        h.prober.snapshotFor = { r -> reads++; Samples.snapshot(reason = r, takenAtMs = Samples.NOW_MS + 1_000L * reads) }
        assertEquals(BlockAdsResult.ON, blockAds(h).set(tv, h.session, on = true))
        assertEquals(2, reads, "one read to plan from, one after the run")
        assertEquals(Samples.NOW_MS + 2_000, h.snapshots.latest(tv.id)?.takenAtMs, "the read after the run is the newest")
    }

    // Review 3: like every other write, a change marks the TV as written to (debugging goes off at the end) and
    // writes the restore point again; an unchanged TV does neither.
    @Test fun aChangeMarksTheTvAndWritesTheRestorePoint() = runTest {
        val h = harness(); val tv = h.knownTv()
        val started = mutableListOf<tv.cleanyour.core.model.TvId>(); val restored = mutableListOf<String>()
        val b = BlockAds(h.runner, h.engine, h.ledger, FlowLog { h.logLines += it }, onStarted = { started += it }, afterChange = { t, _ -> restored += t.nickname })
        assertEquals(BlockAdsResult.ON, b.set(tv, h.session, on = true))
        assertEquals(listOf(tv.id), started)
        assertEquals(listOf(tv.nickname), restored)
        val quiet = harness(onSteps = emptyList()); val tv2 = quiet.knownTv(); restored.clear()
        BlockAds(quiet.runner, quiet.engine, quiet.ledger, FlowLog {}, afterChange = { t, _ -> restored += t.nickname }).set(tv2, quiet.session, on = true)
        assertEquals(emptyList(), restored)
    }

    @Test fun aFailedCheckPutsBackOnlyTheDnsSettings() = runTest {
        val h = harness(); val tv = h.knownTv()
        h.engine.onStart = { p ->
            if (p.steps.any { it.op is Op.CheckDns }) emit(p.tvId, RunState.Paused(p, 2, PauseReason.STEP_FAILED, AdbError.NonZeroExit(1, "verify")))
            else finish(p, RunStatus.COMPLETED)
        }
        assertEquals(BlockAdsResult.NO_DNS, blockAds(h).set(tv, h.session, on = true))
        assertEquals(listOf(true, false), h.planner.requests.filterIsInstance<PlanRequest.BlockAds>().map { it.on })
        assertEquals(listOf(PlanRequest.BlockAds::class), h.planner.requests.map { it::class }.distinct(), "no other plan")
        assertTrue(h.engine.calls.any { it is FakeEngine.Call.Abandon }, "the paused run is abandoned first")
        assertTrue(h.logLines.contains("block ads: no dns, put back"))
    }

    @Test fun offAfterOnIsOff() = runTest {
        val h = harness(); val tv = h.knownTv()
        assertEquals(BlockAdsResult.OFF, blockAds(h).set(tv, h.session, on = false))
        assertTrue(h.logLines.contains("block ads: off"))
    }

    @Test fun onTwiceIsUnchanged() = runTest {
        val h = harness(onSteps = emptyList()); val tv = h.knownTv()
        assertEquals(BlockAdsResult.UNCHANGED, blockAds(h).set(tv, h.session, on = true))
        assertTrue(h.engine.calls.none { it is FakeEngine.Call.Start }, "an empty plan is not started")
    }

    @Test fun aRefusedPlanFails() = runTest {
        val h = Harness().apply { planner.respond = { _, _ -> PlanResult.Refused(listOf("Block ads needs Android 9 or later")) } }
        val tv = h.knownTv()
        assertEquals(BlockAdsResult.FAILED, blockAds(h).set(tv, h.session, on = true))
    }
}
