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
        val (sid, ep) = added.first().let { it.substringBeforeLast(':') to it.substringAfterLast(':').toInt() }
        val season = seasons.firstOrNull { it.id == sid } ?: return null
        return Notice.NewEpisodes(show, season, ep, added.size)
    }

    companion object {
        /** Shows on the watchlist or favourites, each once. */
        fun followed(): List<VodItem> =
            (AppGraph.watchlist.items.value + AppGraph.favorites.vod.value)
                .filter { it.kind == VodKind.SERIES }.distinctBy { it.id }.take(40)

        /** Looks up every followed show on the portal and posts a card for each with new episodes. */
        suspend fun checkAll(client: StalkerClient, profileId: String) {
            for (show in followed()) {
                val seasons = runCatching { client.seasons(show) }.getOrNull() ?: continue
                AppGraph.episodes.update(profileId, show, seasons)?.let(Notices::post)
                delay(300)
            }
        }
    }
}
