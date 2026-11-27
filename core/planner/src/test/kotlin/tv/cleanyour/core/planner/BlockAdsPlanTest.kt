package tv.cleanyour.core.planner

import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.Prior
import tv.cleanyour.core.model.SettingKey
import tv.cleanyour.core.model.Snapshot
import tv.cleanyour.core.ops.FailurePolicy
import tv.cleanyour.core.planner.PlannerFixtures.change
import tv.cleanyour.core.planner.PlannerFixtures.plan
import tv.cleanyour.core.planner.PlannerFixtures.refused
import tv.cleanyour.core.planner.PlannerFixtures.snapshot
import tv.cleanyour.core.store.SnapshotCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Bloatless 1.0.9 (Block ads): the TV's Private DNS pointed at AdGuard DNS, and put back from the
// change records (the TV's own values before Bloatless first touched them).
class BlockAdsPlanTest {
    private val mode = SettingKey.PRIVATE_DNS_MODE
    private val host = SettingKey.PRIVATE_DNS_SPECIFIER
    private val probe = "connectivitycheck.gstatic.com"

    private fun tv(m: String?, h: String?, sdk: Int = 30): Snapshot = snapshot().let { s ->
        s.copy(facts = s.facts.copy(sdk = sdk), settings = s.settings + mapOf(mode to m, host to h))
    }.let { it.copy(contentHash = SnapshotCodec.hash(it)) }

    private val on = PlanRequest.BlockAds(on = true, changes = emptyList())
    private fun off(vararg c: tv.cleanyour.core.model.ChangeRecord) = PlanRequest.BlockAds(on = false, changes = c.toList())

    @Test fun onSetsTheHostThenTheModeThenChecks() {
        val p = plan(on, tv(null, null))
        assertEquals(listOf(Op.SettingsPut(host, BlockAdsSpec.HOST), Op.SettingsPut(mode, "hostname"), Op.CheckDns(probe)), p.steps.map { it.op })
        assertEquals(listOf(Prior(settingValue = null), Prior(settingValue = null)), p.steps.take(2).map { it.prior })
        assertTrue(p.steps.all { it.onFailure == FailurePolicy.STOP_AND_ROLLBACK })
        assertTrue(p.steps.all { it.group == DefaultPlanner.GROUP_BLOCK_ADS })
        assertEquals(PlanKind.BLOCK_ADS, p.kind)
    }

    @Test fun onWhenAlreadyOnIsEmpty() {
        assertEquals(emptyList(), plan(on, tv("hostname", BlockAdsSpec.HOST)).steps)
    }

    @Test fun refusedBelowAndroid9() {
        assertTrue(refused(on, tv(null, null, sdk = 27)).any { "Android 9" in it })
    }

    @Test fun offRestoresWhatTheLedgerSaysTheTvHad() {
        val p = plan(off(change(0, Op.SettingsPut(host, BlockAdsSpec.HOST), Prior(settingValue = null)),
            change(1, Op.SettingsPut(mode, "hostname"), Prior(settingValue = "opportunistic"))), tv("hostname", BlockAdsSpec.HOST))
        assertEquals(listOf(Op.SettingsPut(mode, "opportunistic"), Op.SettingsPut(host, null)), p.steps.map { it.op }, "mode first: the TV never points at a deleted host")
        assertEquals(listOf(Prior(settingValue = "hostname"), Prior(settingValue = BlockAdsSpec.HOST)), p.steps.map { it.prior })
    }

    @Test fun offRestoresAnotherProviderTheTvHad() {
        val p = plan(off(change(0, Op.SettingsPut(host, BlockAdsSpec.HOST), Prior(settingValue = "dns.nextdns.io")),
            change(1, Op.SettingsPut(mode, "hostname"), Prior(settingValue = "hostname"))), tv("hostname", BlockAdsSpec.HOST))
        assertEquals(listOf(Op.SettingsPut(host, "dns.nextdns.io")), p.steps.map { it.op })
    }

    @Test fun offWithoutOurRecordsIsEmpty() {
        assertEquals(emptyList(), plan(off(), tv("hostname", BlockAdsSpec.HOST)).steps)
    }

    @Test fun undoEverythingPutsTheDnsBack() {
        val records = listOf(change(0, Op.SettingsPut(host, BlockAdsSpec.HOST), Prior(settingValue = null)),
            change(1, Op.SettingsPut(mode, "hostname"), Prior(settingValue = "opportunistic")))
        val ops = plan(PlanRequest.UndoEverything(records, removeLauncher = false), tv("hostname", BlockAdsSpec.HOST)).steps.map { it.op }
        assertTrue(Op.SettingsPut(mode, "opportunistic") in ops, ops.toString())
        assertTrue(Op.SettingsPut(host, null) in ops, ops.toString())
    }

    @Test fun isOnReadsBothSettings() {
        assertTrue(BlockAdsSpec.isOn(mapOf(mode to "hostname", host to BlockAdsSpec.HOST)))
        assertEquals(false, BlockAdsSpec.isOn(mapOf(mode to "opportunistic", host to BlockAdsSpec.HOST)))
        assertEquals(false, BlockAdsSpec.isOn(mapOf(mode to "hostname", host to "dns.nextdns.io")))
    }
}
