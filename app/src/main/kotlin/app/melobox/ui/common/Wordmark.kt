package app.melobox.ui.common

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.melobox.R

/** Manrope ExtraBold (variable font, SIL OFL): the brand wordmark only; the UI keeps the system font. */
@OptIn(ExperimentalTextApi::class)
private val Manrope = FontFamily(
    Font(R.font.manrope, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(800))),
)

/** "melobox" as in the brand book: lowercase, Manrope ExtraBold, tracking −4 %. Not translated. */
@Composable
fun Wordmark(modifier: Modifier = Modifier, size: TextUnit = 24.sp, color: Color = LocalContentColor.current) {
    Text(
        "melobox",
        modifier = modifier,
        color = color,
        fontFamily = Manrope,
        fontWeight = FontWeight.ExtraBold,
        fontSize = size,
        letterSpacing = (-0.04).em,
        maxLines = 1,
    )
}
