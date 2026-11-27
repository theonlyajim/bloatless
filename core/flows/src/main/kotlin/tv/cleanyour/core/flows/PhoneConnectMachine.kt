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
    // `slow`: nothing found after a while (self: Wireless debugging is off, or its pairing screen is shut).
    // `held`: self only, a code typed into the notification before the pairing service was found.
    data class Choosing(val seen: List<Pair<ServiceRef, ServiceRef?>>, val slow: Boolean = false, val held: String? = null) : PhoneConnectState
    data class NeedsCode(val device: String, val pairing: ServiceRef, val connect: ServiceRef?, val self: Boolean) : PhoneConnectState
    data object Pairing : PhoneConnectState
    data class Failed(val fail: PairFail, val reason: String?, val pairing: ServiceRef, val connect: ServiceRef?) : PhoneConnectState
    data class Done(val id: TvId) : PhoneConnectState
    // 1.3.0: another phone scans this with Settings' "Pair device with QR code"; it then publishes its
    // pairing service under `name`, and Bloatless pairs with `password`.
    data class ShowingQr(val name: String, val password: String) : PhoneConnectState {
        val payload: String get() = "WIFI:T:ADB;S:$name;P:$password;;"
    }
}

enum class PairFail { WRONG_CODE, FAILED }

sealed interface PhoneConnectIntent {
    data class Pick(val pairing: ServiceRef, val connect: ServiceRef?) : PhoneConnectIntent
    data class Code(val code: String) : PhoneConnectIntent
    data object Retry : PhoneConnectIntent
    data object UseQr : PhoneConnectIntent     // 1.3.0: another phone only
    data object UseCode : PhoneConnectIntent   // back from the QR code to the list and the 6 digits
}

class PhoneConnectMachine(
    private val access: PhoneAccess,
    private val discovery: Discovery,
    scope: CoroutineScope,
    private val self: Boolean,
    private val ownHosts: () -> Set<String> = { setOf("127.0.0.1") },
    // Six letters or digits from a secure random source (the QR code's name and password).
    private val random: () -> String = ::randomPart,
) : Machine<PhoneConnectState, PhoneConnectIntent, Nothing>(PhoneConnectState.Choosing(emptyList()), scope) {

    private data class Seen(val pairing: ServiceRef, val connect: ServiceRef?)
    private data object Slow
    private data class Finished(val outcome: PairOutcome, val pairing: ServiceRef, val connect: ServiceRef?)

    init {
        scope.launch {
            discovery.discover().collect { e ->
                val tv = (e as? DiscoveryEvent.Found)?.tv ?: (e as? DiscoveryEvent.Updated)?.tv ?: return@collect
                val p = tv.pairingService ?: return@collect
                if (!self || p.host in ownHosts()) send(Seen(p, tv.connectService))
            }
        }
        scope.launch { kotlinx.coroutines.delay(SLOW_MS); send(Slow) }
    }

    override fun reduce(state: PhoneConnectState, event: Any): PhoneConnectState = when (event) {
        is Seen -> when (state) {
            is PhoneConnectState.Choosing -> if (self) { if (state.held != null) PhoneConnectState.Pairing else PhoneConnectState.NeedsCode("This phone", event.pairing, event.connect, true) }
                else state.copy(seen = state.seen.filterNot { it.first.name == event.pairing.name } + (event.pairing to event.connect))
            // Each "Pair with code" dialog opens a new port, and mDNS may report an older one first: follow the newest.
            is PhoneConnectState.NeedsCode -> if (event.pairing.name == state.pairing.name) state.copy(pairing = event.pairing, connect = event.connect ?: state.connect) else state
            is PhoneConnectState.Failed -> if (event.pairing.name == state.pairing.name) state.copy(pairing = event.pairing, connect = event.connect ?: state.connect) else state
            is PhoneConnectState.ShowingQr -> if (event.pairing.name == state.name) PhoneConnectState.Pairing else state
            else -> state
        }
        PhoneConnectIntent.UseQr -> if (!self && state is PhoneConnectState.Choosing) PhoneConnectState.ShowingQr("bloatless-${random()}", random() + random()) else state
        PhoneConnectIntent.UseCode -> if (state is PhoneConnectState.ShowingQr) PhoneConnectState.Choosing(emptyList()) else state
        is PhoneConnectIntent.Pick -> PhoneConnectState.NeedsCode(event.pairing.name, event.pairing, event.connect, self)
        // Self: the code may come from the notification before mDNS has found the pairing service; keep it.
        is PhoneConnectIntent.Code -> when {
            state is PhoneConnectState.NeedsCode -> PhoneConnectState.Pairing
            self && state is PhoneConnectState.Choosing -> state.copy(held = event.code.trim())
            else -> state
        }
        Slow -> if (state is PhoneConnectState.Choosing && state.seen.isEmpty()) state.copy(slow = true) else state
        PhoneConnectIntent.Retry -> if (state is PhoneConnectState.Failed) PhoneConnectState.NeedsCode(state.pairing.name, state.pairing, state.connect, self) else state
        is Finished -> when (val o = event.outcome) {
            is PairOutcome.Saved -> PhoneConnectState.Done(o.phone.id)
            PairOutcome.WrongCode -> PhoneConnectState.Failed(PairFail.WRONG_CODE, null, event.pairing, event.connect)
            is PairOutcome.Failed -> PhoneConnectState.Failed(PairFail.FAILED, o.reason, event.pairing, event.connect)
        }
        else -> state
    }

    override fun handle(event: Any, before: PhoneConnectState, after: PhoneConnectState) {
        if (event is PhoneConnectIntent.Code && before is PhoneConnectState.NeedsCode) pair(before.pairing, before.connect, event.code.trim())
        if (event is Seen && before is PhoneConnectState.Choosing && before.held != null && after is PhoneConnectState.Pairing) pair(event.pairing, event.connect, before.held)
        if (event is Seen && before is PhoneConnectState.ShowingQr && after is PhoneConnectState.Pairing) pair(event.pairing, event.connect, before.password)
    }

    private fun pair(pairing: ServiceRef, connect: ServiceRef?, code: String) = scope.launch {
        val o = attempt { access.pairAndSave(pairing, connect, code, self) }.getOrElse { PairOutcome.Failed(it.javaClass.simpleName) }
        send(Finished(o, pairing, connect))
    }

    companion object { const val SLOW_MS = 20_000L }
}

private val QR_CHARS = "abcdefghijkmnpqrstuvwxyz23456789"
private val secure = java.security.SecureRandom()
private fun randomPart(): String = String(CharArray(6) { QR_CHARS[secure.nextInt(QR_CHARS.length)] })
