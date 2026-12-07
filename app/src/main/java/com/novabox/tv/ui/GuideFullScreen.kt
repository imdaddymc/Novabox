package com.novabox.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.PlayRequest
import kotlinx.coroutines.launch

/** One entry in the guide's category list. */
private data class GuideCategory(val id: String?, val title: String)

/**
 * The full-screen TV guide (opened from Live TV → TV guide). Left: round buttons and the
 * categories; right: the guide. All of it works with the arrows, OK and Back:
 * ▶ from the side goes into the guide, ◀ at the guide's left edge comes back, Back from the
 * guide goes to the categories and Back there closes the guide.
 */
@Composable
fun GuideFullScreen(
    vm: AppViewModel, onPlay: (PlayRequest) -> Unit,
    /** Shown under the tab bar as the Live TV tab (2.0.2): no focus, no Back; moving into it opens the full guide. */
    preview: Boolean = false,
) {
    val favs by AppGraph.favorites.channels.collectAsState()
    val recent by AppGraph.recent.channels.collectAsState()
    val categories = remember(vm.genres, vm.channels, favs, recent) {
        buildList {
            add(GuideCategory(null, "All channels"))
            if (favs.any { f -> vm.channels.any { it.id == f.id } }) add(GuideCategory(AppViewModel.FAVS, "Favourites"))
            if (recent.any { r -> vm.channels.any { it.id == r.id } }) add(GuideCategory(AppViewModel.RECENT, "Recent"))
            vm.genres.filter { g -> vm.channels.any { it.genreId == g.id } }.forEach { add(GuideCategory(it.id, it.title)) }
        }
    }
    if (categories.none { it.id == vm.guideGenre }) vm.guideGenre = null
    val list = remember(vm.guideGenre, vm.channels, favs, recent) { vm.channelsFor(vm.guideGenre) }
    val entry = remember { FocusRequester() }
    val selectedFr = remember { FocusRequester() }
    val backFr = remember { FocusRequester() }
    val jump = remember { GuideJump() }
    var inGuide by remember { mutableStateOf(false) }
    // Search: shows on now (or starting soon) across all channels.
    var typing by remember { mutableStateOf(false) }
    val resultsFr = remember { FocusRequester() }
    val searchFr = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var recentAsk by remember { mutableStateOf<PlayRequest.Live?>(null) }
    val catState = rememberLazyListState()

    // The channel left playing after Back from the player keeps playing in the header while you
    // browse (as in the Live tab); OK on it goes back to full screen, another channel replaces it.
    val watching = LiveHandoff.watching
    androidx.compose.runtime.DisposableEffect(Unit) {
        LiveHandoff.accepting = true
        onDispose { LiveHandoff.accepting = false; if (vm.tab != HomeTab.LIVE) LiveHandoff.stop() }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { LiveHandoff.stop() }

    fun toCategories() = runCatching { selectedFr.requestFocus() }.isSuccess || runCatching { backFr.requestFocus() }.isSuccess
    fun close() { vm.selectedGenre = null; vm.guideQuery = ""; vm.guideOpen = false }
    fun endSearch() { vm.guideQuery = ""; runCatching { searchFr.requestFocus() } }

    // Open straight onto what's on now on the top channel.
    // The tab bar is gone while the full guide is open (its focus callback doesn't say so).
    if (!preview) androidx.compose.runtime.SideEffect { vm.tabsHaveFocus = false }
    if (!preview) LaunchedEffect(Unit) {
        val sel = categories.indexOfFirst { it.id == vm.guideGenre }.coerceAtLeast(0)
        runCatching { catState.scrollToItem(sel) }
        repeat(20) { kotlinx.coroutines.delay(100); if (runCatching { entry.requestFocus() }.isSuccess) return@LaunchedEffect }
        toCategories()
    }
    if (!preview) BackHandler { if (vm.guideQuery.isNotBlank()) endSearch() else if (inGuide) toCategories() else close() }

    // Back as a key too (like the category lists): Compose may otherwise spend it on moving focus.
    Row(Modifier.fillMaxSize().onBackKey { if (vm.guideQuery.isNotBlank()) endSearch() else if (inGuide) toCategories() else close() }.then(if (preview) Modifier.padding(top = 4.dp) else Modifier.padding(start = 40.dp, end = 40.dp, top = 26.dp, bottom = 18.dp))) {
        // ---- Side: round buttons, then the categories.
        Column(
            Modifier.width(206.dp).fillMaxHeight().onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                runCatching { (if (vm.guideQuery.isNotBlank()) resultsFr else entry).requestFocus() }.isSuccess
            },
        ) {
            // Under the tab bar the tab already says "TV Guide".
            if (!preview) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(com.novabox.tv.R.drawable.ic_lodestar_tile),
                    contentDescription = null, modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text("TV Guide", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            }
            if (!preview) Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(start = 2.dp)) {
                RoundButton(Icons.AutoMirrored.Filled.ArrowBack, "Back to Live TV", Modifier.focusRequester(backFr)) { close() }
                RoundButton(Icons.Filled.Search, "Search what's on", Modifier.focusRequester(searchFr)) { vm.loadNowEverywhere(); typing = true }
                RoundButton(Icons.Filled.Schedule, "Jump to now") {
                    vm.guideQuery = ""
                    jump.to = System.currentTimeMillis(); jump.count++
                    runCatching { entry.requestFocus() }
                }
                RoundButton(Icons.Filled.Refresh, "Refresh guide") { vm.refreshGuide(list); vm.showToast("Updating the guide…") }
                val last = recent.firstNotNullOfOrNull { r -> vm.channels.firstOrNull { it.id == r.id } }
                RoundButton(Icons.Filled.History, "Last channel") {
                    if (last != null) onPlay(PlayRequest.Live(vm.channels, vm.channels.indexOf(last).coerceAtLeast(0)))
                    else vm.showToast("No channel watched yet")
                }
            }
            Box(Modifier.padding(top = 16.dp, bottom = 10.dp).fillMaxWidth().height(1.dp).background(Color(0x336B7CFF)))
            LazyColumn(
                state = catState,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(categories, key = { _, c -> c.id ?: "__all" }) { _, cat ->
                    val selected = cat.id == vm.guideGenre
                    FocusSurface(
                        onClick = { vm.guideGenre = cat.id; runCatching { entry.requestFocus() } },
                        onFocus = { vm.guideGenre = cat.id },
                        selected = selected,
                        shape = RoundedCornerShape(50),
                        focusedScale = 1.03f,
                        container = Color.Transparent,
                        modifier = Modifier.fillMaxWidth().then(if (selected) Modifier.focusRequester(selectedFr) else Modifier),
                    ) { _ ->
                        Text(
                            cat.title.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(24.dp))
        // ---- The guide, or what the search found.
        if (vm.guideQuery.isNotBlank()) {
            GuideSearchResults(vm, vm.guideQuery, Modifier.weight(1f), resultsFr, onLeave = { runCatching { searchFr.requestFocus() } }, onPlay = onPlay, onEdit = { typing = true })
        } else TvGuide(
            vm, list,
            // In Recent, OK asks: watch it, or take it off the list (no need to hold OK).
            { req -> if (vm.guideGenre == AppViewModel.RECENT && req is PlayRequest.Live) recentAsk = req else onPlay(req) },
            Modifier.weight(1f).onFocusChanged { inGuide = it.hasFocus },
            entry = entry, onLeave = { toCategories() }, jump = jump, watching = watching,
            // Hold OK: off the Recent list there, else in or out of Favourites (the old channel list's buttons).
            onHold = { c ->
                if (vm.guideGenre == AppViewModel.RECENT) { AppGraph.recent.remove(c.id); vm.showToast("Removed from Recent") }
                else { val added = !favs.any { it.id == c.id }; AppGraph.favorites.toggle(c); vm.showToast(if (added) "${c.name} added to Favourites" else "${c.name} removed from Favourites") }
            },
        )
    }
    recentAsk?.let { req ->
        val c = req.channels[req.index]
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { fr.requestFocus() } }
        androidx.compose.ui.window.Dialog(onDismissRequest = { recentAsk = null }) {
            Column(Modifier.width(520.dp).background(Palette.bg2, RoundedCornerShape(22.dp)).padding(28.dp)) {
                Text(c.name, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text("Recently watched", fontSize = 14.sp, color = Palette.muted)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = RowGap) {
                    NovaButton("Watch", { recentAsk = null; onPlay(req) }, Modifier.focusRequester(fr), icon = Icons.Filled.PlayArrow, primary = true)
                    NovaButton("Remove from Recent", {
                        recentAsk = null; AppGraph.recent.remove(c.id); vm.showToast("Removed from Recent")
                    }, icon = Icons.Filled.Close)
                }
            }
        }
    }
    if (typing) TextInputDialog("Search what's on now: a show or a channel", vm.guideQuery, onValue = { vm.guideQuery = it }, onDismiss = {
        typing = false
        // Straight to the first result, or back to the search button.
        scope.launch { kotlinx.coroutines.delay(150); runCatching { (if (vm.guideQuery.isNotBlank()) resultsFr else searchFr).requestFocus() } }
    })
}

/** The guide's search: programmes on now (then starting within the hour) matching the text. OK tunes in. */
@Composable
private fun GuideSearchResults(
    vm: AppViewModel, query: String, modifier: Modifier, first: FocusRequester,
    onLeave: () -> Unit, onPlay: (PlayRequest) -> Unit, onEdit: () -> Unit,
) {
    val fmt = rememberTimeFormat()
    val results = vm.searchGuide(query)
    val now = System.currentTimeMillis()
    Column(modifier.fillMaxHeight()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ON NOW  ·  \u201C$query\u201D", fontSize = 13.sp, color = Color(0xFFAEB6FF), fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                Text(
                    when {
                        results.isNotEmpty() -> "${results.size} found" + if (vm.nowLoading) "  ·  still checking channels…" else ""
                        vm.nowLoading -> "Checking what's on across your channels…"
                        else -> "Nothing on now or in the next hour matches"
                    },
                    fontSize = 26.sp, fontWeight = FontWeight.ExtraBold,
                )
            }
            NovaButton("Change search", onEdit, icon = Icons.Filled.Search)
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp)) {
            itemsIndexed(results, key = { _, r -> r.first.id }) { i, (c, e) ->
                val live = e.start <= now && now < e.end
                FocusSurface(
                    onClick = { onPlay(PlayRequest.Live(results.map { it.first }, i)) },
                    shape = RoundedCornerShape(16.dp), focusedScale = 1.01f,
                    modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .onPreviewKeyEvent { k -> if (k.type == KeyEventType.KeyDown && k.key == Key.DirectionLeft) { onLeave(); true } else false },
                ) { f ->
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Logo(c.logo, c.name, 44.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.width(200.dp)) {
                            Text("${c.number}", fontSize = 12.sp, color = if (f) Palette.onFocusMuted else Palette.muted)
                            Text(c.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(e.title, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                (if (live) "${fmt.format(java.util.Date(e.start))} – ${fmt.format(java.util.Date(e.end))}  ·  ${((e.end - now) / 60_000L).coerceAtLeast(1)} min left"
                                else "Starts ${fmt.format(java.util.Date(e.start))}"),
                                fontSize = 13.sp, color = if (f) Palette.onFocusMuted else Palette.muted, maxLines = 1,
                            )
                            if (live) Box(Modifier.padding(top = 5.dp).fillMaxWidth(0.7f).height(4.dp).background(Color(0x33FFFFFF), RoundedCornerShape(2.dp))) {
                                Box(Modifier.fillMaxWidth(e.progress(now).coerceIn(0.03f, 1f)).height(4.dp).background(Brush.horizontalGradient(listOf(Palette.magenta, Palette.violet)), RoundedCornerShape(2.dp)))
                            }
                        }
                        Text(if (live) "LIVE" else "SOON", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = Color.White,
                            modifier = Modifier.background(if (live) Palette.magenta else Palette.accent, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp))
                    }
                }
            }
        }
    }
}

/**
 * The Live TV tab: the TV guide itself (the old channel list only repeated its categories).
 * Moving down from the tab bar opens it full screen, straight onto what's on now.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun LiveGuideTab(vm: AppViewModel, onPlay: (PlayRequest) -> Unit) {
    Box(
        Modifier.fillMaxSize()
            .focusProperties { enter = { if (vm.tabsHaveFocus) vm.guideOpen = true; FocusRequester.Cancel } }
            .focusGroup(),
    ) { GuideFullScreen(vm, onPlay, preview = true) }
}

/** A round icon-only button, like the guide's side buttons. */
@Composable
fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick, shape = RoundedCornerShape(50), focusedScale = 1.1f,
        container = Color(0xFF232A6A),
        modifier = modifier.size(38.dp),
    ) { f ->
        Box(Modifier.fillMaxSize().then(if (f) Modifier else Modifier.background(Brush.verticalGradient(listOf(Color(0xFF34408F), Color(0xFF222968))))), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(22.dp))
        }
    }
}
