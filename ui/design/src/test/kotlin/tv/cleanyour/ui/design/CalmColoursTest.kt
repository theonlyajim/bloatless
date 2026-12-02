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
        assertEquals(Color(0xFF13896D), c.accent)
        // The button green is a step darker than the accent so its white text reads (4.9:1, not 4.4:1).
        assertEquals(Color(0xFF0F7F64), c.primary)
        assertEquals(Color(0xFF1D2321), c.textPrimary)
        assertEquals(Color.Transparent, c.outline, "cards have no border")
    }

    @Test fun darkUsesTheLighterGreen() {
        assertEquals(Color(0xFF3FCF9C), DarkCytColors.accent)
        assertEquals(Color(0xFF3FCF9C), DarkCytColors.primary)
    }

    @Test fun buttonsStayReadable() {
        assertTrue(contrast(LightCytColors.primary, LightCytColors.onPrimary) >= 4.5, "light button text")
        assertTrue(contrast(DarkCytColors.primary, DarkCytColors.onPrimary) >= 4.5, "dark button text")
        assertTrue(contrast(LightCytColors.accent, LightCytColors.bg) >= 3.0, "the green on the page")
    }
}
