package com.novabox.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.EpgEntry
import com.novabox.tv.data.PlayRequest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LiveScreen(vm: AppViewModel, onPlay: (PlayRequest) -> Unit) {
    // The preview's stream is let go first: many portals allow only one stream per box.
    val play: (PlayRequest) -> Unit = { r -> PreviewPlayer.stop(); onPlay(r) }
    val preview = remember { AppGraph.settings.livePreview }
    // Back from the full player leaves its channel playing here (see LiveHandoff) until another
    // channel is picked, the Live tab is left or the app goes to the background.
    val watching = LiveHandoff.watching
    androidx.compose.runtime.DisposableEffect(Unit) {
        LiveHandoff.accepting = true
        // Opening the full-screen guide hands the channel on to it rather than stopping it.
        onDispose { LiveHandoff.accepting = false; if (!vm.guideOpen) LiveHandoff.stop() }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { LiveHandoff.stop() }
    // The categories column narrows once a category is chosen and the focus moves on to the channels.
    var inCategories by remember { mutableStateOf(true) }
    // The preview plays only while the viewer is on the channels or their details, not on the tabs.
    var inChannels by remember { mutableStateOf(false) }
    val favs by AppGraph.favorites.channels.collectAsState()
    val recent by AppGraph.recent.channels.collectAsState()
    val list = remember(vm.selectedGenre, vm.channels, recent) { vm.channelsFor(vm.selectedGenre) }
    var focused by remember { mutableStateOf<Channel?>(null) }
    val listState = rememberLazyListState()
    LaunchedEffect(vm.selectedGenre) { listState.scrollToItem(0) }

    if (vm.channels.isEmpty()) {
        CenterMessage(if (vm.liveLoading) "Loading channels…" else "No live channels on this portal")
        return
    }

    Row(Modifier.fillMaxSize().onFocusChanged { if (!it.hasFocus) inChannels = false }, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        // Categories. ▶ goes into the guide's top row (it doesn't line up with the categories).
        val guideEntry = remember { androidx.compose.ui.focus.FocusRequester() }
        val guideItem = remember { androidx.compose.ui.focus.FocusRequester() }
        val entry = rememberContentEntry { vm.selectedGenre }
        val cf = rememberCategoryFocus()
        val catWidth by androidx.compose.animation.core.animateDpAsState(if (inCategories || vm.selectedGenre == AppViewModel.GUIDE) 210.dp else 128.dp, label = "categories")
        Column(Modifier.width(catWidth).fillMaxHeight().onFocusChanged { inCategories = it.hasFocus; if (it.hasFocus) inChannels = false }.onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionRight || vm.selectedGenre != AppViewModel.GUIDE) return@onPreviewKeyEvent false
            runCatching { guideEntry.requestFocus() }.isSuccess
        }) {
            SectionTitle("CATEGORIES")
            LazyColumn(Modifier.weight(1f, fill = false).categoryList(cf), state = cf.list, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp, horizontal = 4.dp)) {
                // First in the list, and the full-screen guide opens as soon as it's reached (no OK needed).
                // Closing it comes back with "All channels" chosen, so the list below stays reachable.
                item {
                    GenreItem("TV guide", null, vm.selectedGenre == AppViewModel.GUIDE, Modifier.focusRequester(guideItem).categoryItem(cf, 0, vm.selectedGenre == AppViewModel.GUIDE), onOpen = { PreviewPlayer.stop(); vm.guideOpen = true }) {
                        vm.selectedGenre = AppViewModel.GUIDE
                        if (vm.client != null) { PreviewPlayer.stop(); vm.guideOpen = true }
                    }
                }
                item {
                    GenreItem("All channels", vm.channels.size.takeIf { inCategories }, vm.selectedGenre == null, Modifier.categoryItem(cf, 1, vm.selectedGenre == null), onOpen = { entry.enter(null) }) { vm.selectedGenre = null }
                }
                val recentCount = recent.count { r -> vm.channels.any { it.id == r.id } }
                if (recentCount > 0) item {
                    GenreItem("Recent", recentCount.takeIf { inCategories }, vm.selectedGenre == AppViewModel.RECENT, Modifier.categoryItem(cf, 2, vm.selectedGenre == AppViewModel.RECENT), onOpen = { entry.enter(AppViewModel.RECENT) }) { vm.selectedGenre = AppViewModel.RECENT }
                }
                val pre = if (recentCount > 0) 3 else 2
                itemsIndexed(vm.genres, key = { _, g -> g.id }) { i, g ->
                    val count = remember(g.id, vm.channels) { vm.channels.count { it.genreId == g.id } }
                    if (count > 0) GenreItem(g.title, count.takeIf { inCategories }, vm.selectedGenre == g.id, Modifier.categoryItem(cf, pre + i, vm.selectedGenre == g.id), onOpen = { entry.enter(g.id) }) { vm.selectedGenre = g.id }
                }
            }
            // The guide has no details panel: the channel still on plays under the categories.
            if (watching != null && vm.selectedGenre == AppViewModel.GUIDE) {
                NowPlayingBox(watching.first, watching.second, Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp), compact = true)
            }
        }

        if (vm.selectedGenre == AppViewModel.GUIDE) {
            GuideTeaser(vm, Modifier.weight(1f).backToCategory(cf), guideEntry) { PreviewPlayer.stop(); vm.guideOpen = true }
            return@Row
        }

        // Channels
        Column(Modifier.weight(1f).fillMaxHeight().onFocusChanged { if (it.hasFocus) inChannels = true }.backToCategory(cf)) {
            SectionTitle(if (vm.selectedGenre == AppViewModel.RECENT) "RECENTLY WATCHED · ${list.size}" else "CHANNELS · ${list.size}")
            LazyColumn(
                modifier = Modifier.contentEntry(entry),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp, horizontal = 4.dp),
            ) {
                itemsIndexed(list, key = { _, c -> c.id }) { index, c ->
                    val isFav = favs.any { it.id == c.id }
                    val inRecent = vm.selectedGenre == AppViewModel.RECENT
                    // Favourites are added from the details panel (▶) or the player menu; the ♥ marks them here.
                    FocusSurface(
                        onClick = { play(PlayRequest.Live(list, index)) },
                        onFocus = { focused = c; vm.loadEpg(c) },
                        onLongClick = if (inRecent) ({ AppGraph.recent.remove(c.id); vm.showToast("Removed from Recent") }) else null,
                        focusedScale = 1.02f,
                        modifier = Modifier.fillMaxWidth(),
                    ) { f ->
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                c.number.toString(), modifier = Modifier.width(44.dp), fontSize = 13.sp,
                                color = if (f) Palette.onFocusMuted else Palette.muted,
                            )
                            Logo(c.logo, c.name, 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                val now = vm.epg[c.id]?.currentProgramme()
                                if (now != null) {
                                    Text(now.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = if (f) Palette.onFocusMuted else Palette.muted)
                                    // How far through it is, in the guide's colours.
                                    if (now.isLive()) Box(Modifier.padding(top = 4.dp).fillMaxWidth(0.6f).height(3.dp).background(Color(0x33FFFFFF), RoundedCornerShape(2.dp))) {
                                        Box(Modifier.fillMaxWidth(now.progress().coerceIn(0.03f, 1f)).height(3.dp).background(
                                            androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Palette.magenta, Palette.violet)), RoundedCornerShape(2.dp)))
                                    }
                                }
                            }
                            if (isFav) FavMark(true, 18.dp, tint = if (f) null else Palette.heart)
                        }
                    }
                }
            }
            if (vm.selectedGenre == AppViewModel.RECENT && list.isNotEmpty()) {
                Text("Hold OK on a channel to remove it from Recent.", fontSize = 12.sp, color = Palette.muted, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
            }
        }

        // Info / EPG panel
        Column(Modifier.width(if (preview || watching != null) 380.dp else 330.dp).fillMaxHeight().padding(top = 26.dp)) {
            val c = focused ?: list.firstOrNull()
            if (c != null) ChannelInfo(vm, c, favs.any { it.id == c.id }, preview, previewActive = inChannels && !inCategories, watching = watching,
                onRemoveRecent = if (vm.selectedGenre == AppViewModel.RECENT) ({ AppGraph.recent.remove(c.id); focused = null; vm.showToast("Removed from Recent") }) else null) {
                play(PlayRequest.Live(list, list.indexOf(c).coerceAtLeast(0)))
            }
        }
    }
}

/** Beside the "TV guide" category: what's on now on a few channels, and the button that opens the guide. */
@Composable
private fun GuideTeaser(vm: AppViewModel, modifier: Modifier, open: androidx.compose.ui.focus.FocusRequester, onOpen: () -> Unit) {
    val fmt = rememberTimeFormat()
    val sample = vm.channels.take(5)
    sample.forEach { c -> LaunchedEffect(c.id) { vm.loadGuide(c) } }
    Column(modifier.fillMaxHeight().padding(top = 26.dp)) {
        Column(
            Modifier.fillMaxWidth().background(
                androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF2B3690), Color(0xFF3B2A8C), Color(0xFF1A1F55))),
                RoundedCornerShape(24.dp),
            ).padding(28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("TV Guide", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Every channel on one time line. Set reminders on what's coming up.",
                        fontSize = 15.sp, color = Color(0xFFC9CEF5), maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.width(16.dp))
                NovaButton("Open TV guide", onOpen, Modifier.focusRequester(open), icon = Icons.Filled.PlayArrow, primary = true)
            }
            Spacer(Modifier.height(18.dp))
            sample.forEach { c ->
                val e = vm.epg[c.id]?.firstOrNull { it.isLive() }
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Logo(c.logo, c.name, 34.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(c.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(150.dp))
                    Box(Modifier.weight(1f).height(30.dp).background(Color(0x33FFFFFF), RoundedCornerShape(50))) {
                        if (e != null) Box(Modifier.fillMaxWidth(e.progress().coerceIn(0.04f, 1f)).fillMaxHeight().background(
                            androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0xFFC2418F), Color(0xFF7A4BE0))), RoundedCornerShape(50)))
                        Text(e?.let { "${it.title}  ·  until ${fmt.format(Date(it.end))}" } ?: "…", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 14.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun GenreItem(title: String, count: Int?, selected: Boolean, modifier: Modifier = Modifier, onOpen: () -> Unit = {}, onSelect: () -> Unit) {
    FocusSurface(onClick = { onSelect(); onOpen() }, onFocus = onSelect, selected = selected, focusedScale = 1.03f, shape = RoundedCornerShape(50), container = Color.Transparent, modifier = modifier.fillMaxWidth()) { f ->
        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, modifier = Modifier.weight(1f), fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold)
            if (count != null) Text(count.toString(), fontSize = 12.sp, color = if (f) Palette.onFocusMuted else Palette.muted)
        }
    }
}

@Composable
private fun ChannelInfo(vm: AppViewModel, c: Channel, isFav: Boolean, previewOn: Boolean, previewActive: Boolean, watching: Pair<Channel, androidx.media3.exoplayer.ExoPlayer>? = null, onRemoveRecent: (() -> Unit)? = null, onWatch: () -> Unit) {
    val fmt = rememberTimeFormat(showAmPm = false)
    LaunchedEffect(c.id) { vm.loadEpg(c) }
    val preview = previewOn || watching != null
    Column(
        Modifier.fillMaxWidth().background(Palette.bg2, RoundedCornerShape(22.dp)).padding(if (preview) 16.dp else 22.dp)
    ) {
        if (watching != null) {
            // The channel left playing stays on while browsing; OK on a channel switches.
            NowPlayingBox(watching.first, watching.second)
            Spacer(Modifier.height(12.dp))
        } else if (preview) {
            LivePreview(c, previewActive)
            Spacer(Modifier.height(12.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(c.logo, c.name, if (preview) 40.dp else 60.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(c.name, fontSize = if (preview) 18.sp else 22.sp, fontWeight = FontWeight.Bold, maxLines = if (preview) 1 else 2, overflow = TextOverflow.Ellipsis)
                Text("Channel ${c.number}", color = Palette.muted, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(if (preview) 12.dp else 18.dp))
        Row(horizontalArrangement = RowGap) {
            NovaButton(if (watching?.first?.id == c.id) "Full screen" else "Watch", onWatch, icon = Icons.Filled.PlayArrow, primary = true)
            NovaButton(
                if (isFav) "Remove" else "Favourite",
                { AppGraph.favorites.toggle(c) },
                icon = Icons.Filled.Favorite, tint = if (isFav) Palette.heart else null,
            )
        }
        if (onRemoveRecent != null) {
            Spacer(Modifier.height(8.dp))
            NovaButton("Remove from Recent", onRemoveRecent, icon = Icons.Filled.Close)
        }
        Spacer(Modifier.height(if (preview) 12.dp else 22.dp))
        SectionTitle("PROGRAMME GUIDE")
        val entries = vm.epg[c.id]
        when {
            entries == null -> Text("Loading guide…", color = Palette.muted, fontSize = 14.sp)
            entries.isEmpty() -> Text("No guide data for this channel", color = Palette.muted, fontSize = 14.sp)
            else -> entries.take(if (preview) 3 else 5).forEachIndexed { i, e ->
                val live = e.isLive()
                Column(Modifier.padding(vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (e.start > 0) "${fmt.format(Date(e.start))}–${fmt.format(Date(e.end))}" else "",
                            fontSize = 13.sp, color = if (live) Palette.teal else Palette.muted, modifier = Modifier.width(100.dp),
                        )
                        Text(e.title, fontSize = 15.sp, fontWeight = if (live) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (live) {
                        ProgressBar(e.progress(), Modifier.padding(top = 6.dp))
                        if (e.description.isNotBlank()) {
                            Text(e.description, fontSize = 13.sp, color = Palette.muted, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(Color(0x33FFFFFF), RoundedCornerShape(2.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).background(Palette.teal, RoundedCornerShape(2.dp)))
    }
}

fun EpgEntry.isLive(now: Long = System.currentTimeMillis()) = start in 1..now && end > now
fun EpgEntry.progress(now: Long = System.currentTimeMillis()) = if (end > start) (now - start).toFloat() / (end - start) else 0f
fun List<EpgEntry>.currentProgramme() = firstOrNull { it.isLive() } ?: firstOrNull()
