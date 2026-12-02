package tv.cleanyour.core.flows

import kotlinx.coroutines.test.runTest
import tv.cleanyour.core.engine.JournalRecord
import tv.cleanyour.core.model.Op
import tv.cleanyour.core.model.PackageName
import tv.cleanyour.core.model.TvId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Bloatless 2.0.1: a phone cleaned with 1.1 to 1.3 can no longer be undone from the app. Once, the app
// says so and names the apps it switched off on that phone, so they can be turned back on in Settings.
class PhoneLeftoversTest {
    private val phone = TvId("448edb3ba88ee5c1")
    private val video = PackageName("com.miui.videoplayer")
    private val msa = PackageName("com.miui.msa.global")

    private suspend fun Harness.ran(vararg ops: Op, id: String) {
        val p = plan(ops.toList(), id = id).copy(tvId = phone)
        ledger.record(p)
        p.steps.forEachIndexed { i, s ->
            journal.append(JournalRecord.Begin(p.id, i, s.op, listOf("fake"), null, 1))
            journal.append(JournalRecord.Done(p.id, i, 0, true, 1))
        }
    }

    @Test fun namesThePhoneAndTheAppsStillSwitchedOff() = runTest {
        val h = Harness()
        h.documents.write("phones/${phone.value}/tv.json", """{"id":"${phone.value}","nickname":"Gopal's phone","kind":"PHONE"}""".toByteArray())
        h.ran(Op.Disable(video), Op.Disable(msa), id = "01FAKEPHONE000000000000001")
        h.ran(Op.Enable(msa), id = "01FAKEPHONE000000000000002")   // turned back on later
        assertEquals(listOf(LeftPhone("Gopal's phone", listOf(video))), PhoneLeftovers.read(h.documents, h.ledger))
    }

    @Test fun saidOnceThenQuiet() = runTest {
        val h = Harness()
        h.documents.write("phones/${phone.value}/tv.json", """{"nickname":"This phone"}""".toByteArray())
        assertEquals(1, PhoneLeftovers.read(h.documents, h.ledger).size)
        PhoneLeftovers.markSeen(h.documents)
        assertTrue(PhoneLeftovers.read(h.documents, h.ledger).isEmpty())
    }

    @Test fun nothingWithoutPhoneRecords() = runTest {
        assertTrue(PhoneLeftovers.read(Harness().documents, Harness().ledger).isEmpty())
    }
}
