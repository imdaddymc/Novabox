package com.novabox.tv.data

import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

/** A card shown in the top-right corner of the home and details screens. */
sealed interface Notice {
    /** A film on the watchlist was watched to the end and taken off it. */
    data class FilmFinished(val item: VodItem) : Notice
    /** [first] is the earliest new episode; [count] how many appeared. */
    data class NewEpisodes(val show: VodItem, val season: Season, val first: Int, val count: Int) : Notice
    /** The provider plan runs out at [end], within a week (2.7). */
    data class PlanEnding(val profileId: String, val end: Long) : Notice
}

object Notices {
    private val _queue = MutableStateFlow<List<Notice>>(emptyList())
    val queue: StateFlow<List<Notice>> = _queue

    fun post(n: Notice) { if (n !in _queue.value) _queue.value = _queue.value + n }
    fun dismiss(n: Notice) { _queue.value = _queue.value - n }
    fun clear() { _queue.value = emptyList() }
}

/**
 * Remembers which episodes each followed show (on the watchlist or a favourite) had, per profile,
 * and reports the ones that appeared since. The first look at a show only records what is there.
 */
class EpisodeTracker(context: Context) {
    private val prefs = context.getSharedPreferences("episodes", Context.MODE_PRIVATE)

    /** Episodes as "seasonId:number". Returns the new ones as a notice, or null. */
    fun update(profileId: String, show: VodItem, seasons: List<Season>): Notice.NewEpisodes? {
        val current = seasons.flatMap { s -> s.episodes.map { "${s.id}:$it" } }
        if (current.isEmpty()) return null
        val key = "k_${profileId}_${show.kind}_${show.id}"
        val known = prefs.getString(key, null)?.let { raw ->
            runCatching { JSONArray(raw).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }.getOrNull()
        }
        prefs.edit().putString(key, JSONArray(current).toString()).apply()
        if (known == null) return null
        val added = current.filterNot { it in known }
        if (added.isEmpty()) return null
        addFresh(profileId, show, added)
        val (sid, ep) = added.first().let { it.substringBeforeLast(':') to it.substringAfterLast(':').toInt() }
        val season = seasons.firstOrNull { it.id == sid } ?: return null
        return Notice.NewEpisodes(show, season, ep, added.size)
    }

    /** A followed show with episodes that appeared since you last looked (2.3, Series → New episodes). */
    data class FreshShow(val show: VodItem, val episodes: List<String>, val at: Long)

    private val _fresh = MutableStateFlow<List<FreshShow>>(emptyList())
    /** The active profile's shows with new episodes, newest first (see [load]). */
    val fresh: StateFlow<List<FreshShow>> = _fresh
    private var loadedFor: String? = null

    private fun read(profileId: String): List<FreshShow> = runCatching {
        val a = JSONArray(prefs.getString("n_$profileId", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val eps = o.getJSONArray("eps").let { e -> (0 until e.length()).map { e.getString(it) } }
            FreshShow(VodItem.fromJson(o.getJSONObject("show")), eps, o.optLong("at"))
        }
    }.getOrDefault(emptyList())

    private fun write(profileId: String, list: List<FreshShow>) {
        val a = JSONArray(list.map { f -> org.json.JSONObject().put("show", f.show.toJson()).put("eps", JSONArray(f.episodes)).put("at", f.at) })
        prefs.edit().putString("n_$profileId", a.toString()).apply()
        if (loadedFor == profileId) _fresh.value = list
    }

    /** Shows the profile's list; drops entries older than 30 days. */
    fun load(profileId: String) {
        loadedFor = profileId
        val month = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        _fresh.value = read(profileId).filter { it.at >= month }
    }

    private fun addFresh(profileId: String, show: VodItem, added: List<String>) {
        val old = read(profileId)
        val prev = old.firstOrNull { it.show.id == show.id && it.show.kind == show.kind }
        val merged = FreshShow(show, ((prev?.episodes ?: emptyList()) + added).distinct(), System.currentTimeMillis())
        write(profileId, listOf(merged) + old.filterNot { it === prev })
    }

    /** Takes [show] off New episodes. */
    fun dismissFresh(profileId: String, show: VodItem) {
        write(profileId, read(profileId).filterNot { it.show.id == show.id && it.show.kind == show.kind })
    }

    companion object {
        /** Shows on the watchlist or favourites, each once. */
        fun followed(): List<VodItem> =
            (AppGraph.watchlist.items.value + AppGraph.favorites.vod.value)
                .filter { it.kind == VodKind.SERIES }.distinctBy { it.id }.take(40)

        /** Looks up every followed show on the portal and posts a card for each with new episodes. */
        suspend fun checkAll(client: StalkerClient, profileId: String) {
            for (show in followed()) {
                val (seasons, whole) = runCatching { client.allSeasons(show, atOnce = 2) }.getOrNull() ?: continue
                // So the page a "new episode" card opens already has it.
                if (whole && show.episodes.isEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Saved.saveSeasons(client, show, seasons) }
                AppGraph.episodes.update(profileId, show, seasons)?.let(Notices::post)
                delay(300)
            }
        }
    }
}
