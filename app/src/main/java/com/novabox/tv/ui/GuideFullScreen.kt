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
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.layout.wrapContentWidth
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

private val SIDE = 220.dp
private val SIDE_GAP = 24.dp

/** One entry in the guide's category list. */
private data class GuideCategory(val id: String?, val title: String)

/**
 * The full-screen TV guide (opened from Live TV → TV guide). Left: round buttons and the
 * categories; right: the guide. All of it works with the arrows, OK and Back:
 * ▶ from the side goes into the guide, ◀ at the guide's left edge comes back. Back from the guide
 * returns to the channel still playing, if there is one, then goes to the categories; Back there
 * goes to the top of the list, then closes the guide (2.7.1).
 */
@Composable
fun GuideFullScreen(
    vm: AppViewModel, onPlay: (PlayRequest) -> Unit,
    /** Shown under the tab bar as the Live TV tab (2.0.2): no focus, no Back; moving into it opens the full guide. */
    preview: Boolean = false,
) {
    val favs by AppGraph.favorites.channels.collectAsState()
    val recent by AppGraph.recent.channels.collectAsState()
    val layouts by AppGraph.categories.layouts.collectAsState()
    val categories = remember(vm.genres, vm.channels, favs, recent, layouts) {
        buildList {
            add(GuideCategory(null, "All channels"))
            if (favs.any { f -> vm.channels.any { it.id == f.id } }) add(GuideCategory(AppViewModel.FAVS, "Favourites"))
            if (recent.any { r -> vm.channels.any { it.id == r.id } }) add(GuideCategory(AppViewModel.RECENT, "Recent"))
            AppGraph.categories.get(com.novabox.tv.data.CategorySection.LIVE).visible(vm.genres).filter { g -> vm.channels.any { it.genreId == g.id } }.forEach { add(GuideCategory(it.id, it.title)) }
        }
    }
    if (categories.none { it.id == vm.guideGenre }) vm.guideGenre = null
    val list = remember(vm.guideGenre, vm.channels, favs, recent, layouts) { vm.channelsFor(vm.guideGenre) }
    val entry = remember { FocusRequester() }
    val selectedFr = remember { FocusRequester() }
    val backFr = remember { FocusRequester() }
    val jump = remember { GuideJump() }
    var inGuide by remember { mutableStateOf(false) }
    var inCategories by remember { mutableStateOf(false) }
    var inSide by remember { mutableStateOf(false) }
    var onLastButton by remember { mutableStateOf(false) }
    val topFr = remember { FocusRequester() }
    // Back has just taken the viewer to the channel playing: the next Back in the guide goes on to the
    // categories instead of round again. Any other key in the guide is browsing, and resets it.
    var returnedToChannel by remember { mutableStateOf(false) }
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

    fun toTop() { scope.launch {
        catState.scrollToItem(0)
        repeat(10) {
            if (runCatching { topFr.requestFocus() }.isSuccess && vm.guideGenre == categories.first().id) return@launch
            kotlinx.coroutines.delay(30)
        }
    } }
    /** Full screen again on the channel still playing, with the channel list it was opened from. */
    fun toChannel(c: com.novabox.tv.data.Channel) {
        returnedToChannel = true
        val from = (com.novabox.tv.data.PlaybackHolder.request as? PlayRequest.Live)?.takeIf { !it.direct }?.channels
        val channels = listOfNotNull(from, vm.channelsFor(null), vm.channels).firstOrNull { l -> l.any { it.id == c.id } } ?: listOf(c)
        onPlay(PlayRequest.Live(channels, channels.indexOfFirst { it.id == c.id }))
    }
    fun back() {
        val playing = LiveHandoff.watching?.first
        when {
            vm.guideQuery.isNotBlank() -> endSearch()
            inGuide && playing != null && !returnedToChannel -> toChannel(playing)
            inGuide -> { returnedToChannel = false; toCategories() }
            inCategories && vm.guideGenre != categories.first().id -> toTop()
            else -> close()
        }
    }

    // Open straight onto what's on now on the top channel.
    // The tab bar is gone while the full guide is open (its focus callback doesn't say so).
    if (!preview) androidx.compose.runtime.SideEffect { vm.tabsHaveFocus = false }
    if (!preview) LaunchedEffect(Unit) {
        val sel = categories.indexOfFirst { it.id == vm.guideGenre }.coerceAtLeast(0)
        runCatching { catState.scrollToItem(sel) }
        repeat(20) { kotlinx.coroutines.delay(100); if (runCatching { entry.requestFocus() }.isSuccess) return@LaunchedEffect }
        toCategories()
    }
    if (!preview) BackHandler { back() }

    // Back as a key too (like the category lists): Compose may otherwise spend it on moving focus.
    Row(Modifier.fillMaxSize().onBackKey { back() }.then(if (preview) Modifier.padding(top = 4.dp) else Modifier.padding(start = 40.dp, end = 40.dp, top = 26.dp, bottom = 18.dp))) {
        // ---- Side: round buttons, then the categories. Folded away while you're in the guide, which needs the
        // width for its channel names and times (2.15); ◀ and Back open it. Its inside keeps its size, so nothing in it is laid out again.
        val sideOpen = preview || inSide
        // The guide moves over as the side folds (2.16); like the tab menu, laid out once and only drawn sliding.
        val guideAt = if (sideOpen) SIDE + SIDE_GAP else 0.dp
        val edge = sliding(guideAt)
        Column(
            Modifier.width(if (sideOpen) SIDE else 0.dp).fillMaxHeight().revealTo(edge).onFocusChanged { inSide = it.hasFocus }
                .wrapContentWidth(Alignment.Start, unbounded = true).width(SIDE).onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                // Along the round buttons ▶ goes to the next one; past the last it goes to the guide like everywhere else (2.10).
                if (!inCategories && !onLastButton) return@onPreviewKeyEvent false
                runCatching { (if (vm.guideQuery.isNotBlank()) resultsFr else entry).requestFocus() }.isSuccess
            },
        ) {
            // Under the tab bar the tab already says "TV Guide".
            if (!preview) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                LodestarMark(28.dp, cutOut = Palette.bg)
                Spacer(Modifier.width(10.dp))
                Text("TV Guide", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            if (!preview) Spacer(Modifier.height(14.dp))
            // The highlighted button's name (2.13), centred under it in the gap above CATEGORIES.
            var named by remember { mutableStateOf<Pair<Int, String>?>(null) }
            fun Modifier.named(i: Int, label: String) = onFocusChanged {
                if (it.isFocused) named = i to label else if (named?.first == i) named = null
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(start = 2.dp)) {
                // No on-screen Back (2.4.2): the remote's Back closes the guide.
                RoundButton(Icons.Filled.Search, "Search what's on", Modifier.focusRequester(searchFr).focusRequester(backFr).named(0, "Search what's on")) { vm.loadNowEverywhere(); typing = true }
                RoundButton(Icons.Filled.Schedule, "Jump to now", Modifier.named(1, "Jump to now")) {
                    vm.guideQuery = ""
                    jump.to = System.currentTimeMillis(); jump.count++
                    runCatching { entry.requestFocus() }
                }
                RoundButton(Icons.Filled.Refresh, "Refresh guide", Modifier.named(2, "Refresh guide")) { vm.refreshGuide(list); vm.showToast("Updating the guide…") }
                val last = recent.firstNotNullOfOrNull { r -> vm.channels.firstOrNull { it.id == r.id } }
                RoundButton(Icons.Filled.History, "Last channel", Modifier.named(3, "Last channel")) {
                    if (last != null) vm.zapList(last.id).let { l -> onPlay(PlayRequest.Live(l, l.indexOf(last).coerceAtLeast(0))) }
                    else vm.showToast("No channel watched yet")
                }
                RoundButton(Icons.Filled.Tune, "Edit categories", Modifier.onFocusChanged { onLastButton = it.isFocused }.named(4, "Edit categories")) { vm.push(Route.EditCategories(com.novabox.tv.data.CategorySection.LIVE)) }
            }
            Box(Modifier.fillMaxWidth().height(28.dp).padding(top = 5.dp)) {
                named?.let { (i, label) ->
                    Text(label, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false, color = Palette.text,
                        modifier = Modifier.align(androidx.compose.ui.BiasAlignment(-1f + i * 0.5f, -1f)))
                }
            }
            SectionTitle("Categories", Modifier.padding(start = 4.dp))
            LazyColumn(
                state = catState,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 5.dp),
                modifier = Modifier.weight(1f).onFocusChanged { inCategories = it.hasFocus },
            ) {
                itemsIndexed(categories, key = { _, c -> c.id ?: "__all" }) { i, cat ->
                    val selected = cat.id == vm.guideGenre
                    FocusSurface(
                        onClick = { vm.guideGenre = cat.id; runCatching { entry.requestFocus() } },
                        onFocus = { vm.guideGenre = cat.id },
                        selected = selected,
                        shape = Palette.buttonShape,
                        focusedScale = 1.03f,
                        container = Color.Transparent,
                        modifier = Modifier.fillMaxWidth().then(if (selected) Modifier.focusRequester(selectedFr) else Modifier)
                            .then(if (i == 0) Modifier.focusRequester(topFr) else Modifier),
                    ) { _ ->
                        Text(
                            cat.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        )
                    }
                }
            }
        }
        if (sideOpen) Spacer(Modifier.width(SIDE_GAP))
        // ---- The guide, or what the search found.
        if (vm.guideQuery.isNotBlank()) {
            GuideSearchResults(vm, vm.guideQuery, Modifier.weight(1f).slideTo(guideAt, edge), resultsFr, onLeave = { runCatching { searchFr.requestFocus() } }, onPlay = onPlay, onEdit = { typing = true })
        } else TvGuide(
            vm, list,
            // In Recent, OK asks: watch it, or take it off the list (no need to hold OK).
            { req -> if (vm.guideGenre == AppViewModel.RECENT && req is PlayRequest.Live) recentAsk = req else onPlay(req) },
            Modifier.weight(1f).slideTo(guideAt, edge).onFocusChanged { inGuide = it.hasFocus }
                .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key != Key.Back) returnedToChannel = false; false },
            entry = entry, onLeave = { toCategories() }, jump = jump, watching = watching,
            compact = preview,
            category = if (sideOpen) null else categories.firstOrNull { it.id == vm.guideGenre }?.title,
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
            Column(Modifier.width(520.dp).background(Palette.panel, Palette.shape).padding(28.dp)) {
                Text(c.name, fontSize = 20.sp, fontWeight = FontWeight.Bold)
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
                SectionTitle("On now  ·  \u201C$query\u201D")
                Text(
                    when {
                        results.isNotEmpty() -> "${results.size} found" + if (vm.nowLoading) "  ·  still checking channels…" else ""
                        vm.nowLoading -> "Checking what's on across your channels…"
                        else -> "Nothing on now or in the next hour matches"
                    },
                    fontSize = 22.sp, fontWeight = FontWeight.Bold,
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
                    shape = Palette.shape, focusedScale = 1.01f,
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
                            Text(e.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                (if (live) "${fmt.format(java.util.Date(e.start))} – ${fmt.format(java.util.Date(e.end))}  ·  ${((e.end - now) / 60_000L).coerceAtLeast(1)} min left"
                                else "Starts ${fmt.format(java.util.Date(e.start))}"),
                                fontSize = 13.sp, color = if (f) Palette.onFocusMuted else Palette.muted, maxLines = 1,
                            )
                            if (live) Box(Modifier.padding(top = 5.dp).fillMaxWidth(0.7f).height(4.dp).background(Palette.track, RoundedCornerShape(2.dp))) {
                                Box(Modifier.fillMaxWidth(e.progress(now).coerceIn(0.03f, 1f)).height(4.dp).background(if (f) Palette.onFocus else Palette.accent, RoundedCornerShape(2.dp)))
                            }
                        }
                        Text(if (live) "LIVE" else "SOON", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (live) Palette.onLive else Palette.text,
                            modifier = Modifier.background(if (live) Palette.live else Palette.selected, Palette.buttonShape).padding(horizontal = 10.dp, vertical = 3.dp))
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

/** A round icon-only button, sized like the app's other buttons (NovaButton): 20dp icon, same focus scale. */
@Composable
fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick, shape = Palette.buttonShape, focusedScale = 1.08f,
        container = Palette.raised,
        modifier = modifier.size(40.dp),
    ) { _ ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(20.dp))
        }
    }
}
