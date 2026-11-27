package tv.cleanyour.core.flows

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tv.cleanyour.core.engine.Engine
import tv.cleanyour.core.engine.RunStatus
import tv.cleanyour.core.model.AppOpMode
import tv.cleanyour.core.model.AppOpName
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.Tv
import tv.cleanyour.core.model.TvId
import tv.cleanyour.core.planner.BlockAdsSpec
import tv.cleanyour.core.planner.BrandExtras
import tv.cleanyour.core.planner.ExtrasView
import tv.cleanyour.core.planner.PhoneVerb
import tv.cleanyour.core.planner.PlanRequest
import tv.cleanyour.core.planner.PlanResult
import tv.cleanyour.core.probe.InFront
import tv.cleanyour.core.probe.PhoneApp
import tv.cleanyour.core.probe.PhoneProbe
import tv.cleanyour.core.probe.PhoneRoles
import tv.cleanyour.core.session.TvSession
import tv.cleanyour.core.store.Clock
import tv.cleanyour.core.store.SnapshotStore
import tv.cleanyour.core.store.TvRepository

// Bloatless 1.1.0 (phones): what Manage phone needs. `isSelf` tells a phone cleaning itself.
class PhoneDeps(
    val phones: TvRepository, val access: PhoneAccess, val probe: PhoneProbe, val runner: PlanRunner, val engine: Engine,
    val ledger: RunLedger, val snapshots: SnapshotStore, val blockAds: BlockAds?, val clock: Clock, val log: FlowLog,
    val ownPkg: PackageName, val isSelf: (Tv) -> Boolean, val prober: tv.cleanyour.core.probe.Prober,
    // Work that must outlive the screen (Done's debugging off), as SessionEnd runs in the app's scope.
    val appScope: CoroutineScope,
    // Bloatless 1.2.0: the brand extras list (BundledPhoneExtras.bundled in the app).
    val extras: tv.cleanyour.core.spec.PhoneExtrasCatalog = tv.cleanyour.core.spec.PhoneExtrasCatalog("", emptyMap()),
)

data class PhoneManageState(
    val phone: Tv? = null,
    val loading: Boolean = true,
    val offline: Boolean = false,
    val apps: List<PhoneApp> = emptyList(),
    val roles: PhoneRoles = PhoneRoles(null, null, null, null, null),
    val suspicious: List<Suspect> = emptyList(),
    val inFront: List<InFront> = emptyList(),
    val who: InFront? = null,
    val sideloaders: List<PackageName> = emptyList(),
    val sideloadBlocked: Boolean = false,
    val blockAds: BlockAdsTile = BlockAdsTile.OFF,
    val restorePointAtMs: Long? = null,
    val switchedOff: Int = 0,
    val busy: Boolean = false,
    val confirmRemove: PackageName? = null,
    val securitySettingsNeeded: Boolean = false,
    val lastResult: PhoneResult? = null,
    val lastReason: String? = null,   // the planner's reason when lastResult is REFUSED
    // Bloatless 1.2.0 (brand extras): what the Brand extras page lists, and what is ticked.
    val extras: ExtrasView = ExtrasView(emptyList(), emptyList(), emptyList()),
    val extrasTicks: Set<PackageName> = emptySet(),
)

enum class PhoneResult { DONE, NOTHING_TO_DO, REFUSED, FAILED, BLOCK_ADS_NO_DNS }

sealed interface PhoneManageIntent {
    data class Act(val verb: PhoneVerb, val pkg: PackageName) : PhoneManageIntent
    data class ConfirmRemove(val pkg: PackageName) : PhoneManageIntent
    data object CancelRemove : PhoneManageIntent
    data object RefreshWho : PhoneManageIntent
    data class SetBlockAds(val on: Boolean) : PhoneManageIntent
    data class SetSideload(val blocked: Boolean) : PhoneManageIntent
    data object UndoEverything : PhoneManageIntent
    // Bloatless 1.2.0 (brand extras)
    data class ToggleExtra(val pkg: PackageName) : PhoneManageIntent
    data class ToggleGroup(val group: tv.cleanyour.core.spec.ExtraGroup, val more: Boolean) : PhoneManageIntent   // all on if any is off, else all off
    data object CleanExtras : PhoneManageIntent
    data class TurnBackOn(val pkg: PackageName) : PhoneManageIntent
    data object Leave : PhoneManageIntent
}

// Manage phone: the first connect reads a baseline (nothing is written), then the apps, the roles and
// what was in front; every action is one PhoneAction plan through the runner (journaled, put back by
// Undo everything, except Remove); Block ads is the TV feature as is; leaving switches debugging off.
class PhoneManageMachine(private val d: PhoneDeps, scope: CoroutineScope, private val id: TvId) :
    Machine<PhoneManageState, PhoneManageIntent, Nothing>(PhoneManageState(), scope) {

    private data class Loaded(val phone: Tv, val apps: List<PhoneApp>, val roles: PhoneRoles, val front: List<InFront>, val sideloaders: List<PackageName>,
        val blockAds: BlockAdsTile, val restorePointAtMs: Long?, val switchedOff: Int, val sideloadBlocked: Boolean,
        val snapshot: tv.cleanyour.core.model.Snapshot?, val used: Set<PackageName>)
    private data object Offline
    private data class Busy(val on: Boolean)
    private data class Result(val r: PhoneResult, val securitySettings: Boolean = false, val reason: String? = null)
    private data class BlockAdsNow(val tile: BlockAdsTile)

    init { scope.launch { connect() } }

    private suspend fun session(): TvSession? = (d.access.session(id) as? AccessResult.Ok)?.session

    private suspend fun connect() {
        val s = session() ?: return send(Offline)
        // A run left open (the app died mid-run, or an earlier Done was cut off) would refuse every action (RUN_OPEN).
        if (d.engine.runState(id).value is tv.cleanyour.core.engine.RunState.Paused) attempt { d.engine.abandon(id) }
        // The restore point's first read, before any change (as Setup reads a TV's BASELINE).
        if (attempt { d.snapshots.baseline(id) }.getOrNull() == null) attempt { d.snapshots.save(d.prober.snapshot(s, tv.cleanyour.core.model.SnapshotReason.BASELINE)) }
        // Each visit reads the phone again: an OTA may have turned apps back on or added new ones (final review 3).
        else attempt { d.runner.freshSnapshot(s) }
        load(s)
    }

    private suspend fun load(s: TvSession) {
        val phone = d.phones.tvs.value.firstOrNull { it.id == id } ?: return send(Offline)
        val now = d.clock.nowMs()
        val apps = attempt { d.probe.apps(s) }.getOrDefault(emptyList())
        val roles = attempt { d.probe.roles(s) }.getOrDefault(PhoneRoles(null, null, null, null, null, known = false))
        val front = attempt { d.probe.recentlyInFront(s, now - WHO_WINDOW_MS, now) }.getOrDefault(emptyList())
        val sideloaders = attempt { d.probe.sideloaders(s) }.getOrDefault(emptyList())
        // 1.3.0: apps used in the last 30 days are never ticked by default (field test).
        val used = attempt { d.probe.lastUsed(s) }.getOrDefault(emptyMap()).filterValues { it >= now - BrandExtras.USED_WINDOW_MS }.keys
        val latest = attempt { d.snapshots.latest(id) }.getOrNull()
        val tile = when {
            phone.facts.sdk < BlockAdsSpec.MIN_SDK -> BlockAdsTile.NEEDS_ANDROID_9
            latest != null && BlockAdsSpec.isOn(latest.settings) -> BlockAdsTile.ON
            else -> BlockAdsTile.OFF
        }
        val changes = attempt { d.ledger.changes(id) }.getOrDefault(emptyList())
        val denied = changes.mapNotNull { (it.op as? Op.SetAppOp)?.takeIf { o -> o.appOp == AppOpName.REQUEST_INSTALL_PACKAGES } }
            .groupBy { it.pkg }.mapValues { (_, ops) -> ops.last().mode == AppOpMode.DENY }.filterValues { it }.keys
        // Every package with its state (brand extras are system packages, not in `apps`), from the latest read.
        val packages = latest?.packages.orEmpty()
        val off = changes.mapNotNull { (it.op as? Op.Disable)?.pkg }.toSet().count { p ->
            packages[p]?.let { !BrandExtras.isOn(it) } ?: (apps.firstOrNull { it.pkg == p }?.enabled == false) }
        send(Loaded(phone, apps, roles, front, sideloaders, tile, attempt { d.snapshots.baseline(id) }.getOrNull()?.takenAtMs, off, denied.isNotEmpty(), latest, used))
    }

    override fun reduce(state: PhoneManageState, event: Any): PhoneManageState = when (event) {
        is Loaded -> {
            val user = event.apps.map { it.pkg }.toSet()
            val relied = listOfNotNull(event.roles.keyboard, event.roles.sms, event.roles.dialer, event.roles.launcher, event.roles.assistant).toSet()
            state.copy(phone = event.phone, loading = false, offline = false, apps = event.apps, roles = event.roles,
                suspicious = Suspicion.of(event.apps.filter { it.pkg != d.ownPkg }, event.roles, d.clock.nowMs()), inFront = event.front,   // never Bloatless itself
                who = event.front.firstOrNull { it.pkg in user && it.pkg != d.ownPkg && it.pkg !in relied },
                sideloaders = event.sideloaders, sideloadBlocked = event.sideloadBlocked, blockAds = event.blockAds,
                restorePointAtMs = event.restorePointAtMs, switchedOff = event.switchedOff).let { st ->
                extrasSnapshot = event.snapshot
                extrasUsed = event.used
                extrasSelf = d.isSelf(event.phone)
                // The defaults, with what the person ticked or unticked kept across reloads (final review 4).
                val first = extrasView(st, emptySet())
                retick(st, (BrandExtras.defaultTicks(first) + manualOn - manualOff).filter { it in first.listed }.toSet())
            }
        }
        is PhoneManageIntent.ToggleExtra -> if (event.pkg !in state.extras.listed) state else
            retick(state, if (event.pkg in state.extrasTicks) unticked(state.extrasTicks, setOf(event.pkg)) else ticked(state.extrasTicks, setOf(event.pkg)))
        is PhoneManageIntent.ToggleGroup -> {
            // Blocked rows (needed by an app that stays on) are left out of a group tick (final review 2).
            val rows = (if (event.more) state.extras.more else state.extras.main).filter { it.group == event.group }.flatMap { it.rows }
                .filter { it.neededBy == null }.map { it.entry.pkg }.toSet()
            retick(state, if (rows.all { it in state.extrasTicks }) unticked(state.extrasTicks, rows) else ticked(state.extrasTicks, rows))
        }
        Offline -> state.copy(loading = false, offline = true)
        is Busy -> state.copy(busy = event.on)
        is BlockAdsNow -> state.copy(blockAds = event.tile)
        is Result -> state.copy(lastResult = event.r, lastReason = event.reason, securitySettingsNeeded = state.securitySettingsNeeded || event.securitySettings)
        is PhoneManageIntent.Act -> if (event.verb == PhoneVerb.REMOVE && !state.busy) state.copy(confirmRemove = event.pkg) else state
        is PhoneManageIntent.ConfirmRemove -> if (state.busy) state else state.copy(confirmRemove = null)   // busy: the dialog stays, to confirm again
        PhoneManageIntent.CancelRemove -> state.copy(confirmRemove = null)
        else -> state
    }

    override fun handle(event: Any, before: PhoneManageState, after: PhoneManageState) {
        if (before.busy && event is PhoneManageIntent) return
        when (event) {
            is PhoneManageIntent.Act -> if (event.verb != PhoneVerb.REMOVE) work { s -> act(s, event.verb, listOf(event.pkg)) }
            is PhoneManageIntent.ConfirmRemove -> if (before.confirmRemove == event.pkg) work { s -> act(s, PhoneVerb.REMOVE, listOf(event.pkg)) }
            PhoneManageIntent.RefreshWho -> work { s -> PhoneResult.DONE.also { load(s) } }
            is PhoneManageIntent.SetBlockAds -> work { s ->
                val phone = after.phone ?: return@work PhoneResult.FAILED
                // The switch shows what the tap did (the TV's Manage keeps its tapped state the same way).
                when (d.blockAds?.set(phone, s, event.on)) {
                    BlockAdsResult.ON -> PhoneResult.DONE.also { send(BlockAdsNow(BlockAdsTile.ON)) }
                    BlockAdsResult.OFF -> PhoneResult.DONE.also { send(BlockAdsNow(BlockAdsTile.OFF)) }
                    BlockAdsResult.UNCHANGED -> PhoneResult.DONE.also { send(BlockAdsNow(if (event.on) BlockAdsTile.ON else BlockAdsTile.OFF)) }
                    BlockAdsResult.NO_DNS -> PhoneResult.BLOCK_ADS_NO_DNS.also { send(BlockAdsNow(BlockAdsTile.OFF)) }
                    else -> PhoneResult.FAILED
                }
            }
            is PhoneManageIntent.SetSideload -> work { s ->
                if (event.blocked) act(s, PhoneVerb.BLOCK_SIDELOAD, after.sideloaders)
                else act(s, PhoneVerb.ALLOW_SIDELOAD, d.ledger.changes(id).mapNotNull { (it.op as? Op.SetAppOp)?.takeIf { o -> o.appOp == AppOpName.REQUEST_INSTALL_PACKAGES && o.mode == AppOpMode.DENY }?.pkg }.distinct())
            }
            PhoneManageIntent.UndoEverything -> work { s -> run(s, PlanRequest.UndoEverything(d.ledger.changes(id), removeLauncher = false)) }
            PhoneManageIntent.CleanExtras -> {
                val off = (before.extras.main + before.extras.more).flatMap { it.rows }.map { it.entry.pkg }.filter { it in before.extrasTicks }
                if (off.isNotEmpty()) work { s -> extrasRun(s, before, off, emptyList()) }
            }
            is PhoneManageIntent.TurnBackOn -> if (before.extras.switchedOff.any { it.pkg == event.pkg }) work { s -> extrasRun(s, before, emptyList(), listOf(event.pkg)) }
            // Done: another phone's debugging goes off (in the app's scope, so leaving the screen does not cancel it);
            // this phone itself keeps Wireless debugging on (the spec's self-mode rule).
            PhoneManageIntent.Leave -> {
                val phone = after.phone
                if (phone != null && !d.isSelf(phone)) d.appScope.launch { session()?.let { s -> attempt { run(s, PlanRequest.DebugOff, reload = false) } } }
            }
            else -> {}
        }
    }

    // One piece of work at a time, then the phone read again.
    private fun work(block: suspend (TvSession) -> PhoneResult) {
        scope.launch {
            send(Busy(true))
            val s = session()
            lastReason = null
            val r = if (s == null) PhoneResult.FAILED else attempt { block(s) }.getOrDefault(PhoneResult.FAILED)
            send(Result(r, lastSecurity, lastReason))
            lastSecurity = false
            send(Busy(false))
        }
    }

    // The brand extras page's inputs from the last load: every package with its state, and self-mode.
    @Volatile private var extrasSnapshot: tv.cleanyour.core.model.Snapshot? = null
    @Volatile private var extrasSelf = false
    @Volatile private var extrasUsed: Set<PackageName> = emptySet()
    // What the person ticked or unticked by hand, kept over reloads (Turn back on and Switch off reload the page).
    @Volatile private var manualOn: Set<PackageName> = emptySet()
    @Volatile private var manualOff: Set<PackageName> = emptySet()

    private fun extrasView(st: PhoneManageState, ticks: Set<PackageName>): ExtrasView =
        BrandExtras.view(d.extras, extrasSnapshot?.packages.orEmpty(), st.roles, extrasSelf, d.ownPkg, ticks, extrasSnapshot, extrasUsed)

    private fun ticked(ticks: Set<PackageName>, pkgs: Set<PackageName>): Set<PackageName> { manualOn = manualOn + pkgs; manualOff = manualOff - pkgs; return ticks + pkgs }
    private fun unticked(ticks: Set<PackageName>, pkgs: Set<PackageName>): Set<PackageName> { manualOff = manualOff + pkgs; manualOn = manualOn - pkgs; return ticks - pkgs }

    // A blocked row is never ticked: one that becomes blocked by an untick drops out (final review 2).
    private fun retick(st: PhoneManageState, ticks: Set<PackageName>): PhoneManageState {
        val settled = BrandExtras.settle(d.extras, extrasSnapshot?.packages.orEmpty(), ticks)
        return st.copy(extrasTicks = settled, extras = extrasView(st, settled))
    }

    private suspend fun extrasRun(s: TvSession, st: PhoneManageState, off: List<PackageName>, on: List<PackageName>): PhoneResult {
        val phone = st.phone ?: return PhoneResult.FAILED
        return run(s, PlanRequest.BrandExtras(off, on, d.extras, st.roles, d.isSelf(phone), d.ownPkg))
    }

    @Volatile private var lastSecurity = false
    @Volatile private var lastReason: String? = null

    private suspend fun act(s: TvSession, verb: PhoneVerb, pkgs: List<PackageName>): PhoneResult {
        if (pkgs.isEmpty()) return PhoneResult.NOTHING_TO_DO
        val st = state.value
        val phone = st.phone ?: return PhoneResult.FAILED
        return run(s, PlanRequest.PhoneAction(verb, pkgs, st.apps, st.roles, d.isSelf(phone), d.ownPkg))
    }

    private suspend fun run(s: TvSession, request: PlanRequest, reload: Boolean = true): PhoneResult {
        val phone = state.value.phone ?: return PhoneResult.FAILED
        val snapshot = attempt { d.runner.freshSnapshot(s) }.getOrNull() ?: return PhoneResult.FAILED
        val plan = when (val r = d.runner.plan(phone, request, snapshot)) {
            is PlanResult.Ok -> r.plan
            is PlanResult.Refused -> { d.log.line("phone: refused: ${r.reasons.joinToString("; ")}"); lastReason = r.reasons.joinToString("; "); return PhoneResult.REFUSED }
        }
        if (plan.steps.isEmpty()) return PhoneResult.NOTHING_TO_DO
        var outcome = d.runner.run(phone, plan, s)
        if (outcome is RunOutcome.StartRefused && outcome.refusal == tv.cleanyour.core.engine.StartRefusal.RUN_OPEN) {
            attempt { d.engine.abandon(id) }   // an open run from before (app death): end it and start again
            outcome = d.runner.run(phone, plan, s)
        }
        val finished = (outcome as? RunOutcome.Finished)?.state
        // HyperOS refuses permission and app-op changes until "USB debugging (Security settings)" is on.
        if (finished != null && finished.skipped.isNotEmpty() && phone.facts.brand.lowercase() in XIAOMI) lastSecurity = true
        if (reload) attempt { d.runner.freshSnapshot(s) }.also { load(s) }
        return when {
            outcome is RunOutcome.Paused -> { attempt { d.engine.abandon(id) }; PhoneResult.FAILED }
            finished == null || finished.status == RunStatus.ROLLED_BACK || finished.status == RunStatus.ABANDONED -> PhoneResult.FAILED
            // A phone action's step that was skipped did not happen (a device admin, a HyperOS refusal): not a success.
            (request is PlanRequest.PhoneAction || request is PlanRequest.BrandExtras) && finished.skipped.isNotEmpty() -> PhoneResult.FAILED
            else -> PhoneResult.DONE
        }
    }

    companion object {
        const val WHO_WINDOW_MS = 30 * 60_000L
        val XIAOMI = setOf("xiaomi", "redmi", "poco")
    }
}
