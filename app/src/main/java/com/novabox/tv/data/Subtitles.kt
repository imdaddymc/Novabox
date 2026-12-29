package com.novabox.tv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** One line of subtitles, shown from [start] to [end] (ms into the video). */
data class SubLine(val start: Long, val end: Long, val text: String)

/** Reads SubRip (.srt) and WebVTT text, which is all OpenSubtitles is asked for. */
object SubParser {
    private val TIME = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})[,.](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")

    fun parse(raw: String): List<SubLine> {
        val out = mutableListOf<SubLine>()
        val lines = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var i = 0
        while (i < lines.size) {
            val m = TIME.find(lines[i++]) ?: continue
            val g = m.groupValues
            fun at(o: Int) = ((g[o].toLongOrNull() ?: 0) * 3600 + g[o + 1].toLong() * 60 + g[o + 2].toLong()) * 1000 + g[o + 3].padEnd(3, '0').toLong()
            val text = StringBuilder()
            while (i < lines.size && lines[i].isNotBlank() && !TIME.containsMatchIn(lines[i])) {
                if (text.isNotEmpty()) text.append('\n')
                text.append(lines[i++])
            }
            // A missing blank line leaves the next one's number at the end of this text.
            if (i < lines.size && TIME.containsMatchIn(lines[i])) {
                val cut = text.lastIndexOf("\n")
                if (text.substring(cut + 1).trim().toIntOrNull() != null) text.setLength(cut.coerceAtLeast(0))
            }
            val clean = text.toString().replace(Regex("""<[^>]*>|\{\\[^}]*\}"""), "")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim()
            if (clean.isNotEmpty() && at(5) > at(1)) out += SubLine(at(1), at(5), clean)
        }
        return out.sortedBy { it.start }
    }

    /** What to show at [ms]: usually one line, two when they overlap. */
    fun at(lines: List<SubLine>, ms: Long): List<SubLine> {
        var lo = 0; var hi = lines.size
        while (lo < hi) { val mid = (lo + hi) / 2; if (lines[mid].start <= ms) lo = mid + 1 else hi = mid }
        // A long line can still be up under a few later ones.
        return lines.subList((lo - 8).coerceAtLeast(0), lo).filter { ms < it.end }
    }
}

/** What to look for: a film by name and year, or an episode by show, season and number. */
data class SubQuery(val title: String, val year: Int? = null, val season: Int? = null, val episode: Int? = null) {
    val isEpisode get() = episode != null

    companion object {
        fun of(r: PlayRequest.Vod): SubQuery {
            if (r.releaseName.isNotBlank()) {
                val n = ReleaseNames.parse(r.releaseName)
                if (n.title.isNotBlank()) return SubQuery(n.title, n.year.takeIf { !n.isSeries }, n.season, n.episode)
            }
            val raw = r.item?.name?.takeIf { it.isNotBlank() } ?: r.title
            // Providers put the year in its own field or in the name: "EN - Dune (2021) 4K".
            val year = (r.item?.year?.take(4)?.toIntOrNull() ?: Regex("""\b(19|20)\d{2}\b""").findAll(raw).lastOrNull()?.value?.toIntOrNull())?.takeIf { it in 1900..2100 }
            val title = EpisodeInfo.cleanName(raw).ifBlank { raw.trim() }
            val ep = r.episode ?: Regex("""(?i)episode\s*(\d+)""").find(r.subtitle)?.groupValues?.get(1)?.toIntOrNull()
            val episodic = ep != null || r.item?.kind == VodKind.SERIES
            if (!episodic) return SubQuery(title, year)
            val season = Regex("""(?i)(?:season|saison|staffel|temporada|\bs)\s*0*(\d+)""").find(r.subtitle)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            return SubQuery(title, null, season, ep)
        }
    }
}

/** A subtitle file OpenSubtitles offers. */
data class SubResult(val fileId: Long, val release: String, val language: String, val downloads: Int, val hearingImpaired: Boolean, val auto: Boolean,
    /** The film or episode it is for, as OpenSubtitles names it. */
    val title: String = "")

/** Something the viewer can act on, in words. [needsKey]: the API key is missing or refused. */
class SubtitleProblem(message: String, val needsKey: Boolean = false) : Exception(message)

/**
 * Searches and downloads subtitles from OpenSubtitles.com with the viewer's own free API key.
 * Searching is unlimited; downloads are counted by OpenSubtitles per day, and more are allowed
 * with a free account signed in.
 */
class OpenSubtitles(private val settings: SettingsStore, private val base: String = server) {
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val json = "application/json".toMediaType()

    private fun request(url: String) = Request.Builder().url(url)
        .header("Api-Key", settings.openSubsKey).header("Accept", "application/json")
        .header("User-Agent", "Lodestar v" + com.novabox.tv.BuildConfig.VERSION_NAME)

    private fun needKey() {
        if (settings.openSubsKey.isBlank()) throw SubtitleProblem("OpenSubtitles needs a free key first.", needsKey = true)
    }

    private fun problem(code: Int, body: String): SubtitleProblem {
        val said = runCatching { JSONObject(body) }.getOrNull()?.let { it.optString("message").ifBlank { it.optJSONArray("errors")?.optString(0).orEmpty() } }.orEmpty()
        return when (code) {
            406 -> SubtitleProblem(said.ifBlank { "You've used today's free downloads. Try again tomorrow." })
            401, 403 -> SubtitleProblem("OpenSubtitles didn't accept the key. Check it and try again.", needsKey = true)
            429 -> SubtitleProblem("OpenSubtitles is busy. Wait a few seconds and try again.")
            in 500..599 -> SubtitleProblem("OpenSubtitles is having a problem right now (HTTP $code). Try again later.")
            else -> SubtitleProblem("OpenSubtitles said: ${said.ifBlank { "HTTP $code" }}")
        }
    }

    /** Best matches first. */
    suspend fun search(q: SubQuery, language: String): List<SubResult> = withContext(Dispatchers.IO) {
        needKey()
        // They ask for lower-case values in alphabetical order; anything else is redirected.
        val url = "$base/api/v1/subtitles".toHttpUrl().newBuilder().apply {
            q.episode?.let { addQueryParameter("episode_number", "$it") }
            addQueryParameter("languages", language.lowercase())
            addQueryParameter("order_by", "download_count")
            addQueryParameter("query", q.title.lowercase())
            if (q.isEpisode) q.season?.let { addQueryParameter("season_number", "$it") }
            addQueryParameter("type", if (q.isEpisode) "episode" else "movie")
            if (!q.isEpisode) q.year?.let { addQueryParameter("year", "$it") }
        }.build()
        call(request(url.toString()).build()) { parseResults(it) }
            // People's own translations first, then the film of exactly this name over others with it in theirs.
            .sortedWith(compareBy({ it.auto }, { !EpisodeInfo.sameName(it.title.substringBefore(" ("), q.title) }))
    }

    private fun <T> call(r: Request, read: (String) -> T): T {
        val (code, body) = try {
            http.newCall(r).execute().use { it.code to it.body?.string().orEmpty() }
        } catch (e: java.io.IOException) { throw SubtitleProblem("Couldn't reach OpenSubtitles. Check the TV's internet and try again.") }
        if (code !in 200..299) throw problem(code, body)
        return try { read(body) } catch (e: org.json.JSONException) { throw SubtitleProblem("OpenSubtitles sent something Lodestar couldn't read. Try again later.") }
    }

    /** A day's sign-in, or null when no account is set. Returns the token and the server to use with it. */
    private fun signIn(fresh: Boolean): Pair<String, String>? {
        val user = settings.openSubsUser; val pass = settings.openSubsPassword
        if (user.isBlank() || pass.isBlank()) return null
        val who = "$user\n$pass"
        session?.takeIf { !fresh && it.who == who && System.currentTimeMillis() - it.at < 12 * 3600_000L }?.let { return it.token to it.server }
        val body = JSONObject().put("username", user).put("password", pass).toString().toRequestBody(json)
        val o = try { call(request("$base/api/v1/login").post(body).build()) { JSONObject(it) } }
        catch (e: SubtitleProblem) {
            throw if (e.needsKey) SubtitleProblem("OpenSubtitles didn't accept your username or password. Check them in Settings → Subtitles.") else e
        }
        val host = o.optString("base_url")
        // Paid accounts are sent to a server of their own. Only ever one of theirs: the token goes to it.
        val server = if (Regex("""[a-z0-9-]+\.opensubtitles\.com""").matches(host) && base.startsWith("https")) "https://$host" else base
        session = Session(who, o.getString("token"), server, System.currentTimeMillis())
        return session!!.token to server
    }

    /** The subtitle's text. Counts as one of the day's downloads. */
    suspend fun download(fileId: Long): String = withContext(Dispatchers.IO) {
        needKey()
        fun link(fresh: Boolean): String {
            val s = signIn(fresh)
            val body = JSONObject().put("file_id", fileId).put("sub_format", "srt").toString().toRequestBody(json)
            val r = request("${s?.second ?: base}/api/v1/download").post(body)
            if (s != null) r.header("Authorization", "Bearer ${s.first}")
            return call(r.build()) { JSONObject(it).getString("link") }
        }
        val url = try { link(false) } catch (e: SubtitleProblem) {
            // An expired sign-in is refused the same way as a bad key: sign in again once.
            if (!e.needsKey || session == null) throw e
            session = null
            link(true)
        }
        // The file itself comes from a plain link: no key or sign-in goes with it.
        call(Request.Builder().url(url).header("User-Agent", "Lodestar").build()) { it }
    }

    private class Session(val who: String, val token: String, val server: String, val at: Long)
    companion object {
        /** Changed by tests only. */
        internal var server = "https://api.opensubtitles.com"
        @Volatile private var session: Session? = null
        internal fun forget() { session = null }

        internal fun parseResults(body: String): List<SubResult> {
            val a = JSONObject(body).optJSONArray("data") ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val at = a.optJSONObject(i)?.optJSONObject("attributes") ?: return@mapNotNull null
                val files = at.optJSONArray("files") ?: return@mapNotNull null
                // A film split over several files wouldn't fit a single video.
                if (files.length() != 1) return@mapNotNull null
                val f = files.optJSONObject(0) ?: return@mapNotNull null
                val id = f.optLong("file_id").takeIf { it > 0 } ?: return@mapNotNull null
                fun text(o: JSONObject, k: String) = if (o.isNull(k)) "" else o.optString(k)
                SubResult(id, text(at, "release").ifBlank { text(f, "file_name") }.ifBlank { "Subtitle ${i + 1}" }.trim(), text(at, "language"),
                    at.optInt("download_count"), at.optBoolean("hearing_impaired"), at.optBoolean("ai_translated") || at.optBoolean("machine_translated"),
                    at.optJSONObject("feature_details")?.let { d ->
                        val show = text(d, "parent_title")
                        if (show.isNotBlank()) show + " (S${d.optInt("season_number")} E${d.optInt("episode_number")})"
                        else text(d, "title") + (d.optInt("year").takeIf { it > 0 }?.let { " ($it)" } ?: "")
                    }.orEmpty())
            }
        }
    }
}

/**
 * Subtitles found online, kept on the TV per film or episode, so watching the rest later doesn't use
 * another download. The oldest go once there are more than [MAX].
 */
class FoundSubtitles(context: Context) {
    data class Found(val label: String, val lines: List<SubLine>, val shiftMs: Long, val on: Boolean)

    private val dir = File(context.filesDir, "subtitles")
    private fun file(key: String) = File(dir, SyncFormat.hash(key).replace("-", "m") + ".json")

    fun load(key: String): Found? = if (key.isBlank()) null else runCatching {
        val o = JSONObject(file(key).readText())
        if (o.getString("key") != key) return null
        Found(o.getString("label"), SubParser.parse(o.getString("text")), o.optLong("shift"), o.optBoolean("on", true))
    }.getOrNull()

    fun save(key: String, label: String, text: String) {
        if (key.isBlank()) return
        runCatching {
            dir.mkdirs()
            file(key).writeText(JSONObject().put("key", key).put("label", label).put("text", text).put("on", true).toString())
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MAX)?.forEach { it.delete() }
        }
    }

    /** Remembers the timing change, and whether they're showing. */
    fun update(key: String, shiftMs: Long, on: Boolean) {
        if (key.isBlank()) return
        runCatching { file(key).let { f -> if (f.exists()) f.writeText(JSONObject(f.readText()).put("shift", shiftMs).put("on", on).toString()) } }
    }

    companion object { const val MAX = 60 }
}

/** Languages offered for the online search: OpenSubtitles' code and the name shown. */
object SubLanguages {
    val ALL = listOf(
        "en" to "English", "ar" to "Arabic", "bn" to "Bengali", "bg" to "Bulgarian", "zh-cn" to "Chinese (simplified)", "zh-tw" to "Chinese (traditional)",
        "hr" to "Croatian", "cs" to "Czech", "da" to "Danish", "nl" to "Dutch", "fi" to "Finnish", "fr" to "French", "de" to "German", "el" to "Greek",
        "he" to "Hebrew", "hi" to "Hindi", "hu" to "Hungarian", "id" to "Indonesian", "it" to "Italian", "ja" to "Japanese", "ko" to "Korean",
        "ms" to "Malay", "ml" to "Malayalam", "no" to "Norwegian", "fa" to "Persian", "pl" to "Polish", "pt-pt" to "Portuguese", "pt-br" to "Portuguese (Brazil)",
        "ro" to "Romanian", "ru" to "Russian", "sr" to "Serbian", "es" to "Spanish", "sv" to "Swedish", "ta" to "Tamil", "te" to "Telugu", "th" to "Thai",
        "tr" to "Turkish", "uk" to "Ukrainian", "ur" to "Urdu", "vi" to "Vietnamese",
    )
    fun name(code: String) = ALL.firstOrNull { it.first == code }?.second ?: code.uppercase()
    fun default(): String = java.util.Locale.getDefault().language.let { l -> ALL.firstOrNull { it.first == l }?.first } ?: "en"
}
