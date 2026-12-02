package tv.cleanyour.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import tv.cleanyour.ui.design.theme.DarkCytColors
import tv.cleanyour.ui.design.theme.LightCytColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Bloatless 2.0, look B "Calm and light": off-white page, white cards with no border, one green accent;
// dark mode is the same layout in greys with a lighter green.
class CalmColoursTest {
    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(a.luminance().toDouble(), b.luminance().toDouble()).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test fun lightIsCalmAndLight() {
        val c = LightCytColors
        assertEquals(Color(0xFFF6F5F2), c.bg)
        assertEquals(Color(0xFFFFFFFF), c.surface1)
        assertEquals(Color(0xFF0F7F64), c.accent)   // final review: #13896D was 3.99:1 as text on the page
        // The button green is a step darker than the accent so its white text reads (4.9:1, not 4.4:1).
        assertEquals(Color(0xFF0F7F64), c.primary)
        assertEquals(Color(0xFF1D2321), c.textPrimary)
        // Final review: a hairline so row dividers and outlined buttons still show; cards read borderless.
        assertTrue(c.outline.alpha in 0.04f..0.09f, "a faint hairline, not none: ${c.outline.alpha}")
    }

    @Test fun darkUsesTheLighterGreen() {
        assertEquals(Color(0xFF3FCF9C), DarkCytColors.accent)
        assertEquals(Color(0xFF3FCF9C), DarkCytColors.primary)
    }

    @Test fun buttonsStayReadable() {
        assertTrue(contrast(LightCytColors.primary, LightCytColors.onPrimary) >= 4.5, "light button text")
        assertTrue(contrast(DarkCytColors.primary, DarkCytColors.onPrimary) >= 4.5, "dark button text")
        // Final review: the accent is also text ("by Ajim", links): AA 4.5:1 on the page and on cards.
        assertTrue(contrast(LightCytColors.accent, LightCytColors.bg) >= 4.5, "the green text on the page")
        assertTrue(contrast(LightCytColors.accent, LightCytColors.surface1) >= 4.5, "the green text on a card")
    }
}
