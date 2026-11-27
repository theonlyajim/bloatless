package tv.cleanyour.core.flows

import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withTimeoutOrNull
import tv.cleanyour.core.discovery.Discovery
import tv.cleanyour.core.discovery.DiscoveryEvent
import tv.cleanyour.core.discovery.ServiceRef
import tv.cleanyour.core.model.DebugState
import tv.cleanyour.core.model.Endpoint
import tv.cleanyour.core.model.Level
import tv.cleanyour.core.model.Tv
import tv.cleanyour.core.model.TvId
import tv.cleanyour.core.model.TrustRecord
import tv.cleanyour.core.probe.DeviceKindReader
import tv.cleanyour.core.probe.Prober
import tv.cleanyour.core.model.ConnectionState
import tv.cleanyour.core.session.OpenResult
import tv.cleanyour.core.session.SessionManager
import tv.cleanyour.core.store.Clock
import tv.cleanyour.core.store.DocumentStore

// Bloatless 1.1.0 (RFC-PHONE-1): phones and tablets, stored under phones/ so no TV flow ever lists one.
class PhoneRepository private constructor(private val inner: DocumentTvRepository) : tv.cleanyour.core.store.TvRepository by inner {
    constructor(store: DocumentStore) : this(DocumentTvRepository(store, "phones"))
    suspend fun load() = inner.load()
}

// What pairing with the 6-digit code gave (the app adapts adb/pairing's result to this).
sealed interface PairResult {
    data class Paired(val deviceGuid: String?) : PairResult
    data object WrongCode : PairResult
    data class Failed(val reason: String) : PairResult
}

fun interface Pairer { suspend fun pair(host: String, port: Int, code: String): PairResult }

sealed interface PairOutcome {
    data class Saved(val phone: Tv) : PairOutcome
    data object WrongCode : PairOutcome
    data class Failed(val reason: String) : PairOutcome
}

// Pairing, then the TLS connect, then the phone saved with its kind; later connects find the phone's
// Wireless debugging port again by its mDNS service name (it changes whenever debugging is toggled).
class PhoneAccess(
    private val sessions: SessionManager,
    private val discovery: Discovery,
    private val phones: tv.cleanyour.core.store.TvRepository,
    private val clock: Clock,
    private val prober: Prober,
    private val kinds: DeviceKindReader,
    private val pairer: Pairer,
    private val searchMs: Long = 8_000,
) {
    fun live(id: TvId) = sessions.existing(id)?.takeIf { it.state.value is ConnectionState.Connected }

    suspend fun pairAndSave(pairing: ServiceRef, connect: ServiceRef?, code: String, self: Boolean): PairOutcome {
        when (val r = pairer.pair(pairing.host, pairing.port, code)) {
            PairResult.WrongCode -> return PairOutcome.WrongCode
            is PairResult.Failed -> return PairOutcome.Failed(r.reason)
            is PairResult.Paired -> {}
        }
        val target = connect ?: findConnect(pairing.host, null) ?: return PairOutcome.Failed("Wireless debugging's port was not found")
        val endpoint = Endpoint.Tls(target.host, target.port, target.name)
        val session = when (val o = sessions.open(endpoint, null) {}) {
            is OpenResult.Ok -> o.session
            is OpenResult.Failed -> return PairOutcome.Failed("could not connect after pairing: ${o.error}")
        }
        val facts = attempt { prober.facts(session) }.getOrElse { return PairOutcome.Failed("could not read the phone") }
        val kind = attempt { kinds.kind(session) }.getOrDefault(tv.cleanyour.core.model.DeviceKind.PHONE)
        val now = clock.nowMs()
        val old = phones.tvs.value.firstOrNull { it.id == session.tvId }
        val phone = Tv(
            id = session.tvId, nickname = old?.nickname ?: if (self) "This phone" else facts.model, room = old?.room, facts = facts,
            endpoints = listOf(endpoint), lastSubnet = null,
            trust = TrustRecord(adbKeyId = "phone-mode", tlsCertSha256 = null, firstConnectedAt = old?.trust?.firstConnectedAt ?: now, pairedAt = now),
            profileId = null, level = Level.SIMPLE, launcher = null, wizard = null, lastSeenAt = now, debugging = DebugState.ON, kind = kind,
        )
        phones.upsert(phone)
        return PairOutcome.Saved(phone)
    }

    suspend fun session(id: TvId): AccessResult {
        live(id)?.let { return AccessResult.Ok(it) }
        val phone = phones.tvs.value.firstOrNull { it.id == id } ?: return AccessResult.Unknown
        val saved = phone.endpoints.filterIsInstance<Endpoint.Tls>()
        val name = saved.firstNotNullOfOrNull { it.serviceName }
        val found = findConnect(saved.firstOrNull()?.host, name)?.let { Endpoint.Tls(it.host, it.port, it.name) }
        for (e in listOfNotNull(found) + saved) {
            when (val o = sessions.open(e, id) {}) {
                is OpenResult.Ok -> {
                    if (phone.endpoints != listOf(e)) phones.upsert(phone.copy(endpoints = listOf(e), lastSeenAt = clock.nowMs(), debugging = DebugState.ON))
                    return AccessResult.Ok(o.session)
                }
                is OpenResult.Failed -> if (o.error is tv.cleanyour.core.model.AdbError.Policy.WrongTv) return AccessResult.Failed(o.error)
            }
        }
        return AccessResult.Failed(tv.cleanyour.core.model.AdbError.Transport.Unreachable)
    }

    // The `_adb-tls-connect` service with this name (or, without a name, on this host), seen within searchMs.
    private suspend fun findConnect(host: String?, name: String?): ServiceRef? = withTimeoutOrNull(searchMs) {
        discovery.discover().mapNotNull { e -> (e as? DiscoveryEvent.Found)?.tv ?: (e as? DiscoveryEvent.Updated)?.tv }
            .mapNotNull { it.connectService }
            .first { s -> if (name != null) s.name == name else s.host == host }
    }
}
