package com.plexquest.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.plexquest.app.AppGraph
import com.plexquest.app.R
import com.plexquest.app.plex.BlurColors
import com.plexquest.app.plex.PlexApi

/**
 * Warm and dim, like house lights at half. Headset lenses smear bright text on black, so the
 * lightest text is cream rather than white and the darkest surface stops short of black.
 */
object Tone {
    val Amber = Color(0xFFE5A00D)
    val OnAmber = Color(0xFF241802)
    val Cream = Color(0xFFF3EBDF)
    val Muted = Color(0xFFC0B4A8)
    val Velvet = Color(0xFF1D1517)
    val Curtain = Color(0xFF2A1E21)
    val Alert = Color(0xFFF0A08A)
    /** Lifts controls off whatever artwork colour is behind them. */
    val Veil = Color(0x1FF3EBDF)
    val VeilHover = Color(0x3DF3EBDF)
    val Scrim = Color(0xC8140E10)
}

object Shape {
    val Panel = RoundedCornerShape(36.dp)
    val Card = RoundedCornerShape(14.dp)
    val Sheet = RoundedCornerShape(26.dp)
    val Pill = RoundedCornerShape(50)
}

@OptIn(ExperimentalTextApi::class)
private fun family(res: Int, vararg weights: Int) = FontFamily(
    weights.map { Font(res, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) },
)

private val Bricolage = family(R.font.bricolage, 600, 700)
private val Hanken = family(R.font.hanken, 450, 500, 600, 700)

// Nothing below 15sp: at panel distance that is about the smallest size that stays crisp.
private val Type = Typography(
    displayLarge = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(700), fontSize = 52.sp, lineHeight = 54.sp, letterSpacing = (-0.02).em),
    displayMedium = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(700), fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-0.015).em),
    headlineMedium = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(600), fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.01).em),
    titleLarge = TextStyle(fontFamily = Hanken, fontWeight = FontWeight(600), fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Hanken, fontWeight = FontWeight(600), fontSize = 17.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = Hanken, fontWeight = FontWeight(450), fontSize = 18.sp, lineHeight = 27.sp),
    bodyMedium = TextStyle(fontFamily = Hanken, fontWeight = FontWeight(450), fontSize = 16.sp, lineHeight = 23.sp),
    labelLarge = TextStyle(fontFamily = Hanken, fontWeight = FontWeight(600), fontSize = 17.sp, lineHeight = 22.sp),
    labelMedium = TextStyle(fontFamily = Hanken, fontWeight = FontWeight(500), fontSize = 15.sp, lineHeight = 20.sp),
)

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("No AppGraph") }
val LocalApi = staticCompositionLocalOf<PlexApi> { error("Not connected") }

@Composable
fun PlexQuestTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Tone.Amber, onPrimary = Tone.OnAmber, secondary = Tone.Amber,
            background = Tone.Velvet, surface = Tone.Velvet, surfaceVariant = Tone.Curtain,
            onBackground = Tone.Cream, onSurface = Tone.Cream, onSurfaceVariant = Tone.Muted, error = Tone.Alert,
        ),
        typography = Type,
    ) {
        CompositionLocalProvider(LocalContentColor provides Tone.Cream, LocalTextStyle provides Type.bodyMedium, content = content)
    }
}

/** Plex's artwork colours as [Color]s, or null when they are missing or malformed. */
fun BlurColors.colors(): List<Color>? = listOf(topLeft, topRight, bottomLeft, bottomRight)
    .map { hex -> hex.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) } ?: return null }

/** The panel takes on the artwork's colours, held dark enough that cream text always reads. */
@Composable
fun moodBrush(mood: BlurColors?): Brush {
    val colors = mood?.colors()
    val top by animateColorAsState(colors?.let { lerp(Tone.Velvet, dim(it[0]), .62f) } ?: Tone.Curtain, tween(900), label = "moodTop")
    val end by animateColorAsState(colors?.let { lerp(Tone.Velvet, dim(it[3]), .45f) } ?: Tone.Velvet, tween(900), label = "moodEnd")
    return Brush.linearGradient(listOf(top, end))
}

private fun dim(c: Color): Color {
    val peak = maxOf(c.red, c.green, c.blue)
    val k = if (peak > MAX_PEAK) MAX_PEAK / peak else 1f
    return Color(c.red * k, c.green * k, c.blue * k)
}

private const val MAX_PEAK = 0.34f
