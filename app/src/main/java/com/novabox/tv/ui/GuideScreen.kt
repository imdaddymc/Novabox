package com.novabox.tv.ui

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.collectAsState
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.Reminder
import com.novabox.tv.data.EpgEntry
import com.novabox.tv.data.PlayRequest
import java.util.Date

internal const val HALF_HOUR = 30 * 60_000L
/** How much time the guide shows at once. */
internal const val GUIDE_SPAN = 4 * HALF_HOUR
/** How far ahead the guide can be moved. */
internal const val GUIDE_AHEAD = 24 * 60 * 60_000L

/** One box in a guide row: a programme, or a stretch with no information ([entry] null). */
data class GuideCell(val entry: EpgEntry?, val start: Long, val end: Long)

internal fun floorHalfHour(t: Long) = t - Math.floorMod(t, HALF_HOUR)
internal fun ceilHalfHour(t: Long) = floorHalfHour(t + HALF_HOUR - 1)

/**
 * The time ▲ ▼ keep to after focusing [cell]: null ("whatever is on now") for the programme on
 * now, else the cell's start (or the window's left edge for a programme that began earlier).
 */
internal fun guideAnchor(cell: GuideCell, now: Long, windowStart: Long): Long? =
    if (now >= cell.start && now < cell.end) null else maxOf(cell.start, windowStart)

/** The time to focus in the next row: now (kept on screen), or the anchored time. */
internal fun guideTarget(anchor: Long?, now: Long, windowStart: Long): Long =
    anchor ?: now.coerceIn(windowStart, windowStart + GUIDE_SPAN - 1)

/**
 * Where the guide's window should move when the clock ticks from [before] to [now]: to the new
 * current half hour if the window was showing the current time (or [force], on returning to the
 * app). Null to stay, e.g. while you're looking at other times.
 */
internal fun followClock(windowStart: Long, before: Long, now: Long, force: Boolean = false): Long? {
    val following = windowStart == floorHalfHour(before)
    val target = floorHalfHour(now)
    return if ((force || following) && windowStart != target) target else null
}

/**
 * Lays one channel's programmes out between [from] and [to]: clipped to the window, overlaps
 * trimmed, and gaps of [minGap] or more filled with "no information" cells so every part of
 * the row can be reached with the D-pad. Smaller gaps are absorbed by the next programme.
 */
fun guideCells(entries: List<EpgEntry>, from: Long, to: Long, minGap: Long = 5 * 60_000L): List<GuideCell> {
    val out = mutableListOf<GuideCell>()
    var cursor = from
    for (e in entries.filter { it.end > it.start && it.end > from && it.start < to }.sortedBy { it.start }) {
        var s = maxOf(e.start, cursor)
        val en = minOf(e.end, to)
        if (en <= s) continue
        if (s - cursor >= minGap) out += GuideCell(null, cursor, s) else s = cursor
        out += GuideCell(e, s, en)
        cursor = en
    }
    if (to - cursor >= minGap || out.isEmpty()) out += GuideCell(null, cursor, to)
    else if (cursor < to) out[out.lastIndex] = out.last().copy(end = to)
    return out
}

/** Where the window goes when ◀/▶ is pressed at its edge, and the time to focus there. Null: it can't move. */
internal fun guideShift(cell: GuideCell, windowStart: Long, now: Long, forward: Boolean): Pair<Long, Long>? {
    val minStart = floorHalfHour(now)
    return if (forward) {
        if (cell.end < windowStart + GUIDE_SPAN) return null
        val target = maxOf(cell.entry?.end ?: cell.end, cell.end)
        val next = maxOf(windowStart + HALF_HOUR, ceilHalfHour(target + HALF_HOUR - GUIDE_SPAN))
        if (next > minStart + GUIDE_AHEAD) null else next to target
    } else {
        if (cell.start > windowStart || windowStart <= minStart) return null
        val target = minOf(cell.entry?.start ?: cell.start, cell.start) - 1
        val next = minOf(windowStart - HALF_HOUR, floorHalfHour(target)).coerceAtLeast(minStart)
        next to maxOf(target, next)
    }
}

/** Asks [TvGuide] to jump back to now (the sidebar's clock button); bump [count] to ask again. */
class GuideJump { var count by mutableStateOf(0); var to by mutableLongStateOf(0L) }

/** The TV guide: one row per channel, programmes laid out on a time line. OK plays the channel. */
@Composable
fun TvGuide(
    vm: AppViewModel, channels: List<Channel>, onPlay: (PlayRequest) -> Unit, modifier: Modifier = Modifier,
    /** Focuses the programme on now in the top visible row; used for ▶ from the categories. */
    entry: FocusRequester = remember { FocusRequester() },
    /** ◀ from the first column; returns true if it moved focus. */
    onLeave: () -> Boolean = { false },
    jump: GuideJump = remember { GuideJump() },
    /** The channel still playing after Back from the player: shown in the header's tile. */
    watching: Pair<Channel, androidx.media3.exoplayer.ExoPlayer>? = null,
    /** Holding OK on a channel's programme. */
    onHold: ((Channel) -> Unit)? = null,
    /** The category shown, when its list is folded away to the left. */
    category: String? = null,
    /** Beside the open menu and categories: a smaller logo leaves room for the title. */
    compact: Boolean = false,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var windowStart by remember { mutableLongStateOf(floorHalfHour(System.currentTimeMillis())) }
    // After the window moves: which row and time should get focus.
    var focusWant by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var info by remember { mutableStateOf<Pair<Channel, GuideCell>?>(null) }
    // The time ▲ ▼ aim for in the next row: "now" (null) until you move along the row.
    var anchor by remember { mutableStateOf<Long?>(null) }
    var movingVertically by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val dayFr = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // OK on a programme that hasn't started yet asks whether to set a reminder.
    var remindFor by remember { mutableStateOf<Pair<Channel, EpgEntry>?>(null) }
    val reminders by AppGraph.reminders.all.collectAsState()
    val profileId = AppGraph.profiles.activeId.orEmpty()
    fun isReminded(c: Channel, e: EpgEntry?) = e != null && reminders.any { it.profileId == profileId && it.channel.id == c.id && it.start == e.start }
    // The guide follows the clock: unless you have moved it to other times, it starts at the
    // current half hour and moves on by itself as time passes.
    fun tick(force: Boolean = false) {
        val t = System.currentTimeMillis()
        val next = followClock(windowStart, now, t, force)
        now = t
        if (next != null) {
            windowStart = next
            info?.let { (c, _) -> focusWant = c.id to t }
        }
    }
    fun jumpTo(t: Long) {
        val n = System.currentTimeMillis()
        windowStart = floorHalfHour(t).coerceIn(floorHalfHour(n), floorHalfHour(n) + GUIDE_AHEAD)
        anchor = if (t <= n) null else windowStart
        val row = info?.first ?: channels.getOrNull(listState.firstVisibleItemIndex) ?: channels.firstOrNull()
        if (row != null) focusWant = row.id to (if (t <= n) n else windowStart)
    }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(15_000); tick() } }
    LaunchedEffect(jump.count) { if (jump.count > 0) jumpTo(jump.to) }
    // A new category: back to the top.
    LaunchedEffect(channels.firstOrNull()?.id, channels.size) { info = null; runCatching { listState.scrollToItem(0) } }
    // Coming back to the app (from the player, the screensaver or another app) snaps to now.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { tick(force = true); onPauseOrDispose { } }
    val fmt = rememberTimeFormat(showAmPm = false)
    val fmtAmPm = rememberTimeFormat()
    val windowEnd = windowStart + GUIDE_SPAN

    if (channels.isEmpty()) { CenterMessage("No channels in this category", modifier); return }

    // With nothing focused yet, the header shows what's on now on the top channel.
    val shown = info ?: channels.first().let { c ->
        val e = vm.epg[c.id]?.firstOrNull { now >= it.start && now < it.end }
        c to GuideCell(e, e?.start ?: windowStart, e?.end ?: windowEnd)
    }
    Column(modifier.fillMaxHeight()) {
        GuideHeader(shown, fmtAmPm, now, isReminded(shown.first, shown.second.entry), watching, guideHeadline(vm, shown.first), category, compact)
        Box(Modifier.padding(top = 12.dp, bottom = 8.dp).fillMaxWidth().height(1.dp).background(Palette.track))
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            // Beside the open categories there is only room for the logos.
            val wide = maxWidth > 560.dp
            val nameW = if (wide) 190.dp else 112.dp
            val gap = 8.dp
            val lineW = maxWidth - nameW - gap
            fun x(t: Long): Dp = lineW * ((t - windowStart).toFloat() / GUIDE_SPAN)
            Column {
                // Time line: the day picker, then the half hours.
                Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    FocusSurface(
                        onClick = { picking = true },
                        shape = Palette.buttonShape, focusedScale = 1.04f, container = Color.Transparent,
                        modifier = Modifier.width(nameW).focusRequester(dayFr).onPreviewKeyEvent { k ->
                            if (k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (k.key) {
                                Key.DirectionDown -> runCatching { entry.requestFocus() }.isSuccess
                                Key.DirectionLeft -> onLeave()
                                Key.DirectionRight, Key.DirectionUp -> true
                                else -> false
                            }
                        },
                    ) { f ->
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(dayName(windowStart), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                            androidx.tv.material3.Icon(Icons.Filled.ArrowDropDown, "Pick a time", Modifier.size(20.dp), tint = if (f) Palette.onFocus else Palette.muted)
                        }
                    }
                    Spacer(Modifier.width(gap))
                    Box(Modifier.width(lineW).fillMaxHeight()) {
                        var t = windowStart
                        val showsNow = now in windowStart until windowEnd
                        while (t < windowEnd) {
                            // The time now has a mark of its own; a label it would cover is left out.
                            if (!showsNow || x(t) + 88.dp < x(now) || x(t) > x(now) + 70.dp) Text(fmtAmPm.format(Date(t)), fontSize = 14.sp, color = Palette.muted,
                                modifier = Modifier.offset(x = x(t) + 10.dp).align(Alignment.CenterStart))
                            t += HALF_HOUR
                        }
                        if (showsNow) Text(
                            fmtAmPm.format(Date(now)), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.onLive, maxLines = 1, softWrap = false,
                            modifier = Modifier.offset(x = (x(now) - 12.dp).coerceIn(0.dp, (lineW - 80.dp).coerceAtLeast(0.dp))).align(Alignment.CenterStart)
                                .background(Palette.live, Palette.buttonShape).padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
                Box(Modifier.weight(1f)) {
                    // Now: a fine line behind the blocks, so it never runs through a title.
                    if (now in windowStart until windowEnd) {
                        Box(Modifier.offset(x = nameW + gap + x(now)).width(2.dp).fillMaxHeight().background(Palette.live))
                    }
                    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                        itemsIndexed(channels, key = { _, c -> c.id }) { index, c ->
                            // Looked at again every ten minutes, so a guide left open doesn't run out of programmes.
                            LaunchedEffect(c.id, now / 600_000L) { vm.loadGuide(c) }
                            val entries = vm.epg[c.id]
                            val cells = remember(entries, windowStart) {
                                if (entries == null) listOf(GuideCell(null, windowStart, windowEnd)) else guideCells(entries, windowStart, windowEnd)
                            }
                            // Only the rows whose answer changes recompose while the guide scrolls (weak TV GPUs/CPUs).
                            val isFirst by remember(index) { androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex == index } }
                            val entryCell = if (isFirst) cells.firstOrNull { now >= it.start && now < it.end } ?: cells.first() else null
                            Row(Modifier.height(58.dp), verticalAlignment = Alignment.CenterVertically) {
                                ChannelTile(c, nameW, wide, focusedRow = info?.first?.id == c.id)
                                Spacer(Modifier.width(gap))
                                Box(Modifier.width(lineW).fillMaxHeight()) {
                                    cells.forEach { cell ->
                                        // The first cell keeps its key when the row's guide arrives,
                                        // so a focused "Loading…" cell hands focus to the programme.
                                        key(if (cell.start == windowStart) -1L else cell.start) {
                                            GuideCellBox(
                                                cell, entries == null, now, fmt,
                                                Modifier.offset(x = x(cell.start)).width(x(cell.end) - x(cell.start)).fillMaxHeight()
                                                    .then(if (cell === entryCell) Modifier.focusRequester(entry) else Modifier),
                                                wantFocus = focusWant?.let { (id, t) -> id == c.id && t >= cell.start && t < cell.end } == true,
                                                onFocused = {
                                                    focusWant = null; info = c to cell
                                                    // ◀ ▶ (or a time jump) sets the time that ▲ ▼ keep to; ▲ ▼ themselves don't.
                                                    if (!movingVertically) anchor = guideAnchor(cell, System.currentTimeMillis(), windowStart)
                                                    movingVertically = false
                                                },
                                                onVertical = { step ->
                                                    // ▲ on the top row goes up to the day picker.
                                                    val next = channels.getOrNull(index + step)
                                                        ?: return@GuideCellBox (step < 0 && runCatching { dayFr.requestFocus() }.isSuccess)
                                                    movingVertically = true
                                                    focusWant = next.id to guideTarget(anchor, System.currentTimeMillis(), windowStart)
                                                    // Keep the row on screen; its cell takes focus once it's there.
                                                    val visible = listState.layoutInfo.visibleItemsInfo
                                                    val first = visible.firstOrNull()?.index ?: 0
                                                    val last = visible.lastOrNull { it.offset + it.size <= listState.layoutInfo.viewportEndOffset }?.index ?: first
                                                    if (index + step < first) scope.launch { listState.animateScrollToItem(index + step) }
                                                    else if (index + step > last) scope.launch { listState.animateScrollToItem((first + (index + step - last)).coerceAtLeast(0)) }
                                                    true
                                                },
                                                onEdge = { forward ->
                                                    val move = guideShift(cell, windowStart, System.currentTimeMillis(), forward)
                                                    if (move != null) { windowStart = move.first; focusWant = c.id to move.second }
                                                    // At the left edge of now: back to the categories.
                                                    move != null || (!forward && cell.start <= windowStart && onLeave())
                                                },
                                                reminded = isReminded(c, cell.entry),
                                                onLongClick = onHold?.let { h -> { h(c) } },
                                                onClick = {
                                                    val e = cell.entry
                                                    if (e != null && e.start > System.currentTimeMillis()) remindFor = c to e
                                                    else onPlay(PlayRequest.Live(channels, index))
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (picking) TimePicker(fmtAmPm, onPick = { t -> picking = false; jumpTo(t) }, onDismiss = { picking = false; runCatching { dayFr.requestFocus() } })
    remindFor?.let { (c, e) ->
        ReminderDialog(c, e, fmt, isReminded(c, e),
            onToggle = {
                val added = AppGraph.reminders.toggle(Reminder(profileId, c, e.title, e.start, e.end))
                vm.showToast(if (added) "Reminder set for ${fmt.format(Date(e.start))}" else "Reminder cancelled")
                remindFor = null
            },
            onWatch = { remindFor = null; onPlay(PlayRequest.Live(channels, channels.indexOf(c).coerceAtLeast(0))) },
            onDismiss = { remindFor = null })
    }
}

/** "Today", "Tomorrow" or the day's name. */
internal fun dayName(t: Long): String {
    val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
    return when (day.format(Date(t))) {
        day.format(Date()) -> "Today"
        day.format(Date(System.currentTimeMillis() + 86_400_000L)) -> "Tomorrow"
        else -> java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault()).format(Date(t))
    }
}

/** The day picker: now, or every two hours up to a day ahead. */
@Composable
private fun TimePicker(fmt: java.text.SimpleDateFormat, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { fr.requestFocus() } }
    val n = System.currentTimeMillis()
    val first = floorHalfHour(n) - Math.floorMod(floorHalfHour(n), 2 * 60 * 60_000L) + 2 * 60 * 60_000L
    val times = generateSequence(first) { it + 2 * 60 * 60_000L }.takeWhile { it <= floorHalfHour(n) + GUIDE_AHEAD }.toList()
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(380.dp).background(Palette.panel, Palette.shape).padding(22.dp)) {
            SectionTitle("Go to")
            LazyColumn(Modifier.height(320.dp), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
                item {
                    FocusSurface(onClick = { onPick(n) }, shape = Palette.buttonShape, focusedScale = 1.03f, selected = true, modifier = Modifier.fillMaxWidth().focusRequester(fr)) {
                        Text("Now", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
                itemsIndexed(times) { _, t ->
                    FocusSurface(onClick = { onPick(t) }, shape = Palette.buttonShape, focusedScale = 1.03f, modifier = Modifier.fillMaxWidth()) {
                        Text("${dayName(t)}  ${fmt.format(Date(t))}", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** The channel at the start of its row: logo, name and number, or (not [wide]) the logo and number alone. */
@Composable
private fun ChannelTile(c: Channel, width: Dp, wide: Boolean, focusedRow: Boolean) {
    val tile = Modifier.width(width).fillMaxHeight().clip(Palette.shape).background(if (focusedRow) Palette.selected else Color.Transparent)
    if (wide) Row(tile.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo(c.logo, c.name, 42.dp)
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(c.name, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${c.number}", fontSize = 12.sp, lineHeight = 14.sp, color = Palette.muted)
        }
    } else Box(tile, contentAlignment = Alignment.Center) {
        Logo(c.logo, c.name, 46.dp)
        Text("${c.number}", fontSize = 12.sp, color = Palette.muted, modifier = Modifier.align(Alignment.TopStart).padding(start = 4.dp, top = 2.dp))
    }
}

/** OK on a programme still to come: set (or cancel) a reminder, or watch the channel now. */
@Composable
private fun ReminderDialog(c: Channel, e: EpgEntry, fmt: java.text.SimpleDateFormat, isSet: Boolean, onToggle: () -> Unit, onWatch: () -> Unit, onDismiss: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { fr.requestFocus() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(560.dp).background(Palette.panel, Palette.shape).padding(28.dp)) {
            Text("${c.name}  ·  ${dayAndTime(e.start, fmt)}–${fmt.format(Date(e.end))}", fontSize = 14.sp, color = Palette.accent, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(e.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (e.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(e.description, fontSize = 14.sp, color = Palette.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (isSet) "You'll get a reminder when it starts." else "Get a reminder when it starts, with the choice to switch to ${c.name}.",
                fontSize = 14.sp, color = Palette.muted,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = RowGap) {
                NovaButton(if (isSet) "Cancel reminder" else "Remind me", onToggle, Modifier.focusRequester(fr),
                    icon = if (isSet) Icons.Filled.NotificationsOff else Icons.Filled.NotificationsActive, primary = !isSet)
                NovaButton("Watch ${c.name.let { if (it.length > 16) it.take(15).trimEnd() + "…" else it }} now", onWatch, icon = Icons.Filled.PlayArrow)
            }
        }
    }
}

/** "21:00", or "Tomorrow 21:00" / "Sat 21:00" for later days. */
internal fun dayAndTime(t: Long, fmt: java.text.SimpleDateFormat): String {
    val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
    val today = day.format(Date())
    val tomorrow = day.format(Date(System.currentTimeMillis() + 86_400_000L))
    return when (day.format(Date(t))) {
        today -> fmt.format(Date(t))
        tomorrow -> "Tomorrow " + fmt.format(Date(t))
        else -> java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(Date(t)) + " " + fmt.format(Date(t))
    }
}

/** The big header: the focused channel's logo with the programme's progress, then what's on. */
@Composable
private fun GuideHeader(info: Pair<Channel, GuideCell>, fmt: java.text.SimpleDateFormat, now: Long, reminded: Boolean, watching: Pair<Channel, androidx.media3.exoplayer.ExoPlayer>? = null, headline: String = "No guide information", category: String? = null, compact: Boolean = false) {
    val (c, cell) = info
    val e = cell.entry
    Row(Modifier.fillMaxWidth().height(118.dp), verticalAlignment = Alignment.CenterVertically) {
        if (watching != null) {
            // Still playing: the picture (with sound) stays on while you look for something else.
            NowPlayingBox(watching.first, watching.second, Modifier.width(210.dp), compact = true)
        } else Box(
            Modifier.width(if (compact) 96.dp else 210.dp).fillMaxHeight().clip(Palette.shape)
                .background(Palette.raised),
            contentAlignment = Alignment.Center,
        ) {
            Logo(c.logo, c.name, if (compact) 64.dp else 76.dp, Modifier.padding(bottom = 10.dp), tile = false)
            if (e != null && e.isLive(now)) {
                Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 18.dp, vertical = 12.dp).fillMaxWidth().height(4.dp).background(Palette.track, RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxWidth(e.progress(now).coerceIn(0.02f, 1f)).height(4.dp).background(Palette.accent, RoundedCornerShape(2.dp)))
                }
            }
        }
        Spacer(Modifier.width(if (compact) 14.dp else 22.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text("${c.number}  ·  ${c.name}", fontSize = 14.sp, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (category != null) Text("◀  $category", fontSize = 14.sp, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e?.title ?: headline, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                when {
                    e != null && e.isLive(now) -> Badge("LIVE", Palette.live, Palette.onLive)
                    reminded -> Badge("REMINDER SET", Palette.live, Palette.onLive, Icons.Filled.NotificationsActive)
                    e != null && e.start > now -> Badge("OK: REMIND ME", Palette.raised, Palette.text)
                }
            }
            if (e != null) {
                val left = if (e.isLive(now)) "  ·  ${((e.end - now) / 60_000L).coerceAtLeast(1)} min left" else ""
                Text("${dayAndTime(e.start, fmt)} – ${fmt.format(Date(e.end))}$left", fontSize = 15.sp, color = Palette.text, maxLines = 1)
            }
            Text(
                e?.description?.takeIf { it.isNotBlank() } ?: if (e == null) "OK watches the channel  ·  ◀ ▶ at the edge: other times" else "OK to watch",
                fontSize = 14.sp, color = Palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun Badge(text: String, colour: Color, onColour: Color, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    Row(Modifier.padding(start = 12.dp).background(colour, Palette.buttonShape).padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) androidx.tv.material3.Icon(icon, null, Modifier.padding(end = 4.dp).size(12.dp), tint = onColour)
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = onColour, letterSpacing = 0.8.sp)
    }
}

@Composable
private fun GuideCellBox(
    cell: GuideCell, loading: Boolean, now: Long, fmt: java.text.SimpleDateFormat, modifier: Modifier,
    wantFocus: Boolean, onFocused: () -> Unit, onEdge: (forward: Boolean) -> Boolean, onClick: () -> Unit,
    onVertical: (step: Int) -> Boolean = { false },
    reminded: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(wantFocus) { if (wantFocus) { kotlinx.coroutines.delay(30); runCatching { fr.requestFocus() } } }
    val e = cell.entry
    val live = e != null && e.start <= now && now < e.end
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        onFocus = onFocused,
        shape = Palette.shape,
        focusedScale = 1.0f,
        container = Color.Transparent,
        modifier = modifier.padding(horizontal = 2.dp).focusRequester(fr).onPreviewKeyEvent { k ->
            if (k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (k.key) {
                Key.DirectionRight -> onEdge(true)
                Key.DirectionLeft -> onEdge(false)
                Key.DirectionUp -> onVertical(-1)
                Key.DirectionDown -> onVertical(1)
                else -> false
            }
        },
    ) { focused ->
        // Flat blocks (2.15): what's on now is brighter, with a thin line for how far it is; the rest sit back.
        if (!focused) {
            Box(Modifier.fillMaxSize().background(if (live) Palette.scheme.blockNow else Palette.scheme.block))
            if (e != null && live) {
                val shownFrom = cell.start.coerceAtLeast(e.start)
                val frac = if (cell.end > shownFrom) ((now - shownFrom).toFloat() / (cell.end - shownFrom)).coerceIn(0f, 1f) else 0f
                if (frac > 0f) Box(Modifier.align(Alignment.BottomStart).height(3.dp).fillMaxWidth(frac).background(Palette.live))
            }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
            val over = e != null && e.end <= now
            Text(
                e?.title ?: if (loading) "Loading…" else "No information",
                fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (live) FontWeight.SemiBold else FontWeight.Normal,
                color = if ((e == null || over) && !focused) Palette.muted else Color.Unspecified,
            )
            if (e != null) Row(verticalAlignment = Alignment.CenterVertically) {
                if (reminded) androidx.tv.material3.Icon(Icons.Filled.NotificationsActive, "Reminder set", Modifier.padding(end = 4.dp).size(12.dp),
                    tint = if (focused) Palette.onFocusMuted else Palette.live)
                Text(if (live) "${((e.end - now) / 60_000L).coerceAtLeast(1)} min left" else fmt.format(Date(e.start)), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (focused) Palette.onFocusMuted else Palette.muted)
            }
        }
    }
}

/** The guide header's text for a channel without a programme: still loading, failed (and why), or none. */
internal fun guideHeadline(vm: AppViewModel, c: com.novabox.tv.data.Channel): String = when {
    vm.epg[c.id] == null -> "Loading guide…"
    vm.guideError[c.id] != null -> "Guide unavailable (${vm.guideError[c.id]})"
    else -> "No guide information"
}
