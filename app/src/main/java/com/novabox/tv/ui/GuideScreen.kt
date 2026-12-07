package com.novabox.tv.ui

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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

/** The colours of programme blocks, picked by position so neighbours differ. */
private val BlockColors = listOf(
    Brush.horizontalGradient(listOf(Color(0xFF3D4FE0), Color(0xFF3443C4))),
    Brush.horizontalGradient(listOf(Color(0xFF5B3FD6), Color(0xFF4C35B8))),
    Brush.horizontalGradient(listOf(Color(0xFF7A3CC9), Color(0xFF6532AC))),
)
private val NowBlock = Brush.horizontalGradient(listOf(Color(0xFF2E6BD9), Color(0xFF3F4FD0)))
private val NowElapsed = Brush.horizontalGradient(listOf(Color(0xFFC2418F), Color(0xFFA03BB0)))
private val EmptyBlock = Color(0xFF181D4A)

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
        GuideHeader(shown, fmtAmPm, now, isReminded(shown.first, shown.second.entry), watching)
        Box(Modifier.padding(top = 12.dp, bottom = 8.dp).fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(Color(0x556B7CFF), Color(0x116B7CFF)))))
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val nameW = 112.dp
            val gap = 8.dp
            val lineW = maxWidth - nameW - gap
            fun x(t: Long): Dp = lineW * ((t - windowStart).toFloat() / GUIDE_SPAN)
            Column {
                // Time line: the day picker, then the half hours.
                Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    FocusSurface(
                        onClick = { picking = true },
                        shape = RoundedCornerShape(50), focusedScale = 1.04f, container = Color.Transparent,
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
                            Text(dayName(windowStart), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.weight(1f))
                            androidx.tv.material3.Icon(Icons.Filled.ArrowDropDown, "Pick a time", Modifier.size(20.dp), tint = if (f) Color(0xFF0A0E18) else Palette.muted)
                        }
                    }
                    Spacer(Modifier.width(gap))
                    Box(Modifier.width(lineW).fillMaxHeight()) {
                        var t = windowStart
                        while (t < windowEnd) {
                            Text(fmtAmPm.format(Date(t)), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFC9CEF5),
                                modifier = Modifier.offset(x = x(t) + 10.dp).align(Alignment.CenterStart))
                            t += HALF_HOUR
                        }
                        if (now in windowStart until windowEnd) {
                            Box(Modifier.offset(x = x(now) - 5.dp).align(Alignment.BottomStart).size(10.dp).background(Palette.gold, RoundedCornerShape(50)))
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                        itemsIndexed(channels, key = { _, c -> c.id }) { index, c ->
                            LaunchedEffect(c.id) { vm.loadGuide(c) }
                            val entries = vm.epg[c.id]
                            val cells = remember(entries, windowStart) {
                                if (entries == null) listOf(GuideCell(null, windowStart, windowEnd)) else guideCells(entries, windowStart, windowEnd)
                            }
                            // Only the rows whose answer changes recompose while the guide scrolls (weak TV GPUs/CPUs).
                            val isFirst by remember(index) { androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex == index } }
                            val entryCell = if (isFirst) cells.firstOrNull { now >= it.start && now < it.end } ?: cells.first() else null
                            Row(Modifier.height(58.dp), verticalAlignment = Alignment.CenterVertically) {
                                ChannelTile(c, nameW, focusedRow = info?.first?.id == c.id)
                                Spacer(Modifier.width(gap))
                                Box(Modifier.width(lineW).fillMaxHeight()) {
                                    cells.forEachIndexed { cellIndex, cell ->
                                        // The first cell keeps its key when the row's guide arrives,
                                        // so a focused "Loading…" cell hands focus to the programme.
                                        key(if (cell.start == windowStart) -1L else cell.start) {
                                            GuideCellBox(
                                                cell, entries == null, now, fmt,
                                                Modifier.offset(x = x(cell.start)).width(x(cell.end) - x(cell.start)).fillMaxHeight()
                                                    .then(if (cell === entryCell) Modifier.focusRequester(entry) else Modifier),
                                                colour = BlockColors[Math.floorMod(index + cellIndex, BlockColors.size)],
                                                channelLabel = if (cellIndex == 0) c.name else null,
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
                    // Now: a fine gold line through the rows (the pink part of each block shows it too).
                    if (now in windowStart until windowEnd) {
                        Box(Modifier.offset(x = nameW + gap + x(now)).width(1.dp).fillMaxHeight().background(Palette.gold.copy(alpha = 0.45f)))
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
        Column(Modifier.width(380.dp).background(Palette.bg2, RoundedCornerShape(22.dp)).padding(22.dp)) {
            SectionTitle("GO TO")
            LazyColumn(Modifier.height(320.dp), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
                item {
                    FocusSurface(onClick = { onPick(n) }, shape = RoundedCornerShape(50), focusedScale = 1.03f, selected = true, modifier = Modifier.fillMaxWidth().focusRequester(fr)) {
                        Text("Now", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
                itemsIndexed(times) { _, t ->
                    FocusSurface(onClick = { onPick(t) }, shape = RoundedCornerShape(50), focusedScale = 1.03f, modifier = Modifier.fillMaxWidth()) {
                        Text("${dayName(t)}  ${fmt.format(Date(t))}", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** The channel's logo on a tile at the start of its row. */
@Composable
private fun ChannelTile(c: Channel, width: Dp, focusedRow: Boolean) {
    Box(
        Modifier.width(width).fillMaxHeight().clip(RoundedCornerShape(12.dp))
            .background(if (focusedRow) Brush.linearGradient(listOf(Color(0xFF5D6DFF), Color(0xFF7D5BF6))) else Brush.linearGradient(listOf(Color(0xFF283278), Color(0xFF1E245E)))),
        contentAlignment = Alignment.Center,
    ) {
        Logo(c.logo, c.name, 46.dp, tile = false)
        Text("${c.number}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xCCFFFFFF),
            modifier = Modifier.align(Alignment.TopStart).padding(start = 7.dp, top = 3.dp))
    }
}

/** OK on a programme still to come: set (or cancel) a reminder, or watch the channel now. */
@Composable
private fun ReminderDialog(c: Channel, e: EpgEntry, fmt: java.text.SimpleDateFormat, isSet: Boolean, onToggle: () -> Unit, onWatch: () -> Unit, onDismiss: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { fr.requestFocus() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(560.dp).background(Palette.bg2, RoundedCornerShape(22.dp)).padding(28.dp)) {
            Text("${c.name}  ·  ${dayAndTime(e.start, fmt)}–${fmt.format(Date(e.end))}", fontSize = 14.sp, color = Palette.teal, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
private fun GuideHeader(info: Pair<Channel, GuideCell>, fmt: java.text.SimpleDateFormat, now: Long, reminded: Boolean, watching: Pair<Channel, androidx.media3.exoplayer.ExoPlayer>? = null) {
    val (c, cell) = info
    val e = cell.entry
    Row(Modifier.fillMaxWidth().height(118.dp), verticalAlignment = Alignment.CenterVertically) {
        if (watching != null) {
            // Still playing: the picture (with sound) stays on while you look for something else.
            NowPlayingBox(watching.first, watching.second, Modifier.width(210.dp), compact = true)
        } else Box(
            Modifier.width(210.dp).fillMaxHeight().clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF6E86FF), Color(0xFF4B55D8), Color(0xFF6A43D8)))),
            contentAlignment = Alignment.Center,
        ) {
            Logo(c.logo, c.name, 76.dp, Modifier.padding(bottom = 10.dp), tile = false)
            if (e != null && e.isLive(now)) {
                Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 18.dp, vertical = 12.dp).fillMaxWidth().height(5.dp).background(Color(0x55FFFFFF), RoundedCornerShape(3.dp))) {
                    Box(Modifier.fillMaxWidth(e.progress(now).coerceIn(0.02f, 1f)).height(5.dp).background(Color.White, RoundedCornerShape(3.dp)))
                }
            }
        }
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f)) {
            Text("${c.number}  ·  ${c.name.uppercase()}", fontSize = 13.sp, color = Color(0xFFAEB6FF), fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e?.title ?: "No guide information", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                when {
                    e != null && e.isLive(now) -> Badge("LIVE", Palette.magenta)
                    reminded -> Badge("REMINDER SET", Palette.gold, Icons.Filled.NotificationsActive)
                    e != null && e.start > now -> Badge("OK: REMIND ME", Color(0x33FFFFFF))
                }
            }
            if (e != null) {
                val left = if (e.isLive(now)) "  ·  ${((e.end - now) / 60_000L).coerceAtLeast(1)} min left" else ""
                Text("${dayAndTime(e.start, fmt)} – ${fmt.format(Date(e.end))}$left", fontSize = 15.sp, color = Color(0xFFD5D9FA), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Text(
                e?.description?.takeIf { it.isNotBlank() } ?: if (e == null) "OK watches the channel  ·  ◀ ▶ at the edge: other times" else "OK to watch",
                fontSize = 14.sp, color = Palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun Badge(text: String, colour: Color, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    Row(Modifier.padding(start = 12.dp).background(colour, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) androidx.tv.material3.Icon(icon, null, Modifier.padding(end = 4.dp).size(12.dp), tint = Color(0xFF1A1300))
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = if (colour == Palette.gold) Color(0xFF1A1300) else Color.White, letterSpacing = 0.8.sp)
    }
}

@Composable
private fun GuideCellBox(
    cell: GuideCell, loading: Boolean, now: Long, fmt: java.text.SimpleDateFormat, modifier: Modifier,
    wantFocus: Boolean, onFocused: () -> Unit, onEdge: (forward: Boolean) -> Boolean, onClick: () -> Unit,
    onVertical: (step: Int) -> Boolean = { false },
    reminded: Boolean = false,
    colour: Brush = BlockColors[0],
    /** The channel's name, shown before the time in a row's first block. */
    channelLabel: String? = null,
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
        shape = RoundedCornerShape(12.dp),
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
        // The block's colour: blue for what's on now (pink over the part already shown), violet hues
        // for what's next, plain for no information. Focus turns it white, as everywhere in the app.
        if (!focused) {
            when {
                e == null -> Box(Modifier.fillMaxSize().background(EmptyBlock))
                live -> {
                    Box(Modifier.fillMaxSize().background(NowBlock))
                    val shownFrom = cell.start.coerceAtLeast(e.start)
                    val frac = if (cell.end > shownFrom) ((now - shownFrom).toFloat() / (cell.end - shownFrom)).coerceIn(0f, 1f) else 0f
                    if (frac > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(NowElapsed))
                }
                // Already over: the same colours, dimmed.
                e.end <= now -> Box(Modifier.fillMaxSize().background(colour, alpha = 0.45f))
                else -> Box(Modifier.fillMaxSize().background(colour))
            }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
            if (e != null) Row(verticalAlignment = Alignment.CenterVertically) {
                if (reminded) androidx.tv.material3.Icon(Icons.Filled.NotificationsActive, "Reminder set", Modifier.padding(end = 4.dp).size(12.dp),
                    tint = if (focused) Palette.onFocusMuted else Palette.gold)
                val label = (if (channelLabel != null) channelLabel.uppercase() + "  " else "") + fmt.format(Date(e.start))
                Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold,
                    color = if (focused) Palette.onFocusMuted else Color(0xCCFFFFFF))
            }
            Text(
                e?.title ?: if (loading) "Loading…" else "No information",
                fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (e != null) FontWeight.ExtraBold else FontWeight.Normal,
                color = if (e == null && !focused) Palette.muted else Color.Unspecified,
            )
        }
    }
}
