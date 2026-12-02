package tv.cleanyour.core.flows

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.TvId
import tv.cleanyour.core.store.DocumentStore

// A phone cleaned with Bloatless 1.1 to 1.3 (its record under "phones/<id>/", its runs under "tvs/<id>/").
// `switchedOff`: the apps Bloatless switched off there and did not switch back on, as its journal says.
data class LeftPhone(val name: String, val switchedOff: List<PackageName>)

// Bloatless 2.0.1: phone mode is gone, so the app cannot undo a phone any more. Once, it says so and
// names what it switched off on each phone (the person turns those back on in the phone's Settings).
// Phone-only steps (app-ops, removals) are not read back by this version and are not listed.
object PhoneLeftovers {
    const val SEEN = "phones-notice-seen.txt"

    suspend fun read(store: DocumentStore, ledger: RunLedger): List<LeftPhone> {
        if (store.read(SEEN) { true } == true) return emptyList()
        return store.list("phones").sorted().map { id ->
            val name = store.read("phones/$id/tv.json") { bytes -> nickname(bytes.decodeToString()) } ?: id
            val last = LinkedHashMap<PackageName, Boolean>()   // package -> switched off after its last change
            runCatching { ledger.changes(TvId(id)) }.getOrDefault(emptyList()).forEach { c ->
                when (val op = c.op) {
                    is Op.Disable -> last[op.pkg] = true
                    is Op.Enable -> last[op.pkg] = false
                    else -> {}
                }
            }
            LeftPhone(name, last.filterValues { it }.keys.toList())
        }
    }

    suspend fun markSeen(store: DocumentStore) = store.write(SEEN, "seen\n".encodeToByteArray())

    private fun nickname(text: String): String? = runCatching {
        ((Json.parseToJsonElement(text) as JsonObject)["nickname"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
    }.getOrNull()
}
