package com.novabox.tv.ui

import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Bookmark
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage

/**
 * The basic focusable building block. Everything in the app is reachable with
 * D-pad + OK; there are no colour-button shortcuts anywhere.
 */
@Composable
fun FocusSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    shape: RoundedCornerShape = Palette.shape,
    focusedScale: Float = 1.04f,
    onFocus: (() -> Unit)? = null,
    container: Color = Palette.raised,
    /** Holding OK. */
    onLongClick: (() -> Unit)? = null,
    /** False for posters: the highlight is a ring round the artwork. */
    filled: Boolean = true,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // The highlight fades in and out (2.16). It is only drawn, never laid out: nothing is composed again for it.
    val glow = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val focusColour = Palette.focus
    val bar = selected && Palette.scheme.bar
    val barColour = Palette.accent
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.onFocusChanged {
            if (focused != it.isFocused) {
                focused = it.isFocused
                scope.launch { glow.animateTo(if (it.isFocused) 1f else 0f, tween(if (it.isFocused) Motion.FOCUS_IN_MS else Motion.FOCUS_OUT_MS)) }
            }
            if (it.isFocused) onFocus?.invoke()
        },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Palette.selected else container,
            contentColor = Palette.text,
            focusedContainerColor = if (!filled) Color.Transparent else if (selected) Palette.selected else container,
            focusedContentColor = if (filled) Palette.onFocus else Palette.text,
            pressedContainerColor = if (!filled) Color.Transparent else if (selected) Palette.selected else container,
            pressedContentColor = if (filled) Palette.onFocus else Palette.text,
        ),
        border = ClickableSurfaceDefaults.border(
            // A chosen button among others that are filled too needs more than a slightly different colour.
            border = if (selected && !bar && container != Color.Transparent) Border(BorderStroke(1.5.dp, Palette.muted), shape = shape) else Border.None,
            focusedBorder = if (filled) Border(BorderStroke(2.dp, Palette.focus), shape = shape) else Border.None,
        ),
    ) {
        if (filled) Box(Modifier.matchParentSize().drawBehind {
            if (glow.value > 0f) drawOutline(shape.createOutline(size, layoutDirection, this), focusColour, alpha = glow.value)
        })
        // From the same state as the highlight: the Surface misses focus that arrives while a screen is opening.
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.tv.material3.LocalContentColor provides if (focused && filled) Palette.onFocus else Palette.text,
        ) { content(focused) }
        // The ring round a poster, over its artwork's margin.
        if (!filled) Box(Modifier.matchParentSize().drawBehind {
            if (glow.value > 0f) {
                val w = 3.dp.toPx()
                val outline = shape.createOutline(androidx.compose.ui.geometry.Size(size.width - w, (size.width - 10.dp.toPx()) * 1.5f + 10.dp.toPx() - w), layoutDirection, this)
                translate(w / 2, w / 2) { drawOutline(outline, focusColour, alpha = glow.value, style = androidx.compose.ui.graphics.drawscope.Stroke(w)) }
            }
        })
        if (bar && !focused) Box(Modifier.matchParentSize().drawBehind {
            // Down the left of a list row, along the bottom of a button.
            val w = 3.dp.toPx()
            if (size.width > size.height * 4.4f) drawRect(barColour, size = androidx.compose.ui.geometry.Size(w, size.height))
            else drawRect(barColour, androidx.compose.ui.geometry.Offset(0f, size.height - w), androidx.compose.ui.geometry.Size(size.width, w))
        })
    }
}

@Composable
fun NovaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    tint: Color? = null,
    description: String? = null,
    /** An icon-only button's name, shown under it while it has focus (2.13.1). Takes up no room, so nothing moves. */
    name: String? = null,
    /** Centred under the button (0.5), or level with its left (0) or right (1) side when it sits at that edge. */
    nameAt: Float = 0.5f,
) {
    if (name != null) {
        var named by remember { mutableStateOf(false) }
        Box(Modifier.onFocusChanged { named = it.hasFocus }) {
            NovaButton(text, onClick, modifier, icon, primary, tint, description)
            if (named) Text(
                name, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false, color = Palette.text,
                modifier = Modifier.matchParentSize().layout { m, c ->
                    val p = m.measure(androidx.compose.ui.unit.Constraints())
                    layout(c.maxWidth, c.maxHeight) {
                        p.place(((c.maxWidth - p.width) * nameAt).toInt(), c.maxHeight + 5.dp.roundToPx())
                    }
                },
            )
        }
        return
    }
    FocusSurface(
        onClick = onClick,
        modifier = modifier,
        shape = Palette.buttonShape,
        container = if (primary) Palette.selected else Palette.raised,
        focusedScale = 1.08f,
    ) { focused ->
        Row(
            // An empty text makes a round icon-only button.
            Modifier.padding(horizontal = if (text.isEmpty()) 14.dp else 22.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, description, Modifier.size(20.dp), tint = if (!focused && tint != null) tint else LocalContentColor.current)
                if (text.isNotEmpty()) Spacer(Modifier.width(10.dp))
            }
            if (text.isNotEmpty()) Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text, modifier = modifier.padding(bottom = 10.dp), maxLines = maxLines, softWrap = maxLines == Int.MAX_VALUE,
        color = Palette.muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
fun Logo(url: String, name: String, size: Dp, modifier: Modifier = Modifier, tile: Boolean = true) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(10.dp)).then(if (tile) Modifier.background(Palette.raised) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        // The portal's logo first; if it has none or it doesn't load, one found by the channel's name.
        val found by com.novabox.tv.data.Logos.byName.collectAsState()
        var portalFailed by remember(url) { mutableStateOf(false) }
        val shown = url.takeIf { it.isNotBlank() && !portalFailed } ?: found[name].orEmpty()
        // The initials only while there is no logo to show (or it is still loading, or failed).
        var loaded by remember(shown) { mutableStateOf(false) }
        if (!loaded) Text(name.take(2).uppercase(), color = Palette.muted, fontWeight = FontWeight.Bold, fontSize = (size.value / 3).sp)
        if (shown.isNotBlank()) {
            AsyncImage(
                model = shown, contentDescription = null, contentScale = ContentScale.Fit,
                onSuccess = { loaded = true },
                onError = { loaded = false; if (shown == url) portalFailed = true },
                modifier = Modifier.fillMaxSize().padding(4.dp),
            )
        }
    }
}

@Composable
fun PosterCard(
    title: String,
    poster: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** On the watchlist: a small bookmark in the corner. */
    onWatchlist: Boolean = false,
    /** A favourite: a small heart in the corner. */
    favorite: Boolean = false,
    onFocus: (() -> Unit)? = null,
    /** How far through it the user is, drawn as a bar under the poster. */
    progress: Float? = null,
    onLongClick: (() -> Unit)? = null,
    /** Remove mode (2.3): a ✕ on the poster, and OK removes it. */
    removing: Boolean = false,
) {
    // The highlight is a ring round the artwork, with its room always kept so nothing moves (2.15).
    val art = Palette.posterShape
    val ring = RoundedCornerShape(Palette.scheme.posterCorner + 4.dp)
    FocusSurface(onClick = onClick, modifier = modifier, shape = ring, focusedScale = 1.05f, onFocus = onFocus, onLongClick = onLongClick, container = Color.Transparent, filled = false) { focused ->
        Column {
            Box(
                Modifier.padding(5.dp)
                    .fillMaxWidth().aspectPoster().clip(art).background(Palette.raised),
                contentAlignment = Alignment.Center,
            ) {
                Text(title.take(1).uppercase(), fontSize = 42.sp, color = Palette.muted, fontWeight = FontWeight.Bold)
                if (poster.isNotBlank()) {
                    AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                if (onWatchlist || favorite) {
                    Row(Modifier.align(Alignment.TopEnd).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (favorite) Box(Modifier.background(Color(0xB3000000), CircleShape).padding(5.dp)) { FavMark(true, 16.dp, tint = Color(0xFFFF6B81)) }
                        if (onWatchlist) Box(Modifier.background(Color(0xB3000000), CircleShape).padding(5.dp)) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Bookmark, "On watchlist", Modifier.size(16.dp), tint = Color.White)
                        }
                    }
                }
                if (removing) {
                    Box(Modifier.fillMaxSize().background(Color(if (focused) 0x66000000 else 0x33000000)))
                    Box(Modifier.align(Alignment.Center).size(56.dp).background(if (focused) Palette.heart else Color(0xCC000000), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Close, "Remove", Modifier.size(30.dp), tint = Color.White)
                    }
                }
                if (progress != null) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(5.dp).background(Color(0x99000000))) {
                        Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).height(5.dp).background(Palette.accent))
                    }
                }
            }
            Column(Modifier.padding(start = 6.dp, end = 4.dp, top = 2.dp, bottom = 4.dp)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 16.sp,
                    color = if (focused) Palette.text else Palette.text.copy(alpha = 0.88f))
                if (subtitle.isNotBlank()) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, lineHeight = 15.sp, color = Palette.muted)
            }
        }
    }
}

/**
 * Above a grid of posters (2.15): the title you're on in full, its year, length and rating, and the start of its
 * plot. Always the same height, so the posters stay put while you move along them.
 */
@Composable
fun PosterInfo(title: String, facts: List<String>, plot: String, modifier: Modifier = Modifier) {
    // Taller with the TV's larger text sizes, so the plot isn't cut through.
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    Column(modifier.testTag("posterInfo").fillMaxWidth().height(96.dp * scale).padding(start = 12.dp, end = 12.dp)) {
        Text(title, fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(facts.filter { it.isNotBlank() }.joinToString("  ·  "), fontSize = 13.sp, lineHeight = 19.sp, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (plot.isNotBlank()) Text(plot, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp).widthIn(max = 640.dp))
    }
}

/** Year, rating, length and kinds of a title, for a line of text. */
internal fun vodFacts(item: com.novabox.tv.data.VodItem): List<String> = listOf(
    item.year, item.duration, item.rating.takeIf { it.isNotBlank() && it.toDoubleOrNull() != 0.0 }?.let { "★ $it" }.orEmpty(),
    item.genres.let { g -> if (g.length > 40) g.take(38).substringBeforeLast(',') + "…" else g },
).filter { it.isNotBlank() }

fun Modifier.aspectPoster() = this.aspectRatio(2f / 3f)

@Composable
fun CenterMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = Palette.muted, fontSize = 18.sp)
    }
}

@Composable
fun ScreenBackground(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Palette.bg), content = content)
}

@Composable
fun Chip(text: String, modifier: Modifier = Modifier) {
    Text(
        text, fontSize = 13.sp, color = Palette.text,
        modifier = modifier.clip(Palette.buttonShape).background(Palette.raised).padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

val RowGap = Arrangement.spacedBy(12.dp)

/** "21:30" or "9:30 PM", following the TV's 12/24-hour setting. */
@androidx.compose.runtime.Composable
fun rememberTimeFormat(showAmPm: Boolean = true): java.text.SimpleDateFormat {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return androidx.compose.runtime.remember {
        java.text.SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else if (showAmPm) "h:mm a" else "h:mm", java.util.Locale.getDefault())
    }
}

/**
 * Runs [action] on the remote's Back for a panel with a list in it. BackHandler alone isn't
 * enough there: Compose first uses Back to move focus out of the list, so the panel stayed open
 * with nothing focused.
 */
fun Modifier.onBackKey(action: () -> Unit): Modifier = this.onPreviewKeyEvent { e ->
    if (e.key != androidx.compose.ui.input.key.Key.Back) return@onPreviewKeyEvent false
    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) action()
    true
}

/** The favourite heart: filled when [on], outlined otherwise. [tint] null uses the surrounding text colour. */
@Composable
fun FavMark(on: Boolean, size: androidx.compose.ui.unit.Dp = 18.dp, tint: Color? = Palette.heart) {
    Icon(
        if (on) androidx.compose.material.icons.Icons.Filled.Favorite else androidx.compose.material.icons.Icons.Filled.FavoriteBorder,
        contentDescription = if (on) "Favourite" else null,
        modifier = Modifier.size(size),
        tint = tint ?: LocalContentColor.current,
    )
}


/** Sorting by title, ignoring case and a leading "The". */
fun sortKey(name: String) = name.trim().lowercase().removePrefix("the ").trimStart { !it.isLetterOrDigit() }

/** Two pills: Recently added / A–Z (2.1). OK on one picks it. */
@Composable
fun SortPills(az: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Sort", fontSize = 13.sp, color = Palette.muted, modifier = Modifier.padding(end = 4.dp))
        listOf(false to "Recently added", true to "A–Z").forEach { (value, label) ->
            FocusSurface(onClick = { onChange(value) }, selected = az == value, shape = Palette.buttonShape, container = Color.Transparent, focusedScale = 1.05f) { _ ->
                Text(label, fontSize = 14.sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
    }
}


/** "Remove titles" / "Done" (2.3): the visible way to take titles off a list, besides holding OK. */
@Composable
fun RemoveModeButton(on: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    FocusSurface(onClick = onToggle, selected = on, shape = Palette.buttonShape, container = Color.Transparent, focusedScale = 1.05f, modifier = modifier) { _ ->
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (on) Icons.Filled.Check else Icons.Filled.Close, null, Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (on) "Done" else "Remove titles", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}


/** The letter a title files under: A–Z, or # for anything else. Ignores a leading "The". */
fun letterOf(name: String): Char = sortKey(name).firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'

/** Every letter a title can start with, for portal categories where we can't know which are used. */
val ALL_LETTERS: List<Char> = ('A'..'Z').toList() + '#'

/**
 * Picks the letter titles must start with (2.3 Jump to letter, a filter since 2.6): "All titles" on
 * top, then a grid of [letters]. Opens on [selected]. OK picks; Back closes.
 */
@Composable
fun LetterDialog(letters: List<Char>, onPick: (Char?) -> Unit, onDismiss: () -> Unit, selected: Char? = null) {
    val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        // As the app's other dialogs: a moment for the dialog's window to take focus, then the picked letter.
        androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
        val start = selected?.takeIf { it in letters }
        Column(Modifier.testTag("letters").background(Palette.panel, Palette.shape).padding(24.dp).width(560.dp)) {
            Text("Titles starting with", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            FocusSurface(
                onClick = { onPick(null) }, selected = selected == null, shape = Palette.buttonShape, focusedScale = 1.05f,
                modifier = Modifier.padding(bottom = 12.dp).then(if (start == null) Modifier.focusRequester(first) else Modifier),
            ) { _ ->
                Text("All titles", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            }
            letters.chunked(7).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    row.forEach { l ->
                        FocusSurface(
                            onClick = { onPick(l) }, selected = l == selected, shape = Palette.buttonShape, focusedScale = 1.1f,
                            modifier = Modifier.size(62.dp).then(if (l == start) Modifier.focusRequester(first) else Modifier),
                        ) { _ ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("$l", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }
    }
}

/** The "starts with" pill on the bar above a category's posters: "All titles" or "Starting with S". */
@Composable
fun LetterButton(letter: Char?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusSurface(onClick = onClick, selected = letter != null, shape = Palette.buttonShape, container = Color.Transparent, focusedScale = 1.05f, modifier = modifier) { _ ->
        Text(if (letter == null) "All titles" else "Starting with $letter", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

/**
 * The bar above a category's posters (2.6): Sort (Recently added / A–Z) and Show (All titles or
 * one letter), all reached with ▲ from the first row of posters and picked with OK.
 */
@Composable
fun CategoryFilterBar(
    az: Boolean, onSort: (Boolean) -> Unit, letter: Char?, onLetter: (Char?) -> Unit,
    modifier: Modifier = Modifier, letters: List<Char> = ALL_LETTERS, extra: @Composable () -> Unit = {},
) {
    var picking by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (picking) LetterDialog(letters, onPick = { picking = false; onLetter(it) }, onDismiss = { picking = false }, selected = letter)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        SortPills(az, onSort)
        Spacer(Modifier.width(20.dp))
        Text("Show", fontSize = 13.sp, color = Palette.muted, modifier = Modifier.padding(end = 12.dp))
        LetterButton(letter, { picking = true })
        extra()
    }
}
