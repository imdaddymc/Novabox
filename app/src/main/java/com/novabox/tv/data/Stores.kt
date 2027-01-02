package com.novabox.tv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

class ProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val _profiles = MutableStateFlow(load())
    val profiles: StateFlow<List<Profile>> = _profiles

    var activeId: String?
        get() = prefs.getString("active", null)
        set(v) { prefs.edit().putString("active", v).apply() }

    val active: Profile? get() = _profiles.value.firstOrNull { it.id == activeId } ?: _profiles.value.firstOrNull()

    private fun load(): List<Profile> {
        val raw = prefs.getString("list", null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { Profile.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    private fun save(list: List<Profile>) {
        _profiles.value = list
        prefs.edit().putString("list", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    fun upsert(p: Profile) {
        val list = _profiles.value.toMutableList()
        val i = list.indexOfFirst { it.id == p.id }
        if (i >= 0) list[i] = p else list.add(p)
        save(list)
    }

    fun delete(id: String) {
        save(_profiles.value.filterNot { it.id == id })
        if (activeId == id) activeId = _profiles.value.firstOrNull()?.id
    }
}

/**
 * Favourite channels, films and series, stored on the device per profile so they work on every
 * portal. Separate from the watchlist: a title can be in either or both.
 */
class FavoritesStore(context: Context) {
    private val prefs = context.getSharedPreferences("favorites", Context.MODE_PRIVATE)
    private var profileId: String = ""

    private val _channels = MutableStateFlow<List<Channel>>(emptyList())
    val channels: StateFlow<List<Channel>> = _channels
    private val _vod = MutableStateFlow<List<VodItem>>(emptyList())
    val vod: StateFlow<List<VodItem>> = _vod

    fun switchProfile(id: String) {
        profileId = id
        _channels.value = readList(prefs, "ch_$id") { Channel.fromJson(it) }
        _vod.value = readList(prefs, "vod_$id") { VodItem.fromJson(it) }
    }

    /** Reads the lists again after a sync wrote them. */
    fun reload() = switchProfile(profileId)

    fun isFavorite(c: Channel) = _channels.value.any { it.id == c.id }
    fun isFavorite(v: VodItem) = _vod.value.any { it.id == v.id && it.kind == v.kind }

    fun toggle(c: Channel) {
        val list = if (isFavorite(c)) _channels.value.filterNot { it.id == c.id } else _channels.value + c
        _channels.value = list
        prefs.edit().putString("ch_$profileId", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    /** Returns true when [v] was added. */
    fun toggle(v: VodItem): Boolean {
        val had = isFavorite(v)
        val list = if (had) _vod.value.filterNot { it.id == v.id && it.kind == v.kind } else _vod.value + v
        _vod.value = list
        prefs.edit().putString("vod_$profileId", JSONArray(list.map { it.toJson() }).toString()).apply()
        return !had
    }
}

/**
 * Films and series saved to watch later, newest first, per profile. Separate from favourites.
 * (1.5.5 seeded it once from the film and series favourites, which 1.5.6 shows again as favourites.)
 */
class WatchlistStore(context: Context) {
    private val prefs = context.getSharedPreferences("watchlist", Context.MODE_PRIVATE)
    private val oldFavs = context.getSharedPreferences("favorites", Context.MODE_PRIVATE)
    private var profileId: String = ""

    private val _items = MutableStateFlow<List<VodItem>>(emptyList())
    val items: StateFlow<List<VodItem>> = _items

    fun switchProfile(id: String) {
        profileId = id
        val key = "wl_$id"
        _items.value = if (prefs.contains(key)) {
            readList(prefs, key) { VodItem.fromJson(it) }
        } else {
            readList(oldFavs, "vod_$id") { VodItem.fromJson(it) }.reversed().also { save(it) }
        }
    }

    fun reload() { if (profileId.isNotEmpty()) switchProfile(profileId) }

    fun contains(v: VodItem) = _items.value.any { it.id == v.id && it.kind == v.kind }

    /** Adds [v] to the top of the watchlist, or takes it off. Returns true when it was added. */
    fun toggle(v: VodItem): Boolean {
        val had = contains(v)
        save(if (had) _items.value.filterNot { it.id == v.id && it.kind == v.kind } else listOf(v) + _items.value)
        return !had
    }

    fun remove(v: VodItem) { if (contains(v)) toggle(v) }

    private fun save(list: List<VodItem>) {
        _items.value = list
        if (profileId.isNotEmpty()) prefs.edit().putString("wl_$profileId", JSONArray(list.map { it.toJson() }).toString()).apply()
    }
}

private fun <T> readList(prefs: android.content.SharedPreferences, key: String, f: (JSONObject) -> T): List<T> = runCatching {
    val a = JSONArray(prefs.getString(key, "[]"))
    (0 until a.length()).map { f(a.getJSONObject(it)) }
}.getOrDefault(emptyList())

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val schemeNow = kotlinx.coroutines.flow.MutableStateFlow(prefs.getString(SCHEME, null).orEmpty())
    /** The colour scheme's id (see ui/Theme.kt), "" until one is picked. Every screen follows it at once, also when a sync brings a new one. */
    val scheme: kotlinx.coroutines.flow.StateFlow<String> = schemeNow
    fun pickScheme(id: String) { schemeNow.value = id; prefs.edit().putString(SCHEME, id).apply() }
    // For a pick that arrives with a sync. Kept in a field, as the preferences only hold listeners weakly, and with @Keep,
    // as the release build drops a field nothing reads: then the listener was soon gone and picking did nothing (2.17.1).
    @androidx.annotation.Keep private val schemeListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        if (key == SCHEME || key == null) schemeNow.value = p.getString(SCHEME, null).orEmpty()
    }.also { prefs.registerOnSharedPreferenceChangeListener(it) }
    var bufferSeconds: Int
        get() = prefs.getInt("buffer", 3)
        set(v) { prefs.edit().putInt("buffer", v).apply() }
    /** The user chose "Skip and watch Free TV" on first run, so open straight on Free TV. */
    var skippedSetup: Boolean
        get() = prefs.getBoolean("skippedSetup", false)
        set(v) { prefs.edit().putBoolean("skippedSetup", v).apply() }
    var freeTvCountry: String
        get() = prefs.getString("freeTvCountry", null) ?: FreeTv.defaultCountry()
        set(v) { prefs.edit().putString("freeTvCountry", v).apply() }
    /** Settings → App updates: check daily, download in the background, install at the next start-up. */
    var autoUpdate: Boolean
        get() = prefs.getBoolean("autoUpdate", false)
        set(v) { prefs.edit().putBoolean("autoUpdate", v).apply() }
    var lastUpdateCheck: Long
        get() = prefs.getLong("lastUpdateCheck", 0)
        set(v) { prefs.edit().putLong("lastUpdateCheck", v).apply() }
    /** The VPN app the user picked to open from NovaBox, as "package|name"; null if none. */
    var vpnApp: String?
        get() = prefs.getString("vpnApp", null)
        set(v) { prefs.edit().putString("vpnApp", v).apply() }
    /** Settings → Developer tools: shows the Debrid tab. */
    var devTools: Boolean
        get() = prefs.getBoolean("devTools", false)
        set(v) { prefs.edit().putBoolean("devTools", v).apply() }
    var lastChannelId: String?
        get() = prefs.getString("lastChannel", null)
        set(v) { prefs.edit().putString("lastChannel", v).apply() }
    /** Audio language picked last in the player (ISO 639 code), tried first next time; null = the stream's default. */
    var audioLang: String?
        get() = prefs.getString("audioLang", null)
        set(v) { prefs.edit().putString("audioLang", v).apply() }
    /** Subtitle language picked last, or [SUBS_OFF]; null = the stream's default. */
    var subtitleLang: String?
        get() = prefs.getString("subtitleLang", null)
        set(v) { prefs.edit().putString("subtitleLang", v).apply() }

    /** Settings → Picture: always take the highest-quality version of a stream that offers several. */
    var bestQuality: Boolean
        get() = prefs.getBoolean("bestQuality", true)
        set(v) { prefs.edit().putBoolean("bestQuality", v).apply() }
    /** Switch the TV's refresh rate to the video's frame rate (24p films stop juddering). */
    var matchFrameRate: Boolean
        get() = prefs.getBoolean("matchFrameRate", false)
        set(v) { prefs.edit().putBoolean("matchFrameRate", v).apply() }
    /** Send HDR films to the TV as HDR when it supports it. */
    var hdrOutput: Boolean
        get() = prefs.getBoolean("hdrOutput", true)
        set(v) { prefs.edit().putBoolean("hdrOutput", v).apply() }
    /** The tab Lodestar opens on (a HomeTab name, 2.3). */
    var startTab: String
        get() = prefs.getString("startTab", "LIVE") ?: "LIVE"
        set(v) { prefs.edit().putString("startTab", v).apply() }
    /** Favourites shown A–Z (true) or most recently added first (false). */
    var favSortAz: Boolean
        get() = prefs.getBoolean("favSortAz", false)
        set(v) { prefs.edit().putBoolean("favSortAz", v).apply() }
    /** A show's seasons listed newest first (true) or from season 1 (false), on its details page (2.6.3). */
    var seasonsLatestFirst: Boolean
        get() = prefs.getBoolean("seasonsLatestFirst", false)
        set(v) { prefs.edit().putBoolean("seasonsLatestFirst", v).apply() }
    /** The watchlist shown A–Z (true) or most recently added first (false). */
    /** Sort picked on the bar above a category's posters (2.6): A–Z instead of newest first. */
    var categorySortAz: Boolean
        get() = prefs.getBoolean("categorySortAz", false)
        set(v) { prefs.edit().putBoolean("categorySortAz", v).apply() }

    var watchlistSortAz: Boolean
        get() = prefs.getBoolean("watchlistSortAz", false)
        set(v) { prefs.edit().putBoolean("watchlistSortAz", v).apply() }
    /** A small, silent preview of the focused channel on the Live tab. */
    var livePreview: Boolean
        get() = prefs.getBoolean("livePreview", true)
        set(v) { prefs.edit().putBoolean("livePreview", v).apply() }
    /** Continue watching on the TV's own home screen (2.7, see HomeRow). */
    var homeRow: Boolean
        get() = prefs.getBoolean("homeRow", true)
        set(v) { prefs.edit().putBoolean("homeRow", v).apply() }
    /** Skip intro and Up next at the credits, learned by ear (see SkipPrints). */
    var skipIntros: Boolean
        get() = prefs.getBoolean("skipIntros", true)
        set(v) { prefs.edit().putBoolean("skipIntros", v).apply() }
    /** Sharpen filter strength: 0 off, 1 low, 2 medium, 3 high. (Before 1.9.0 it was on/off: on = medium.) */
    var sharpenLevel: Int
        get() = if (prefs.contains("sharpenLevel")) prefs.getInt("sharpenLevel", 0).coerceIn(0, 3)
            else if (prefs.getBoolean("sharpen", false)) 2 else 0
        set(v) { prefs.edit().putInt("sharpenLevel", v.coerceIn(0, 3)).apply() }
    /** When the provider carries a channel or film more than once (SD, HD, 4K), play the best copy. */
    var bestVariant: Boolean
        get() = prefs.getBoolean("bestVariant", true)
        set(v) { prefs.edit().putBoolean("bestVariant", v).apply() }

    /** Subtitle size: 0 small, 1 normal (the TV's own setting), 2 large, 3 extra large (2.10). */
    var subtitleSize: Int
        get() = prefs.getInt("subtitleSize", 1).coerceIn(0, 3)
        set(v) { prefs.edit().putInt("subtitleSize", v.coerceIn(0, 3)).apply() }
    /** Language last searched for on OpenSubtitles. */
    var subsSearchLang: String
        get() = prefs.getString("subsSearchLang", null) ?: SubLanguages.default()
        set(v) { prefs.edit().putString("subsSearchLang", v).apply() }
    /** The viewer's own free OpenSubtitles.com API key, or the one this build came with (2.11.1). */
    var openSubsKey: String
        get() = prefs.getString("openSubsKey", "").orEmpty().ifBlank { builtInSubsKey }
        // Goes out as a header, which can't hold spaces or anything but plain characters.
        set(v) { prefs.edit().putString("openSubsKey", v.filter { it in '!'..'~' }).apply() }
    /** Saves the build's own key as if it had been typed, so it stays when a build without one replaces this one. */
    fun keepBuiltInSubsKey() {
        if (builtInSubsKey.isNotBlank() && prefs.getString("openSubsKey", "").isNullOrBlank()) openSubsKey = builtInSubsKey
    }
    /** Optional OpenSubtitles account, for more downloads a day. It stays on this TV: never synced. */
    var openSubsUser: String
        get() = prefs.getString("openSubsUser", "") ?: ""
        set(v) { prefs.edit().putString("openSubsUser", v.trim()).apply() }
    var openSubsPassword: String
        get() = prefs.getString("openSubsPassword", "") ?: ""
        set(v) { prefs.edit().putString("openSubsPassword", v).apply() }

    companion object {
        const val SCHEME = "scheme"
        const val SUBS_OFF = "off"
        /** Changed by tests only. */
        internal var builtInSubsKey = com.novabox.tv.BuildConfig.SUBS_KEY
        val SUBTITLE_SIZES = listOf("Small", "Normal", "Large", "Extra large")
    }
}
