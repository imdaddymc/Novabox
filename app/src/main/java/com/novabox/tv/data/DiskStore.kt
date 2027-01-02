package com.novabox.tv.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Small things kept on the TV between launches, so they show at once while fresh ones are fetched (2.16).
 * Each is a gzipped file named after its key; the ones used longest ago go first once there are more than [max].
 * Call off the main thread.
 */
class DiskStore(private val name: String, private val max: Int) {
    data class Saved(val at: Long, val json: JSONObject)

    private fun dir() = File(AppGraph.appContext.filesDir, name).apply { mkdirs() }
    private fun file(key: String) = File(dir(), StalkerClient.sha1(key) + ".gz")

    fun read(key: String): Saved? = runCatching {
        val f = file(key)
        if (!f.isFile) return null
        val o = JSONObject(GZIPInputStream(f.inputStream()).use { String(it.readBytes()) })
        f.setLastModified(System.currentTimeMillis())
        Saved(o.optLong("at"), o.getJSONObject("v"))
    }.getOrNull()

    @Synchronized
    fun write(key: String, v: JSONObject, at: Long = System.currentTimeMillis()) {
        runCatching {
            val b = ByteArrayOutputStream()
            GZIPOutputStream(b).use { it.write(JSONObject().put("at", at).put("v", v).toString().toByteArray()) }
            val tmp = File(dir(), "tmp")
            tmp.writeBytes(b.toByteArray())
            tmp.renameTo(file(key))
            val all = dir().listFiles { f -> f.name.endsWith(".gz") }.orEmpty()
            if (all.size > max) all.sortedBy { it.lastModified() }.take(all.size - max).forEach { it.delete() }
        }
    }
}

/** What [DiskStore] keeps: the first posters of each category, each show's seasons, and the TV guide. */
object Saved {
    private val posters = DiskStore("posters", 120)
    private val shows = DiskStore("shows", 80)
    private val guide = DiskStore("guide", 4)

    fun posters(p: Profile, list: String): List<VodItem> = posters.read("${ListCache.ownerOf(p)}|$list")?.json?.optJSONArray("items")
        ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(VodItem::fromJson) } }.orEmpty()

    fun savePosters(p: Profile, list: String, items: List<VodItem>) =
        posters.write("${ListCache.ownerOf(p)}|$list", JSONObject().put("items", JSONArray(items.map { it.toJson() })))

    /** A show's seasons and when they were fetched. */
    fun seasons(client: StalkerClient, show: VodItem): Pair<Long, List<Season>>? =
        shows.read(showKey(client, show))?.let { s -> s.at to seasonsFrom(s.json) }?.takeIf { it.second.isNotEmpty() }

    fun saveSeasons(client: StalkerClient, show: VodItem, list: List<Season>) = shows.write(showKey(client, show), seasonsJson(list))

    private fun showKey(c: StalkerClient, v: VodItem) = "${ListCache.ownerOf(c.profile)}|${v.source}|${v.id}"

    /** [rows]: each channel's programmes and when they were asked for. */
    fun saveGuide(p: Profile, rows: Map<String, Pair<Long, List<EpgEntry>>>) = guide.write(ListCache.ownerOf(p), guideJson(rows))

    /** The saved guide without what has already ended; a channel with nothing left is left out. */
    fun guide(p: Profile, now: Long = System.currentTimeMillis()): Map<String, Pair<Long, List<EpgEntry>>> =
        guide.read(ListCache.ownerOf(p))?.let { guideFrom(it.json, now) }.orEmpty()

    internal fun guideJson(rows: Map<String, Pair<Long, List<EpgEntry>>>) = JSONObject().apply {
        rows.forEach { (id, r) ->
            put(id, JSONObject().put("at", r.first).put("e", JSONArray().apply {
                r.second.forEach { put(JSONArray().put(it.title).put(it.description.take(400)).put(it.start).put(it.end)) }
            }))
        }
    }

    internal fun guideFrom(o: JSONObject, now: Long): Map<String, Pair<Long, List<EpgEntry>>> = buildMap {
        for (id in o.keys()) {
            val r = o.optJSONObject(id) ?: continue
            val a = r.optJSONArray("e") ?: continue
            val list = (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { EpgEntry(it.optString(0), it.optString(1), it.optLong(2), it.optLong(3)) } }.filter { it.end > now }
            if (list.isNotEmpty()) put(id, r.optLong("at") to list)
        }
    }

    internal fun seasonsJson(list: List<Season>) = JSONObject().put("s", JSONArray().apply {
        list.forEach { s ->
            put(JSONObject().put("id", s.id).put("name", s.name).put("cmd", s.cmd).put("eps", JSONArray(s.episodes))
                .put("cmds", JSONObject().apply { s.episodeCmds.forEach { (k, v) -> put("$k", v) } })
                .put("min", JSONObject().apply { s.episodeMinutes.forEach { (k, v) -> put("$k", v) } })
                .put("text", JSONObject().apply { s.episodeText.forEach { (k, v) -> put("$k", JSONArray().put(v.title).put(v.plot).put(v.image)) } }))
        }
    })

    internal fun seasonsFrom(o: JSONObject): List<Season> {
        val a = o.optJSONArray("s") ?: return emptyList()
        fun <T> map(m: JSONObject?, f: (JSONObject, String) -> T): Map<Int, T> = m?.keys()?.asSequence()?.associate { it.toInt() to f(m, it) }.orEmpty()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { s ->
            val eps = s.optJSONArray("eps")
            Season(
                s.optString("id"), s.optString("name"), s.optString("cmd"), (0 until (eps?.length() ?: 0)).map { eps!!.optInt(it) },
                map(s.optJSONObject("cmds")) { m, k -> m.optString(k) }, map(s.optJSONObject("min")) { m, k -> m.optInt(k) },
                map(s.optJSONObject("text")) { m, k -> m.optJSONArray(k).let { t -> EpisodeText(t?.optString(0).orEmpty(), t?.optString(1).orEmpty(), t?.optString(2).orEmpty()) } },
            )
        }
    }
}
