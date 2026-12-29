package com.novabox.tv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** An episode's own title, plot and picture (a still from it), from the portal or looked up online. */
data class EpisodeText(val title: String, val plot: String, val image: String = "")

/**
 * Episode titles, descriptions and pictures for a show. The portal's own text wins; anything it leaves out
 * is looked up on TVmaze (free, no account) by the show's name, then by season and episode number.
 * Results are kept on the TV for a week so a show's page opens instantly next time.
 */
object EpisodeInfo {
    private const val API = "https://api.tvmaze.com"
    /** Saved lookups from before pictures were kept (2.9) are looked up again. */
    private const val CACHE_VERSION = 2
    private const val KEEP_MS = 7L * 24 * 60 * 60 * 1000
    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private val memory = ConcurrentHashMap<String, Map<String, EpisodeText>>()

    private fun prefs() = AppGraph.appContext.getSharedPreferences("episode_info", Context.MODE_PRIVATE)

    /** "s:e" → text, for every episode TVmaze knows of [show]. Empty when it isn't found or offline. */
    suspend fun online(show: VodItem): Map<String, EpisodeText> = withContext(Dispatchers.IO) {
        val name = cleanName(show.name)
        if (name.isBlank()) return@withContext emptyMap()
        val key = "${name.lowercase()}|${show.year}"
        memory[key]?.let { return@withContext it }
        val p = prefs()
        val saved = p.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (saved != null && saved.optInt("v") == CACHE_VERSION && System.currentTimeMillis() - saved.optLong("at") < KEEP_MS) {
            return@withContext parseCache(saved).also { memory[key] = it }
        }
        val fresh = runCatching { fetch(name, show.year) }.getOrNull()
        if (fresh == null) return@withContext saved?.let(::parseCache).orEmpty()
        p.edit().putString(key, toCache(fresh).toString()).apply()
        memory[key] = fresh
        fresh
    }

    private fun get(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", "Lodestar-TV").build()
        http.newCall(req).execute().use { r -> return if (r.isSuccessful) r.body?.string() else null }
    }

    private fun fetch(name: String, year: String): Map<String, EpisodeText>? {
        val search = get("$API/search/shows".toHttpUrl().newBuilder().addQueryParameter("q", name).build().toString()) ?: return null
        val id = pickShow(JSONArray(search), name, year) ?: return emptyMap()
        val eps = get("$API/shows/$id/episodes?specials=0") ?: return null
        return parseEpisodes(JSONArray(eps))
    }

    private fun norm(s: String) = s.lowercase().replace("&", "and").replace(Regex("""[^\p{L}\p{N}]+"""), "")
    internal fun sameName(a: String, b: String) = norm(a).isNotEmpty() && norm(a) == norm(b)

    /** The search result with the same name: the one that premiered the portal's year, else the top one. */
    internal fun pickShow(results: JSONArray, name: String, year: String): Int? {
        val shows = (0 until results.length()).mapNotNull { results.optJSONObject(it)?.optJSONObject("show") }
        if (shows.isEmpty()) return null
        val y = year.trim().take(4)
        // TVmaze's search is fuzzy: only a show with the same name counts, so another show's plots never appear.
        val pool = shows.filter { sameName(cleanName(it.optString("name")), name) }
        if (pool.isEmpty()) return null
        val byYear = if (y.length == 4) pool.firstOrNull { it.optString("premiered").startsWith(y) } else null
        return (byYear ?: pool.first()).optInt("id").takeIf { it > 0 }
    }

    internal fun parseEpisodes(a: JSONArray): Map<String, EpisodeText> = buildMap {
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val s = o.optInt("season", -1); val e = o.optInt("number", -1)
            if (s < 0 || e < 0) continue
            put("$s:$e", EpisodeText(o.optString("name").takeIf { it != "null" }.orEmpty(), stripHtml(o.optString("summary")), picture(o)))
        }
    }

    /** The small still (250 px wide): enough for the episode row, and quick to load on a TV. */
    private fun picture(o: JSONObject): String {
        val url = o.optJSONObject("image")?.let { i -> i.optString("medium").ifBlank { i.optString("original") } }.orEmpty()
        return if (url.startsWith("http")) url.replaceFirst("http://", "https://") else ""
    }

    /** "EN - The Office (US) [4K] 2005" → "The Office". */
    internal fun cleanName(raw: String): String = raw
        .replace(Regex("""^\s*[A-Z]{2,3}\s*[-|:]\s*"""), "")
        .replace(Regex("""\[[^]]*]|\([^)]*\)"""), " ")
        .replace(Regex("""(?<=\S)\s+(19|20)\d{2}\s*$"""), " ") // a trailing year, but not a title that is only a year ("1923")
        .replace(Regex("""\b(4K|UHD|FHD|HD|SD|HEVC|MULTI|VOSTFR)\b""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""\s+"""), " ").trim().trimEnd('-', '|', ':').trim()

    internal fun stripHtml(s: String): String =
        if (s == "null") "" else s.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ").trim()

    /** A season's number from its name ("Season 2", "S02"); a show with one unnamed season is season 1. */
    fun seasonNumber(season: Season, seasonCount: Int): Int? =
        Regex("""(?i)(?:season|saison|staffel|temporada|s)\s*0*(\d+)""").find(season.name)?.groupValues?.get(1)?.toIntOrNull()
            ?: if (seasonCount == 1) 1 else null

    internal fun toCache(m: Map<String, EpisodeText>) = JSONObject().apply {
        put("at", System.currentTimeMillis())
        put("v", CACHE_VERSION)
        put("eps", JSONObject().apply { m.forEach { (k, v) -> put(k, JSONArray(listOf(v.title, v.plot, v.image))) } })
    }

    internal fun parseCache(o: JSONObject): Map<String, EpisodeText> {
        val eps = o.optJSONObject("eps") ?: return emptyMap()
        return eps.keys().asSequence().associateWith { k -> eps.optJSONArray(k).let { EpisodeText(it?.optString(0).orEmpty(), it?.optString(1).orEmpty(), it?.optString(2).orEmpty()) } }
    }
}
