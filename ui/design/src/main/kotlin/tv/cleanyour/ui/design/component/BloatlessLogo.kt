package tv.cleanyour.ui.design.component

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tv.cleanyour.ui.design.R
import tv.cleanyour.ui.design.theme.CytTheme

// Bloatless 2.0: the logo (a TV on its stand, a "b" on the screen, a sparkle), shown left of the word
// "Bloatless". No content description: the word next to it is the label.
@Composable
fun BloatlessLogo(modifier: Modifier = Modifier, size: Dp = 30.dp, tint: Color = CytTheme.colors.accent) {
    Icon(painterResource(R.drawable.bl_logo), contentDescription = null, modifier = modifier.size(width = size * 38f / 34f, height = size), tint = tint)
}
