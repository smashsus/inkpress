package com.smashsus.inkpress.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.smashsus.inkpress.R

// Pure greyscale. No accent colour: emphasis comes from inversion and weight.
val Ink = Color(0xFF0A0A0A)
val Graphite = Color(0xFF262626)
val Ash = Color(0xFF6B6B6B)
val Silver = Color(0xFFA6A6A6)
val Fog = Color(0xFFD6D6D6)
val Paper = Color(0xFFEBEBEB)
val Sheet = Color(0xFFFAFAFA)
val White = Color(0xFFFFFFFF)
val LogText = Color(0xFFDCDCDC)
val LogDim = Color(0xFF8A8A8A)
val LogFill = Color(0xFF3B3B3B)

val Serif = FontFamily(
    Font(R.font.dm_serif_display, FontWeight.Normal),
    Font(R.font.dm_serif_display, FontWeight.Bold),
    Font(R.font.dm_serif_display_italic, FontWeight.Normal, style = androidx.compose.ui.text.font.FontStyle.Italic)
)

val Mono = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))

private val InkpressColors = lightColorScheme(
    primary = Ink,
    onPrimary = Paper,
    secondary = Graphite,
    onSecondary = Paper,
    background = Paper,
    onBackground = Ink,
    surface = Sheet,
    onSurface = Ink,
    surfaceVariant = Fog,
    onSurfaceVariant = Graphite,
    outline = Ink,
    error = Ink
)

@Composable
fun InkpressTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = InkpressColors,
        typography = Typography(
            bodyLarge = TextStyle(fontFamily = Serif, fontSize = 16.sp, lineHeight = 24.sp),
            labelLarge = TextStyle(fontFamily = Mono, fontSize = 11.sp, fontWeight = FontWeight.Normal)
        ),
        content = content
    )
}
