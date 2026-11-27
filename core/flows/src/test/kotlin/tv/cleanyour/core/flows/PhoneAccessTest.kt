package tv.cleanyour.core.flows

import kotlinx.coroutines.test.runTest

import tv.cleanyour.core.discovery.DiscoveryEvent
import tv.cleanyour.core.discovery.DiscoverySource
import tv.cleanyour.core.discovery.FoundTv
import tv.cleanyour.core.discovery.ServiceRef
import tv.cleanyour.core.model.DeviceKind
import tv.cleanyour.core.model.Endpoint
import tv.cleanyour.core.model.Sha256
import tv.cleanyour.testing.fixtures.FakeClock
import tv.cleanyour.testing.fixtures.FakeDiscovery
import tv.cleanyour.testing.fixtures.FakeProber
import tv.cleanyour.testing.fixtures.FakeSessionManager
import tv.cleanyour.testing.fixtures.FakeTvSession
import tv.cleanyour.testing.fixtures.MemoryDocumentStore
import tv.cleanyour.testing.fixtures.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

// Bloatless 1.1.0: phones are paired with the 6-digit code, saved apart from TVs, and found again on
// a new Wireless debugging port by their mDNS service name.
class PhoneAccessTest {
    private val host = "192.0.2.40"
    private val docs = MemoryDocumentStore()
    private val tvs = DocumentTvRepository(docs)
    private val phones = PhoneRepository(docs)
    private val session = FakeTvSession()
    private val sessions = FakeSessionManager().apply { register(host, session) }
    private val discovery = FakeDiscovery()
    private fun access(result: PairResult = PairResult.Paired("adb-R5CX-abc")) =
        PhoneAccess(sessions, discovery, phones, FakeClock(Samples.NOW_MS), FakeProber(), { _ -> DeviceKind.PHONE }, { _, _, _ -> result })

    private fun found(port: Int) = FoundTv(host, "Phone Mak", null, setOf(DiscoverySource.ADB_TLS_CONNECT), null, null,
        ServiceRef("adb-R5CX-abc", host, port), Samples.NOW_MS)

    @Test fun pairAndSaveStoresThePhoneWithItsKind() = runTest {
        val r = access().pairAndSave(ServiceRef("adb-R5CX-abc", host, 37001), ServiceRef("adb-R5CX-abc", host, 37000), "482913", self = false)
        val saved = assertIs<PairOutcome.Saved>(r).phone
        assertEquals(DeviceKind.PHONE, saved.kind)
        assertEquals(listOf<Endpoint>(Endpoint.Tls(host, 37000, "adb-R5CX-abc")), saved.endpoints)
        assertTrue(saved.trust.pairedAt != null)
        assertEquals(listOf(saved), phones.tvs.value)
    }

    @Test fun phonesNeverAppearInTheTvRepository() = runTest {
        access().pairAndSave(ServiceRef("adb-R5CX-abc", host, 37001), ServiceRef("adb-R5CX-abc", host, 37000), "482913", self = false)
        tvs.load()
        assertEquals(emptyList(), tvs.tvs.value)
        assertTrue(docs.paths().all { it.startsWith("phones/") }, docs.paths().toString())
    }

    @Test fun aWrongCodeSavesNothing() = runTest {
        assertEquals(PairOutcome.WrongCode, access(PairResult.WrongCode).pairAndSave(ServiceRef("x", host, 37001), null, "000000", self = false))
        assertEquals(emptyList(), phones.tvs.value)
    }

    @Test fun aNewPortIsFoundByServiceName() = runTest {
        val a = access()
        val saved = assertIs<PairOutcome.Saved>(a.pairAndSave(ServiceRef("adb-R5CX-abc", host, 37001), ServiceRef("adb-R5CX-abc", host, 37000), "482913", self = false)).phone
        sessions.closeAll()
        discovery.emit(DiscoveryEvent.Found(found(41000)))
        assertIs<AccessResult.Ok>(a.session(saved.id))
        assertEquals(Endpoint.Tls(host, 41000, "adb-R5CX-abc"), sessions.opens.last())
        assertEquals(listOf<Endpoint>(Endpoint.Tls(host, 41000, "adb-R5CX-abc")), phones.tvs.value.single().endpoints, "the record learns the new port")
    }

    @Test fun anOldPhoneJsonReadsAsATvAndAPhoneKeepsItsKind() {
        val phone = Samples.tv().copy(kind = DeviceKind.TABLET)
        assertEquals(DeviceKind.TABLET, TvJson.decode(TvJson.encode(phone)).kind)
        val top = kotlinx.serialization.json.Json.parseToJsonElement(TvJson.encode(Samples.tv()).decodeToString()) as kotlinx.serialization.json.JsonObject
        assertTrue("kind" !in top.keys, "a TV's JSON is unchanged")
        assertEquals(DeviceKind.TV, TvJson.decode(TvJson.encode(Samples.tv())).kind)
    }
}
