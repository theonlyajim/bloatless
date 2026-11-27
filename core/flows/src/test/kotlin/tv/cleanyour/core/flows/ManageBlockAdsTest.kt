package tv.cleanyour.core.flows

import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import tv.cleanyour.core.engine.PauseReason
import tv.cleanyour.core.engine.RunState
import tv.cleanyour.core.engine.RunStatus
import tv.cleanyour.core.model.AdbError
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.SettingKey
import tv.cleanyour.core.model.Snapshot
import tv.cleanyour.core.model.SnapshotReason
import tv.cleanyour.core.planner.BlockAdsSpec
import tv.cleanyour.core.planner.PlanKind
import tv.cleanyour.core.planner.PlanRequest
import tv.cleanyour.core.planner.PlanResult
import tv.cleanyour.core.store.SnapshotCodec
import tv.cleanyour.testing.fixtures.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

// Bloatless 1.0.9: the Block ads tile on Manage's main screen: what the TV has now, and one tap to turn it on or off.
class ManageBlockAdsTest {
    private val onOps = listOf(Op.SettingsPut(SettingKey.PRIVATE_DNS_SPECIFIER, BlockAdsSpec.HOST), Op.SettingsPut(SettingKey.PRIVATE_DNS_MODE, "hostname"), Op.CheckDns(BlockAdsSpec.PROBE_HOST))

    private fun read(mode: String?, host: String?, sdk: Int = 30, at: Long = Samples.NOW_MS + 3_600_000): Snapshot =
        Samples.snapshot(reason = SnapshotReason.MANUAL, takenAtMs = at).let { s ->
            s.copy(facts = s.facts.copy(sdk = sdk), settings = s.settings + mapOf(SettingKey.PRIVATE_DNS_MODE to mode, SettingKey.PRIVATE_DNS_SPECIFIER to host))
        }.let { it.copy(contentHash = SnapshotCodec.hash(it)) }

    private fun harness(): Harness = Harness().apply {
        planner.respond = { request, _ ->
            when (request) {
                is PlanRequest.BlockAds -> PlanResult.Ok(plan(if (request.on) onOps else listOf(Op.SettingsPut(SettingKey.PRIVATE_DNS_MODE, null)),
                    kind = PlanKind.BLOCK_ADS, id = if (request.on) "01FAKEBLOCKADSON0000000001" else "01FAKEBLOCKADSOFF000000001"))
                else -> PlanResult.Refused(listOf("not in this test"))
            }
        }
    }

    @Test fun tileReadsTheTv() = runTest(timeout = 30.seconds) {
        val h = harness(); h.knownTv()
        h.snapshots.save(read("hostname", BlockAdsSpec.HOST))
        val m = ManageMachine(h.manageDeps(), backgroundScope, null); settle()
        assertEquals(BlockAdsTile.ON, assertNotNull(m.state.value.current).blockAds)
        h.snapshots.save(read("opportunistic", null, at = Samples.NOW_MS + 7_200_000))
        h.tvs.upsert(h.tvs.tvs.value.single().copy(lastSeenAt = Samples.NOW_MS + 1)); settle()
        assertEquals(BlockAdsTile.OFF, assertNotNull(m.state.value.current).blockAds)
    }

    @Test fun tapTurnsItOnThenOff() = runTest(timeout = 30.seconds) {
        val h = harness(); h.knownTv()
        h.snapshots.save(read(null, null))
        val m = ManageMachine(h.manageDeps(), backgroundScope, null); settle()
        m.effects.test {
            m.dispatch(ManageIntent.SetBlockAds(true)); settle()
            assertEquals(SnackKind.BLOCK_ADS_ON, assertIs<ManageEffect.Snackbar>(drain().single()).kind)
        }
        assertEquals(BlockAdsTile.ON, assertNotNull(m.state.value.current).blockAds)
        m.effects.test {
            m.dispatch(ManageIntent.SetBlockAds(false)); settle()
            assertEquals(SnackKind.BLOCK_ADS_OFF, assertIs<ManageEffect.Snackbar>(drain().single()).kind)
        }
        assertEquals(BlockAdsTile.OFF, assertNotNull(m.state.value.current).blockAds)
        assertEquals(listOf(true, false), h.planner.requests.filterIsInstance<PlanRequest.BlockAds>().map { it.on })
    }

    @Test fun tileSaysAndroid9() = runTest(timeout = 30.seconds) {
        val h = harness(); h.knownTv()
        h.snapshots.save(read(null, null, sdk = 27))
        val m = ManageMachine(h.manageDeps(), backgroundScope, null); settle()
        assertEquals(BlockAdsTile.NEEDS_ANDROID_9, assertNotNull(m.state.value.current).blockAds)
        m.dispatch(ManageIntent.SetBlockAds(true)); settle()
        assertTrue(h.planner.requests.none { it is PlanRequest.BlockAds })
    }

    @Test fun aFailedCheckShowsTheMessage() = runTest(timeout = 30.seconds) {
        val h = harness(); h.knownTv()
        h.snapshots.save(read(null, null))
        h.engine.onStart = { p ->
            if (p.steps.any { it.op is Op.CheckDns }) emit(p.tvId, RunState.Paused(p, 2, PauseReason.STEP_FAILED, AdbError.NonZeroExit(1, "verify")))
            else finish(p, RunStatus.COMPLETED)
        }
        val m = ManageMachine(h.manageDeps(), backgroundScope, null); settle()
        m.effects.test {
            m.dispatch(ManageIntent.SetBlockAds(true)); settle()
            assertEquals(SnackKind.BLOCK_ADS_NO_DNS, assertIs<ManageEffect.Snackbar>(drain().single()).kind)
        }
    }
}
