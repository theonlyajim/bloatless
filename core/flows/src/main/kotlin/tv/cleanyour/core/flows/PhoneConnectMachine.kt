package tv.cleanyour.core.flows

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tv.cleanyour.core.discovery.Discovery
import tv.cleanyour.core.discovery.DiscoveryEvent
import tv.cleanyour.core.discovery.ServiceRef
import tv.cleanyour.core.model.TvId

// Bloatless 1.1.0 (phones): pairing with the 6-digit code. Another phone: the person picks the phone
// seen on the network (its `_adb-tls-pairing` service). This phone (self): its own pairing service is
// chosen by itself; the code comes in through the notification reply (the app dispatches Code).
sealed interface PhoneConnectState {
    data class Choosing(val seen: List<Pair<ServiceRef, ServiceRef?>>) : PhoneConnectState
    data class NeedsCode(val device: String, val pairing: ServiceRef, val connect: ServiceRef?, val self: Boolean) : PhoneConnectState
    data object Pairing : PhoneConnectState
    data class Failed(val fail: PairFail, val reason: String?, val pairing: ServiceRef, val connect: ServiceRef?) : PhoneConnectState
    data class Done(val id: TvId) : PhoneConnectState
}

enum class PairFail { WRONG_CODE, FAILED }

sealed interface PhoneConnectIntent {
    data class Pick(val pairing: ServiceRef, val connect: ServiceRef?) : PhoneConnectIntent
    data class Code(val code: String) : PhoneConnectIntent
    data object Retry : PhoneConnectIntent
}

class PhoneConnectMachine(
    private val access: PhoneAccess,
    private val discovery: Discovery,
    scope: CoroutineScope,
    private val self: Boolean,
    private val ownHosts: () -> Set<String> = { setOf("127.0.0.1") },
) : Machine<PhoneConnectState, PhoneConnectIntent, Nothing>(PhoneConnectState.Choosing(emptyList()), scope) {

    private data class Seen(val pairing: ServiceRef, val connect: ServiceRef?)
    private data class Finished(val outcome: PairOutcome, val pairing: ServiceRef, val connect: ServiceRef?)

    init {
        scope.launch {
            discovery.discover().collect { e ->
                val tv = (e as? DiscoveryEvent.Found)?.tv ?: (e as? DiscoveryEvent.Updated)?.tv ?: return@collect
                val p = tv.pairingService ?: return@collect
                if (!self || p.host in ownHosts()) send(Seen(p, tv.connectService))
            }
        }
    }

    override fun reduce(state: PhoneConnectState, event: Any): PhoneConnectState = when (event) {
        is Seen -> when (state) {
            is PhoneConnectState.Choosing -> if (self) PhoneConnectState.NeedsCode("This phone", event.pairing, event.connect, true)
                else state.copy(seen = state.seen.filterNot { it.first.name == event.pairing.name } + (event.pairing to event.connect))
            // Each "Pair with code" dialog opens a new port, and mDNS may report an older one first: follow the newest.
            is PhoneConnectState.NeedsCode -> if (event.pairing.name == state.pairing.name) state.copy(pairing = event.pairing, connect = event.connect ?: state.connect) else state
            is PhoneConnectState.Failed -> if (event.pairing.name == state.pairing.name) state.copy(pairing = event.pairing, connect = event.connect ?: state.connect) else state
            else -> state
        }
        is PhoneConnectIntent.Pick -> PhoneConnectState.NeedsCode(event.pairing.name, event.pairing, event.connect, self)
        is PhoneConnectIntent.Code -> if (state is PhoneConnectState.NeedsCode) PhoneConnectState.Pairing else state
        PhoneConnectIntent.Retry -> if (state is PhoneConnectState.Failed) PhoneConnectState.NeedsCode(state.pairing.name, state.pairing, state.connect, self) else state
        is Finished -> when (val o = event.outcome) {
            is PairOutcome.Saved -> PhoneConnectState.Done(o.phone.id)
            PairOutcome.WrongCode -> PhoneConnectState.Failed(PairFail.WRONG_CODE, null, event.pairing, event.connect)
            is PairOutcome.Failed -> PhoneConnectState.Failed(PairFail.FAILED, o.reason, event.pairing, event.connect)
        }
        else -> state
    }

    override fun handle(event: Any, before: PhoneConnectState, after: PhoneConnectState) {
        if (event is PhoneConnectIntent.Code && before is PhoneConnectState.NeedsCode) scope.launch {
            val o = attempt { access.pairAndSave(before.pairing, before.connect, event.code.trim(), self) }.getOrElse { PairOutcome.Failed(it.javaClass.simpleName) }
            send(Finished(o, before.pairing, before.connect))
        }
    }
}
