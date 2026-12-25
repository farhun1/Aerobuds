package app.aerobuds.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.aerobuds.R

/** Black, white and one red. Text and TextDim keep at least 4.5:1 on every background below; Red is for shapes only. */
object Aero {
    val Background = Color(0xFF000000)
    val Panel = Color(0xFF151515)
    val PanelHigh = Color(0xFF262626)
    val Text = Color(0xFFF5F5F5)
    val TextDim = Color(0xFFA8A8A8)
    val Line = Color(0xFF3D3D3D)
    val Red = Color(0xFFE0202A)
    val Error = Color(0xFFFF7070)
    val Ink = Color(0xFF000000)
}

@OptIn(ExperimentalTextApi::class)
private fun grotesk(weight: Int) =
    Font(R.font.space_grotesk, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/** Dot-matrix, for titles and numbers. Hard to read below about 20sp. */
private val DotFont = FontFamily(Font(R.font.doto, FontWeight.Black))
private val BodyFont = FontFamily(grotesk(400), grotesk(500))

private val colors = darkColorScheme(
    primary = Aero.Text,
    onPrimary = Aero.Ink,
    primaryContainer = Aero.PanelHigh,
    onPrimaryContainer = Aero.Text,
    secondary = Aero.Text,
    onSecondary = Aero.Ink,
    secondaryContainer = Aero.PanelHigh,
    onSecondaryContainer = Aero.Text,
    background = Aero.Background,
    onBackground = Aero.Text,
    surface = Aero.Background,
    onSurface = Aero.Text,
    surfaceVariant = Aero.PanelHigh,
    onSurfaceVariant = Aero.TextDim,
    surfaceContainerLowest = Aero.Background,
    surfaceContainerLow = Aero.Panel,
    surfaceContainer = Aero.PanelHigh,
    surfaceContainerHigh = Color(0xFF1E1E1E),
    surfaceContainerHighest = Aero.PanelHigh,
    outline = Color(0xFF8A8A8A),
    outlineVariant = Aero.Line,
    error = Aero.Error,
)

private val type = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = DotFont, fontWeight = FontWeight.Black, fontSize = 88.sp, lineHeight = 88.sp, letterSpacing = (-2).sp),
        displaySmall = displaySmall.copy(fontFamily = DotFont, fontWeight = FontWeight.Black, fontSize = 38.sp, lineHeight = 42.sp, letterSpacing = (-1).sp),
        headlineMedium = headlineMedium.copy(fontFamily = DotFont, fontWeight = FontWeight.Black, fontSize = 36.sp, lineHeight = 38.sp, letterSpacing = (-1).sp),
        headlineSmall = headlineSmall.copy(fontFamily = DotFont, fontWeight = FontWeight.Black, fontSize = 26.sp, lineHeight = 30.sp),
        titleLarge = titleLarge.copy(fontFamily = DotFont, fontWeight = FontWeight.Black, fontSize = 23.sp, lineHeight = 26.sp),
        titleMedium = titleMedium.copy(fontFamily = BodyFont, fontWeight = FontWeight.Medium, fontSize = 18.sp),
        bodyLarge = bodyLarge.copy(fontFamily = BodyFont, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontFamily = BodyFont, letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(fontFamily = BodyFont),
        labelLarge = labelLarge.copy(fontFamily = BodyFont, fontWeight = FontWeight.Medium),
        labelMedium = labelMedium.copy(fontFamily = BodyFont),
        labelSmall = labelSmall.copy(fontFamily = BodyFont),
    )
}

@Composable
fun AeroTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, typography = type, content = content)
