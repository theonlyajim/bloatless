package tv.cleanyour.core.flows

import kotlinx.coroutines.test.runTest
import tv.cleanyour.testing.fixtures.MemoryDocumentStore
import tv.cleanyour.testing.fixtures.Samples
import kotlin.test.Test
import kotlin.test.assertEquals

// Bloatless 2.0 (TV only again): a phone that ran 1.1 to 1.3 still holds phone records ("phones/<id>/tv.json")
// and that phone's runs under "tvs/<id>/" with no tv.json. The app starts and lists only the TVs.
class TvOnlyTest {
    @Test fun savedPhonesAreIgnored() = runTest {
        val store = MemoryDocumentStore()
        val tv = Samples.tv()
        DocumentTvRepository(store).upsert(tv)
        store.write("phones/448edb3ba88ee5c1/tv.json", """{"id":"448edb3ba88ee5c1","nickname":"This phone","kind":"PHONE"}""".toByteArray())
        store.write("tvs/448edb3ba88ee5c1/runs.txt", "01M8DWGQ3SC8JJZHR6AEPCB2RJ\n".toByteArray())
        val repo = DocumentTvRepository(store)
        repo.load()
        assertEquals(listOf(tv.id), repo.tvs.value.map { it.id })
    }
}
