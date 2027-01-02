package com.novabox.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.novabox.tv.data.AccountInfo
import com.novabox.tv.data.ListCache
import com.novabox.tv.data.StalkerClient
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.EpgEntry
import com.novabox.tv.data.Genre
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.Profile
import com.novabox.tv.data.Saved
import com.novabox.tv.data.Season
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface Route {
    data object Connecting : Route
    data object Home : Route
    data class Details(val item: VodItem) : Route
    data class EditProfile(val profile: Profile?, val firstRun: Boolean = false) : Route
    data class Error(val message: String) : Route
    data object NetworkCheck : Route
    /** Stalls and their likely causes (2.14). */
    data object PlaybackLog : Route
    /** Hide and reorder categories (2.10), opened on [section]. */
    data class EditCategories(val section: com.novabox.tv.data.CategorySection) : Route
}

enum class HomeTab(val label: String) { LIVE("TV Guide"), MOVIES("Movies"), SERIES("Series"), FAVORITES("Favourites"), FREE_TV("Free TV"), SEARCH("Search"), DEBRID("Debrid"), SETTINGS("Settings") }

/** Tabs Lodestar can open on (Settings → Open on). */
val START_TABS = listOf(HomeTab.LIVE, HomeTab.MOVIES, HomeTab.SERIES, HomeTab.FAVORITES, HomeTab.FREE_TV, HomeTab.SEARCH)

/** How a category's posters are shown (2.6): A–Z instead of newest first, and/or one letter only. */
data class VodView(val az: Boolean = false, val letter: Char? = null) {
    val suffix get() = (if (az) "/az" else "") + (letter?.let { "/$it" } ?: "")
}

/**
 * With a letter picked and the portal in name order, a page whose last title files after that
 * letter means there are no more to come (for portals that ignore the "starts with" filter).
 */
internal fun com.novabox.tv.data.Page<VodItem>.pastLetter(letter: Char?, az: Boolean): Boolean {
    if (letter == null || !az) return false
    return lastName?.let { letterOf(it) }?.let { l -> if (letter == '#') l != '#' else l != '#' && l > letter } ?: false
}

/** Paged list of movies or series for one category. */
class VodList {
    val gridState = androidx.compose.foundation.lazy.grid.LazyGridState()
    var lastOpened by mutableStateOf(-1)
    val items = mutableStateListOf<VodItem>()
    var page by mutableStateOf(0)
    var hasMore by mutableStateOf(true)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    /** Showing the posters saved last time (2.16), until the portal's own first page takes their place. */
    var saved by mutableStateOf(false)
    internal var looked = false
    /** The remote is on a poster; [moved] then counts the times the posters changed under it. */
    var focused = false
    var moved by mutableStateOf(0)

    /** The portal's first page: takes the place of saved posters, keeping the poster you're on. */
    fun firstPage(fresh: List<VodItem>) {
        if (!saved) { items.addAll(fresh); return }
        saved = false
        if (items.size == fresh.size && items.indices.all { items[it].id == fresh[it].id }) {
            fresh.forEachIndexed { i, v -> if (items[i] != v) items[i] = v }
            return
        }
        val on = items.getOrNull(lastOpened)?.id
        items.clear(); items.addAll(fresh)
        if (on != null) lastOpened = fresh.indexOfFirst { it.id == on }.takeIf { it >= 0 } ?: lastOpened.coerceAtMost(fresh.lastIndex)
        if (focused) moved++
    }
}

class AppViewModel : ViewModel() {
    val backStack = mutableStateListOf<Route>()
    val route: Route get() = backStack.lastOrNull() ?: Route.Connecting

    var tab by mutableStateOf(HomeTab.LIVE)
    var activeProfile by mutableStateOf<Profile?>(null)
        private set

    // Live
    var genres by mutableStateOf<List<Genre>>(emptyList())
    var channels by mutableStateOf<List<Channel>>(emptyList())
    var selectedGenre by mutableStateOf<String?>(null) // null = all
    var liveLoading by mutableStateOf(false)
    val epg = mutableStateMapOf<String, List<EpgEntry>>()
    private var epgJob: Job? = null

    // VOD / series
    val categories = mutableStateMapOf<VodKind, List<Genre>>()
    val selectedCategory = mutableStateMapOf<VodKind, String>()
    private val lists = HashMap<String, VodList>()

    // Details
    var seasons by mutableStateOf<List<Season>>(emptyList())
    var seasonsLoading by mutableStateOf(false)
    /** The show's episodes couldn't be fetched (its page then offers Try again). */
    var seasonsFailed by mutableStateOf(false)
    private var seasonsJob: Job? = null

    /** The part of Settings shown (2.13), kept while a page opened from it is up. */
    var settingsSection by mutableStateOf(SettingsSection.UPDATES)

    // Search
    var searchQuery by mutableStateOf("")
    var searchChannels by mutableStateOf<List<Channel>>(emptyList())
    var searchMovies by mutableStateOf<List<VodItem>>(emptyList())
    var searchSeries by mutableStateOf<List<VodItem>>(emptyList())
    var searching by mutableStateOf(false)
    private var searchJob: Job? = null

    var account by mutableStateOf<AccountInfo?>(null)
    var toast by mutableStateOf<String?>(null)

    private var keepAliveJob: Job? = null
    private var connectJob: Job? = null

    val client: StalkerClient? get() = AppGraph.client

    fun start() {
        startAutoUpdates()
        // A sync that brings the first profile to a TV without one connects to it.
        AppGraph.sync.onProfilesChanged = { if (activeProfile == null) AppGraph.profiles.active?.let { connect(it) } }
        if (!syncStarted) { syncStarted = true; AppGraph.sync.startPeriodic() }
        if (backStack.isNotEmpty()) return
        // Settings → Open on (2.3).
        tab = HomeTab.entries.firstOrNull { it.name == AppGraph.settings.startTab && it in START_TABS } ?: HomeTab.LIVE
        val p = AppGraph.profiles.active
        when {
            p != null -> connect(p)
            AppGraph.settings.skippedSetup -> openFreeTvOnly()
            else -> backStack.add(Route.EditProfile(null, firstRun = true))
        }
    }

    fun push(r: Route) { backStack.add(r) }

    /** Groups the channels' copies (SD/HD/4K) in the background, ready for the first zap. */
    private fun warmVariants() {
        val list = AppGraph.channels
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) { runCatching { com.novabox.tv.data.Variants.warm(list) } }
    }

    /**
     * What to reopen at start from [saved] (see LastWatched): a live channel within [list] (so ▲ ▼
     * zap as usual), a film or episode at its saved position. Null if it was another profile's.
     */
    fun resumeRequest(saved: com.novabox.tv.data.LastWatched.Saved, activeId: String?, list: List<Channel>): PlayRequest? {
        if (saved.profileId.isNotEmpty() && activeId != null && saved.profileId != activeId) return null
        return when (saved) {
            is com.novabox.tv.data.LastWatched.Saved.Live ->
                if (saved.direct) PlayRequest.Live(listOf(saved.channel), 0, direct = true)
                else list.indexOfFirst { it.id == saved.channel.id }.let { i ->
                    if (i >= 0) PlayRequest.Live(list, i) else PlayRequest.Live(listOf(saved.channel), 0)
                }
            // Through Continue watching when it's there: same position, and episodes keep autoplaying.
            is com.novabox.tv.data.LastWatched.Saved.Vod ->
                saved.request.key.takeIf { it.isNotBlank() }?.let { AppGraph.watch.get(it) }?.takeIf { !it.watched }?.toRequest()
                    // Too soon to be in Continue watching: still an episode with a next one.
                    ?: saved.request.let { r -> r.copy(next = episodeNext(r.item, r.key, r.episode)) }
        }
    }
    /** Each VOD tab's category list (scroll and selected row), kept while a details page or the player is open (2.1). */
    internal val categoryFocus = mutableMapOf<VodKind, CategoryFocus>()
    /** Set when coming back from a details page, so the grid can re-focus the poster. */
    var restoreFocus = false

    fun pop(): Boolean {
        if (backStack.size <= 1) return false
        if (backStack.last() is Route.Details) { restoreFocus = true; episodeFocus = null }
        backStack.removeAt(backStack.lastIndex)
        return true
    }

    fun connect(p: Profile) {
        AppGraph.profiles.activeId = p.id
        activeProfile = p
        AppGraph.favorites.switchProfile(p.id)
        AppGraph.watchlist.switchProfile(p.id)
        AppGraph.watch.switchProfile(p.id)
        AppGraph.nextUp.switchProfile(p.id)
        AppGraph.recent.switchProfile(p.id)
        backStack.clear()
        backStack.add(Route.Connecting)
        genres = emptyList(); channels = emptyList(); categories.clear(); lists.clear(); epg.clear(); guideAsked.clear(); guideFailed.clear(); guideError.clear(); nowLoadedAt = 0; account = null
        selectedGenre = null; selectedCategory.clear()
        connectJob?.cancel()
        keepAliveJob?.cancel()
        guideSaver?.cancel(); guideSaver = null; savedGuideAt.clear()
        episodeJob?.cancel(); nextJob?.cancel(); planJob?.cancel(); com.novabox.tv.data.Notices.clear()
        sectionJobs.values.forEach { it.cancel() }; sectionJobs.clear(); sectionText.clear(); sectionQuery.clear()
        searchJob?.cancel(); searching = false
        searchQuery = ""; searchChannels = emptyList(); searchMovies = emptyList(); searchSeries = emptyList()
        val c = StalkerClient(p)
        AppGraph.client = c
        categoriesFresh.clear()
        connectJob = viewModelScope.launch {
        // Logging in and reading the saved lists go on together, off the main thread so the splash keeps moving (2.16).
        val login = async { runCatching { c.login() } }
        savedGuide = launch { restoreGuide(c) }
        // Saved lists open the app straight away; the portal is asked for fresh ones in the background.
        val saved = withContext(Dispatchers.IO) { ListCache.load(p) }
        if (saved != null) {
            genres = saved.genres; channels = saved.channels
            AppGraph.channels = channels; AppGraph.genres = genres
            warmVariants()
            findLogos()
            if (saved.movieCategories.isNotEmpty()) { categories[VodKind.MOVIE] = saved.movieCategories; selectDefaultCategory(VodKind.MOVIE) }
            if (saved.seriesCategories.isNotEmpty()) { categories[VodKind.SERIES] = saved.seriesCategories; selectDefaultCategory(VodKind.SERIES) }
            backStack.clear()
            backStack.add(Route.Home)
        }
            try {
                login.await().getOrThrow()
                liveLoading = saved == null
                // A failed child of async would cancel this whole coroutine and crash the app, even with
                // the await wrapped, so each call catches its own errors (portals often fail one of them).
                val (g, ch) = coroutineScope {
                    val g = async { runCatching { c.liveGenres() }.getOrDefault(emptyList()) }
                    val ch = async { runCatching { c.allChannels() } }
                    g.await() to ch.await()
                }
                val fresh = ch.getOrElse { e -> if (g.isEmpty() && saved == null) throw e else null }
                // A failed refresh keeps the saved lists rather than emptying the screen.
                if (fresh != null && (fresh.isNotEmpty() || saved == null)) {
                    if (g.isNotEmpty() || saved == null) genres = g
                    if (fresh != channels) channels = fresh
                    AppGraph.channels = channels
                    warmVariants()
                    AppGraph.genres = genres
                    saveLists()
                    findLogos()
                }
                liveLoading = false
                if (saved == null) {
                    backStack.clear()
                    backStack.add(Route.Home)
                }
                startKeepAlive()
                startEpisodeChecks(c, p.id)
                startNextUp(c, p.id)
                startPlanChecks(c, p.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                liveLoading = false
                // With saved lists showing, only a refusal by the portal (MAC not accepted) leaves them;
                // a network hiccup just says so, and playing a channel tries the portal again.
                if (saved != null && e !is com.novabox.tv.data.PortalRefused) {
                    showToast("Couldn't reach the portal. Showing your saved lists.")
                } else {
                    backStack.clear()
                    backStack.add(Route.Error(e.message ?: "Connection failed"))
                }
            }
        }
    }

    private var episodeJob: kotlinx.coroutines.Job? = null

    /** Looks for new episodes of followed shows shortly after connecting, then every 3 hours. */
    private fun startEpisodeChecks(c: com.novabox.tv.data.StalkerClient, profileId: String) {
        episodeJob?.cancel()
        episodeJob = viewModelScope.launch {
            delay(20_000)
            while (isActive) {
                runCatching { com.novabox.tv.data.EpisodeTracker.checkAll(c, profileId) }
                delay(3 * 60 * 60 * 1000L)
            }
        }
    }

    private var nextJob: Job? = null

    /** Finds the episode after each finished one, for Continue watching (2.17). */
    private fun startNextUp(c: StalkerClient, profileId: String) {
        nextJob?.cancel()
        nextJob = viewModelScope.launch {
            AppGraph.nextUp.follow(c, profileId, AppGraph.watch) { com.novabox.tv.data.HomeRow.refresh(AppGraph.appContext) }
        }
    }

    private var planJob: Job? = null

    /** Asks the portal when the plan ends, shortly after connecting and then twice a day; a card warns a week ahead (2.7). */
    private fun startPlanChecks(c: StalkerClient, profileId: String) {
        planJob?.cancel()
        planJob = viewModelScope.launch {
            delay(8_000)
            while (isActive) {
                val info = runCatching { c.accountInfo() }.getOrNull()
                if (info != null) {
                    account = info
                    info.endsAt?.let { com.novabox.tv.data.PlanEnd.check(AppGraph.appContext, profileId, it) }
                }
                delay(12 * 60 * 60 * 1000L)
            }
        }
    }

    /**
     * A Continue watching card was picked on the TV's home screen (2.7): switches to its profile if
     * needed, waits for the home screen, and returns the title to play. Null when it can't be played.
     */
    suspend fun openPick(pick: com.novabox.tv.data.HomeRow.Pick): com.novabox.tv.data.WatchEntry? {
        if (pick.profileId != activeProfile?.id) {
            val p = AppGraph.profiles.profiles.value.firstOrNull { it.id == pick.profileId }
            if (p == null) { showToast("That title's portal profile isn't on this TV any more"); return null }
            connect(p)
        }
        // Whatever page was open when Lodestar was left makes way.
        while (backStack.size > 1) pop()
        withTimeoutOrNull(30_000) { androidx.compose.runtime.snapshotFlow { route }.first { it == Route.Home } } ?: return null
        val e = com.novabox.tv.data.NextUp.cards(AppGraph.watch.entries.value.values, AppGraph.nextUp.known.value).firstOrNull { it.key == pick.key } ?: AppGraph.watch.get(pick.key)
        if (e == null) showToast("That title isn't in Continue watching any more")
        return e
    }

    /** Bumped when a corner card closes, so the screen underneath takes focus back. */
    var refocus by mutableStateOf(0)

    private fun startKeepAlive() {
        keepAliveJob?.cancel()
        keepAliveJob = viewModelScope.launch {
            while (isActive) {
                delay(120_000)
                client?.keepAlive()
            }
        }
    }

    // ------------------------------------------------------------- live

    /** The channels ▲ ▼ go through when [id] is opened on its own: hidden categories left out, unless it's in one. */
    fun zapList(id: String): List<Channel> = channelsFor(null).takeIf { l -> l.any { it.id == id } } ?: channels

    fun channelsFor(genreId: String?): List<Channel> = when (genreId) {
        null, GUIDE -> AppGraph.categories.get(com.novabox.tv.data.CategorySection.LIVE).channels(channels)
        FAVS -> AppGraph.favorites.channels.value.mapNotNull { f -> channels.firstOrNull { it.id == f.id } }
        RECENT -> AppGraph.recent.channels.value.mapNotNull { r -> channels.firstOrNull { it.id == r.id } }
        else -> channels.filter { it.genreId == genreId }
    }

    /** When each channel's guide row was last asked for. */
    private val guideAsked = mutableMapOf<String, Long>()
    /** Rows from the guide saved on the TV (2.16), and when each had been asked for. */
    private val savedGuideAt = mutableMapOf<String, Long>()
    private var savedGuide: Job? = null
    private var guideSaver: Job? = null

    /** Last time's guide, so its rows are there at once; [loadGuide] still asks for the ones that are old or nearly used up. */
    private suspend fun restoreGuide(c: StalkerClient) {
        val rows = withContext(Dispatchers.IO) { Saved.guide(c.profile) }
        if (client !== c) return
        rows.forEach { (id, r) -> if (epg[id] == null) { epg[id] = r.second; savedGuideAt[id] = r.first } }
    }

    /** Saves the guide a little after rows arrive: once for a whole screen of them. */
    private fun saveGuideSoon() {
        val p = client?.profile ?: return
        if (guideSaver?.isActive == true) return
        guideSaver = viewModelScope.launch {
            delay(GUIDE_SAVE_MS)
            val rows = (savedGuideAt + guideAsked).entries.sortedByDescending { it.value }
                .mapNotNull { (id, at) -> epg[id]?.takeIf { it.isNotEmpty() }?.let { id to (at to it) } }.take(GUIDE_SAVE_MAX).toMap()
            withContext(Dispatchers.IO) { Saved.saveGuide(p, rows) }
        }
    }

    private val guideLimit = kotlinx.coroutines.sync.Semaphore(4)

    /** The full-screen TV guide is open (over the Live tab), showing [guideGenre]'s channels. */
    var guideOpen by mutableStateOf(false)
    var guideGenre by mutableStateOf<String?>(null)
    /** The tab bar has focus: only a move from there into the TV Guide tab opens the full guide. */
    var tabsHaveFocus by mutableStateOf(false)
    /** The guide's search text; blank shows the guide itself. */
    var guideQuery by mutableStateOf("")

    /** Fetches the guide again for [list]'s channels (the guide's refresh button). */
    fun refreshGuide(list: List<Channel>) {
        list.forEach { guideAsked.remove(it.id); savedGuideAt.remove(it.id) }
        list.take(60).forEach { loadGuide(it) }
    }

    /** True while the guide's search is fetching what's on across all channels. */
    var nowLoading by mutableStateOf(false)
    private var nowLoadedAt = 0L

    /**
     * For the guide's search: what's on now on every channel. One request for all channels where
     * the portal allows it, otherwise channel by channel (a few at a time). Repeated at most every 10 min.
     */
    fun loadNowEverywhere() {
        if (nowLoading || System.currentTimeMillis() - nowLoadedAt < 10 * 60_000L) return
        nowLoading = true
        viewModelScope.launch {
            val from = client
            val bulk = runCatching { from?.epgForAll(3) }.getOrNull().orEmpty()
            if (client !== from) { nowLoading = false; return@launch }
            val t = System.currentTimeMillis()
            if (bulk.isNotEmpty()) {
                bulk.forEach { (id, list) -> if (epg[id]?.any { it.start <= t && t < it.end } != true && list.isNotEmpty()) epg[id] = list }
            }
            // Channels the bulk answer left out (or all of them, if there was none).
            channels.filter { c -> epg[c.id]?.any { it.start <= t && t < it.end } != true }.take(600).forEach { loadGuide(it) }
            nowLoadedAt = t
            nowLoading = false
        }
    }

    /** Programmes on now (or starting within [soonMs]) whose title or channel matches [query]. */
    fun searchGuide(query: String, list: List<Channel> = channels, soonMs: Long = 60 * 60_000L): List<Pair<Channel, EpgEntry>> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val t = System.currentTimeMillis()
        return list.mapNotNull { c ->
            val entries = epg[c.id] ?: return@mapNotNull null
            val e = entries.firstOrNull { it.start <= t && t < it.end } ?: entries.firstOrNull { it.start in t..(t + soonMs) } ?: return@mapNotNull null
            if (e.title.contains(q, true) || c.name.contains(q, true)) c to e else null
        }.sortedWith(compareBy<Pair<Channel, EpgEntry>> { it.second.start > t }.thenBy { !it.second.title.contains(q, true) }.thenBy { it.first.number })
    }

    /** Loads a longer guide for one row of the TV guide; a few channels at a time. */
    /** Channels whose guide couldn't be fetched (shown as "No information", fetched again on Refresh or when seen again). */
    private val guideFailed = mutableSetOf<String>()
    /** Why a channel's guide couldn't be fetched (shown in the guide's header), e.g. "HTTP 404" or "no answer in 20 s". */
    val guideError = mutableStateMapOf<String, String>()

    /**
     * Fetches [c]'s guide row. A row never waits forever: each try gives up after 20 s, a failed
     * try is repeated twice (5 s, then 15 s later), and after that the row shows "No information".
     */
    fun loadGuide(c: Channel) {
        val at = System.currentTimeMillis()
        val asked = guideAsked[c.id]
        // A row holds the next dozen programmes: once they are nearly used up, more are fetched (2.13).
        if (asked != null && !guideStale(epg[c.id], asked, at)) return
        guideAsked[c.id] = at
        viewModelScope.launch {
            val from = client
            savedGuide?.join()
            if (client !== from) return@launch
            savedGuideAt.remove(c.id)?.let { t ->
                if (at - t < GUIDE_KEEP_MS && !guideStale(epg[c.id], t, at)) { guideAsked[c.id] = t; return@launch }
            }
            var list: List<EpgEntry>? = null
            var why: String? = null
            for (wait in GUIDE_RETRY_WAITS) {
                if (wait > 0) delay(wait)
                val got = guideLimit.withPermit {
                    runCatching { withTimeoutOrNull(GUIDE_TRY_MS) { client?.shortEpg(c.id, 12) } ?: throw Exception("no answer in ${GUIDE_TRY_MS / 1000} s") }
                }
                list = got.getOrNull()
                if (list != null) break
                why = got.exceptionOrNull()?.let { (it as? com.novabox.tv.data.PortalHttpException)?.let { h -> "HTTP ${h.code}" } ?: it.message ?: it.javaClass.simpleName }
            }
            if (client !== from) return@launch
            if (list != null) {
                guideFailed.remove(c.id); guideError.remove(c.id)
                epg[c.id] = list
                saveGuideSoon()
            } else {
                guideFailed.add(c.id)
                guideError[c.id] = why ?: "no answer"
                // Stop "Loading…"; keep anything already shown. Seen again or Refresh asks once more.
                if (epg[c.id] == null) epg[c.id] = emptyList()
                guideAsked.remove(c.id)
            }
        }
    }

    companion object {
        /** Live TV pseudo-categories. */
        const val GUIDE = "__guide"
        const val RECENT = "__recent"
        const val FAVS = "__favs"
        /** Films / Series: the newest titles on the portal. */
        const val ADDED = "__added"
        /** Films / Series: the search that only looks in that section (2.8). */
        const val SEARCH = "__search"
        /** How many pages of a search without a single match are skipped at a time. */
        const val SEARCH_SKIP = 10
        /** How many titles "Recently added" shows. */
        const val ADDED_MAX = 60
        /** A guide row's tries: wait before each (ms). */
        val GUIDE_RETRY_WAITS = longArrayOf(0L, 5_000L, 15_000L)
        const val GUIDE_TRY_MS = 20_000L
        /** A guide row saved this recently is shown without asking for it again. */
        const val GUIDE_KEEP_MS = 2 * 3_600_000L
        const val GUIDE_SAVE_MS = 10_000L
        const val GUIDE_SAVE_MAX = 300
        /** How long you have to stay on a category before it is fetched: passing one asks for nothing (2.16). */
        const val SETTLE_MS = 250L
        /** A show's episodes fetched this recently aren't asked for again when its page opens. */
        const val SEASONS_KEEP_MS = 10 * 60_000L

        /** Whether a guide row asked for at [asked] is due another look: it ends within 3 hours, or was empty. */
        internal fun guideStale(row: List<EpgEntry>?, asked: Long, now: Long): Boolean {
            val since = now - asked
            return when {
                row == null -> false // still on its way
                row.isEmpty() -> since > 3 * 3_600_000L
                else -> since > 30 * 60_000L && row.maxOf { it.end } < now + 3 * 3_600_000L
            }
        }
    }

    fun loadEpg(c: Channel) {
        epgJob?.cancel()
        val cached = epg[c.id]
        val now = System.currentTimeMillis()
        if (cached != null && c.id !in guideFailed && (cached.isEmpty() || cached.any { it.start <= now && now < it.end })) return
        epgJob = viewModelScope.launch {
            delay(350) // wait until focus settles while scrolling
            val from = client
            val got = runCatching { from?.shortEpg(c.id, 6) }.getOrNull()
            // Moved on to another channel meanwhile (or another profile): that isn't "no information" (2.16.2).
            ensureActive()
            if (client !== from) return@launch
            if (got != null) guideFailed.remove(c.id) else guideFailed.add(c.id)
            epg[c.id] = got ?: epg[c.id] ?: emptyList()
        }
    }

    // ------------------------------------------------------------- vod

    /** Categories loaded from the portal this session (saved ones are shown until then). */
    private val categoriesFresh = mutableSetOf<VodKind>()

    fun ensureCategories(kind: VodKind) {
        if (kind in categoriesFresh) return
        categoriesFresh += kind
        if (!categories.containsKey(kind)) categories[kind] = emptyList()
        viewModelScope.launch {
            val from = client
            val cats = runCatching { from?.vodCategories(kind) }.getOrNull() ?: emptyList()
            // Another profile was chosen meanwhile: these aren't its categories (2.16.2).
            if (client !== from) return@launch
            if (cats.isEmpty() && categories[kind].orEmpty().isNotEmpty()) { categoriesFresh -= kind; return@launch }
            if (cats != categories[kind]) categories[kind] = cats
            selectDefaultCategory(kind)
            saveLists()
        }
    }

    /** [kind]'s categories as the viewer arranged them, without the hidden ones. */
    fun visibleCategories(kind: VodKind): List<Genre> =
        AppGraph.categories.get(com.novabox.tv.data.CategorySection.of(kind)).visible(categories[kind].orEmpty())

    internal fun selectDefaultCategory(kind: VodKind) {
        val cats = visibleCategories(kind)
        val sel = selectedCategory[kind]
        // Continue watching and Watchlist ("__…") aren't portal categories: keep them selected.
        if (sel?.startsWith("__") == true) return
        if (sel == null || cats.none { it.id == sel }) {
            selectedCategory[kind] = cats.firstOrNull { it.id == "*" }?.id ?: cats.firstOrNull()?.id ?: if (categories[kind].isNullOrEmpty()) "*" else ADDED // all hidden
        }
    }

    /** Logos for channels the portal sends none for (see Logos). */
    private fun findLogos() {
        val ch = channels; val g = genres
        viewModelScope.launch { com.novabox.tv.data.Logos.prepare(ch, g) }
    }

    /** Saves the current lists for the next start (off the main thread). */
    private fun saveLists() {
        val p = activeProfile ?: return
        val l = ListCache.Lists(genres, channels, categories[VodKind.MOVIE].orEmpty(), categories[VodKind.SERIES].orEmpty(), owner = ListCache.ownerOf(p))
        if (l.channels.isEmpty()) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { ListCache.save(p.id, l) }
    }

    /**
     * A category's list as sorted and filtered by the bar above its posters (2.6): A–Z and/or only
     * titles starting with one letter. Each view is its own list, so switching back keeps your place.
     */
    fun list(kind: VodKind, cat: String, view: VodView = VodView()): VodList = lists.getOrPut("$kind/$cat" + view.suffix) { VodList() }

    /** What's typed in the Movies / Series search (2.8), and what was last asked for: typing waits half a second. */
    val sectionText = mutableStateMapOf<VodKind, String>()
    val sectionQuery = mutableStateMapOf<VodKind, String>()
    private val sectionJobs = HashMap<VodKind, Job>()

    /** Searches only [kind]'s section. [now] skips the wait for more typing. */
    fun searchSection(kind: VodKind, text: String, now: Boolean = false) {
        sectionText[kind] = text
        sectionJobs.remove(kind)?.cancel()
        val q = text.trim()
        if (q == sectionQuery[kind].orEmpty() && !(now && sectionList(kind).error != null)) return
        if (now || q.isEmpty()) { applySection(kind, q); return }
        sectionJobs[kind] = viewModelScope.launch { delay(500); applySection(kind, q) }
    }

    private fun applySection(kind: VodKind, q: String) {
        // A search that failed is asked again rather than showing the old error.
        val key = "$kind/$SEARCH/$q"
        if (lists[key]?.error != null) lists.remove(key)
        sectionQuery[kind] = q
        if (q.isNotEmpty() && sectionList(kind).items.isEmpty()) loadSearch(kind, q)
    }

    /** The results for the section's current search. Each search is its own list, so an old answer can't land in a new one. */
    fun sectionList(kind: VodKind): VodList = sectionQuery[kind].orEmpty().let { q -> lists.getOrPut("$kind/$SEARCH/$q") { VodList().apply { if (q.isEmpty()) hasMore = false } } }

    /**
     * The next page of a section's search. Shows come from the Series section and from shows a portal
     * files under Movies; films only from Movies. Pages with nothing for this section are skipped.
     */
    fun loadSearch(kind: VodKind, q: String) {
        val l = lists["$kind/$SEARCH/$q"] ?: return
        if (l.loading || !l.hasMore) return
        l.loading = true
        viewModelScope.launch {
            try {
                val c = client ?: throw Exception("not connected")
                val seen = l.items.mapTo(HashSet()) { it.id to it.name }
                var skipped = 0
                do {
                    val n = l.page + 1
                    val vod = async { runCatching { c.vodPage(VodKind.MOVIE, "*", n, q, keepShows = true) } }
                    val series = if (kind == VodKind.SERIES) async { runCatching { c.vodPage(VodKind.SERIES, "*", n, q) } } else null
                    val answers = listOfNotNull(series?.await(), vod.await())
                    // One section failing (many portals have no Series section) still leaves the other's titles.
                    if (answers.all { it.isFailure }) throw answers.last().exceptionOrNull()!!
                    val pages = answers.mapNotNull { it.getOrNull() }
                    val found = pages.flatMap { it.items }.filter { it.kind == kind && seen.add(it.id to it.name) }
                    l.items.addAll(found)
                    l.page = n
                    l.hasMore = pages.any { it.hasMore && it.fetched > 0 }
                } while (found.isEmpty() && l.hasMore && ++skipped < SEARCH_SKIP)
                // Page after page without a match: that's the end, not something to keep asking for.
                if (skipped >= SEARCH_SKIP) l.hasMore = false
                l.error = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                l.error = e.message ?: "no answer"
                l.hasMore = false
            } finally {
                l.loading = false
            }
        }
    }

    /** After "Couldn't load": asks for the same page again (2.13). */
    fun retry(kind: VodKind, cat: String, view: VodView = VodView()) {
        val l = if (cat == SEARCH) sectionList(kind) else list(kind, cat, view)
        if (l.loading) return
        l.hasMore = true
        if (cat == SEARCH) loadSearch(kind, sectionQuery[kind].orEmpty()) else loadMore(kind, cat, view, first = true)
    }

    /** Sort and letter per category ("kind/cat"); sort starts from the last one picked. */
    val vodViews = mutableStateMapOf<String, VodView>()
    fun viewOf(kind: VodKind, cat: String): VodView = vodViews["$kind/$cat"] ?: VodView(az = AppGraph.settings.categorySortAz)
    fun setView(kind: VodKind, cat: String, v: VodView) {
        vodViews["$kind/$cat"] = v
        AppGraph.settings.categorySortAz = v.az
    }

    /**
     * A category was moved to (2.16): its saved posters show at once, and the portal is asked only if you stay.
     * Call from the page, so that moving on cancels it.
     */
    suspend fun openList(kind: VodKind, cat: String, view: VodView = VodView()) {
        val l = list(kind, cat, view)
        if (l.items.isNotEmpty() && !l.saved) return
        val p = client?.profile
        if (!l.looked && view.letter == null && p != null) {
            val saved = withContext(Dispatchers.IO) { Saved.posters(p, savedKey(kind, cat, view)) }
            l.looked = true
            if (saved.isNotEmpty() && l.items.isEmpty()) { l.items.addAll(saved); l.saved = true }
        }
        delay(SETTLE_MS)
        // A category that failed before is asked for again each time it's opened (2.13).
        if (l.error != null) retry(kind, cat, view) else loadMore(kind, cat, view, first = true)
    }

    private fun savedKey(kind: VodKind, cat: String, view: VodView) = "$kind/$cat${view.suffix}"

    private fun savePosters(p: Profile, key: String, items: List<VodItem>) {
        viewModelScope.launch(Dispatchers.IO) { Saved.savePosters(p, key, items) }
    }

    /** [first]: the page itself is asking, not the grid nearing its end, which saved posters don't count for. */
    fun loadMore(kind: VodKind, cat: String, view: VodView = VodView(), first: Boolean = false) {
        val l = list(kind, cat, view)
        if (l.loading || !l.hasMore || (l.saved && !first)) return
        l.loading = true
        val profile = client?.profile
        if (cat == ADDED) { loadRecentlyAdded(kind, l); return }
        val letter = view.letter
        viewModelScope.launch {
            try {
                suspend fun fetch(n: Int) = client!!.vodPage(kind, cat, n, az = view.az, letter = letter).let { p ->
                    // Portals that ignore the "starts with" filter: keep only that letter's titles here.
                    if (letter == null) p else p.copy(items = p.items.filter { letterOf(it.name) == letter })
                }
                // A page can come back empty once shows are left out of Movies, or titles under other
                // letters are left out: keep going (up to 5 pages, 30 with a letter picked).
                var page = fetch(l.page + 1)
                var skipped = 0
                val maxSkip = if (letter != null) 30 else 5
                while (page.items.isEmpty() && page.fetched > 0 && page.hasMore && skipped < maxSkip && !page.pastLetter(letter, view.az)) {
                    skipped++
                    page = fetch(page.page + 1)
                }
                if (l.page == 0) {
                    l.firstPage(page.items)
                    if (letter == null && profile != null) savePosters(profile, savedKey(kind, cat, view), page.items)
                } else l.items.addAll(page.items)
                l.page = page.page
                l.hasMore = page.hasMore && page.fetched > 0 && !page.pastLetter(letter, view.az)
                l.error = null
            } catch (e: Exception) {
                l.error = e.message ?: "no answer"
                l.hasMore = false
            } finally {
                l.loading = false
            }
        }
    }

    /**
     * "Recently added": the newest titles across the portal, newest first. Films come from the
     * whole Movies section; shows from the Series section and from show categories a portal files
     * under Movies (one page of each), merged by the date the portal added them.
     */
    private fun loadRecentlyAdded(kind: VodKind, l: VodList) {
        viewModelScope.launch {
            try {
                val c = client!!
                val sources = mutableListOf<List<VodItem>>()
                var page = 0
                val all = mutableListOf<VodItem>()
                var failure: Throwable? = null
                while (all.size < ADDED_MAX && page < 4) {
                    val got = runCatching { c.vodPage(kind, "*", ++page) }
                    failure = failure ?: got.exceptionOrNull()
                    val p = got.getOrNull() ?: break
                    all += p.items
                    if (!p.hasMore || p.fetched == 0) break
                }
                sources += all
                if (kind == VodKind.SERIES) {
                    val showCats = categories[kind].orEmpty().filter { it.id.startsWith(StalkerClient.VOD_PREFIX) }.take(12)
                    for (g in showCats) runCatching { c.vodPage(kind, g.id, 1).items }.getOrNull()?.let { sources += it }
                }
                // Nothing at all because the portal didn't answer is a failure, not an empty list.
                if (sources.all { it.isEmpty() }) failure?.let { throw it }
                val newest = newestFirst(sources, ADDED_MAX)
                if (!l.saved) l.items.clear()
                l.firstPage(newest)
                savePosters(c.profile, savedKey(kind, ADDED, VodView()), newest)
                l.error = null
            } catch (e: Throwable) {
                l.error = e.message ?: "no answer"
            } finally {
                l.hasMore = false
                l.loading = false
            }
        }
    }

    /**
     * The show whose page was opened under the player from Continue watching (2.6.5): coming back from
     * the player lands on the episode watched last, so another one is a step away. Cleared on leaving the page.
     */
    var episodeFocus by mutableStateOf<String?>(null)

    fun openDetails(item: VodItem, focusLastEpisode: Boolean = false) {
        episodeFocus = if (focusLastEpisode) item.id else null
        push(Route.Details(item))
        loadSeasons(item)
    }

    /** [item]'s seasons, for its page. An answer still on its way for the show opened before is dropped (2.13). */
    fun loadSeasons(item: VodItem) {
        seasonsJob?.cancel()
        seasons = emptyList()
        seasonsFailed = false
        seasonsLoading = item.kind == VodKind.SERIES
        if (item.kind != VodKind.SERIES) return
        val c = client
        seasonsJob = viewModelScope.launch {
            // The episodes as they were last time show at once (2.16), while the portal is asked what has changed.
            val kept = if (c != null && item.episodes.isEmpty()) withContext(Dispatchers.IO) { Saved.seasons(c, item) } else null
            if (kept != null) {
                seasons = kept.second
                seasonsLoading = false
                if (System.currentTimeMillis() - kept.first < SEASONS_KEEP_MS) return@launch
            }
            val got = runCatching { c?.allSeasons(item) }
            ensureActive()
            val (fresh, whole) = got.getOrNull() ?: (emptyList<Season>() to false)
            // An answer with parts missing doesn't replace a full list.
            if ((kept == null || (whole && fresh.isNotEmpty())) && fresh != seasons) seasons = fresh
            seasonsFailed = got.isFailure && seasons.isEmpty()
            seasonsLoading = false
            if (c != null && whole && fresh.isNotEmpty() && item.episodes.isEmpty()) withContext(Dispatchers.IO) { Saved.saveSeasons(c, item, fresh) }
        }
    }

    // ------------------------------------------------------------- search

    fun search(q: String) {
        searchQuery = q
        searchJob?.cancel()
        searching = false
        if (q.isBlank()) {
            searchChannels = emptyList(); searchMovies = emptyList(); searchSeries = emptyList(); return
        }
        searchJob = viewModelScope.launch {
            delay(500)
            searching = true
            try {
                searchChannels = channels.filter { it.name.contains(q.trim(), ignoreCase = true) }.take(60)
                val m = async { runCatching { client?.vodPage(VodKind.MOVIE, "*", 1, q.trim(), keepShows = true)?.items }.getOrNull() ?: emptyList() }
                val s = async { runCatching { client?.vodPage(VodKind.SERIES, "*", 1, q.trim())?.items }.getOrNull() ?: emptyList() }
                // Shows a portal files under Movies are listed with the series.
                val (films, vodShows) = m.await().partition { it.kind == VodKind.MOVIE }
                // One id can come back twice (in both sections, or on overlapping lists): each title once.
                searchMovies = films.distinctBy { it.id }
                searchSeries = (s.await().map { it.copy(kind = VodKind.SERIES) } + vodShows).distinctBy { it.id }
            } finally {
                searching = false
            }
        }
    }

    // ------------------------------------------------------------- settings

    fun loadAccount() {
        viewModelScope.launch { account = runCatching { client?.accountInfo() }.getOrNull() }
    }

    fun saveProfile(p: Profile, connectNow: Boolean) {
        AppGraph.profiles.upsert(p)
        if (connectNow) connect(p) else pop()
    }

    fun deleteProfile(p: Profile) {
        AppGraph.profiles.delete(p.id)
        ListCache.delete(p.id)
        if (activeProfile?.id == p.id) {
            val next = AppGraph.profiles.active
            if (next != null) connect(next) else { backStack.clear(); backStack.add(Route.EditProfile(null, true)) }
        }
    }

    fun showToast(msg: String) { toast = msg }

    // ------------------------------------------------------------- sync and backup

    private var syncStarted = false

    /** Turns sync on with a new code ([code] null) or joins an existing one. */
    fun syncStart(code: String?) {
        viewModelScope.launch {
            val r = AppGraph.sync.start(code, mustExist = code != null)
            toast = r.fold(
                { if (code == null) "Sync is on. Enter the code on Lodestar Web or another TV." else "Synced. Everything saved under that code is here now." },
                { it.message ?: "Sync failed" },
            )
        }
    }

    fun syncNow() {
        viewModelScope.launch { toast = AppGraph.sync.run().fold({ "Synced" }, { it.message ?: "Sync failed" }) }
    }

    fun syncStop() { AppGraph.sync.stop(); toast = "Sync is off on this TV. Everything stays here." }

    /** First run: bring profiles, favourites and the rest back from a code. */
    fun restoreFromCode(code: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val r = AppGraph.sync.start(code, mustExist = true)
            val p = AppGraph.profiles.active
            when {
                r.isFailure -> onDone(r.exceptionOrNull()?.message ?: "Restore failed")
                p == null -> onDone("That code has no portal profiles yet. Enter yours here, and it is added to the code.")
                else -> { onDone(null); if (activeProfile == null) connect(p) }
            }
        }
    }

    // ------------------------------------------------------------- free TV

    var freeCountry by mutableStateOf(AppGraph.settings.freeTvCountry)
        private set
    var freeChannels by mutableStateOf<List<Channel>>(emptyList())
        private set
    var freeLoading by mutableStateOf(false)
        private set
    var freeError by mutableStateOf<String?>(null)
        private set
    var freeGroup by mutableStateOf<String?>(null)
    private var freeJob: Job? = null
    /** The whole list from iptv-org; [freeChannels] leaves out streams the monthly check found dead. */
    private var freeAll: List<Channel> = emptyList()
    var freeHidden by mutableStateOf(0)
        private set
    /** "Checking 40 of 257…" while the channel check runs, else null. */
    var freeChecking by mutableStateOf<String?>(null)
        private set
    var freeLastCheck by mutableStateOf(0L)
        private set
    private var checkJob: Job? = null

    private fun applyFreeCheck() {
        val dead = AppGraph.freeCheck.dead()
        val alive = freeAll.filterNot { it.cmd in dead }
        // If everything looks dead the TV was probably offline during the check: show all.
        freeChannels = if (alive.isEmpty()) freeAll else alive
        freeHidden = freeAll.size - freeChannels.size
        freeLastCheck = AppGraph.freeCheck.lastCheck(freeCountry)
    }

    /** Checks every Free TV stream and hides the dead ones. Runs by itself once a month. */
    fun checkFreeChannels() {
        if (checkJob?.isActive == true || freeAll.isEmpty()) return
        val code = freeCountry
        val list = freeAll
        checkJob = viewModelScope.launch {
            freeChecking = "Checking channels…"
            try {
                AppGraph.freeCheck.check(code, list) { done, total ->
                    viewModelScope.launch { freeChecking = "Checking $done of $total…" }
                }
                if (code == freeCountry) applyFreeCheck()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                freeChecking = null
            }
        }
    }

    fun loadFreeTv(force: Boolean = false) {
        if (!force && (freeChannels.isNotEmpty() || freeLoading)) return
        freeJob?.cancel()
        freeLoading = true
        freeError = null
        val code = freeCountry
        freeJob = viewModelScope.launch {
            try {
                freeAll = com.novabox.tv.data.FreeTv.channels(code, forceRefresh = force)
                applyFreeCheck()
                freeGroup = null
                if (AppGraph.freeCheck.isDue(code)) checkFreeChannels()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                freeChannels = emptyList(); freeAll = emptyList(); freeHidden = 0
                freeError = e.message ?: "Couldn't load free channels"
            } finally {
                freeLoading = false
            }
        }
    }

    fun chooseFreeCountry(code: String) {
        if (code == freeCountry && freeChannels.isNotEmpty()) return
        freeCountry = code
        AppGraph.settings.freeTvCountry = code
        freeChannels = emptyList(); freeAll = emptyList(); freeHidden = 0
        checkJob?.cancel(); freeChecking = null
        freeGroup = null
        freeLoading = false
        loadFreeTv()
    }

    /** Opens the app on Free TV without any portal profile (from first run or a failed login). */
    fun openFreeTvOnly() {
        connectJob?.cancel()
        liveLoading = false
        if (channels.isEmpty()) { AppGraph.client = null; keepAliveJob?.cancel() }
        if (AppGraph.profiles.profiles.value.isEmpty()) AppGraph.settings.skippedSetup = true
        backStack.clear()
        backStack.add(Route.Home)
        tab = HomeTab.FREE_TV
    }

    // ------------------------------------------------------------- developer tools: Real-Debrid

    var devTools by mutableStateOf(AppGraph.settings.devTools)
        private set
    val visibleTabs: List<HomeTab> get() = HomeTab.entries.filter { it != HomeTab.DEBRID || devTools }

    fun setDeveloperTools(on: Boolean) {
        devTools = on
        AppGraph.settings.devTools = on
        if (!on && tab == HomeTab.DEBRID) tab = HomeTab.SETTINGS
    }

    sealed interface DebridLogin {
        data object Idle : DebridLogin
        data object Starting : DebridLogin
        data class Waiting(val code: com.novabox.tv.data.RealDebrid.DeviceCode) : DebridLogin
        data class Failed(val message: String) : DebridLogin
    }

    enum class DebridShelf(val label: String) { TORRENTS("Torrents"), DOWNLOADS("Downloads") }

    var debridLinked by mutableStateOf(com.novabox.tv.data.RealDebrid.linked)
        private set
    var debridLogin by mutableStateOf<DebridLogin>(DebridLogin.Idle)
        private set
    var debridUser by mutableStateOf<com.novabox.tv.data.RealDebrid.User?>(null)
        private set
    var debridTorrents by mutableStateOf<List<com.novabox.tv.data.RealDebrid.Torrent>>(emptyList())
        private set
    var debridDownloads by mutableStateOf<List<com.novabox.tv.data.RealDebrid.Download>>(emptyList())
        private set
    var debridLoading by mutableStateOf(false)
        private set
    var debridError by mutableStateOf<String?>(null)
    var debridShelf by mutableStateOf(DebridShelf.TORRENTS)
    var debridQuery by mutableStateOf("")
    /** The torrent whose files are open in the side panel, and its files (null while loading). */
    var debridOpen by mutableStateOf<com.novabox.tv.data.RealDebrid.Torrent?>(null)
        private set
    var debridFiles by mutableStateOf<List<com.novabox.tv.data.RealDebrid.RdFile>?>(null)
        private set
    /** Matched title and poster per release name (null value: looked up, no match). */
    val debridPosters = mutableStateMapOf<String, com.novabox.tv.data.TitleInfo?>()
    private val posterAsked = HashSet<String>()

    fun wantPoster(name: String) {
        if (!posterAsked.add(name)) return
        viewModelScope.launch {
            try {
                debridPosters[name] = com.novabox.tv.data.Posters.lookup(com.novabox.tv.data.ReleaseNames.parse(name))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                posterAsked.remove(name) // offline: try again next time the card shows
            }
        }
    }

    /** Shown while a link is being turned into a stream, or why that failed. */
    var debridPlayStatus by mutableStateOf<String?>(null)
    private var debridJob: Job? = null
    private var loginJob: Job? = null
    private var filesJob: Job? = null

    private fun rdMessage(e: Exception): String = when {
        e is java.net.UnknownHostException -> "Real-Debrid couldn't be reached. Check the TV is online."
        e is com.novabox.tv.data.RealDebrid.RdException && (e.code == 401 || e.code == 403) ->
            "Real-Debrid refused the request (${e.message}). If your premium has ended or the link was removed, unlink and link again."
        else -> "Real-Debrid: ${e.message ?: "something went wrong"}"
    }

    fun startDebridLogin() {
        loginJob?.cancel()
        debridLogin = DebridLogin.Starting
        loginJob = viewModelScope.launch {
            try {
                val code = com.novabox.tv.data.RealDebrid.startLogin()
                debridLogin = DebridLogin.Waiting(code)
                while (System.currentTimeMillis() < code.expiresAt) {
                    kotlinx.coroutines.delay(code.intervalSec * 1000L)
                    if (com.novabox.tv.data.RealDebrid.pollLogin(code)) {
                        debridLinked = true
                        debridLogin = DebridLogin.Idle
                        loadDebrid(force = true)
                        return@launch
                    }
                }
                debridLogin = DebridLogin.Failed("The code expired before it was entered. Get a new code to try again.")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                debridLogin = DebridLogin.Failed(rdMessage(e))
            }
        }
    }

    fun cancelDebridLogin() { loginJob?.cancel(); debridLogin = DebridLogin.Idle }

    fun unlinkDebrid() {
        debridJob?.cancel(); filesJob?.cancel()
        com.novabox.tv.data.RealDebrid.unlink()
        debridLinked = false
        debridUser = null; debridTorrents = emptyList(); debridDownloads = emptyList()
        debridOpen = null; debridFiles = null; debridError = null; debridQuery = ""; debridPlayStatus = null
    }

    fun loadDebrid(force: Boolean = false) {
        if (!debridLinked) return
        if (!force && (debridUser != null || debridLoading)) return
        debridJob?.cancel()
        debridLoading = true
        debridError = null
        debridJob = viewModelScope.launch {
            try {
                debridUser = com.novabox.tv.data.RealDebrid.user()
                debridTorrents = com.novabox.tv.data.RealDebrid.torrents()
                debridOpen?.let { open ->
                    val fresh = debridTorrents.firstOrNull { it.id == open.id }
                    debridOpen = null; debridFiles = null
                    if (fresh != null) openTorrent(fresh)
                }
                debridDownloads = com.novabox.tv.data.RealDebrid.downloads()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                debridError = rdMessage(e)
            } finally {
                debridLoading = false
            }
        }
    }

    fun openTorrent(t: com.novabox.tv.data.RealDebrid.Torrent) {
        if (debridOpen?.id == t.id && debridFiles != null) return
        filesJob?.cancel()
        debridOpen = t
        debridFiles = null
        debridPlayStatus = null
        if (t.status != "downloaded") { debridFiles = emptyList(); return }
        filesJob = viewModelScope.launch {
            debridFiles = try {
                com.novabox.tv.data.RealDebrid.torrentFiles(t.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                debridPlayStatus = rdMessage(e); emptyList()
            }
        }
    }

    /** Unrestricts an RD link (torrent files) and opens the film player. */
    private var playJob: Job? = null

    /** [releaseName] keys the saved progress, so two shows' "S01E02" don't share it. */
    fun playDebrid(title: String, link: String, alreadyDirect: Boolean, onPlay: (PlayRequest) -> Unit, releaseName: String = title) {
        if (playJob?.isActive == true) return
        playJob = viewModelScope.launch {
            debridPlayStatus = "Getting the stream from Real-Debrid…"
            try {
                val url = if (alreadyDirect) link else com.novabox.tv.data.RealDebrid.unrestrict(link)
                debridPlayStatus = null
                onPlay(debridRequest(title, url, releaseName))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                debridPlayStatus = rdMessage(e)
            }
        }
    }

    private fun debridRequest(title: String, url: String, releaseName: String) = PlayRequest.Vod(
        title, url, null, subtitle = "Real-Debrid", direct = true,
        key = com.novabox.tv.data.WatchEntry.debridKey(releaseName),
        releaseName = releaseName,
        next = if (com.novabox.tv.data.DebridNext.isEpisode(releaseName)) ::nextDebridEpisode else null,
    )

    /**
     * The episode after [releaseName] in the user's Real-Debrid library, ready to play: looked for
     * in the open torrent, then the downloads list, then other torrents of the show (season packs
     * included). Null if there isn't one.
     */
    suspend fun nextDebridEpisode(releaseName: String): PlayRequest.Vod? = runCatching {
        val rd = com.novabox.tv.data.RealDebrid
        val next = com.novabox.tv.data.DebridNext
        debridFiles?.let { files -> next.pick(releaseName, files) { it.name } }?.let { f ->
            return@runCatching debridRequest(rd.pretty(f.name), rd.unrestrict(f.link), f.name)
        }
        next.pick(releaseName, debridDownloads.filter { rd.isVideo(it.name) }) { it.name }?.let { d ->
            return@runCatching debridRequest(rd.pretty(d.name), d.url, d.name)
        }
        for (t in next.holders(releaseName, debridTorrents.filter { it.status == "downloaded" }) { it.name }) {
            val f = next.pick(releaseName, rd.torrentFiles(t.id)) { it.name } ?: continue
            return@runCatching debridRequest(rd.pretty(f.name), rd.unrestrict(f.link), f.name)
        }
        null
    }.getOrNull()

    // ------------------------------------------------------------- VPN app (optional)

    /** The VPN app picked in Settings; null if none. NovaBox never requires a VPN. */
    var vpnApp by mutableStateOf(AppGraph.settings.vpnApp?.split('|', limit = 2)?.takeIf { it.size == 2 }?.let { com.novabox.tv.data.VpnApps.VpnApp(it[0], it[1]) })
        private set
    var vpnOn by mutableStateOf(false)
        private set
    fun refreshVpn() { vpnOn = com.novabox.tv.data.VpnApps.active(AppGraph.appContext) }
    fun installedVpnApps() = com.novabox.tv.data.VpnApps.installed(AppGraph.appContext)
    fun chooseVpnApp(app: com.novabox.tv.data.VpnApps.VpnApp?) {
        vpnApp = app
        AppGraph.settings.vpnApp = app?.let { "${it.pkg}|${it.name}" }
    }
    /** Opens the picked VPN app; returns a message if it can't. */
    fun openVpnApp(): String? {
        val app = vpnApp ?: return "Pick your VPN app first in Settings → VPN app."
        return if (com.novabox.tv.data.VpnApps.open(AppGraph.appContext, app.pkg)) null
        else "${app.name} doesn't seem to be installed any more. Pick another VPN app in Settings."
    }

    // ------------------------------------------------------------- app updates

    sealed interface UpdateState {
        data object Idle : UpdateState
        data object Checking : UpdateState
        data object UpToDate : UpdateState
        data class Available(val info: com.novabox.tv.data.UpdateInfo) : UpdateState
        data class NeedsPermission(val info: com.novabox.tv.data.UpdateInfo) : UpdateState
        data class Downloading(val info: com.novabox.tv.data.UpdateInfo, val progress: Float) : UpdateState
        data class Installing(val info: com.novabox.tv.data.UpdateInfo) : UpdateState
        data class Failed(val message: String, val info: com.novabox.tv.data.UpdateInfo? = null) : UpdateState
    }

    var update by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set

    fun checkForUpdates() {
        if (update is UpdateState.Checking || update is UpdateState.Downloading) return
        update = UpdateState.Checking
        viewModelScope.launch {
            update = try {
                com.novabox.tv.data.Updater.check()?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateState.Failed("Couldn't check for updates: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun installUpdate(info: com.novabox.tv.data.UpdateInfo) {
        val ctx = AppGraph.appContext
        if (!com.novabox.tv.data.Updater.canInstall(ctx)) {
            update = UpdateState.NeedsPermission(info)
            com.novabox.tv.data.Updater.openInstallPermission(ctx)
            return
        }
        update = UpdateState.Downloading(info, 0f)
        viewModelScope.launch {
            try {
                val apk = com.novabox.tv.data.Updater.download(ctx, info) { p ->
                    viewModelScope.launch { if (update is UpdateState.Downloading) update = UpdateState.Downloading(info, p) }
                }
                update = UpdateState.Installing(info)
                com.novabox.tv.data.Updater.install(ctx, apk)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                update = UpdateState.Failed("Update failed: ${e.message ?: e.javaClass.simpleName}", info)
            }
        }
    }

    // ------------------------------------------------------------- automatic updates

    var autoUpdate by mutableStateOf(AppGraph.settings.autoUpdate)
        private set
    /** Version name of an update downloaded by the daily check and waiting to install; null if none. */
    var readyToInstall by mutableStateOf<String?>(null)
        private set
    private var autoJob: Job? = null

    fun setAutoUpdates(on: Boolean) {
        autoUpdate = on
        AppGraph.settings.autoUpdate = on
        if (on) {
            AppGraph.settings.lastUpdateCheck = 0 // check straight away
            // Installing at start-up needs this permission already granted.
            if (!com.novabox.tv.data.Updater.canInstall(AppGraph.appContext)) com.novabox.tv.data.Updater.openInstallPermission(AppGraph.appContext)
            autoJob?.cancel(); autoJob = null
            startAutoUpdates()
        } else {
            readyToInstall = null
        }
    }

    /** Daily check while NovaBox runs (TVs often leave it open), plus once at every launch. */
    private fun startAutoUpdates() {
        if (autoJob?.isActive == true) return
        val ctx = AppGraph.appContext
        autoJob = viewModelScope.launch {
            // An update downloaded earlier that the start-up install didn't finish: offer it now, as NovaBox opens.
            if (AppGraph.settings.autoUpdate) readyToInstall = com.novabox.tv.data.Updater.readyUpdate(ctx)?.second
            while (isActive) {
                if (AppGraph.settings.autoUpdate) runCatching { com.novabox.tv.data.Updater.autoCheck(ctx) }
                delay(3 * 3600_000L)
            }
        }
    }

    fun installReadyUpdate() {
        val ctx = AppGraph.appContext
        val ready = com.novabox.tv.data.Updater.readyUpdate(ctx) ?: run { readyToInstall = null; return }
        readyToInstall = null
        if (!com.novabox.tv.data.Updater.canInstall(ctx)) { com.novabox.tv.data.Updater.openInstallPermission(ctx); return }
        runCatching { com.novabox.tv.data.Updater.install(ctx, ready.first, quiet = true) }
            .onFailure { update = UpdateState.Failed("Update failed: ${it.message ?: it.javaClass.simpleName}", null) }
    }

    /** "Later": ask again at the next launch. */
    fun postponeReadyUpdate() { readyToInstall = null }

    /** Called when the installer reports a failure or the user cancels Android's prompt. */
    fun updateInstallFailed(message: String) {
        val info = (update as? UpdateState.Installing)?.info
        update = UpdateState.Failed(message, info)
    }

    // ------------------------------------------------------------- network check

    val netChecks = mutableStateListOf<com.novabox.tv.data.CheckResult>()
    var netRunning by mutableStateOf(false)
        private set
    private var netJob: Job? = null

    fun runNetworkCheck() {
        if (netRunning) return
        val diag = com.novabox.tv.data.NetworkDiagnostics(AppGraph.appContext)
        netChecks.clear()
        netChecks.addAll(diag.titles.map { com.novabox.tv.data.CheckResult(it) })
        netRunning = true
        netJob = viewModelScope.launch {
            try {
                diag.run(activeProfile ?: AppGraph.profiles.active, channels.firstOrNull()) { i, r ->
                    viewModelScope.launch { if (i < netChecks.size) netChecks[i] = r }
                }
            } finally {
                netRunning = false
            }
        }
    }
}

/**
 * Merges lists that are each newest first into one: by the portal's "added" date when every title
 * has one, else taking one from each list in turn. Each title once, at most [max].
 */
internal fun newestFirst(sources: List<List<VodItem>>, max: Int): List<VodItem> {
    val mixed = mutableListOf<VodItem>()
    var i = 0
    while (sources.any { i < it.size }) { sources.forEach { s -> s.getOrNull(i)?.let(mixed::add) }; i++ }
    val sorted = if (mixed.isNotEmpty() && mixed.all { it.added.isNotBlank() }) mixed.sortedByDescending { it.added } else mixed
    return sorted.distinctBy { "${it.kind}-${it.id}" }.take(max)
}
