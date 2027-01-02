package com.novabox.tv.data

import android.content.Context
import com.novabox.tv.ui.nextEpisode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Keeps a show in Continue watching once an episode is finished (2.17), on a card for the episode after it.
 * Which one that is comes from the show's list of episodes; it is remembered here under the finished
 * episode's key, so the card is there at once when Lodestar starts.
 */
class NextUp(context: Context) {
    /** What follows a finished episode; [next] is null after the show's last one. [at]: when it was looked up. */
    data class Follow(val at: Long, val next: WatchEntry?)

    private val prefs = context.getSharedPreferences("next_up", Context.MODE_PRIVATE)
    private var profileId = ""
    private val _known = MutableStateFlow<Map<String, Follow>>(emptyMap())
    val known: StateFlow<Map<String, Follow>> = _known

    fun switchProfile(id: String) {
        profileId = id
        _known.value = runCatching {
            val o = JSONObject(prefs.getString("n_$id", "{}")!!)
            o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { f -> Follow(f.optLong("at"), f.optJSONObject("next")?.let(WatchEntry::fromJson)) } }
        }.getOrDefault(emptyMap())
    }

    /** Saves [found] and drops what is no longer about one of the [finished] episodes. */
    internal fun put(pid: String, finished: List<WatchEntry>, found: Map<String, Follow>) {
        if (pid != profileId) return
        val keys = finished.map { it.key }.toSet()
        val all = (_known.value + found).filterKeys { it in keys }
        if (all == _known.value) return
        _known.value = all
        // The show itself is kept with the finished episode already.
        val o = JSONObject().apply { all.forEach { (k, f) -> put(k, JSONObject().put("at", f.at).apply { f.next?.let { put("next", it.copy(item = null).toJson()) } }) } }
        prefs.edit().putString("n_$pid", o.toString()).apply()
    }

    /** Looks up what follows each finished episode, now and whenever another is finished. Runs until cancelled. */
    suspend fun follow(c: StalkerClient, pid: String, watch: WatchStore, onChanged: () -> Unit) {
        // After its last episode a show is looked at again once per start: it may have new episodes since.
        val lookedAgain = mutableSetOf<String>()
        var asks = 0
        watch.entries.map { finished(it.values) }.distinctUntilChanged { a, b -> a.map { it.key } == b.map { it.key } }.collectLatest { list ->
            if (pid != profileId) return@collectLatest
            put(pid, list, emptyMap())
            for (round in 1..3) {
                var failed = false
                for (f in list) {
                    val item = f.item ?: continue
                    val had = _known.value[f.key]
                    if (had != null && (had.next != null || !lookedAgain.add(f.key))) continue
                    val saved = if (item.episodes.isEmpty()) withContext(Dispatchers.IO) { runCatching { Saved.seasons(c, item) }.getOrNull() } else null
                    var found = saved?.let { after(f, item, it.second, it.first) }
                    // Only a list just fetched says that a show is over. One already known to be over isn't asked about
                    // again: opening its page, or a new-episode check, renews the saved list.
                    if (had == null && found?.next == null && asks < MAX_ASKS) {
                        asks++
                        val (seasons, whole) = runCatching { c.allSeasons(item, atOnce = 2) }.getOrNull() ?: (emptyList<Season>() to false)
                        found = if (whole) after(f, item, seasons, System.currentTimeMillis()) else null
                        if (!whole) failed = true
                        if (whole && seasons.isNotEmpty() && item.episodes.isEmpty()) withContext(Dispatchers.IO) { Saved.saveSeasons(c, item, seasons) }
                        delay(300)
                    }
                    if (found != null && (had == null || found.next != null)) { put(pid, finished(watch.entries.value.values), mapOf(f.key to found)); onChanged() }
                }
                // No answer: asked again a little later.
                if (!failed) break
                delay(RETRY_MS * round)
            }
        }
    }

    companion object {
        /** At most this many shows are asked about per start; the provider turned requests away after too many at once. */
        private const val MAX_ASKS = 15
        private const val RETRY_MS = 20_000L

        /** Each show's latest episode when that one is finished, newest first. */
        internal fun finished(entries: Collection<WatchEntry>): List<WatchEntry> {
            val shows = HashMap<String, VodItem>()
            for (e in entries) if (e.key.startsWith("e:") && e.item != null) shows[e.item.id] = e.item
            val latest = HashMap<String, WatchEntry>()
            for (e in entries) {
                // Opened for a few seconds only: says nothing about where the show is at.
                if (!e.key.startsWith("e:") || !(e.watched || e.inProgress || e.positionMs == 0L)) continue
                // Episodes marked in bulk don't carry their show: it's in the key ("e:show:season:episode", either may hold a ':').
                val show = e.item?.id ?: e.key.removePrefix("e:").let { k ->
                    generateSequence(k.lastIndexOf(':')) { i -> k.lastIndexOf(':', i - 1) }.takeWhile { it > 0 }.map { k.substring(0, it) }.firstOrNull { it in shows }
                } ?: continue
                if (e.updatedAt > (latest[show]?.updatedAt ?: Long.MIN_VALUE)) latest[show] = e
            }
            // No position: taken off Continue watching.
            return latest.mapNotNull { (id, e) -> e.takeIf { it.watched && it.positionMs > 0 && !it.direct && it.episode != null }?.copy(item = e.item ?: shows[id]) }
                .sortedByDescending { it.updatedAt }
        }

        /** What follows [f] in [seasons]; null when [f] isn't listed there, so it can't be told. */
        internal fun after(f: WatchEntry, item: VodItem, seasons: List<Season>, at: Long): Follow? {
            val season = seasons.firstOrNull { f.key == "e:${item.id}:${it.id}:${f.episode}" } ?: return null
            if (f.episode !in season.episodes) return null
            val r = nextEpisode(listOf(f), item, seasons)?.first ?: return Follow(at, null)
            return Follow(at, WatchEntry(r.key, r.title, r.subtitle, r.poster, r.cmd, r.episode, r.direct, 0, 0, 0, false, null))
        }

        /**
         * What Continue watching holds, newest first and once per film or show: what was stopped part-way,
         * and the next episode of a show whose latest one is finished. A show leaves after its last episode.
         */
        fun cards(entries: Collection<WatchEntry>, known: Map<String, Follow>): List<WatchEntry> {
            val done = finished(entries).filter { it.key in known }
            val doneShows = done.mapNotNull { it.item?.id }.toSet()
            val saved = if (done.isEmpty()) emptyMap() else entries.associateBy { it.key }
            val next = done.mapNotNull { f ->
                val n = known.getValue(f.key).next ?: return@mapNotNull null
                // Started before: goes on from there.
                (saved[n.key]?.takeIf { it.inProgress } ?: n).copy(item = f.item, poster = n.poster.ifBlank { f.poster }, updatedAt = f.updatedAt, after = f.key)
            }
            return (entries.filter { it.inProgress && !(it.key.startsWith("e:") && it.item?.id in doneShows) } + next)
                .sortedByDescending { it.updatedAt }
                .distinctBy { e -> e.item?.let { "${it.kind}:${it.id}" } ?: e.key }
        }
    }
}
