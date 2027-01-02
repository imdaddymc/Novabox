package com.novabox.tv.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme
import com.novabox.tv.data.AppGraph

/**
 * One flat colour scheme (2.15, picked in Settings → Colours). Every colour is solid: no gradients anywhere.
 * [focus] is used for the highlighted item and nothing else, so it always shows where you are.
 */
@Immutable
data class Scheme(
    /** Kept in the settings and synced, so never rename one. */
    val id: String,
    val label: String,
    val about: String,
    val dark: Boolean,
    val bg: Color,
    /** Boxes on the background: the menu, panels, dialogs, guide blocks. */
    val panel: Color,
    /** Things you can press, on the background or on a panel. */
    val raised: Color,
    val text: Color,
    val muted: Color,
    val focus: Color,
    val onFocus: Color,
    val onFocusMuted: Color,
    /** Small details: progress, ticks, links. */
    val accent: Color,
    /** What is chosen but not highlighted: the tab you're on, the category shown. */
    val selected: Color,
    /** On now and reminders. */
    val live: Color,
    val onLive: Color,
    val heart: Color,
    val danger: Color,
    /** Test results: all good, and worth a look. Never the same colour as each other. */
    val good: Color,
    val warn: Color,
    /** The star in the menu. */
    val mark: Color,
    val block: Color = panel,
    val blockNow: Color = raised,
    /** A strip of [accent] marks what is chosen, where [selected] alone is too close to the background. */
    val bar: Boolean = false,
    val corner: Dp,
    val posterCorner: Dp,
    /** null = fully rounded. */
    val buttonCorner: Dp?,
)

object Schemes {
    val NAVY = Scheme(
        id = "navy", label = "Navy and gold", about = "Dark blue with a gold highlight", dark = true,
        bg = Color(0xFF0F1C2E), panel = Color(0xFF1A2B43), raised = Color(0xFF263C5A),
        text = Color(0xFFF4F0E6), muted = Color(0xFFA6B4C7),
        focus = Color(0xFFF2B84B), onFocus = Color(0xFF17120A), onFocusMuted = Color(0xFF5A4310),
        accent = Color(0xFFF2B84B), selected = Color(0xFF2B4567), live = Color(0xFFF2B84B), onLive = Color(0xFF17120A),
        heart = Color(0xFFFF6B81), danger = Color(0xFFFF8A80), good = Color(0xFF7FD6A0), warn = Color(0xFFFFC857), mark = Color(0xFFF2B84B),
        corner = 14.dp, posterCorner = 12.dp, buttonCorner = null,
    )
    val CHARCOAL = Scheme(
        id = "charcoal", label = "Charcoal and coral", about = "Neutral grey, square corners, white highlight", dark = true,
        bg = Color(0xFF1B1C1F), panel = Color(0xFF27292D), raised = Color(0xFF34373D),
        text = Color(0xFFF5F5F3), muted = Color(0xFFACAFB6),
        focus = Color(0xFFFFFFFF), onFocus = Color(0xFF17181A), onFocusMuted = Color(0xFF55585E),
        accent = Color(0xFFFF6F4D), selected = Color(0xFF454951), live = Color(0xFFFF6F4D), onLive = Color(0xFF1B0D08),
        heart = Color(0xFFFF6B81), danger = Color(0xFFFF8A80), good = Color(0xFF7FD6A0), warn = Color(0xFFFFC857), mark = Color(0xFFFF6F4D), bar = true,
        corner = 4.dp, posterCorner = 4.dp, buttonCorner = 4.dp,
    )
    val PINE = Scheme(
        id = "pine", label = "Pine and cream", about = "Dark green with a cream highlight", dark = true,
        bg = Color(0xFF11281F), panel = Color(0xFF1A372B), raised = Color(0xFF26493A),
        text = Color(0xFFF6EFDD), muted = Color(0xFFA8C0B2),
        focus = Color(0xFFF6EFDD), onFocus = Color(0xFF11281F), onFocusMuted = Color(0xFF4C6357),
        accent = Color(0xFFF4A05F), selected = Color(0xFF2C5543), live = Color(0xFFF4A05F), onLive = Color(0xFF24140A),
        heart = Color(0xFFFF7A86), danger = Color(0xFFFF8F80), good = Color(0xFF8FE0A8), warn = Color(0xFFFFCB5C), mark = Color(0xFFF4A05F),
        corner = 10.dp, posterCorner = 8.dp, buttonCorner = 10.dp,
    )
    val DAYLIGHT = Scheme(
        id = "daylight", label = "Daylight blue", about = "Light with a blue highlight, for bright rooms", dark = false,
        bg = Color(0xFFE7EAEE), panel = Color(0xFFFFFFFF), raised = Color(0xFFD3DAE3),
        text = Color(0xFF14202E), muted = Color(0xFF536072),
        focus = Color(0xFF1D4ED2), onFocus = Color(0xFFFFFFFF), onFocusMuted = Color(0xFFD3DEFF),
        accent = Color(0xFF1D4ED2), selected = Color(0xFFC9D6F5), live = Color(0xFFC8420F), onLive = Color(0xFFFFFFFF),
        heart = Color(0xFFC8264A), danger = Color(0xFFB3261E), good = Color(0xFF1B7A43), warn = Color(0xFF8A5A00), mark = Color(0xFF14202E),
        block = Color(0xFFD9E0E9), blockNow = Color(0xFFFFFFFF),
        corner = 10.dp, posterCorner = 8.dp, buttonCorner = 10.dp,
    )
    val all = listOf(NAVY, CHARCOAL, PINE, DAYLIGHT)

    fun of(id: String?) = all.firstOrNull { it.id == id } ?: NAVY

    /** Over a video everything sits on a dark picture, so Daylight's controls turn dark there, with a lighter blue. */
    private val DAYLIGHT_VIDEO = DAYLIGHT.copy(
        dark = true, bg = Color(0xFF0F1720), panel = Color(0xFF1A2430), raised = Color(0xFF2A3644),
        text = Color(0xFFF3F6FA), muted = Color(0xFFA9B5C4), focus = Color(0xFF8FB0FF), onFocus = Color(0xFF0F1720), onFocusMuted = Color(0xFF2C3E5C), accent = Color(0xFF8FB0FF),
        selected = Color(0xFF29406F), live = Color(0xFFF0764A), onLive = Color(0xFF1B0D08),
        heart = Color(0xFFFF6B81), danger = Color(0xFFFF8A80), good = Color(0xFF7FD6A0), warn = Color(0xFFFFC857), mark = Color(0xFFF3F6FA),
        block = Color(0xFF1A2430), blockNow = Color(0xFF2A3644),
    )

    fun overVideo(s: Scheme) = if (s.dark) s else DAYLIGHT_VIDEO
}

val LocalScheme = staticCompositionLocalOf { Schemes.NAVY }

/** The colours and corners of the scheme in use. */
object Palette {
    val scheme: Scheme @Composable @ReadOnlyComposable get() = LocalScheme.current
    val bg: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.bg
    val panel: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.panel
    val raised: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.raised
    val text: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.text
    val muted: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.muted
    val focus: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.focus
    val onFocus: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.onFocus
    /** Text on the highlighted item: secondary lines. */
    val onFocusMuted: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.onFocusMuted
    val accent: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.accent
    val selected: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.selected
    val live: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.live
    val onLive: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.onLive
    /** Favourites are hearts everywhere (matching the Favourites tab); stars are only for ratings. */
    val heart: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.heart
    val danger: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.danger
    val good: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.good
    val warn: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.warn
    /** The unfilled part of a progress bar, and hairlines. */
    val track: Color @Composable @ReadOnlyComposable get() = LocalScheme.current.text.copy(alpha = 0.2f)
    val buttonShape: RoundedCornerShape @Composable @ReadOnlyComposable get() =
        LocalScheme.current.buttonCorner?.let { RoundedCornerShape(it) } ?: RoundedCornerShape(50)
    val shape: RoundedCornerShape @Composable @ReadOnlyComposable get() = RoundedCornerShape(LocalScheme.current.corner)
    val posterShape: RoundedCornerShape @Composable @ReadOnlyComposable get() = RoundedCornerShape(LocalScheme.current.posterCorner)
}

/** [overVideo]: the players, whose controls sit on a picture. */
@Composable
fun NovaTheme(overVideo: Boolean = false, content: @Composable () -> Unit) {
    val id by AppGraph.settings.scheme.collectAsState()
    SchemeTheme(Schemes.of(id).let { if (overVideo) Schemes.overVideo(it) else it }, content)
}

@Composable
fun SchemeTheme(s: Scheme, content: @Composable () -> Unit) {
    val tv = if (s.dark) darkColorScheme(
        primary = s.accent, secondary = s.accent, background = s.bg, surface = s.panel, onSurface = s.text, onBackground = s.text,
    ) else lightColorScheme(
        primary = s.accent, secondary = s.accent, background = s.bg, surface = s.panel, onSurface = s.text, onBackground = s.text,
    )
    val m3 = if (s.dark) androidx.compose.material3.darkColorScheme(
        primary = s.accent, surface = s.panel, background = s.bg, onSurface = s.text, onBackground = s.text,
    ) else androidx.compose.material3.lightColorScheme(
        primary = s.accent, surface = s.panel, background = s.bg, onSurface = s.text, onBackground = s.text,
    )
    MaterialTheme(colorScheme = tv) {
        androidx.compose.material3.MaterialTheme(colorScheme = m3) {
            CompositionLocalProvider(LocalScheme provides s, LocalContentColor provides s.text) { content() }
        }
    }
}
