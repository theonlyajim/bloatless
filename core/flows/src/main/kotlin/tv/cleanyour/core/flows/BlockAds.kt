package tv.cleanyour.core.flows

import tv.cleanyour.core.engine.Engine
import tv.cleanyour.core.engine.RunStatus
import tv.cleanyour.core.model.Tv
import tv.cleanyour.core.planner.PlanRequest
import tv.cleanyour.core.planner.PlanResult
import tv.cleanyour.core.session.TvSession

// Bloatless 1.0.9 (Block ads): the TV's Private DNS on AdGuard DNS, or back to its own. Turning it
// on ends with a check that the TV still resolves names; when that check fails the run pauses, it is
// abandoned, and a BlockAds(off) plan puts back exactly the two DNS settings from the change records,
// so a TV is never left without internet. Nothing else on the TV is touched. Setup runs it after the
// clean-up, Manage from its tile.
// Like every other write (TvWriter): a started run marks the TV for SessionEnd (debugging goes off at the end), and
// a change writes the TV's restore point again (D44).
class BlockAds(
    private val runner: PlanRunner, private val engine: Engine, private val ledger: RunLedger, private val log: FlowLog,
    private val onStarted: (tv.cleanyour.core.model.TvId) -> Unit = {},
    private val afterChange: suspend (Tv, TvSession) -> Unit = { _, _ -> },
) {

    suspend fun set(tv: Tv, session: TvSession, on: Boolean): BlockAdsResult {
        val end = runOnce(tv, session, on)
        val result = when {
            end == null -> BlockAdsResult.FAILED
            end == Run.EMPTY -> BlockAdsResult.UNCHANGED
            end == Run.DONE -> if (on) BlockAdsResult.ON else BlockAdsResult.OFF
            on && end == Run.PAUSED -> {
                attempt { engine.abandon(tv.id) }
                if (runOnce(tv, session, on = false) in setOf(Run.DONE, Run.EMPTY)) BlockAdsResult.NO_DNS else BlockAdsResult.FAILED
            }
            else -> BlockAdsResult.FAILED
        }
        if (result == BlockAdsResult.ON || result == BlockAdsResult.OFF || result == BlockAdsResult.NO_DNS) attempt { afterChange(tv, session) }
        log.line("block ads: " + when (result) {
            BlockAdsResult.ON -> "on"
            BlockAdsResult.OFF -> "off"
            BlockAdsResult.UNCHANGED -> "unchanged"
            BlockAdsResult.NO_DNS -> "no dns, put back"
            BlockAdsResult.FAILED -> "failed"
        })
        return result
    }

    private enum class Run { EMPTY, DONE, PAUSED, OTHER }

    // One BlockAds plan, planned on a fresh snapshot with every change this app made to the TV.
    private suspend fun runOnce(tv: Tv, session: TvSession, on: Boolean): Run? {
        val snapshot = attempt { runner.freshSnapshot(session) }.getOrNull() ?: return null
        val changes = attempt { ledger.changes(tv.id) }.getOrNull() ?: return null
        val plan = when (val r = runner.plan(tv, PlanRequest.BlockAds(on, changes), snapshot)) {
            is PlanResult.Ok -> r.plan
            is PlanResult.Refused -> { log.line("block ads: refused: ${r.reasons.joinToString("; ")}"); return null }
        }
        if (plan.steps.isEmpty()) return Run.EMPTY
        return when (val outcome = runner.run(tv, plan, session, onStarted = { onStarted(tv.id) })) {
            is RunOutcome.Finished -> if (outcome.state.status == RunStatus.ROLLED_BACK || outcome.state.status == RunStatus.ABANDONED) Run.OTHER
                else Run.DONE.also { attempt { runner.freshSnapshot(session) } }   // the TV as it is now, for Manage's tile and the next plan
            is RunOutcome.Paused -> Run.PAUSED
            else -> Run.OTHER
        }
    }
}

enum class BlockAdsResult { ON, OFF, UNCHANGED, NO_DNS, FAILED }
