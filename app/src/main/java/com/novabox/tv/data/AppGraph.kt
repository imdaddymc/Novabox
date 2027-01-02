package com.novabox.tv.data

import android.content.Context

/** Tiny service locator shared by the browser screens and the player. */
object AppGraph {
    lateinit var profiles: ProfileStore
        private set
    lateinit var favorites: FavoritesStore
        private set
    lateinit var watchlist: WatchlistStore
        private set
    lateinit var episodes: EpisodeTracker
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var watch: WatchStore
        private set
    lateinit var nextUp: NextUp
        private set
    lateinit var recent: RecentChannelsStore
        private set
    lateinit var freeCheck: FreeTvCheck
        private set
    lateinit var sync: SyncManager
        private set
    lateinit var reminders: ReminderStore
        private set

    /** Hidden and reordered categories (2.10). */
    lateinit var categories: CategoryStore
        private set
    lateinit var subtitles: FoundSubtitles
        private set

    lateinit var appContext: Context
        private set

    var client: StalkerClient? = null

    /** Channels loaded for the current profile, used for zapping in the player. */
    var channels: List<Channel> = emptyList()
    var genres: List<Genre> = emptyList()

    private var initialised = false

    fun init(context: Context) {
        if (initialised) return
        val app = context.applicationContext
        appContext = app
        PlaybackLog.init(app)
        // Posters, logos and stills (2.16): kept on the TV whatever the provider's server says about keeping them,
        // since a poster's address changes when the picture does; new ones fade in.
        coil.Coil.setImageLoader(coil.ImageLoaderFactory {
            coil.ImageLoader.Builder(app).okHttpClient { Net.client().build() }.respectCacheHeaders(false).crossfade(150).build()
        })
        profiles = ProfileStore(app)
        favorites = FavoritesStore(app)
        watchlist = WatchlistStore(app)
        settings = SettingsStore(app)
        categories = CategoryStore(app) { profiles.active }
        subtitles = FoundSubtitles(app)
        watch = WatchStore(app)
        nextUp = NextUp(app)
        episodes = EpisodeTracker(app)
        // A watchlist film watched to the end leaves the watchlist; offer to keep it as a favourite.
        watch.onFilmFinished = { e ->
            val item = e.item
            if (item != null && watchlist.contains(item)) {
                watchlist.remove(item)
                Notices.post(Notice.FilmFinished(item))
            }
        }
        recent = RecentChannelsStore(app)
        freeCheck = FreeTvCheck(app)
        reminders = ReminderStore(app)
        // Real-Debrid progress is kept outside any profile, so it is there in Free-TV-only mode too.
        watch.switchProfile("")
        sync = SyncManager(app, com.novabox.tv.BuildConfig.SYNC_SERVER)
        // A synced TV waits for its next sync: saving now would pass its settings off as newer than another TV's.
        if (!sync.on) settings.keepBuiltInSubsKey()
        initialised = true
    }

    /** Tests only: lets [init] run again with a fresh context. */
    internal fun resetForTests() { initialised = false }

    /** After a sync wrote new lists: show them. */
    fun reloadStores() {
        favorites.reload(); watchlist.reload(); watch.reload()
    }
}

/** What the player should open next. */
sealed interface PlayRequest {
    /** [direct]: the channel's cmd is a plain stream URL (Free TV), not a portal command. */
    data class Live(
        val channels: List<Channel>, val index: Int, val direct: Boolean = false,
        /** Free TV: the whole country's list, for the categories in the player's channel list. */
        val all: List<Channel> = emptyList(),
    ) : PlayRequest
    /** [direct]: cmd is a plain stream URL (Real-Debrid), not a portal command. */
    data class Vod(
        val title: String, val cmd: String, val episode: Int?, val subtitle: String = "", val direct: Boolean = false,
        /** Where progress is saved (see [WatchEntry]); blank means not tracked. */
        val key: String = "",
        val poster: String = "",
        val item: VodItem? = null,
        /** Start here instead of the saved position (0 = from the start). Null: resume if saved. */
        val startAtMs: Long? = null,
        /** Real-Debrid file name, for finding the next episode. */
        val releaseName: String = "",
        /** Finds the next episode to autoplay (Real-Debrid shows); null when there is none to look for. */
        val next: (suspend (String) -> Vod?)? = null,
    ) : PlayRequest
}

object PlaybackHolder {
    var request: PlayRequest? = null
}
