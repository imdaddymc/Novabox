package com.novabox.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.LogEntry
import com.novabox.tv.data.LogKind
import com.novabox.tv.data.LogServer
import com.novabox.tv.data.NetHealth
import com.novabox.tv.data.PlaybackLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** When videos stopped to buffer and why (2.14), newest first, and where to read it from a phone or computer. */
@Composable
fun PlaybackLogScreen() {
    val changes by PlaybackLog.changes.collectAsState()
    val all = remember(changes) { PlaybackLog.entries() }
    // The minute-by-minute readings are for the shared log; on the TV they would bury the stalls.
    val shown = remember(all) { all.filter { it.kind != LogKind.SAMPLE }.asReversed() }
    var confirm by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    if (confirm) ConfirmDialog("Clear the playback log?", { PlaybackLog.clear(); confirm = false }, { confirm = false }, yesLabel = "Clear")

    // Only while this screen is open.
    val server = remember { LogServer { PlaybackLog.export(runCatching { NetHealth.read(AppGraph.appContext) }.getOrNull()) } }
    DisposableEffect(Unit) { onDispose { server.stop() } }
    val address by produceState<String?>(null) {
        value = withContext(Dispatchers.IO) {
            NetHealth.address(AppGraph.appContext)?.let { ip -> server.start(ip)?.let { "$ip:$it" } }
        } ?: ""
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        Column(Modifier.width(310.dp)) {
            Text("Playback log", fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(PlaybackLog.summary(all).ifBlank { "Nothing played in the last 24 hours" }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(20.dp))
            if (!address.isNullOrEmpty()) {
                Text("To read or save the full log, type this into the browser of a phone or computer on the same Wi-Fi:", fontSize = 14.sp, color = Palette.muted)
                Spacer(Modifier.height(8.dp))
                Text("http://$address", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.teal)
                Spacer(Modifier.height(8.dp))
                Text("It works while this screen is open. Stream links, your MAC address and passwords are left out.", fontSize = 13.sp, color = Palette.muted)
            } else if (address != null) Text("Connect the TV to your network to read the full log on a phone or computer.", fontSize = 14.sp, color = Palette.muted)
            Spacer(Modifier.height(24.dp))
            NovaButton("Clear log", { if (all.isNotEmpty()) confirm = true }, Modifier.focusRequester(fr), icon = Icons.Filled.Delete)
        }
        if (shown.isEmpty()) Text("Play something and it will show up here.", fontSize = 15.sp, color = Palette.muted)
        else LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(6.dp)) {
            items(shown) { LogRow(it) }
        }
    }
}

@Composable
private fun LogRow(e: LogEntry) {
    val colour = when (e.kind) {
        LogKind.STALL, LogKind.CAUSE, LogKind.WIFI -> Palette.gold
        LogKind.ERROR -> Palette.danger
        LogKind.READY, LogKind.RESUME, LogKind.END -> Palette.teal
        else -> Palette.accent
    }
    // Rows take focus so the remote can scroll through them; OK does nothing.
    FocusSurface({}, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), focusedScale = 1.01f, container = Palette.bg2) { focused ->
        Column(Modifier.padding(horizontal = 16.dp, vertical = 9.dp)) {
            Text("${SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(Date(e.at))}  ·  ${e.kind.label}", fontSize = 13.sp, fontWeight = FontWeight.Bold,
                color = if (focused) Palette.onFocusMuted else colour)
            Text(e.text, fontSize = 14.sp, lineHeight = 18.sp)
        }
    }
}
