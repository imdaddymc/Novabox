package com.novabox.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.tv.material3.Icon
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.EpisodeInfo
import com.novabox.tv.data.EpisodeText
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import com.novabox.tv.data.Season
import com.novabox.tv.data.WatchEntry

@Composable
fun VodScreen(vm: AppViewModel, kind: VodKind, onPlay: (PlayRequest) -> Unit) {
    LaunchedEffect(kind) { vm.ensureCategories(kind) }
    val layouts by AppGraph.categories.layouts.collectAsState()
    val all = vm.categories[kind].orEmpty()
    val cats = remember(all, layouts, vm.activeProfile?.id) { vm.visibleCategories(kind) }
    // The category being looked at was hidden: go to one that shows.
    LaunchedEffect(cats) { if (all.isNotEmpty()) vm.selectDefaultCategory(kind) }
    val cat = vm.selectedCategory[kind]
    val saved by AppGraph.watchlist.items.collectAsState()
    val favs by AppGraph.favorites.vod.collectAsState()
    val watch by AppGraph.watch.entries.collectAsState()
    val following by AppGraph.nextUp.known.collectAsState()
    val resume = remember(watch, following, kind) { continueFor(watch.values, kind, following) }
    // Saved newest first; A–Z when picked above the watchlist (2.1).
    var watchAz by remember { mutableStateOf(AppGraph.settings.watchlistSortAz) }
    var watchLetter by remember(kind) { mutableStateOf<Char?>(null) }
    val watchlist = remember(saved, kind, watchAz) { saved.filter { it.kind == kind }.let { l -> if (watchAz) l.sortedBy { sortKey(it.name) } else l } }
    val entry = rememberContentEntry { vm.selectedCategory[kind] }
    val cf = remember(kind) { vm.categoryFocus.getOrPut(kind) { CategoryFocus() } }
    // Series → New episodes (2.3): followed shows with episodes that appeared, until they're watched.
    // Per profile: switching profiles shows that profile's list (2.3.1).
    LaunchedEffect(kind, vm.activeProfile?.id) { AppGraph.profiles.activeId?.let { AppGraph.episodes.load(it) } }
    val freshAll by AppGraph.episodes.fresh.collectAsState()
    val fresh = remember(freshAll, watch, kind) { if (kind != VodKind.SERIES) emptyList() else newEpisodeShows(freshAll, watch) }
    val showContinue = resume.isNotEmpty() || cat == CONTINUE
    val showWatchlist = watchlist.isNotEmpty() || cat == WATCHLIST
    val showNew = kind == VodKind.SERIES && (fresh.isNotEmpty() || cat == NEW_EPISODES)
    // Search in this section only (2.8) is the first row; everything else follows it.
    val j = if (all.isNotEmpty()) 1 else 0
    var typing by remember(kind) { mutableStateOf(false) }
    // Set when a search is submitted: focus goes to its first result once there is one.
    var toResults by remember(kind) { mutableStateOf(false) }
    LaunchedEffect(cat) { if (cat != AppViewModel.SEARCH) toResults = false }
    if (typing) TextInputDialog(
        if (kind == VodKind.MOVIE) "Search in Movies" else "Search in Series", vm.sectionText[kind].orEmpty(),
        onValue = { vm.searchSection(kind, it) },
        onDismiss = { typing = false; vm.searchSection(kind, vm.sectionText[kind].orEmpty(), now = true); toResults = vm.sectionQuery[kind].orEmpty().isNotEmpty() },
    )
    val newAt = j + (if (showContinue) 1 else 0) + (if (showWatchlist) 1 else 0)
    val addedAt = newAt + (if (showNew) 1 else 0)
    val pre = addedAt + 1
    // Where the selected category sits in the list, known even while it's scrolled off screen, so
    // Back and ◀ can always scroll back to it (2.1: they could land on another category and switch to it).
    cf.selectedIndex = when (cat) {
        AppViewModel.SEARCH -> 0
        CONTINUE -> j
        WATCHLIST -> j + if (showContinue) 1 else 0
        NEW_EPISODES -> newAt
        AppViewModel.ADDED -> addedAt
        null -> -1
        else -> cats.indexOfFirst { it.id == cat }.let { if (it >= 0) pre + it else -1 }
    }

    // Back anywhere off the category list (posters, or focus lost after a details page or the player)
    // lands on the selected category; Back from there goes on to the tab bar (2.0.3).
    var onCategories by remember { mutableStateOf(false) }
    val backScope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.activity.compose.BackHandler(enabled = !onCategories && !vm.tabsHaveFocus && all.isNotEmpty()) {
        backScope.launch { cf.focusSelected() }
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.width(210.dp).fillMaxHeight().onFocusChanged { onCategories = it.hasFocus }.enterCategories(cf)) {
            Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // The button's name takes the title's place while it is highlighted: there's no room under it (2.13.1).
                var editing by remember { mutableStateOf(false) }
                if (editing) Text("Edit categories", Modifier.weight(1f).padding(top = 10.dp, bottom = 10.dp, end = 10.dp),
                    fontSize = 13.sp, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                else SectionTitle("Categories", Modifier.weight(1f).padding(top = 10.dp))
                // ▲ from the top of the list.
                if (all.isNotEmpty()) RoundButton(Icons.Filled.Tune, "Edit categories", Modifier.padding(end = 4.dp).onFocusChanged { editing = it.isFocused }) {
                    vm.push(Route.EditCategories(com.novabox.tv.data.CategorySection.of(kind)))
                }
            }
            if (all.isEmpty()) Text("Loading…", color = Palette.muted)
            // focusRestorer: ◀ from the posters returns to the selected category, not whichever
            // one sits beside the poster (that changed the category and made the screen jump).
            LazyColumn(Modifier.categoryList(cf), state = cf.list, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
                if (all.isNotEmpty()) item(key = AppViewModel.SEARCH) {
                    FocusSurface(
                        onClick = { vm.selectedCategory[kind] = AppViewModel.SEARCH; typing = true },
                        onFocus = { vm.selectedCategory[kind] = AppViewModel.SEARCH },
                        selected = cat == AppViewModel.SEARCH, focusedScale = 1.03f, shape = Palette.buttonShape, container = Color.Transparent, modifier = Modifier.fillMaxWidth().categoryItem(cf, 0, cat == AppViewModel.SEARCH),
                    ) { _ ->
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (kind == VodKind.MOVIE) "Search movies" else "Search series", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (showContinue) item(key = CONTINUE) {
                    FocusSurface(
                        onClick = { vm.selectedCategory[kind] = CONTINUE; entry.enter(CONTINUE) },
                        onFocus = { vm.selectedCategory[kind] = CONTINUE },
                        selected = cat == CONTINUE, focusedScale = 1.03f, shape = Palette.buttonShape, container = Color.Transparent, modifier = Modifier.fillMaxWidth().categoryItem(cf, j, cat == CONTINUE),
                    ) { f ->
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Continue watching", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Text("${resume.size}", fontSize = 12.sp, color = if (f) Palette.onFocusMuted else Palette.accent)
                        }
                    }
                }
                if (showWatchlist) item(key = WATCHLIST) {
                    FocusSurface(
                        onClick = { vm.selectedCategory[kind] = WATCHLIST; entry.enter(WATCHLIST) },
                        onFocus = { vm.selectedCategory[kind] = WATCHLIST },
                        selected = cat == WATCHLIST, focusedScale = 1.03f, shape = Palette.buttonShape, container = Color.Transparent, modifier = Modifier.fillMaxWidth().categoryItem(cf, j + if (showContinue) 1 else 0, cat == WATCHLIST),
                    ) { f ->
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Watchlist", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Text("${watchlist.size}", fontSize = 12.sp, color = if (f) Palette.onFocusMuted else Palette.accent)
                        }
                    }
                }
                if (showNew) item(key = NEW_EPISODES) {
                    FocusSurface(
                        onClick = { vm.selectedCategory[kind] = NEW_EPISODES; entry.enter(NEW_EPISODES) },
                        onFocus = { vm.selectedCategory[kind] = NEW_EPISODES },
                        selected = cat == NEW_EPISODES, focusedScale = 1.03f, shape = Palette.buttonShape, container = Color.Transparent, modifier = Modifier.fillMaxWidth().categoryItem(cf, newAt, cat == NEW_EPISODES),
                    ) { f ->
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("New episodes", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            if (fresh.isNotEmpty()) Box(Modifier.background(if (f) Palette.bg else Palette.heart, Palette.buttonShape).padding(horizontal = 8.dp, vertical = 2.dp)) {
                                Text("${fresh.sumOf { it.second }}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (f) Palette.text else if (Palette.scheme.dark) Color(0xFF1A0A0D) else Color.White)
                            }
                        }
                    }
                }
                // The newest titles on the whole portal.
                if (all.isNotEmpty()) item(key = AppViewModel.ADDED) {
                    FocusSurface(
                        onClick = { vm.selectedCategory[kind] = AppViewModel.ADDED; entry.enter(AppViewModel.ADDED) },
                        onFocus = { vm.selectedCategory[kind] = AppViewModel.ADDED },
                        selected = cat == AppViewModel.ADDED, focusedScale = 1.03f, shape = Palette.buttonShape, container = Color.Transparent, modifier = Modifier.fillMaxWidth().categoryItem(cf, addedAt, cat == AppViewModel.ADDED),
                    ) { _ ->
                        Text("Recently added", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp), fontWeight = FontWeight.SemiBold)
                    }
                }
                itemsIndexed(cats, key = { _, g -> g.id }) { i, g ->
                    FocusSurface(
                        onClick = { vm.selectedCategory[kind] = g.id; entry.enter(g.id) },
                        onFocus = { vm.selectedCategory[kind] = g.id },
                        selected = g.id == cat, focusedScale = 1.03f, shape = Palette.buttonShape, container = Color.Transparent, modifier = Modifier.fillMaxWidth().categoryItem(cf, pre + i, g.id == cat),
                    ) { _ ->
                        Text(g.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp))
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().contentEntry(entry).backToCategory(cf)) {
            if (cat == CONTINUE) ContinueGrid(vm, kind, resume, { e -> openContinue(vm, e, onPlay) }) { e -> AppGraph.watch.dismiss(e.dismissKey); vm.showToast("Removed from Continue watching") }
            else if (cat == NEW_EPISODES) NewEpisodesGrid(vm, fresh)
            else if (cat == WATCHLIST) WatchlistGrid(vm, kind, watchlist, favs, watchAz, { watchAz = it; AppGraph.settings.watchlistSortAz = it }, watchLetter, { watchLetter = it })
            else if (cat == AppViewModel.SEARCH) VodGrid(vm, kind, cat, saved, favs, onType = { typing = true }, toResults = toResults, onResults = { toResults = it })
            else if (cat != null) VodGrid(vm, kind, cat, saved, favs)
        }
    }
}

/**
 * Keeps focus on the selected category whenever it comes back to a category list: ◀ from the
 * posters/channels, Back from them, or ▼ from the tab bar all land on the selected category, never
 * on whichever one happens to sit level with the poster (that switched categories: the "jumping").
 */
internal class CategoryFocus {
    val list = androidx.compose.foundation.lazy.LazyListState()
    val selected = FocusRequester()
    /** The selected row currently on screen (null when scrolled away). A token, so one row's leaving can't undo the next row's arrival. */
    var owner: Any? = null
    val attached get() = owner != null
    var selectedIndex = -1
    /** The first row, wherever the selection is. */
    val top = FocusRequester()

    /** Back further down the list: focus the first category (2.7.1). */
    suspend fun focusTop() {
        list.scrollToItem(0)
        repeat(10) {
            if (runCatching { top.requestFocus() }.isSuccess && selectedIndex == 0) return
            kotlinx.coroutines.delay(30)
        }
    }

    /** Back from the content: focus the selected category, scrolling the list to it if needed. */
    suspend fun focusSelected() {
        if (attached && runCatching { selected.requestFocus() }.isSuccess) return
        if (selectedIndex >= 0) list.scrollToItem(selectedIndex)
        repeat(10) {
            kotlinx.coroutines.delay(30)
            if (attached && runCatching { selected.requestFocus() }.isSuccess) return
        }
    }
}

@Composable internal fun rememberCategoryFocus(): CategoryFocus = remember { CategoryFocus() }

/**
 * The category list itself: entering it goes to the selected category. Back further down the list
 * goes to its top first; Back at the top is left to the page (it opens the tab menu).
 * When the selected category has scrolled off the list, focus waits while the list scrolls back to it
 * (2.0.3: it used to land on the first category showing).
 */
@Composable
internal fun Modifier.categoryList(cf: CategoryFocus): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return this.enterCategories(cf).onPreviewKeyEvent { e ->
        if (e.key != Key.Back || cf.selectedIndex <= 0) return@onPreviewKeyEvent false
        if (e.type == KeyEventType.KeyUp) scope.launch { cf.focusTop() }
        true
    }.focusGroup()
}

/** Moving into this lands on the selected category: on the list, and on the column that holds it and its buttons. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.enterCategories(cf: CategoryFocus): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return this.focusProperties {
        enter = {
            when {
                cf.attached -> cf.selected
                cf.selectedIndex >= 0 -> { scope.launch { cf.focusSelected() }; FocusRequester.Cancel }
                else -> FocusRequester.Default
            }
        }
    }.focusGroup()
}

/** On each category row; [index] is its position in the list. */
@Composable
internal fun Modifier.categoryItem(cf: CategoryFocus, index: Int, isSelected: Boolean): Modifier {
    val row = if (index == 0) this.focusRequester(cf.top) else this
    if (!isSelected) return row
    androidx.compose.runtime.SideEffect { cf.selectedIndex = index }
    androidx.compose.runtime.DisposableEffect(cf, index) {
        val me = Any(); cf.owner = me
        onDispose { if (cf.owner === me) cf.owner = null }
    }
    return row.focusRequester(cf.selected)
}

/** On the posters/channels beside a category list: Back returns to the selected category. */
@Composable
internal fun Modifier.backToCategory(cf: CategoryFocus): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return this.onBackKey { scope.launch { cf.focusSelected() } }
}

/**
 * The poster you were last on, per list (2.1): ▶ from the categories, OK on the category again, or
 * Back from a details page all land on it, scrolling back to it if the grid has moved, never on
 * whichever poster happens to sit beside the category.
 */
internal class GridSpot {
    val req = FocusRequester()
    var owner: Any? = null
    val attached get() = owner != null
    suspend fun focus(grid: androidx.compose.foundation.lazy.grid.LazyGridState, index: Int) {
        if (attached && runCatching { req.requestFocus() }.isSuccess) return
        if (index >= 0) grid.scrollToItem(index)
        repeat(15) {
            kotlinx.coroutines.delay(40)
            if (attached && runCatching { req.requestFocus() }.isSuccess) return
        }
    }
}

/** On the grid: entering it goes to the last poster you were on ([index]). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.gridSpot(spot: GridSpot, grid: androidx.compose.foundation.lazy.grid.LazyGridState, index: () -> Int): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return this.focusProperties {
        enter = {
            // Nothing remembered yet: the first poster, not whichever sits level with the category.
            val i = index().coerceAtLeast(0)
            when {
                spot.attached -> spot.req
                else -> { scope.launch { spot.focus(grid, i) }; FocusRequester.Cancel }
            }
        }
    }.focusGroup()
}

/** On the poster at the remembered spot. */
@Composable
internal fun Modifier.spotItem(spot: GridSpot, isSpot: Boolean): Modifier {
    if (!isSpot) return this
    androidx.compose.runtime.DisposableEffect(spot) {
        val me = Any(); spot.owner = me
        onDispose { if (spot.owner === me) spot.owner = null }
    }
    return this.focusRequester(spot.req)
}

/**
 * OK on a category opens it: focus moves into its posters/channels as soon as there is one to land on
 * (it may still be loading). Gives up after a few seconds, or as soon as another category is picked.
 */
internal class ContentEntry {
    val requester = FocusRequester()
    var hasFocus = false
    var tick by mutableIntStateOf(0)
    var key: Any? = null
    fun enter(forKey: Any?) { key = forKey; tick++ }
}

@Composable
internal fun rememberContentEntry(currentKey: () -> Any?): ContentEntry {
    val e = remember { ContentEntry() }
    LaunchedEffect(e.tick) {
        if (e.tick == 0) return@LaunchedEffect
        repeat(80) {
            if (e.hasFocus || currentKey() != e.key) return@LaunchedEffect
            if (runCatching { e.requester.requestFocus() }.isSuccess && e.hasFocus) return@LaunchedEffect
            kotlinx.coroutines.delay(50)
        }
    }
    return e
}

internal fun Modifier.contentEntry(e: ContentEntry): Modifier =
    this.focusRequester(e.requester).onFocusChanged { e.hasFocus = it.hasFocus }.focusGroup()

/** How long you have to stay on a title before its stream is looked up. */
private const val LOOK_AHEAD_MS = 600L
private const val CONTINUE = "__continue"
internal const val NEW_EPISODES = "__new_episodes"

/** Shows from [fresh] with how many of their new episodes are still unwatched; fully watched ones drop off. */
internal fun newEpisodeShows(fresh: List<com.novabox.tv.data.EpisodeTracker.FreshShow>, watch: Map<String, WatchEntry>): List<Pair<VodItem, Int>> =
    fresh.map { f -> f.show to f.episodes.count { e -> watch["e:${f.show.id}:$e"]?.watched != true } }.filter { it.second > 0 }

private val newEpisodesPlace = WatchlistPlace()
private val continuePlaces = mutableMapOf<VodKind, WatchlistPlace>()

@Composable
private fun NewEpisodesGrid(vm: AppViewModel, shows: List<Pair<VodItem, Int>>) {
    val place = newEpisodesPlace
    val spot = remember { GridSpot() }
    LaunchedEffect(Unit) {
        if (vm.restoreFocus) { vm.restoreFocus = false; spot.focus(place.grid, place.lastOpened.coerceIn(0, (shows.size - 1).coerceAtLeast(0))) }
    }
    if (shows.isEmpty()) { CenterMessage("No new episodes. Shows on your watchlist or favourites appear here when new episodes arrive."); return }
    val grid = place.grid
    var at by place::lastOpened
    var removing by remember { mutableStateOf(false) }
    Column {
        shows[at.coerceIn(0, shows.lastIndex)].first.let { PosterInfo(it.name, vodFacts(it), it.description) }
        Row(Modifier.padding(start = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RemoveModeButton(removing, { removing = !removing })
            Spacer(Modifier.width(16.dp))
            Text(if (removing) "OK on a show takes it off this list." else "A show leaves this list once you've watched its new episodes.", fontSize = 13.sp, color = Palette.muted)
        }
        LazyVerticalGrid(
            modifier = Modifier.gridSpot(spot, grid) { at.coerceIn(0, shows.lastIndex) },
            state = grid,
            columns = GridCells.Fixed(5),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(8.dp),
        ) {
            itemsIndexed(shows, key = { _, p -> p.first.id }) { index, (show, n) ->
                PosterCard(
                    title = show.name, poster = show.poster,
                    subtitle = if (n == 1) "1 new episode" else "$n new episodes",
                    onClick = {
                        if (removing) AppGraph.profiles.activeId?.let { AppGraph.episodes.dismissFresh(it, show) }
                        else vm.openDetails(show)
                    },
                    removing = removing,
                    onFocus = { at = index },
                    modifier = Modifier.spotItem(spot, index == at.coerceIn(0, shows.lastIndex)),
                )
            }
        }
    }
}
private const val WATCHLIST = "__watchlist"

/** False when Back from a details page lands on an empty watchlist, so the tab bar takes focus instead. */
internal fun gridCanRestore(vm: AppViewModel, kind: VodKind): Boolean = when (vm.selectedCategory[kind]) {
    WATCHLIST -> AppGraph.watchlist.items.value.any { it.kind == kind }
    // 2.3.1: a list emptied on the details page (the last title removed or watched) has nothing to
    // land on, so focus goes to the tab bar instead of nowhere.
    CONTINUE -> continueFor(AppGraph.watch.entries.value.values, kind, AppGraph.nextUp.known.value).isNotEmpty()
    NEW_EPISODES -> newEpisodeShows(AppGraph.episodes.fresh.value, AppGraph.watch.entries.value).isNotEmpty()
    AppViewModel.SEARCH -> vm.sectionList(kind).items.isNotEmpty()
    else -> true
}

/** Scroll position and the poster last opened, per tab, so Back from a details page lands on it again. */
private class WatchlistPlace { val grid = androidx.compose.foundation.lazy.grid.LazyGridState(); var lastOpened by mutableStateOf(-1) }
private val watchlistPlaces = mutableMapOf<VodKind, WatchlistPlace>()

@Composable
private fun WatchlistGrid(vm: AppViewModel, kind: VodKind, items: List<VodItem>, favs: List<VodItem>, az: Boolean = false, onSort: (Boolean) -> Unit = {}, letter: Char? = null, onLetter: (Char?) -> Unit = {}) {
    val place = watchlistPlaces.getOrPut(kind) { WatchlistPlace() }
    val spot = remember(place) { GridSpot() }
    LaunchedEffect(kind) {
        if (vm.restoreFocus) {
            vm.restoreFocus = false
            val i = place.lastOpened.coerceAtMost(items.lastIndex)
            if (i >= 0) spot.focus(place.grid, i)
        }
    }
    // After hold-OK removes a title, focus moves to the one that took its place instead of jumping to the tab bar.
    var refocus by remember { mutableStateOf(false) }
    LaunchedEffect(items.size) {
        val n = if (letter == null) items.size else items.count { letterOf(it.name) == letter }
        if (refocus && n > 0) spot.focus(place.grid, place.lastOpened.coerceAtMost(n - 1))
        refocus = false
    }
    if (items.isEmpty()) {
        CenterMessage("Your watchlist is empty. Open any ${if (kind == VodKind.MOVIE) "film" else "series"} and choose Add to watchlist.")
        return
    }
    val watch by AppGraph.watch.entries.collectAsState()
    var removing by remember(kind) { mutableStateOf(false) }
    // Sort and "starts with" on the same bar as every other category (2.6).
    val shown = remember(items, letter) { applyView(items, VodView(letter = letter)) }
    val gridReq = remember { FocusRequester() }
    Column(Modifier.enterPosters(gridReq) { shown.isNotEmpty() }) {
        shown.getOrNull(place.lastOpened.coerceIn(0, shown.lastIndex.coerceAtLeast(0)))?.let { PosterInfo(it.name, vodFacts(it), it.description) }
        CategoryFilterBar(
            az = az, onSort = onSort, letter = letter, onLetter = onLetter,
            letters = items.map { letterOf(it.name) }.distinct().sorted(),
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
        ) {
            Spacer(Modifier.width(12.dp))
            RemoveModeButton(removing, { removing = !removing })
            Spacer(Modifier.width(16.dp))
            Text(if (removing) "OK on a title removes it" else "", fontSize = 13.sp, color = Palette.muted, maxLines = 1)
        }
        if (shown.isEmpty()) { CenterMessage("Nothing on your watchlist starting with $letter"); return@Column }
        LazyVerticalGrid(
            modifier = Modifier.focusRequester(gridReq).gridSpot(spot, place.grid) { place.lastOpened.coerceAtMost(shown.lastIndex) },
            columns = GridCells.Fixed(5),
            state = place.grid,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(8.dp),
        ) {
            itemsIndexed(shown, key = { _, it -> "${it.kind}-${it.id}" }) { index, item ->
                val film = if (kind == VodKind.MOVIE) watch[WatchEntry.filmKey(item)] else null
                PosterCard(
                    title = item.name,
                    poster = item.poster,
                    subtitle = when {
                        film?.watched == true -> "✓ Watched"
                        film?.inProgress == true -> timeLeft(film)
                        else -> listOf(item.year, item.rating.takeIf { it.isNotBlank() && it.toDoubleOrNull() != 0.0 }?.let { "★ $it" }).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
                    },
                    onClick = {
                        place.lastOpened = index
                        if (removing) { refocus = true; AppGraph.watchlist.remove(item); vm.showToast("Removed from your watchlist") }
                        else vm.openDetails(item)
                    },
                    removing = removing,
                    onFocus = { place.lastOpened = index },
                    favorite = favs.any { it.id == item.id && it.kind == item.kind },
                    progress = film?.takeIf { it.inProgress }?.fraction,
                    modifier = Modifier.spotItem(spot, index == place.lastOpened.coerceAtMost(shown.lastIndex).coerceAtLeast(0)),
                    onLongClick = { place.lastOpened = index; refocus = true; AppGraph.watchlist.remove(item); vm.showToast("Removed from your watchlist") },
                )
            }
        }
    }
}

/**
 * OK on a Continue watching card. An episode plays with its show's page opened underneath (2.6.5):
 * Back from the player lands there on the episode watched last, and Back again returns to this list.
 * Films play as before; episodes saved by Lodestar Web carry no play command, so they open the page.
 */
internal fun openContinue(vm: AppViewModel, e: WatchEntry, onPlay: (PlayRequest) -> Unit) {
    val item = e.item
    when {
        e.cmd.isBlank() && item != null -> vm.openDetails(item)
        item != null && e.key.startsWith("e:") -> { vm.openDetails(item, focusLastEpisode = true); onPlay(e.toRequest()) }
        else -> onPlay(e.toRequest())
    }
}

/** The season (index into [seasons]) and episode of [item] watched most recently, if it's still listed. */
internal fun lastEpisodeSpot(entries: Collection<WatchEntry>, item: VodItem, seasons: List<Season>): Pair<Int, Int>? {
    val prefix = "e:${item.id}:"
    val last = entries.filter { it.key.startsWith(prefix) && it.episode != null }.maxByOrNull { it.updatedAt } ?: return null
    val si = seasons.indexOfFirst { it.id == last.key.removePrefix(prefix).substringBeforeLast(':') }
    if (si < 0 || last.episode !in seasons[si].episodes) return null
    return si to last.episode!!
}

/** Films and series to offer in "Continue watching": one card per series, newest first. */
internal fun continueFor(entries: Collection<WatchEntry>, kind: VodKind, known: Map<String, com.novabox.tv.data.NextUp.Follow> = emptyMap()): List<WatchEntry> =
    com.novabox.tv.data.NextUp.cards(entries, known).filter { it.item?.kind == kind }

fun WatchEntry.toRequest(startAtMs: Long? = null): PlayRequest.Vod {
    // A portal episode keeps autoplaying into the next one when resumed.
    return PlayRequest.Vod(title, cmd, episode, subtitle, direct, key = key, poster = poster, item = item, startAtMs = startAtMs, next = episodeNext(item, key, episode))
}

/** What follows a portal episode saved under [key] ("e:item:season:episode"); null for anything else. */
internal fun episodeNext(item: VodItem?, key: String, episode: Int?): (suspend (String) -> PlayRequest.Vod?)? =
    if (item == null || episode == null || !key.startsWith("e:")) null
    else portalNext(item, key.removePrefix("e:${item.id}:").substringBeforeLast(':'), episode)

/** Seasons already fetched this session, so the next-episode lookup doesn't ask the portal again. */
private val seasonCache = java.util.concurrent.ConcurrentHashMap<String, List<Season>>()

/** Finds the episode after [ep] of [seasonId] (or the next season's first) once the current one nears its end. */
fun portalNext(item: VodItem, seasonId: String, ep: Int): suspend (String) -> PlayRequest.Vod? = { _ ->
    val seasons = seasonCache[cacheKey(item)] ?: AppGraph.client?.seasons(item)?.also { if (it.isNotEmpty()) seasonCache[cacheKey(item)] = it }.orEmpty()
    val si = seasons.indexOfFirst { it.id == seasonId }
    val s = seasons.getOrNull(si)
    val ei = s?.episodes?.indexOf(ep) ?: -1
    when {
        s == null -> null
        ei >= 0 && ei + 1 < s.episodes.size -> episodeRequest(item, s, s.episodes[ei + 1])
        else -> seasons.getOrNull(si + 1)?.let { n -> n.episodes.firstOrNull()?.let { episodeRequest(item, n, it) } }
    }?.also { n -> runCatching { AppGraph.client?.prepare(n.cmd) } }
}

/** Remembers seasons shown on a details page for [portalNext]. */
fun rememberSeasons(item: VodItem, seasons: List<Season>) { if (seasons.isNotEmpty()) seasonCache[cacheKey(item)] = seasons }

/** Ids are only unique within one portal, so the cache is keyed by the connection too. */
private fun cacheKey(item: VodItem) = "${System.identityHashCode(AppGraph.client)}:${item.id}"

fun filmRequest(item: VodItem, startAtMs: Long? = null) =
    PlayRequest.Vod(item.name, item.cmd, null, key = WatchEntry.filmKey(item), poster = item.poster, item = item, startAtMs = startAtMs)

fun episodeRequest(item: VodItem, season: Season, ep: Int, startAtMs: Long? = null) =
    PlayRequest.Vod(item.name, season.cmdFor(ep), ep, "${season.name} · Episode $ep", key = WatchEntry.episodeKey(item, season, ep), poster = item.poster, item = item, startAtMs = startAtMs,
        next = portalNext(item, season.id, ep))

/**
 * Where a season's episode row starts: a little before the most recently watched episode, or at the
 * newest episode of a very long season (daily shows) that hasn't been watched yet.
 */
internal fun episodeStartIndex(episodes: List<Int>, entry: (Int) -> WatchEntry?): Int {
    val recent = episodes.withIndex().mapNotNull { (i, ep) -> entry(ep)?.let { i to it.updatedAt } }.maxByOrNull { it.second }?.first
    return when {
        recent != null -> (recent - 1).coerceAtLeast(0)
        episodes.size > 100 -> (episodes.size - 4).coerceAtLeast(0)
        else -> 0
    }
}

/**
 * An episode's length for its button: the portal's own figure, else the length measured when it
 * was played, else the show's usual episode length (marked "~"). Null when nothing is known.
 */
fun episodeLength(portalMinutes: Int?, watched: WatchEntry?, showDuration: String = ""): String? {
    val min = portalMinutes ?: watched?.durationMs?.takeIf { it > 0 }?.let { ((it + 30_000) / 60_000).toInt().coerceAtLeast(1) }
    if (min != null) return formatMinutes(min)
    return showDuration.takeIf { it.isNotBlank() }?.let { "~$it" }
}

/** "2026-12-03 18:22:05" → "Added 3 Dec" (or "Added today"); null if the portal gave no date. */
internal fun addedLabel(added: String, now: Long = System.currentTimeMillis()): String? {
    val d = runCatching { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(added.take(10)) }.getOrNull() ?: return null
    val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
    return when (day.format(d)) {
        day.format(java.util.Date(now)) -> "Added today"
        day.format(java.util.Date(now - 86_400_000L)) -> "Added yesterday"
        else -> "Added " + java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(d)
    }
}

internal fun formatMinutes(min: Int) = if (min >= 60) "${min / 60} h ${min % 60} min".replace(" 0 min", "") else "$min min"

/** "12 min left", "1 h 5 min left". */
internal fun timeLeft(e: WatchEntry): String {
    val min = ((e.durationMs - e.positionMs).coerceAtLeast(0) / 60_000).toInt()
    return when {
        e.durationMs <= 0 -> "Started"
        min < 1 -> "Almost done"
        min < 60 -> "$min min left"
        else -> "${min / 60} h ${min % 60} min left"
    }
}

@Composable
private fun ContinueGrid(vm: AppViewModel, kind: VodKind, entries: List<WatchEntry>, onOpen: (WatchEntry) -> Unit, onRemove: (WatchEntry) -> Unit) {
    var removedAt by remember { mutableIntStateOf(-1) }
    val refocus = remember { FocusRequester() }
    LaunchedEffect(entries.size) {
        if (removedAt >= 0 && entries.isNotEmpty()) { kotlinx.coroutines.delay(60); runCatching { refocus.requestFocus() } }
    }
    if (entries.isEmpty()) { CenterMessage("Nothing to continue. Films and episodes you stop part-way show up here, and the next episode of shows you're watching."); return }
    // Like the other grids: coming back in (or back from a details page) lands on the title you were on.
    val place = continuePlaces.getOrPut(kind) { WatchlistPlace() }
    val grid = place.grid
    val spot = remember { GridSpot() }
    var at by place::lastOpened
    LaunchedEffect(kind) { if (vm.restoreFocus) { vm.restoreFocus = false; spot.focus(grid, at.coerceIn(0, entries.lastIndex)) } }
    Column {
    var removing by remember { mutableStateOf(false) }
    entries[at.coerceIn(0, entries.lastIndex)].let { e ->
        PosterInfo(e.title, (if (e.isNext) listOf("Next: ${e.subtitle}") else listOf(e.subtitle, timeLeft(e))) + e.item?.let { listOf(it.year) }.orEmpty(), e.item?.description.orEmpty())
    }
    Row(Modifier.padding(start = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RemoveModeButton(removing, { removing = !removing })
        Spacer(Modifier.width(16.dp))
        Text(if (removing) "OK on a title takes it off this list." else "", fontSize = 13.sp, color = Palette.muted)
    }
    LazyVerticalGrid(
        modifier = Modifier.gridSpot(spot, grid) { at.coerceIn(0, entries.lastIndex) },
        state = grid,
        columns = GridCells.Fixed(5),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(8.dp),
    ) {
        itemsIndexed(entries, key = { _, e -> e.key }) { index, e ->
            PosterCard(
                title = e.title,
                poster = e.poster,
                subtitle = if (e.isNext) "Next: ${shortEp(e.subtitle)}" else if (e.episode != null) "${e.subtitle.replace(" · Episode ", " · E")} · ${timeLeft(e)}" else timeLeft(e),
                // Episodes saved by Lodestar Web carry no play command: open the show's page instead.
                onClick = { if (removing) { removedAt = index; onRemove(e) } else onOpen(e) },
                removing = removing,
                progress = if (e.isNext) null else e.fraction,
                onLongClick = { removedAt = index; onRemove(e) },
                onFocus = { at = index },
                modifier = (if (removedAt >= 0 && index == removedAt.coerceAtMost(entries.lastIndex)) Modifier.focusRequester(refocus) else Modifier)
                    .spotItem(spot, index == at.coerceIn(0, entries.lastIndex)),
            )
        }
    }
    }
}

/** Titles in [view]'s order, only those under its letter: for lists held here (Recently added, Watchlist). */
internal fun applyView(items: List<VodItem>, view: VodView): List<VodItem> =
    items.let { l -> if (view.az) l.sortedBy { sortKey(it.name) } else l }
        .let { l -> view.letter?.let { c -> l.filter { letterOf(it.name) == c } } ?: l }

/**
 * Entering the posters' column (OK on the category, ▶) goes to the posters, not the filter bar above
 * them; with no posters showing, to the bar.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun Modifier.enterPosters(grid: FocusRequester, otherwise: () -> FocusRequester = { FocusRequester.Default }, hasPosters: () -> Boolean): Modifier =
    this.focusProperties { enter = { if (hasPosters()) grid else otherwise() } }.focusGroup()

/** The details of the poster you're on, read here so moving along the posters redraws only this. */
@Composable
private fun FocusedTitle(list: VodList) {
    list.items.getOrNull(list.lastOpened.coerceIn(0, list.items.lastIndex.coerceAtLeast(0)))?.let { PosterInfo(it.name, vodFacts(it), it.description) }
}

@Composable
private fun VodGrid(
    vm: AppViewModel, kind: VodKind, cat: String, saved: List<VodItem>, favs: List<VodItem>,
    /** The section's search (2.8): opens the keyboard; [toResults] asks for focus on the first result. */
    onType: () -> Unit = {}, toResults: Boolean = false, onResults: (Boolean) -> Unit = {},
) {
    val searching = cat == AppViewModel.SEARCH
    val query = if (searching) vm.sectionQuery[kind].orEmpty() else ""
    // Portal categories are asked for in the order and letter picked on the bar above them (2.6).
    // Recently added has no bar: the newest titles are the point of it.
    val filtered = cat != AppViewModel.ADDED && !searching
    val view = if (filtered) vm.viewOf(kind, cat) else VodView()
    val list = remember(kind, cat, view, query) { if (searching) vm.sectionList(kind) else vm.list(kind, cat, view) }
    val more = { if (searching) vm.loadSearch(kind, query) else vm.loadMore(kind, cat, view) }
    val searchBox = remember { FocusRequester() }
    val shown = list.items
    val state = list.gridState
    val spot = remember(list) { GridSpot() }
    val gridReq = remember { FocusRequester() }
    LaunchedEffect(kind, cat, view) {
        if (vm.restoreFocus) {
            vm.restoreFocus = false
            if (list.lastOpened >= 0) spot.focus(state, list.lastOpened.coerceAtMost(shown.lastIndex))
        }
        if (!searching) vm.openList(kind, cat, view)
    }
    if (searching) LaunchedEffect(toResults, list, list.loading, shown.isEmpty()) {
        if (!toResults || list.loading) return@LaunchedEffect
        // The keyboard's window has to be gone before anything here can take focus.
        repeat(20) {
            kotlinx.coroutines.delay(60)
            if (runCatching { (if (shown.isEmpty()) searchBox else gridReq).requestFocus() }.isSuccess) { onResults(false); return@LaunchedEffect }
        }
        onResults(false)
    }
    // The portal's posters took the place of the saved ones under the remote (2.16): stay on the same title.
    LaunchedEffect(list, list.moved) { if (list.moved > 0 && shown.isNotEmpty()) spot.focus(state, list.lastOpened.coerceIn(0, shown.lastIndex)) }
    // "Couldn't load": the button stays put while it tries, then hands focus to the first new title.
    val retryReq = remember { FocusRequester() }
    var retryFrom by remember(list) { mutableIntStateOf(-1) }
    fun tryAgain() { retryFrom = shown.size; vm.retry(kind, cat, view) }
    LaunchedEffect(list, retryFrom, shown.size, list.loading) {
        if (retryFrom < 0 || list.loading) return@LaunchedEffect
        val from = retryFrom
        retryFrom = -1
        if (shown.size > from) { list.lastOpened = from; androidx.compose.runtime.withFrameNanos { }; spot.focus(state, from) }
    }
    Column(Modifier.enterPosters(gridReq, { if (list.error != null) retryReq else FocusRequester.Default }) { shown.isNotEmpty() }) {
        if (searching) Row(Modifier.padding(start = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            FocusSurface(onClick = onType, modifier = Modifier.weight(1f).focusRequester(searchBox), shape = Palette.buttonShape, focusedScale = 1.02f) { f ->
                Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Search, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        query.ifEmpty { if (kind == VodKind.MOVIE) "Search in Movies" else "Search in Series" }, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (query.isEmpty() && !f) Palette.muted else Color.Unspecified,
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            VoiceSearchButton(vm, if (kind == VodKind.MOVIE) "Say a film" else "Say a show") { vm.searchSection(kind, it, now = true); onResults(true) }
            Spacer(Modifier.width(8.dp))
        }
        // While a search is being typed its results come and go; the details wait for the first of them.
        if (shown.isNotEmpty()) FocusedTitle(list)
        if (filtered) CategoryFilterBar(
            az = view.az, onSort = { vm.setView(kind, cat, view.copy(az = it)) },
            letter = view.letter, onLetter = { vm.setView(kind, cat, view.copy(letter = it)) },
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
        )
        if (shown.isEmpty() && list.error != null) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Couldn't load this: ${list.error}", color = Palette.muted, fontSize = 16.sp)
                Spacer(Modifier.height(16.dp))
                NovaButton(if (list.loading) "Trying…" else "Try again", { tryAgain() }, Modifier.focusRequester(retryReq), icon = Icons.Filled.Refresh, primary = true)
            }
            return@Column
        }
        if (shown.isEmpty()) {
            CenterMessage(
                when {
                    searching && query.isEmpty() -> if (kind == VodKind.MOVIE) "Press OK to search only the movies" else "Press OK to search only the series"
                    list.loading -> if (searching) "Searching…" else "Loading…"
                    // Not asked for yet: you may only be passing.
                    !searching && list.page == 0 && list.hasMore -> "Loading…"
                    searching -> if (kind == VodKind.MOVIE) "No movies found for “$query”" else "No series found for “$query”"
                    view.letter != null -> "No titles starting with ${view.letter} here"
                    else -> "Nothing in this category"
                }
            )
            return@Column
        }
        LazyVerticalGrid(
            modifier = Modifier.onFocusChanged { list.focused = it.hasFocus }.focusRequester(gridReq).gridSpot(spot, state) { list.lastOpened.coerceAtMost(shown.lastIndex) },
            columns = GridCells.Fixed(5),
            state = state,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(8.dp),
        ) {
            itemsIndexed(shown, key = { i, it -> "${it.id}-$i" }) { index, item ->
                if (index >= shown.size - 12) LaunchedEffect(shown.size, list.page) { more() }
                PosterCard(
                    title = item.name,
                    poster = item.poster,
                    subtitle = (if (cat == AppViewModel.ADDED) addedLabel(item.added) else null)
                        ?: listOf(item.year, item.rating.takeIf { it.isNotBlank() && it.toDoubleOrNull() != 0.0 }?.let { "★ $it" }).filterNotNull().filter { it.isNotBlank() }.joinToString(" · "),
                    onClick = { list.lastOpened = index; vm.openDetails(item) },
                    onFocus = { list.lastOpened = index },
                    onWatchlist = saved.any { it.id == item.id && it.kind == item.kind },
                    favorite = favs.any { it.id == item.id && it.kind == item.kind },
                    modifier = Modifier.spotItem(spot, index == list.lastOpened.coerceAtMost(shown.lastIndex).coerceAtLeast(0)),
                )
            }
            if (list.error != null) item(key = "retry", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    NovaButton(if (list.loading) "Trying…" else "Try again", { tryAgain() }, icon = Icons.Filled.Refresh)
                    Spacer(Modifier.width(16.dp))
                    Text("Couldn't load more: ${list.error}", color = Palette.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
fun DetailsScreen(vm: AppViewModel, item: VodItem, onPlay: (PlayRequest) -> Unit) {
    val saved by AppGraph.watchlist.items.collectAsState()
    val onList = saved.any { it.id == item.id && it.kind == item.kind }
    val favs by AppGraph.favorites.vod.collectAsState()
    val isFav = favs.any { it.id == item.id && it.kind == item.kind }
    val watch by AppGraph.watch.entries.collectAsState()
    val following by AppGraph.nextUp.known.collectAsState()
    val film = if (item.kind == VodKind.MOVIE) watch[WatchEntry.filmKey(item)] else null
    val next = if (item.kind == VodKind.SERIES) remember(watch, vm.seasons) { nextEpisode(watch.values, item, vm.seasons) ?: firstEpisode(watch.values, item, vm.seasons) } else null
    LaunchedEffect(vm.seasons) { rememberSeasons(item, vm.seasons) }
    val playFocus = remember { FocusRequester() }
    val pageList = androidx.compose.foundation.lazy.rememberLazyListState()
    // Looked up while you read (2.16), so Play has less to wait for: a film's better copies, the next episode's file.
    LaunchedEffect(item.id, next?.first?.cmd) {
        val client = AppGraph.client ?: return@LaunchedEffect
        kotlinx.coroutines.delay(LOOK_AHEAD_MS)
        val query = com.novabox.tv.data.Variants.queryFor(item)
        runCatching { if (query != null) client.filmsNamed(query) else next?.first?.cmd?.let { client.prepare(it) } }
    }
    // Season order (2.6.3): newest first or from season 1, remembered for every show.
    var latestFirst by remember { mutableStateOf(AppGraph.settings.seasonsLatestFirst) }
    // The season picked, by its id: saved seasons can be joined by a new one while the page is open (2.16).
    var pickedId by remember(item.id) { mutableStateOf<String?>(null) }
    // Index into vm.seasons (always oldest first); -1 until picked = the first season shown.
    val pickedSeason = vm.seasons.indexOfFirst { it.id == pickedId }
    val seasonIdx = if (pickedSeason in vm.seasons.indices) pickedSeason else if (latestFirst) vm.seasons.lastIndex.coerceAtLeast(0) else 0
    // The buttons sit in a lazy list that may not be laid out on the first frame: try again for a few frames.
    LaunchedEffect(Unit) {
        repeat(10) {
            if (runCatching { playFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
        }
    }
    // The episodes arrive a moment after the page opens: focus then moves from the watchlist button to
    // Play, unless you have already moved (2.13).
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(next != null) {
        if (next == null || touched || vm.episodeFocus == item.id) return@LaunchedEffect
        repeat(10) {
            androidx.compose.runtime.withFrameNanos { }
            if (touched) return@LaunchedEffect
            if (runCatching { playFocus.requestFocus() }.isSuccess) {
                // A TV scrolls whatever takes focus towards the middle, which cut off the title.
                repeat(3) { androidx.compose.runtime.withFrameNanos { } }
                if (!touched) runCatching { pageList.scrollToItem(0) }
                return@LaunchedEffect
            }
        }
    }
    // Opened from Continue watching (2.6.5): each time the app comes back from the player, land on the
    // episode watched last (it may have autoplayed on), in its season, wherever the season order puts it.
    val targetFocus = remember { FocusRequester() }
    var targetEp by remember(item.id) { mutableStateOf<Int?>(null) }
    var resumes by remember { mutableIntStateOf(0) }
    // Bumped when the season is picked from outside the row (back from the player), to scroll it into view.
    var revealSeason by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev -> if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumes++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val currentWatch by androidx.compose.runtime.rememberUpdatedState(watch)
    LaunchedEffect(resumes, vm.seasons.isNotEmpty(), vm.episodeFocus) {
        if (vm.episodeFocus != item.id || vm.seasons.isEmpty() || resumes == 0) return@LaunchedEffect
        val (si, ep) = lastEpisodeSpot(currentWatch.values, item, vm.seasons) ?: return@LaunchedEffect
        pickedId = vm.seasons[si].id
        targetEp = ep
        revealSeason++
        androidx.compose.runtime.withFrameNanos { }
        // The episode row is the page's last item but the spacer.
        runCatching { pageList.scrollToItem((pageList.layoutInfo.totalItemsCount - 2).coerceAtLeast(0)) }
        repeat(20) {
            androidx.compose.runtime.withFrameNanos { }
            if (runCatching { targetFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    // A corner card closed: back to the first button.
    val refocusSeen = remember { vm.refocus }
    LaunchedEffect(vm.refocus) { if (vm.refocus != refocusSeen) runCatching { playFocus.requestFocus() } }
    // Episode titles and plots the portal leaves out, looked up online by show name (cached for a week).
    var online by remember(item.id) { mutableStateOf<Map<String, EpisodeText>>(emptyMap()) }
    LaunchedEffect(item.id) { if (item.kind == VodKind.SERIES) online = runCatching { EpisodeInfo.online(item) }.getOrDefault(emptyMap()) }

    Box(Modifier.fillMaxSize().onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) touched = true; false }) {
        val series = item.kind == VodKind.SERIES
        val pageScope = rememberCoroutineScope()
        val toTop = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
        // The title and buttons on top, then the seasons and episodes across the whole page (2.15). It scrolls only
        // as far as it has to, and back on the buttons the title is always in view.
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowEdgeMargin()) {
        LazyColumn(Modifier.fillMaxSize(), state = pageList, contentPadding = PaddingValues(start = 56.dp, end = 56.dp, top = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                Row(
                    Modifier.fillMaxWidth().onFocusChanged {
                        // Stopped when the focus moves straight on (back from the player to an episode), or it would scroll that out of view.
                        toTop[0]?.cancel()
                        if (it.hasFocus) toTop[0] = pageScope.launch {
                            androidx.compose.runtime.withFrameNanos { }
                            // With very large text the top may not fit together with its buttons: then the buttons win.
                            val info = pageList.layoutInfo
                            val top = info.visibleItemsInfo.firstOrNull { i -> i.index == 0 }
                            if (top == null || top.size <= info.viewportEndOffset) pageList.animateScrollToItem(0)
                        }
                    },
                    horizontalArrangement = Arrangement.spacedBy(if (series) 28.dp else 40.dp),
                ) {
                Box(Modifier.width(if (series) 150.dp else 270.dp).clip(Palette.posterShape).background(Palette.raised).aspectPoster(), contentAlignment = Alignment.Center) {
                    Text(item.name.take(1), fontSize = 64.sp, color = Palette.muted, fontWeight = FontWeight.Bold)
                    if (item.poster.isNotBlank()) AsyncImage(item.poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (series) 9.dp else 14.dp)) {
                    // Kept short so the title, info and buttons always fit on screen together.
                    Text(item.name, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, maxLines = if (series) 1 else 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(item.year, item.rating.takeIf { it.isNotBlank() && it.toDoubleOrNull() != 0.0 }?.let { "IMDb $it" } ?: "", item.duration,
                            item.genres.let { g -> if (g.length > 40) g.take(38).substringBeforeLast(',') + "…" else g })
                            .filter { it.isNotBlank() }.forEach { Chip(it) }
                        if (film?.watched == true) Chip("✓ Watched")
                    }
                    if (item.description.isNotBlank()) Text(item.description, fontSize = 15.sp, lineHeight = 21.sp, color = Palette.text.copy(alpha = 0.88f), maxLines = if (series) 3 else 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 640.dp))
                    if (item.director.isNotBlank() || item.actors.isNotBlank())
                    Column {
                        if (item.director.isNotBlank()) Text("Director: ${item.director}", fontSize = 14.sp, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (item.actors.isNotBlank()) Text("Cast: ${item.actors}", fontSize = 14.sp, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // Scrolls sideways when Resume + Start over + watchlist + favourite + Back don't fit.
                    Row(horizontalArrangement = RowGap, modifier = Modifier.offset(x = (-14).dp).horizontalScroll(androidx.compose.foundation.rememberScrollState())
                        // Room on the right for the name under the last icon.
                        .padding(start = 14.dp, end = 60.dp, top = 6.dp, bottom = 6.dp)) {
                        if (item.kind == VodKind.MOVIE) {
                            if (film?.inProgress == true) {
                                NovaButton("Resume · ${timeLeft(film)}", { onPlay(filmRequest(item)) }, Modifier.focusRequester(playFocus), icon = Icons.Filled.PlayArrow, primary = true)
                                NovaButton("Start over", { onPlay(filmRequest(item, startAtMs = 0)) })
                            } else {
                                NovaButton("Play", { onPlay(filmRequest(item)) }, Modifier.focusRequester(playFocus), icon = Icons.Filled.PlayArrow, primary = true)
                            }
                        }
                        if (next != null) {
                            NovaButton(next.second, { onPlay(next.first) }, Modifier.focusRequester(playFocus), icon = Icons.Filled.PlayArrow, primary = true)
                        }
                        // Watchlist and favourite are round icon-only buttons (2.4.1, Hussain's ask): filled = on the list.
                        NovaButton(
                            "",
                            {
                                val added = AppGraph.watchlist.toggle(item)
                                vm.showToast(if (added) "Added to your watchlist" else "Removed from your watchlist")
                            },
                            if (item.kind == VodKind.SERIES && next == null) Modifier.focusRequester(playFocus) else Modifier,
                            icon = if (onList) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, tint = if (onList) Palette.accent else null,
                            description = if (onList) "On watchlist" else "Add to watchlist",
                            name = if (onList) "Remove from watchlist" else "Add to watchlist",
                            nameAt = if (item.kind == VodKind.SERIES && next == null) 0f else 0.5f,
                        )
                        NovaButton(
                            "",
                            {
                                val added = AppGraph.favorites.toggle(item)
                                vm.showToast(if (added) "Added to favourites" else "Removed from favourites")
                            },
                            icon = if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, tint = if (isFav) Palette.heart else null,
                            description = if (isFav) "Favourite" else "Add to favourites",
                            name = if (isFav) "Remove from favourites" else "Add to favourites",
                        )
                        // Off "Continue watching" without holding OK (2.0.2).
                        val partway = remember(watch, following) { continueFor(watch.values, item.kind, following).firstOrNull { it.item?.id == item.id } }
                        if (partway != null) NovaButton("Remove from Continue watching", {
                            AppGraph.watch.dismiss(partway.dismissKey); vm.showToast("Removed from Continue watching")
                        }, icon = Icons.Filled.Close)
                    }
                    if (series && (vm.seasonsLoading || vm.seasons.isEmpty()))
                        when {
                            vm.seasonsLoading -> Text("Loading episodes…", color = Palette.muted)
                            vm.seasons.isEmpty() && vm.seasonsFailed -> Row(verticalAlignment = Alignment.CenterVertically) {
                                NovaButton("Try again", { runCatching { playFocus.requestFocus() }; touched = false; vm.loadSeasons(item) }, icon = Icons.Filled.Refresh)
                                Spacer(Modifier.width(16.dp))
                                Text("The episodes couldn't be loaded.", color = Palette.muted)
                            }
                            vm.seasons.isEmpty() -> Text("No episodes found", color = Palette.muted)
                        }
                }
                }
                }
                if (series) {
                    if (vm.seasons.size > 1) item {
                        Column {
                            SectionTitle("Seasons")
                            val seasonRow = androidx.compose.foundation.lazy.rememberLazyListState()
                            val order = remember(vm.seasons, latestFirst) { vm.seasons.indices.toList().let { if (latestFirst) it.reversed() else it } }
                            val scope = androidx.compose.runtime.rememberCoroutineScope()
                            // ▼ from the buttons lands on the season shown, not on the order button (◀ reaches it).
                            val selectedPill = remember { FocusRequester() }
                            val selectedKey = vm.seasons.getOrNull(seasonIdx)?.id
                            // A season picked from outside the row (back from the player) is scrolled into view. Only
                            // then, and once the row is laid out: scrolling on every open pushed the season order
                            // button off screen (nothing counts as visible before the first layout).
                            LaunchedEffect(revealSeason) {
                                if (revealSeason == 0) return@LaunchedEffect
                                androidx.compose.runtime.snapshotFlow { seasonRow.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
                                if (selectedKey != null && seasonRow.layoutInfo.visibleItemsInfo.none { it.key == selectedKey }) {
                                    runCatching { seasonRow.scrollToItem(order.indexOf(seasonIdx) + 1) }
                                }
                            }
                            LazyRow(state = seasonRow, modifier = Modifier.focusProperties {
                                enter = { if (seasonRow.layoutInfo.visibleItemsInfo.any { it.key == selectedKey }) selectedPill else FocusRequester.Default }
                            }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                                item(key = "order") {
                                    SeasonOrderButton(latestFirst) {
                                        latestFirst = !latestFirst
                                        AppGraph.settings.seasonsLatestFirst = latestFirst
                                        pickedId = null
                                        scope.launch { seasonRow.scrollToItem(0) }
                                    }
                                }
                                items(order, key = { vm.seasons[it].id }) { i ->
                                    val s = vm.seasons[i]
                                    // How much of the season is watched (2.3): "8/16", or ✓ when all of it is.
                                    val seen = s.episodes.count { ep -> watch[WatchEntry.episodeKey(item, s, ep)]?.watched == true }
                                    FocusSurface(onClick = { pickedId = s.id }, onFocus = { pickedId = s.id }, selected = i == seasonIdx,
                                        modifier = if (i == seasonIdx) Modifier.focusRequester(selectedPill) else Modifier, shape = Palette.buttonShape) { f ->
                                        Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(s.name, fontSize = 15.sp)
                                            if (seen > 0 && s.episodes.isNotEmpty()) Text(
                                                if (seen >= s.episodes.size) "  ✓" else "  $seen/${s.episodes.size}",
                                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (f) Palette.onFocusMuted else Palette.accent,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    vm.seasons.getOrNull(seasonIdx)?.let { season ->
                        item {
                            Column {
                                SectionTitle("Episodes")
                                // Long seasons open where you left off, or at the newest episode for long daily
                                // shows, instead of making you scroll from episode 1.
                                val jumpEp = targetEp?.takeIf { it in season.episodes }
                                val startIdx = remember(item.id, season.id, jumpEp) {
                                    jumpEp?.let { (season.episodes.indexOf(it) - 1).coerceAtLeast(0) }
                                        ?: episodeStartIndex(season.episodes) { ep -> watch[WatchEntry.episodeKey(item, season, ep)] }
                                }
                                val epState = remember(item.id, season.id, jumpEp) { androidx.compose.foundation.lazy.LazyListState(firstVisibleItemIndex = startIdx) }
                                var shownEp by remember(item.id, season.id, jumpEp) { mutableStateOf(jumpEp ?: season.episodes.getOrNull(startIdx)) }
                                // Moving onto an episode scrolls the page so its description underneath is in view.
                                val aboutView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                                var epMoves by remember { mutableIntStateOf(0) }
                                LaunchedEffect(epMoves) { if (epMoves > 0) runCatching { aboutView.bringIntoView() } }
                                // Pictures (2.9) once any episode of the season has one; until then, or without any, just numbers.
                                val withPictures = remember(season, vm.seasons.size, online) {
                                    season.episodes.any { episodePictures(season, it, vm.seasons.size, online).isNotEmpty() }
                                }
                                // The cards grow when the pictures arrive: keep the episode you're on in view.
                                var rowFocused by remember { mutableStateOf(false) }
                                LaunchedEffect(withPictures) {
                                    if (!withPictures || !rowFocused) return@LaunchedEffect
                                    androidx.compose.runtime.withFrameNanos { }
                                    val i = season.episodes.indexOf(shownEp)
                                    val info = epState.layoutInfo
                                    val seen = info.visibleItemsInfo.firstOrNull { it.index == i }
                                    if (i >= 0 && (seen == null || seen.offset < 0 || seen.offset + seen.size > info.viewportEndOffset)) epState.scrollToItem((i - 1).coerceAtLeast(0))
                                    runCatching { aboutView.bringIntoView() }
                                }
                                // Stopping on an episode looks its file up ahead of OK (2.16); moving along the row asks for nothing.
                                LaunchedEffect(season.id, shownEp, rowFocused) {
                                    val ep = shownEp
                                    if (!rowFocused || ep == null) return@LaunchedEffect
                                    kotlinx.coroutines.delay(LOOK_AHEAD_MS)
                                    runCatching { AppGraph.client?.prepare(season.cmdFor(ep)) }
                                }
                                // ▲ from the buttons below returns to the episode you were on.
                                val epSpot = remember(item.id, season.id) { GridSpot() }
                                // The focused card grows: stop short of the row's edges so its border isn't cut off.
                                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowEdgeMargin()) {
                                LazyRow(
                                    state = epState, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier.onFocusChanged { rowFocused = it.hasFocus }.focusProperties { enter = { if (epSpot.attached) epSpot.req else FocusRequester.Default } }.focusGroup(),
                                ) {
                                    items(season.episodes) { ep ->
                                        val w = watch[WatchEntry.episodeKey(item, season, ep)]
                                        FocusSurface(
                                            modifier = Modifier.spotItem(epSpot, ep == shownEp).then(if (ep == jumpEp) Modifier.focusRequester(targetFocus) else Modifier),
                                            onClick = { onPlay(episodeRequest(item, season, ep)) },
                                            focusedScale = 1.08f,
                                            onFocus = { shownEp = ep; epMoves++; pickedId = season.id },
                                        ) { f ->
                                            val length = episodeLength(season.episodeMinutes[ep], w, item.duration)
                                            if (withPictures) EpisodePicture(ep, episodePictures(season, ep, vm.seasons.size, online), item.name, w, length, f)
                                            else EpisodeNumber(ep, w, length, f)
                                        }
                                    }
                                }
                                }
                                shownEp?.let { ep ->
                                    EpisodeAbout(ep, episodeTextFor(season, ep, vm.seasons.size, online), Modifier.bringIntoViewRequester(aboutView))
                                    EpisodeMarks(vm, item, vm.seasons, seasonIdx, ep, watch)
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }
    }
}

/** A watched mark for one episode, as [WatchStore.mark] saves it. Only [withItem] ones carry the show (it's large). */
internal fun episodeMark(item: VodItem, season: Season, ep: Int, withItem: Boolean) = WatchEntry(
    key = WatchEntry.episodeKey(item, season, ep), title = item.name, subtitle = "${season.name} · Episode $ep",
    poster = if (withItem) item.poster else "", cmd = if (withItem) season.cmdFor(ep) else "", episode = ep, direct = false,
    positionMs = 0, durationMs = 0, updatedAt = 0, watched = true, item = if (withItem) item else null,
)

/** Flips the season order on a show's page (2.6.3): "Latest first" or "First season first". OK toggles. */
@Composable
internal fun SeasonOrderButton(latestFirst: Boolean, onToggle: () -> Unit) {
    FocusSurface(onClick = onToggle, shape = Palette.buttonShape, container = Color.Transparent, focusedScale = 1.05f) { _ ->
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.SwapVert, null, Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (latestFirst) "Latest first" else "First season first", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Every episode before [ep] of season [si], earlier seasons included, oldest first. */
internal fun earlierEpisodes(seasons: List<Season>, si: Int, ep: Int): List<Pair<Season, Int>> =
    seasons.take(si).flatMap { s -> s.episodes.map { s to it } } +
        seasons.getOrNull(si)?.let { s -> s.episodes.takeWhile { it != ep }.map { s to it } }.orEmpty()

/**
 * Under the focused episode (2.2): mark it watched or not, and mark every earlier episode watched in
 * one go. Plain buttons: ▼ from the episode row.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EpisodeMarks(vm: AppViewModel, item: VodItem, seasons: List<Season>, si: Int, ep: Int, watch: Map<String, WatchEntry>) {
    val season = seasons.getOrNull(si) ?: return
    val key = WatchEntry.episodeKey(item, season, ep)
    val watched = watch[key]?.watched == true
    val earlier = remember(seasons, si, ep) { earlierEpisodes(seasons, si, ep) }
    val unwatchedEarlier = earlier.count { (s, e) -> watch[WatchEntry.episodeKey(item, s, e)]?.watched != true }
    val first = remember { FocusRequester() }
    // The whole row, padding included, scrolls into view: the focused button grows a little and its
    // border was cut off at the bottom edge of the page.
    val rowView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    // ▼ from the episodes always lands on the first button. FlowRow: with large system text the second
    // button moves under the first instead of being cut off at the right edge.
    FlowRow(
        Modifier.padding(start = 10.dp, top = 4.dp, bottom = 12.dp).bringIntoViewRequester(rowView)
            .onFocusChanged { if (it.hasFocus) scope.launch { runCatching { rowView.bringIntoView() } } }
            .focusProperties { enter = { first } }.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NovaButton(if (watched) "Mark unwatched" else "Mark watched", {
            AppGraph.watch.mark(listOf(episodeMark(item, season, ep, withItem = true)), watched = !watched)
            vm.showToast(if (watched) "Episode $ep marked unwatched" else "Episode $ep marked watched")
        }, modifier = Modifier.focusRequester(first), icon = Icons.Filled.Check)
        // The count sits inside the label (2.5.1): a separate note beside the buttons got squeezed into a
        // one-letter-wide column on a TV with the episode text filling the row.
        if (earlier.isNotEmpty()) NovaButton(if (unwatchedEarlier > 0) "Mark $unwatchedEarlier earlier watched" else "Mark all earlier watched", {
            val marks = earlier.filter { (s, e) -> watch[WatchEntry.episodeKey(item, s, e)]?.watched != true }
                .let { l -> l.mapIndexed { i, (s, e) -> episodeMark(item, s, e, withItem = i == l.lastIndex) } }
            val keys = marks.map { it.key }.toSet()
            // Already watched further on (this episode, say): that stays the latest, so Next goes on from there.
            val later = watch.values.filter { it.key.startsWith("e:${item.id}:") && it.key !in keys }.minOfOrNull { it.updatedAt }
            AppGraph.watch.mark(marks, watched = true, olderThan = later)
            vm.showToast(if (marks.isEmpty()) "Earlier episodes were already watched" else "${marks.size} earlier episode${if (marks.size == 1) "" else "s"} marked watched")
        }, icon = Icons.Filled.DoneAll)
    }
}

/** An episode's card without a picture: its number, length and how far you got. */
@Composable
private fun EpisodeNumber(ep: Int, w: WatchEntry?, length: String?, focused: Boolean) {
    Column(Modifier.width(120.dp).padding(top = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            when { w?.watched == true -> "✓ WATCHED"; w?.inProgress == true -> "RESUME"; else -> "EP" },
            fontSize = 11.sp, fontWeight = if (w != null) FontWeight.Bold else FontWeight.Normal,
            color = if (focused) Palette.onFocusMuted else if (w?.watched == true || w?.inProgress == true) Palette.accent else Palette.muted,
        )
        Text("$ep", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        length?.let { Text(it, fontSize = 12.sp, color = if (focused) Palette.onFocusMuted else Palette.muted, maxLines = 1) }
        Spacer(Modifier.height(10.dp))
        EpisodeBar(w, focused)
    }
}

/**
 * An episode's card with a still from it (2.9), its number and length underneath. An episode without
 * a picture in a season that has them, or whose picture won't load, keeps the plain card colour.
 */
@Composable
private fun EpisodePicture(ep: Int, pictures: List<String>, show: String, w: WatchEntry?, length: String?, focused: Boolean) {
    Column(Modifier.width(160.dp)) {
        var failed by remember(pictures) { mutableIntStateOf(0) }
        val picture = pictures.getOrNull(failed)
        Box(Modifier.fillMaxWidth().height(90.dp).background(Palette.raised), contentAlignment = Alignment.Center) {
            var loaded by remember(picture) { mutableStateOf(false) }
            if (!loaded) Text("$ep", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Palette.muted)
            if (picture != null) AsyncImage(
                picture, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                onSuccess = { loaded = true }, onError = { failed++ },
            )
            val mark = when { w?.watched == true -> "✓ WATCHED"; w?.inProgress == true -> "RESUME"; else -> null }
            if (mark != null) Text(
                mark, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Palette.onLive,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Palette.live).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        EpisodeBar(w, focused)
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("EP $ep", fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
            length?.let { Text(it, fontSize = 12.sp, color = if (focused) Palette.onFocusMuted else Palette.muted, maxLines = 1) }
        }
    }
}

/** Scrolls only as far as needed to show the focused card, plus a small margin for its growth. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun rowEdgeMargin(): androidx.compose.foundation.gestures.BringIntoViewSpec {
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.toPx() }
    return remember(margin) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
                size + 2 * margin > containerSize -> offset - margin
                offset < margin -> offset - margin
                offset + size > containerSize - margin -> offset + size - containerSize + margin
                else -> 0f
            }
        }
    }
}

/** How far into the episode you got. */
@Composable
private fun EpisodeBar(w: WatchEntry?, focused: Boolean) {
    // On the highlighted card the accent can be the card's own colour.
    val colour = if (focused) Palette.onFocus else Palette.accent
    Box(Modifier.fillMaxWidth().height(4.dp)) {
        if (w?.inProgress == true) Box(Modifier.fillMaxWidth(w.fraction.coerceIn(0.03f, 1f)).height(4.dp).background(colour))
        else if (w?.watched == true) Box(Modifier.fillMaxWidth().height(4.dp).background(colour.copy(alpha = 0.45f)))
    }
}

/** Where to get an episode's picture, best first: the portal's own, then the one found online. */
internal fun episodePictures(season: Season, ep: Int, seasonCount: Int, online: Map<String, EpisodeText>): List<String> = listOfNotNull(
    season.episodeText[ep]?.image,
    EpisodeInfo.seasonNumber(season, seasonCount)?.let { online["$it:$ep"]?.image },
).filter { it.isNotBlank() }.distinct()

/** The focused episode's title and plot under the episode row. Fixed height so the page doesn't jump. */
@Composable
private fun EpisodeAbout(ep: Int, text: EpisodeText?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(0.85f).height(96.dp).padding(start = 10.dp, top = 6.dp)) {
        val title = text?.title?.takeIf { it.isNotBlank() }
        Text(if (title != null) "Episode $ep · $title" else "Episode $ep", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val plot = text?.plot?.takeIf { it.isNotBlank() }
        Text(
            plot ?: "No description for this episode",
            fontSize = 14.sp, color = if (plot != null) Palette.text.copy(alpha = 0.8f) else Palette.muted,
            maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The portal's own episode text, filled in from the online lookup where the portal has none. */
internal fun episodeTextFor(season: Season, ep: Int, seasonCount: Int, online: Map<String, EpisodeText>): EpisodeText? {
    val own = season.episodeText[ep]
    val web = EpisodeInfo.seasonNumber(season, seasonCount)?.let { online["$it:$ep"] }
    if (own == null) return web
    if (web == null) return own
    return EpisodeText(own.title.ifBlank { web.title }, own.plot.ifBlank { web.plot }, own.image.ifBlank { web.image })
}

/**
 * What the series page offers first: resume the episode stopped part-way, or play the one after
 * the last finished, with its button label. Null when nothing was watched or the series is done.
 */
internal fun nextEpisode(entries: Collection<WatchEntry>, item: VodItem, seasons: List<Season>): Pair<PlayRequest.Vod, String>? {
    val prefix = "e:${item.id}:"
    val last = entries.filter { it.key.startsWith(prefix) }.maxByOrNull { it.updatedAt } ?: return null
    val seasonId = last.key.removePrefix(prefix).substringBeforeLast(':')
    val si = seasons.indexOfFirst { it.id == seasonId }
    if (last.inProgress) {
        // Stopped part-way in Lodestar Web: no play command saved, so take it from the season.
        if (last.cmd.isBlank() && si >= 0 && last.episode != null) return episodeRequest(item, seasons[si], last.episode, last.positionMs) to "Resume ${shortEp(last.subtitle)}"
        return last.toRequest() to "Resume ${shortEp(last.subtitle)}"
    }
    if (!last.watched) return null
    if (si < 0) return null
    val s = seasons[si]
    val ei = s.episodes.indexOf(last.episode)
    val (ns, ne) = when {
        ei >= 0 && ei + 1 < s.episodes.size -> s to s.episodes[ei + 1]
        else -> seasons.getOrNull(si + 1)?.let { n -> n.episodes.firstOrNull()?.let { n to it } } ?: return null
    }
    return episodeRequest(item, ns, ne) to "Next: ${shortEp("${ns.name} · Episode $ne")}"
}

/** A show with nothing watched yet: its first episode, with the button's label (2.13). Null once any is watched. */
internal fun firstEpisode(entries: Collection<WatchEntry>, item: VodItem, seasons: List<Season>): Pair<PlayRequest.Vod, String>? {
    if (entries.any { it.key.startsWith("e:${item.id}:") && (it.watched || it.inProgress) }) return null
    // Specials (season 0) aren't where a show starts.
    val s = seasons.filter { it.episodes.isNotEmpty() }.let { l -> l.firstOrNull { EpisodeInfo.seasonNumber(it, seasons.size) != 0 } ?: l.firstOrNull() } ?: return null
    val ep = s.episodes.first()
    val n = EpisodeInfo.seasonNumber(s, seasons.size)
    return episodeRequest(item, s, ep) to if (n == null || n == 1) "Play episode $ep" else "Play ${shortEp("${s.name} · Episode $ep")}"
}

/** "Season 2 · Episode 3" → "S2 · E3" when the season name ends in a number. */
private fun shortEp(s: String): String {
    val m = Regex("""^Season (\d+) · Episode (\d+)$""").find(s) ?: return s
    return "S${m.groupValues[1]} · E${m.groupValues[2]}"
}
