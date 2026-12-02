package tv.cleanyour.core.flows

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import tv.cleanyour.core.discovery.DiscoveryEvent
import tv.cleanyour.core.engine.RunStatus
import tv.cleanyour.core.engine.HomeOutcome
import tv.cleanyour.core.planner.PlanKind
import tv.cleanyour.core.planner.PlanRequest
import tv.cleanyour.core.spec.StyleId
import tv.cleanyour.testing.fixtures.Samples
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

// Bloatless 2.0: a TV this phone never customised gets the Glass look (the Glass style with the Navy
// picture, gallery id "glass") from Setup; a look this phone saved for the TV is kept.
class GlassDefaultTest {
    private suspend fun TestScope.cleaned(h: Harness, encoder: ConfigEncoder = ConfigEncoder.Codec): SetupState.Done =
        cleanedMachine(h, encoder).state.value as SetupState.Done

    private suspend fun TestScope.cleanedMachine(h: Harness, encoder: ConfigEncoder = ConfigEncoder.Codec): SetupMachine {
        h.sessions.allowPromptFor[HOST] = "AB:CD:7F:2A"
        h.engine.onStart = { p -> finish(p, RunStatus.COMPLETED, if (p.kind == PlanKind.SETUP) HomeOutcome.CONFIRMED else null) }
        h.setupPlan = h.plan(listOf(tv.cleanyour.core.model.Op.Disable(adPkg)), takeover = true)   // the new home screen is planned
        val m = SetupMachine(h.setupDeps(encoder = encoder), backgroundScope)
        h.discovery.emit(DiscoveryEvent.Found(miTvFound)); settle()
        m.dispatch(SetupIntent.Start); settle()
        h.discovery.open5555[HOST] = true
        settle(2_100); settle(700)
        m.dispatch(SetupIntent.MakeItClean); settle()
        assertIs<SetupState.Done>(m.state.value, "state: ${m.state.value}")
        return m
    }

    private fun Harness.setupRequest() = assertNotNull(planner.requests.filterIsInstance<PlanRequest.Setup>().lastOrNull())

    @Test fun theGlassChoiceIsTheGlassStyleWithTheNavyPicture() {
        val c = HomeScreenMachine.GLASS_CHOICE
        assertEquals(StyleId.GLASS.id, c.style)
        assertEquals("glass", c.picture)
        assertTrue(c.isNew)
    }

    private val navy = tv.cleanyour.core.model.BlobRef(tv.cleanyour.core.model.Sha256("a".repeat(64)), 10, "bundled:/pictures/glass.jpg")
    private fun Harness.withGallery() { themes = tv.cleanyour.testing.fixtures.FakeThemeSource(themes.bundled(),
        listOf(tv.cleanyour.core.spec.Picture("glass", "Navy", navy, 0xFF090C14.toInt()))) }

    @Test fun aFirstSetupSendsTheGlassLook() = runTest(timeout = 30.seconds) {
        val h = Harness().apply { withGallery() }
        cleaned(h)
        val r = h.setupRequest()
        assertEquals(navy, r.wallpaper, "the Glass look carries the Navy picture")
        val config = h.blobs.bytes(assertNotNull(r.config)).decodeToString()
        assertTrue("\"dock_glass\": true" in config && "\"wallpaper\": true" in config, config)
    }

    @Test fun aSavedLookIsKept() = runTest(timeout = 30.seconds) {
        val h = Harness().apply { withGallery() }
        HomePrefs(h.documents).save(Samples.miTvId(), HomeChoice(emptyList(), null, picture = "none", style = StyleId.CALM.id))
        cleaned(h)
        assertEquals(null, h.setupRequest().wallpaper, "the saved Calm look with no picture, not Glass")
    }

    // Final review 1: Done says "Glass look on" only when the look sent was Glass.
    @Test fun doneKnowsWhenTheLookWasGlass() = runTest(timeout = 30.seconds) {
        val glass = cleanedMachine(Harness().apply { withGallery() })
        assertTrue(glass.extras.value.doneGlass, "a first Setup sends Glass")
        val h = Harness().apply { withGallery() }
        HomePrefs(h.documents).save(Samples.miTvId(), HomeChoice(emptyList(), null, picture = "none", style = StyleId.CALM.id))
        assertEquals(false, cleanedMachine(h).extras.value.doneGlass, "the saved Calm look was sent")
    }

}
