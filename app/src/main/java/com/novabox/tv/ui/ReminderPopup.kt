package com.novabox.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Reminder
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Date

/** How long a reminder stays up when nothing is pressed. */
const val REMINDER_MS = 60_000L

/** Reminders that are due and waiting to be shown, oldest first, shared by every screen. */
object DueReminders {
    val queue = MutableStateFlow<List<Reminder>>(emptyList())

    /** Moves reminders that have started from the store to the queue. */
    fun check(now: Long = System.currentTimeMillis()) {
        val profile = AppGraph.profiles.activeId ?: return
        val due = AppGraph.reminders.takeDue(profile, now)
        if (due.isNotEmpty()) queue.value = (queue.value + due).distinctBy { it.key }
    }

    fun dismiss(r: Reminder) { queue.value = queue.value.filterNot { it.key == r.key } }
}

/**
 * The "starting now" card for a guide reminder, at the top of whatever screen is showing (home,
 * player or multi-view). It takes focus: OK on "Watch now" switches to the channel, Back or
 * Dismiss closes it, and it goes away by itself after [REMINDER_MS].
 * [visible]: only while this screen is in front, so it doesn't time out unseen.
 */
@Composable
fun ReminderPopup(visible: Boolean, onWatch: (Reminder) -> Unit, onClosed: () -> Unit = {}) {
    LaunchedEffect(visible) {
        while (visible) { DueReminders.check(); delay(10_000) }
    }
    val queue by DueReminders.queue.collectAsState()
    val r = queue.firstOrNull()?.takeIf { visible }
    val last = remember { mutableStateOf<Reminder?>(null) }
    if (r != null) last.value = r
    fun close(x: Reminder) { DueReminders.dismiss(x); onClosed() }

    Box(Modifier.fillMaxSize().padding(top = 110.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(r != null, enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
            val n = last.value ?: return@AnimatedVisibility
            val first = remember(n) { FocusRequester() }
            LaunchedEffect(n) {
                if (r == null) return@LaunchedEffect
                delay(150)
                runCatching { first.requestFocus() }
                delay(REMINDER_MS)
                close(n)
            }
            val fmt = rememberTimeFormat()
            Row(
                Modifier.widthIn(min = 460.dp, max = 680.dp).clip(Palette.shape).background(Palette.panel).border(1.5.dp, Palette.muted, Palette.shape).padding(18.dp)
                    .onBackKey { close(n) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Logo(n.channel.logo, n.channel.name, 64.dp)
                Column(Modifier.padding(start = 18.dp, end = 8.dp).weight(1f, fill = false)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.NotificationsActive, null, Modifier.padding(end = 6.dp).width(16.dp), tint = Palette.accent)
                        Text(
                            if (n.start > System.currentTimeMillis()) "STARTING AT ${fmt.format(Date(n.start))}" else "STARTING NOW",
                            fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Palette.accent,
                        )
                    }
                    Text(n.title, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${n.channel.number}  ·  ${n.channel.name}", fontSize = 14.sp, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = RowGap) {
                        NovaButton("Watch now", { close(n); onWatch(n) }, Modifier.focusRequester(first), icon = Icons.Filled.PlayArrow, primary = true)
                        NovaButton("Dismiss", { close(n) })
                    }
                }
            }
        }
    }
}

/** Plays a reminder's channel, within the full channel list so ▲ ▼ zap on from it. */
fun reminderRequest(r: Reminder): com.novabox.tv.data.PlayRequest.Live {
    val all = AppGraph.channels
    val i = all.indexOfFirst { it.id == r.channel.id }
    return if (i >= 0) com.novabox.tv.data.PlayRequest.Live(all, i) else com.novabox.tv.data.PlayRequest.Live(listOf(r.channel), 0)
}
