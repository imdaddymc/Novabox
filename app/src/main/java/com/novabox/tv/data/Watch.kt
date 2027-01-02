package com.novabox.tv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Where the user stopped in each film or episode, and which episodes are watched. Kept on the TV,
 * per profile, like favourites. Real-Debrid items use the "debrid" profile key so they survive a
 * portal switch.
 */
data class WatchEntry(
    /** "m:<film id>", "e:<series id>:<season id>:<episode>" or "d:<release name>". */
    val key: String,
    val title: String,
    val subtitle: String,
    val poster: String,
    /** How to play it again: the portal cmd (or RD link) and episode number. */
    val cmd: String,
    val episode: Int?,
    val direct: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val watched: Boolean,
    /** The film or series, for opening its page; null for Real-Debrid. */
    val item: VodItem?,
    /** The next episode of a show in Continue watching: the finished one's key (2.17, see [NextUp]). Not saved. */
    val after: String = "",
) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    /** Worth offering in "Continue watching": started, not finished. */
    val inProgress: Boolean get() = !watched && positionMs >= MIN_RESUME_MS && (durationMs <= 0 || positionMs < durationMs * DONE_AT)
    /** A next episode that hasn't been started. */
    val isNext: Boolean get() = after.isNotEmpty() && positionMs <= 0
    /** What to hand [WatchStore.dismiss] to take this off Continue watching. */
    val dismissKey: String get() = after.ifEmpty { key }
    val isSeries: Boolean get() = key.startsWith("e:") || (item?.kind == VodKind.SERIES)

    fun toJson() = JSONObject().apply {
        put("key", key); put("title", title); put("subtitle", subtitle); put("poster", poster); put("cmd", cmd)
        episode?.let { put("episode", it) }
        put("direct", direct); put("pos", positionMs); put("dur", durationMs); put("at", updatedAt); put("watched", watched)
        item?.let { put("item", it.toJson()) }
    }

    companion object {
        const val MIN_RESUME_MS = 30_000L
        /** Past 92% counts as watched: end credits. */
        const val DONE_AT = 0.92

        fun fromJson(o: JSONObject) = WatchEntry(
            o.optString("key"), o.optString("title"), o.optString("subtitle"), o.optString("poster"), o.optString("cmd"),
            if (o.has("episode")) o.optInt("episode") else null, o.optBoolean("direct"),
            o.optLong("pos"), o.optLong("dur"), o.optLong("at"), o.optBoolean("watched"),
            o.optJSONObject("item")?.let { VodItem.fromJson(it) },
        )

        fun filmKey(item: VodItem) = "m:${item.id}"
        fun episodeKey(item: VodItem, season: Season, episode: Int) = "e:${item.id}:${season.id}:$episode"
        fun debridKey(releaseName: String) = "d:${releaseName.lowercase()}"
    }
}

class WatchStore(context: Context) {
    private val prefs = context.getSharedPreferences("watch", Context.MODE_PRIVATE)
    var profileId = ""
        private set
    private val _entries = MutableStateFlow<Map<String, WatchEntry>>(emptyMap())
    val entries: StateFlow<Map<String, WatchEntry>> = _entries

    fun switchProfile(id: String) {
        profileId = id
        _entries.value = read(id) + read(DEBRID)
    }

    private fun read(pid: String): Map<String, WatchEntry> = runCatching {
        val a = JSONArray(prefs.getString("w_$pid", "[]"))
        (0 until a.length()).map { WatchEntry.fromJson(a.getJSONObject(it)) }.associateBy { it.key }
    }.getOrDefault(emptyMap())

    private fun persist() {
        val all = _entries.value.values
        fun write(pid: String, list: List<WatchEntry>) {
            // Keep the newest 2,000 per profile (episodes marked watched in bulk are small, see [mark]).
            val keep = list.sortedByDescending { it.updatedAt }.take(2000)
            prefs.edit().putString("w_$pid", JSONArray(keep.map { it.toJson() }).toString()).apply()
        }
        write(DEBRID, all.filter { it.key.startsWith("d:") })
        if (profileId.isNotEmpty()) write(profileId, all.filterNot { it.key.startsWith("d:") })
    }

    fun reload() = switchProfile(profileId)

    fun get(key: String): WatchEntry? = _entries.value[key]

    /** Called once when a film ("m:" key) first counts as watched. */
    var onFilmFinished: ((WatchEntry) -> Unit)? = null

    /** Saves where playback is. Marks it watched once it is nearly over. */
    fun save(e: WatchEntry) {
        val done = e.watched || (e.durationMs > 0 && e.positionMs >= e.durationMs * WatchEntry.DONE_AT)
        val wasDone = _entries.value[e.key]?.watched == true
        val saved = e.copy(watched = done, updatedAt = System.currentTimeMillis())
        _entries.value = _entries.value + (e.key to saved)
        persist()
        if (done && !wasDone && e.key.startsWith("m:")) onFilmFinished?.invoke(saved)
    }

    /**
     * Marks episodes watched or not (2.2), oldest first in [list] so the last one counts as the most
     * recent (it decides "Next episode"), unless [olderThan] puts them all before that time.
     * Entries already saved keep their details.
     */
    fun mark(list: List<WatchEntry>, watched: Boolean, olderThan: Long? = null) {
        if (list.isEmpty()) return
        // [olderThan]: earlier episodes marked in bulk stay older than what you already watched further on.
        val now = (olderThan ?: System.currentTimeMillis()) - list.size - 1
        val changed = list.mapIndexed { i, e ->
            val old = _entries.value[e.key]
            // Watched keeps a position: none means taken off Continue watching (2.17).
            val base = old ?: e
            e.key to base.copy(watched = watched, positionMs = if (watched) base.durationMs.coerceAtLeast(1000) else 0, item = base.item ?: e.item, updatedAt = now + i + 1)
        }
        _entries.value = _entries.value + changed
        persist()
    }

    fun setWatched(key: String, watched: Boolean) {
        val e = _entries.value[key] ?: return
        _entries.value = _entries.value + (key to e.copy(watched = watched, positionMs = if (watched) e.positionMs else 0, updatedAt = System.currentTimeMillis()))
        persist()
    }

    fun remove(key: String) {
        _entries.value = _entries.value - key
        persist()
    }

    /**
     * Takes [key] out of "Continue watching" (and, for a show, its other part-watched episodes),
     * keeping which episodes were watched. For a show's next episode, [key] is the finished one's ([WatchEntry.dismissKey]).
     */
    fun dismiss(key: String) {
        val e = _entries.value[key] ?: return
        val same = _entries.value.values.filter { it.key == key || (e.item != null && it.item?.id == e.item.id && it.inProgress) }
        // A new time, so the change wins when synced.
        val now = System.currentTimeMillis()
        _entries.value = _entries.value + same.associate { it.key to it.copy(positionMs = 0, updatedAt = if (it.key == key) now + 1 else now) }
        persist()
    }

    companion object { private const val DEBRID = "debrid" }
}

/** The last live channels watched, newest first, per profile. */
class RecentChannelsStore(context: Context) {
    private val prefs = context.getSharedPreferences("recent", Context.MODE_PRIVATE)
    private var profileId = ""
    private val _channels = MutableStateFlow<List<Channel>>(emptyList())
    val channels: StateFlow<List<Channel>> = _channels

    fun switchProfile(id: String) {
        profileId = id
        _channels.value = runCatching {
            val a = JSONArray(prefs.getString("r_$id", "[]"))
            (0 until a.length()).map { Channel.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun add(c: Channel) {
        val list = (listOf(c) + _channels.value.filterNot { it.id == c.id }).take(MAX)
        _channels.value = list
        if (profileId.isNotEmpty()) prefs.edit().putString("r_$profileId", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    fun remove(id: String) {
        val list = _channels.value.filterNot { it.id == id }
        _channels.value = list
        if (profileId.isNotEmpty()) prefs.edit().putString("r_$profileId", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    companion object { const val MAX = 12 }
}
