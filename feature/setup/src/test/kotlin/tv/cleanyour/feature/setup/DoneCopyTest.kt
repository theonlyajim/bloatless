package tv.cleanyour.feature.setup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tv.cleanyour.core.engine.HomeOutcome
import tv.cleanyour.core.flows.ChipState
import tv.cleanyour.core.flows.DoneSummary
import tv.cleanyour.core.flows.HomeBlock
import tv.cleanyour.core.flows.SetupActions
import tv.cleanyour.core.flows.SetupExtras
import tv.cleanyour.core.flows.SetupIntent
import tv.cleanyour.core.flows.SetupState
import tv.cleanyour.testing.fixtures.Samples
import tv.cleanyour.ui.design.theme.CytTheme
import kotlin.test.assertEquals

// Bloatless 2.0: a cleaned TV with the new home screen gets the Glass look; Done says so and offers
// another look. Every other ending keeps its own words.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xhdpi")
class DoneCopyTest {
    @get:Rule val compose = createComposeRule()

    private val actions = object : SetupActions {
        override fun intent(intent: SetupIntent) {}
        override fun back(): Boolean = false
        override fun dismissCard() {}
    }
    private val clean = SetupState.Done(Samples.miTvId(), DoneSummary(23, true, Samples.NOW_MS, emptyList(), false), null)
    private val connected = SetupExtras(tvName = "Mi TV 4A", chip = ChipState.CONNECTED, doneGlass = true)
    private val line = "23 things switched off. Glass look on. Change it any time under Home screen."

    @Test fun cleanDoneSaysGlassAndOffersAnotherLook() {
        var tapped = 0
        compose.setContent { CytTheme(reducedMotion = true) { DoneScreen(clean, connected, actions, onTryAnotherLook = { tapped++ }) } }
        compose.onNodeWithText("Your TV is clean").assertExists()
        compose.onNodeWithText(line).assertExists()
        compose.onNodeWithText("Try another look").performScrollTo().performClick()
        assertEquals(1, tapped)
    }

    @Test fun otherDoneVariantsKeepTheirText() {
        val endings = listOf(
            clean to connected.copy(doneLookFailed = true),
            clean to connected.copy(helperOn = true),
            clean.copy(summary = clean.summary.copy(homeScreenOn = false)) to connected.copy(homePossible = false, homeBlock = HomeBlock.CASTING, brand = "Google"),
            clean.copy(summary = clean.summary.copy(homeScreenOn = false)) to connected.copy(doneHomeKept = HomeOutcome.TIMED_OUT),
            // Final review 2: partial (some things wouldn't switch off) and nothing changed keep their words too.
            clean.copy(summary = clean.summary.copy(skipped = listOf("Mi Video"))) to connected,
            clean.copy(summary = clean.summary.copy(switchedOff = 0, homeScreenOn = false)) to connected.copy(doneNothing = true),
        )
        var i by mutableStateOf(0)
        compose.setContent { CytTheme(reducedMotion = true) { endings[i].let { (s, e) -> DoneScreen(s, e, actions) } } }
        for (k in endings.indices) {
            i = k
            compose.waitForIdle()
            compose.onNodeWithText(line).assertDoesNotExist()
            compose.onNodeWithText("Try another look").assertDoesNotExist()
        }
    }

    // Final review 1: a look other than Glass (a saved one, or one picked in the look step) is not called Glass.
    @Test fun anotherLookIsNotCalledGlass() {
        compose.setContent { CytTheme(reducedMotion = true) { DoneScreen(clean, connected.copy(doneGlass = false), actions) } }
        compose.onNodeWithText("Your TV is clean").assertExists()
        compose.onNodeWithText(line).assertDoesNotExist()
        compose.onNodeWithText("23 things switched off. New home screen on. Change its look any time under Home screen.").assertExists()
        compose.onNodeWithText("Try another look").assertExists()
    }
}
