package com.novabox.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit

open class PortalException(msg: String) : Exception(msg)
/** The portal answered and turned this box down (MAC unknown or blocked, login rejected). */
class PortalRefused(msg: String) : PortalException(msg)
/** The portal answered with an HTTP error status. */
class PortalHttpException(val code: Int) : PortalException("HTTP $code")

/**
 * The provider wouldn't hand out a stream link (2.5.1). [reason] is what it said, in plain words;
 * [waitMs] is how long Lodestar holds off before asking again, so a refusing portal isn't hammered.
 */
class LinkRefused(val reason: String, val waitMs: Long) : PortalException(reason)

/** Why a link was refused, and whether it's about the whole account (then all requests hold off) or just this item. */
data class LinkProblem(val reason: String, val accountWide: Boolean = true)

/**
 * Client for Stalker / Ministra middleware portals (the protocol MAG set-top boxes use).
 * Logs in with the MAC address, then exposes live TV, VOD, series, EPG and stream links.
 */
class StalkerClient(val profile: Profile) {

    private val http = Net.client()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val mac = profile.mac.trim().uppercase()
    private val model = profile.stbModel.ifBlank { "MAG250" }
    val serial = profile.serial.ifBlank { defaultSerial(mac) }
    private val deviceId = profile.deviceId.ifBlank { defaultDeviceId(mac) }
    private val deviceId2 = profile.deviceId2.ifBlank { deviceId }
    private val signature = profile.signature.ifBlank { sha256(serial + mac).uppercase() }

    val userAgent: String = profile.userAgent.ifBlank { Profile.defaultUserAgent(model) }

    private var endpoint: String = ""
    private var referer: String = ""
    @Volatile private var token: String = ""
    private val loginMutex = Mutex()
    var loggedIn = false
    /** The plan's end date from the login answer, for portals whose account page leaves it out. */
    @Volatile private var profileEnd: Long? = null
    // The endpoint that worked last: a login after the session expired goes straight back to it
    // instead of sweeping every possible address (each sweep is several requests to the provider).
    @Volatile private var knownEndpoint: String? = null
    // A failed login is remembered for a while: anything that needs the portal meanwhile gets the
    // same answer without asking again.
    @Volatile private var loginFailure: Pair<Long, Exception>? = null
    // Stream-link refusals (2.5.1): until [refusedUntil] no new link is asked for; each refusal in a
    // row doubles the wait (30 s, 1, 2, 4, then 5 min). A link handed out clears it.
    @Volatile private var refusal: LinkRefused? = null
    @Volatile private var refusedUntil = 0L
    @Volatile private var refusalsInRow = 0
        private set

    /** Headers the stream servers usually expect too. */
    fun playbackHeaders(): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        put("X-User-Agent", "Model: $model; Link: Ethernet")
        put("Cookie", cookie())
        if (referer.isNotEmpty()) put("Referer", referer)
    }

    // The MAC goes in plain (colons are allowed in cookies): PHP portals read it either way, but some
    // panels match the raw Cookie header and can't find an encoded MAC.
    private fun cookie() = "mac=$mac; stb_lang=${profile.language}; timezone=${enc(profile.timezone)}"

    // ---------------------------------------------------------------- login

    private fun normalize(url: String): String {
        var u = url.trim()
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        u = u.removeSuffix("index.html")
        if (!u.endsWith("/")) u += "/"
        return u
    }

    /** Works out the possible load.php / portal.php endpoints for what the user typed. */
    private fun candidateEndpoints(url: String): List<String> {
        val u = normalize(url)
        val host = u.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}:${it.port}/" } ?: u
        val out = LinkedHashSet<String>()
        if (u.endsWith(".php/") ) out += u.removeSuffix("/")
        if (u.contains("/stalker_portal/")) {
            out += u.substringBefore("/stalker_portal/") + "/stalker_portal/server/load.php"
        }
        if (u.contains("/c/")) {
            val base = u.substringBefore("/c/") + "/"
            out += base + "portal.php"
            out += base + "server/load.php"
        }
        out += u + "portal.php"
        out += u + "server/load.php"
        out += host + "portal.php"
        out += host + "stalker_portal/server/load.php"
        out += host + "server/load.php"
        return out.toList()
    }

    suspend fun login() = withContext(Dispatchers.IO) { loginMutex.withLock {
        if (loggedIn) return@withLock
        loginFailure?.let { (at, e) -> if (System.currentTimeMillis() - at < LOGIN_RETRY_MS) throw e }
        try { loginOnce() } catch (e: Exception) {
            loginFailure = System.currentTimeMillis() to e
            throw e
        }
        loginFailure = null
    } }

    private fun loginOnce() {
        val errors = mutableListOf<String>()
        for (ep in knownEndpoint?.let { listOf(it) } ?: candidateEndpoints(profile.portalUrl)) {
            try {
                endpoint = ep
                referer = if (ep.contains("/stalker_portal/")) ep.substringBefore("server/load.php") + "c/"
                else normalize(profile.portalUrl).let { if (it.contains("/c/")) it else ep.substringBeforeLast("/") + "/c/" }
                token = ""
                val hs = rawCall(mapOf("type" to "stb", "action" to "handshake", "token" to "", "prehash" to "0"))
                val js = hs.optJSONObject("js") ?: throw PortalException("no handshake")
                token = js.optString("token")
                if (token.isEmpty()) throw PortalException("empty token")
                getProfile()
                loggedIn = true
                knownEndpoint = ep
                return
            } catch (e: PortalSays) {
                loggedIn = false
                throw PortalRefused(e.message ?: "The portal refused this device")
            } catch (e: Exception) {
                errors += "${ep}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        loggedIn = false
        throw PortalException("Could not log in to the portal. Check the URL, and that your provider has registered this MAC address: $mac\n" + errors.take(3).joinToString("\n"))
    }

    private fun getProfile() {
        val metrics = JSONObject().apply {
            put("mac", mac); put("sn", serial); put("model", model); put("type", "STB"); put("uid", deviceId); put("random", "")
        }.toString()
        val r = rawCall(
            mapOf(
                "type" to "stb", "action" to "get_profile", "hd" to "1",
                "ver" to profile.firmware.ifBlank { Profile.DEFAULT_FIRMWARE },
                "num_banks" to "2", "sn" to serial, "stb_type" to model, "client_type" to "STB",
                "image_version" to profile.imageVersion.ifBlank { Profile.DEFAULT_IMAGE_VERSION }, "video_out" to "hdmi", "device_id" to deviceId, "device_id2" to deviceId2,
                "signature" to signature, "auth_second_step" to "1", "hw_version" to profile.hwVersion.ifBlank { Profile.DEFAULT_HW_VERSION },
                "not_valid_token" to "0", "metrics" to metrics, "hw_version_2" to sha1(mac),
                "timestamp" to (System.currentTimeMillis() / 1000).toString(), "api_signature" to "262", "prehash" to "",
            )
        )
        val js = r.optJSONObject("js")
        profileEnd = PlanEnd.find(js)
        // Some portals ask for a login + password on top of the MAC.
        if (profile.login.isNotBlank() && (js == null || js.optInt("status", 0) == 2 || js.optString("id").isEmpty())) {
            val a = rawCall(
                mapOf(
                    "type" to "stb", "action" to "do_auth", "login" to profile.login, "password" to profile.password,
                    "device_id" to deviceId, "device_id2" to deviceId2,
                )
            )
            if (a.opt("js") == false) throw PortalSays("Login or password rejected")
        }
        if (js != null && js.has("blocked") && js.optString("blocked") == "1") throw PortalSays("This MAC address ($mac) is blocked by the portal")
        // Portals answer an unknown MAC with a message and no account id; show it instead of carrying on.
        val msg = js?.let { it.optString("msg").ifBlank { it.optString("block_msg") } }?.takeIf { it.isNotBlank() && it != "null" }
        if (js != null && msg != null && js.optString("id").let { it.isBlank() || it == "null" } && profile.login.isBlank()) {
            throw PortalSays("The portal says: $msg\nMAC sent: $mac")
        }
    }

    // ---------------------------------------------------------------- transport

    private fun rawCall(params: Map<String, String>, job: kotlinx.coroutines.Job? = null): JSONObject {
        val url = endpoint.toHttpUrlOrNull()?.newBuilder()?.apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
            addQueryParameter("JsHttpRequest", "1-xml")
        }?.build() ?: throw PortalException("Invalid portal URL")
        val req = Request.Builder().url(url)
            .header("User-Agent", userAgent)
            .header("X-User-Agent", "Model: $model; Link: Ethernet")
            .header("Cookie", cookie())
            .header("Referer", referer)
            .header("Accept", "*/*")
            .apply { if (token.isNotEmpty()) header("Authorization", "Bearer $token") }
            .build()
        // A cancelled caller (a guide row's 20 s limit, a scrolled-past channel) aborts the request instead of
        // waiting out OkHttp's own 40 s read timeout on a blocked IO thread.
        val httpCall = http.newCall(req)
        val cancel = job?.invokeOnCompletion { if (it != null) httpCall.cancel() }
        try { httpCall.execute() } finally { cancel?.dispose() }.use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401 || body.contains("Authorization failed", ignoreCase = true)) throw AuthExpired()
            if (!resp.isSuccessful) throw PortalHttpException(resp.code)
            val start = body.indexOf('{')
            if (start < 0) throw PortalException("Unexpected response from portal")
            return JSONObject(body.substring(start))
        }
    }

    private class AuthExpired : Exception("Authorization failed")
    /** The portal itself answered and refused this device: no point trying other endpoints. */
    /** The portal refused this box (unknown or blocked MAC): its own words. */
    class PortalSays(msg: String) : Exception(msg)

    /** Calls the portal, logging in again once if the session expired. */
    private suspend fun call(params: Map<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val job = coroutineContext[kotlinx.coroutines.Job]
        if (!loggedIn) login()
        val used = token
        try {
            rawCall(params, job)
        } catch (e: AuthExpired) {
            // Several requests at once can all be told the session ended: only the first logs in again (2.16).
            synchronized(this@StalkerClient) { if (token == used) { loggedIn = false; token = "" } }
            login()
            rawCall(params, job)
        }
    }

    // ---------------------------------------------------------------- account

    suspend fun accountInfo(): AccountInfo {
        val js = call(mapOf("type" to "account_info", "action" to "get_main_info")).optJSONObject("js")
        val fields = mutableListOf<Pair<String, String>>()
        fields += "MAC" to mac
        js?.keys()?.forEach { k ->
            val v = js.optString(k)
            if (v.isNotBlank() && v != "null") fields += k.replace('_', ' ').replaceFirstChar { it.uppercase() } to v
        }
        return AccountInfo(fields, PlanEnd.find(js) ?: profileEnd)
    }

    suspend fun keepAlive() {
        runCatching {
            call(mapOf("type" to "watchdog", "action" to "get_events", "event_active_id" to "0", "init" to "0", "cur_play_type" to "1"))
        }
    }

    // ---------------------------------------------------------------- live TV

    suspend fun liveGenres(): List<Genre> {
        val js = call(mapOf("type" to "itv", "action" to "get_genres")).optJSONArray("js") ?: JSONArray()
        return (0 until js.length()).mapNotNull { i ->
            js.optJSONObject(i)?.let { Genre(it.optString("id"), it.optString("title").ifBlank { "Unnamed" }) }
        }.filter { it.id != "*" && it.id.isNotBlank() }.distinctBy { it.id }
    }

    suspend fun allChannels(): List<Channel> {
        val list = runCatching {
            val js = call(mapOf("type" to "itv", "action" to "get_all_channels")).optJSONObject("js")
            parseChannels(js?.optJSONArray("data"))
        }.getOrDefault(emptyList())
        if (list.isNotEmpty()) return list
        // Fallback: page through the ordered list.
        val out = mutableListOf<Channel>()
        var p = 1
        while (p < 200) {
            val page = runCatching {
                call(
                    mapOf("type" to "itv", "action" to "get_ordered_list", "genre" to "*", "force_ch_link_check" to "", "fav" to "0", "sortby" to "number", "hd" to "0", "p" to "$p")
                )
            }
            // Keep the pages already loaded if a later one fails.
            val js = (if (out.isEmpty()) page.getOrThrow() else page.getOrNull())?.optJSONObject("js") ?: break
            val items = parseChannels(js.optJSONArray("data")).map { if (it.id.matches(Regex("n\\d+"))) it.copy(id = "p$p-${it.id}") else it }
            out += items
            val total = js.optInt("total_items")
            if (items.isEmpty() || out.size >= total) break
            p++
        }
        return out.distinctBy { it.id }
    }

    private fun parseChannels(a: JSONArray?): List<Channel> {
        a ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            Channel(
                // Lists are keyed by id, and a repeated id would crash them: some portals send blanks or repeats.
                id = o.optString("id").ifBlank { "n$i" },
                name = o.optString("name").trim(),
                number = o.optString("number").toIntOrNull() ?: (i + 1),
                cmd = o.optString("cmd"),
                logo = absolute(o.optString("logo")),
                genreId = o.optString("tv_genre_id"),
                useTmpLink = o.optString("use_http_tmp_link") == "1",
            )
        }.distinctBy { it.id }.sortedBy { it.number }
    }

    suspend fun shortEpg(channelId: String, size: Int = 10): List<EpgEntry> {
        val r = call(mapOf("type" to "itv", "action" to "get_short_epg", "ch_id" to channelId, "size" to "$size"))
        val a = r.optJSONArray("js") ?: r.optJSONObject("js")?.optJSONArray("data") ?: JSONArray()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            EpgEntry(
                title = o.optString("name"),
                description = o.optString("descr"),
                start = o.optLong("start_timestamp") * 1000,
                end = o.optLong("stop_timestamp") * 1000,
            )
        }
    }

    /**
     * The guide for every channel at once (Ministra's get_epg_info), [hours] ahead: channel id to
     * its programmes. Empty if the portal doesn't offer it.
     */
    suspend fun epgForAll(hours: Int = 3): Map<String, List<EpgEntry>> {
        val r = call(mapOf("type" to "itv", "action" to "get_epg_info", "period" to "$hours"))
        val data = r.optJSONObject("js")?.optJSONObject("data") ?: return emptyMap()
        val out = mutableMapOf<String, List<EpgEntry>>()
        for (id in data.keys()) {
            val a = data.optJSONArray(id) ?: continue
            out[id] = (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                EpgEntry(o.optString("name"), o.optString("descr"), o.optLong("start_timestamp") * 1000, o.optLong("stop_timestamp") * 1000)
            }.filter { it.end > it.start }.sortedBy { it.start }
        }
        return out
    }

    suspend fun liveLink(c: Channel, fast: Boolean = false): String {
        // Faster zapping (2.0.2): a channel that needs no temporary link and already carries a real
        // stream address plays straight away, skipping a round trip to the portal. A failure falls
        // back to asking the portal (the player's retry calls this without [fast]).
        val plain = cleanCmd(c.cmd)
        val playable = plain.startsWith("http") && !isPlaceholder(plain)
        if (fast && !c.useTmpLink && playable) return plain
        // 2.5.1: when the portal refuses, the channel's own address is used only if it's a real one;
        // a placeholder (http://localhost/ch/123) can never play, so the provider's reason is shown
        // instead of retrying it.
        return try {
            createLink(mapOf("type" to "itv", "action" to "create_link", "cmd" to c.cmd, "series" to "", "forced_storage" to "undefined", "disable_ad" to "0", "download" to "0", "force_ch_link_check" to "0"))
        } catch (e: LinkRefused) {
            if (playable) plain else throw e
        }
    }

    /** Seconds before Lodestar will ask the provider for a stream link again (0 when it may now). */
    fun linkWaitSeconds(): Int = ((refusedUntil - System.currentTimeMillis()).coerceAtLeast(0) / 1000).toInt()

    /**
     * Asks the portal for a stream link. A refusal (an HTTP error, an error code in the answer, an
     * empty or placeholder link, or a failed login) becomes a [LinkRefused] in plain words, and holds
     * off further requests for a while so retries don't make the provider block the box.
     */
    private suspend fun createLink(params: Map<String, String>): String {
        if (System.currentTimeMillis() < refusedUntil) refusal?.let { throw LinkRefused(it.reason, refusedUntil - System.currentTimeMillis()) }
        val js = try {
            call(params).optJSONObject("js")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: java.io.IOException) {
            // The provider couldn't be reached at all: not a refusal, no hold-off.
            throw PortalException("Couldn't reach your provider (${e.message ?: e.javaClass.simpleName}). Check the TV's internet connection.")
        } catch (e: Exception) {
            // A film or episode whose file is gone answers 404 for that one item (2.4.1): other copies may play.
            if (params["type"] == "vod" && e is PortalHttpException && e.code == 404)
                throw refused(LinkProblem("Your provider couldn't find this video's file (HTTP 404). It may have been removed; try another copy or try again later.", accountWide = false))
            throw refused(LinkProblem(refusalReason(e)))
        }
        val link = cleanCmd(js?.optString("cmd").orEmpty().takeUnless { it == "null" }.orEmpty())
        val why = linkError(js)
        if (why != null || link.isBlank() || isPlaceholder(link)) {
            throw refused(why ?: LinkProblem("Your provider didn't give a stream address for this (it sent back an empty link). This usually means the account is blocked for a while, the subscription has ended, or the same account is in use on another device."))
        }
        refusal = null; refusedUntil = 0L; refusalsInRow = 0
        return link
    }

    private fun refused(p: LinkProblem): LinkRefused {
        // Only for this channel or film (off air, not in the package): other ones can still be asked for.
        if (!p.accountWide) return LinkRefused(p.reason, 0)
        val wait = (REFUSAL_WAIT_MS shl refusalsInRow.coerceAtMost(4)).coerceAtMost(REFUSAL_MAX_WAIT_MS)
        refusalsInRow++
        refusedUntil = System.currentTimeMillis() + wait
        return LinkRefused(p.reason, wait).also { refusal = it }
    }

    // ---------------------------------------------------------------- VOD + series

    private fun type(kind: VodKind) = if (kind == VodKind.MOVIE) "vod" else "series"

    suspend fun vodCategories(kind: VodKind): List<Genre> {
        val own = categoriesOf(type(kind))
        // Some portals file TV shows under Movies (VOD): those categories move to the Series tab.
        val vod = if (kind == VodKind.SERIES) runCatching { categoriesOf("vod") }.getOrDefault(emptyList()) else own
        return when (kind) {
            VodKind.MOVIE -> own.filterNot { isShowCategory(it.title) }
            VodKind.SERIES -> own + vod.filter { isShowCategory(it.title) }.map { it.copy(id = VOD_PREFIX + it.id) }
        }.distinctBy { it.id }
    }

    private suspend fun categoriesOf(type: String): List<Genre> {
        val js = call(mapOf("type" to type, "action" to "get_categories")).optJSONArray("js") ?: JSONArray()
        return (0 until js.length()).mapNotNull { i ->
            js.optJSONObject(i)?.let { Genre(it.optString("id"), it.optString("title").ifBlank { "Unnamed" }) }
        }.filter { it.id.isNotBlank() }.distinctBy { it.id }
    }

    /**
     * One page of a category. Films and shows are kept apart: shows a portal lists under Movies are
     * left out of the Movies tab (unless [keepShows]) and appear in the Series tab through their category.
     */
    suspend fun vodPage(kind: VodKind, categoryId: String, page: Int, search: String = "", keepShows: Boolean = false, az: Boolean = false, letter: Char? = null): Page<VodItem> {
        val fromVod = categoryId.startsWith(VOD_PREFIX)
        val cat = categoryId.removePrefix(VOD_PREFIX)
        val params = mutableMapOf(
            "type" to if (fromVod) "vod" else type(kind), "action" to "get_ordered_list", "category" to cat.ifBlank { "*" },
            "genre" to "*", "sortby" to if (az) "name" else "added", "hd" to "0", "fav" to "0", "p" to "$page",
        )
        if (search.isNotBlank()) params["search"] = search
        // Ministra's own "starts with" filter (2.6). Portals that ignore it are filtered on our side.
        if (letter != null && letter in 'A'..'Z') params["abc"] = "$letter"
        val js = call(params).optJSONObject("js") ?: return Page(emptyList(), 0, page, 0)
        val a = js.optJSONArray("data") ?: JSONArray()
        var items = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { parseVod(it, if (fromVod) VodKind.MOVIE else kind, categoryId) } }
        if (fromVod) items = items.map { it.copy(kind = VodKind.SERIES, source = VodKind.MOVIE) }
        val pageSize = js.optInt("max_page_items", items.size)
        val fetched = items.size
        val lastName = items.lastOrNull()?.name
        if (kind == VodKind.MOVIE && !keepShows) items = items.filter { it.kind == VodKind.MOVIE }
        return Page(items, js.optInt("total_items"), page, pageSize, fetched, lastName)
    }

    private fun parseVod(o: JSONObject, kind: VodKind, cat: String): VodItem {
        val eps = o.optJSONArray("series")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList()
        val realKind = if (kind == VodKind.SERIES || eps.isNotEmpty() || o.optString("is_series") == "1") VodKind.SERIES else VodKind.MOVIE
        return VodItem(
            id = o.optString("id"),
            kind = realKind,
            name = o.optString("name").trim(),
            cmd = o.optString("cmd"),
            poster = absolute(o.optString("screenshot_uri").ifBlank { o.optString("cover_big").ifBlank { o.optString("pic") } }),
            description = o.optString("description").clean(),
            year = o.optString("year").clean(),
            rating = (o.optString("rating_imdb").ifBlank { o.optString("rating_kinopoisk") }).clean(),
            genres = o.optString("genres_str").clean(),
            director = o.optString("director").clean(),
            actors = o.optString("actors").clean(),
            duration = o.optString("time").clean().let { if (it.isNotEmpty() && it != "0") "$it min" else "" },
            episodes = eps,
            categoryId = o.optString("category_id", cat),
            source = kind,
            added = o.optString("added").clean(),
        )
    }

    /**
     * Seasons of a show. Newer portals nest them under the item; shows listed under Movies are asked
     * for through the VOD section, and seasons without an episode list get their episodes fetched.
     */
    suspend fun seasons(item: VodItem): List<Season> = allSeasons(item).first

    /**
     * [seasons], and whether every part of them arrived. Seasons are asked for together (2.16), with never
     * more than [atOnce] requests on their way.
     */
    suspend fun allSeasons(item: VodItem, atOnce: Int = SEASON_REQUESTS): Pair<List<Season>, Boolean> {
        if (item.episodes.isNotEmpty()) return listOf(Season(item.id, "Episodes", item.cmd, item.episodes)) to true
        val limit = Semaphore(atOnce)
        val types = if (item.source == VodKind.MOVIE) listOf("vod", "series") else listOf("series", "vod")
        for (t in types) {
            val missing = AtomicBoolean(false)
            val found = runCatching { seasonsFrom(t, item, limit, missing) }.getOrDefault(emptyList())
            if (found.isNotEmpty()) return found to !missing.get()
        }
        return emptyList<Season>() to false
    }

    private suspend fun seasonsFrom(type: String, item: VodItem, limit: Semaphore, missing: AtomicBoolean): List<Season> = coroutineScope {
        val js = call(
            mapOf(
                "type" to type, "action" to "get_ordered_list", "movie_id" to item.id, "season_id" to "0",
                "episode_id" to "0", "category" to item.categoryId.removePrefix(VOD_PREFIX).ifBlank { "*" }, "sortby" to "added", "p" to "1",
            )
        ).optJSONObject("js") ?: return@coroutineScope emptyList()
        val a = js.optJSONArray("data") ?: return@coroutineScope emptyList()
        val rows = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        // A portal that ignores movie_id sends its whole catalogue back; only keep rows that look like seasons.
        val looksLikeSeasons = rows.isNotEmpty() && rows.none { it.optString("id") == item.id } && rows.all { r ->
            r.optJSONArray("series")?.length()?.let { it > 0 } == true || r.optBoolean("is_season") || r.optString("is_season") == "1" ||
                r.optString("name").contains("season", ignoreCase = true) || r.optString("id").contains(':')
        }
        if (!looksLikeSeasons) return@coroutineScope emptyList()
        rows.sortedBy { it.optString("season_number").toIntOrNull() ?: Int.MAX_VALUE }.mapIndexed { i, o -> async {
            val sid = o.optString("id")
            val number = o.optString("season_number").toIntOrNull()
            val name = number?.let { "Season $it" } ?: o.optString("name").ifBlank { "Season ${i + 1}" }
            val listed = o.optJSONArray("series")?.let { s -> (0 until s.length()).map { s.optInt(it) } }.orEmpty().filter { it > 0 }
            if (listed.isNotEmpty()) return@async Season(sid, name, o.optString("cmd"), listed)
            val minutes = mutableMapOf<Int, Int>()
            val texts = mutableMapOf<Int, EpisodeText>()
            val eps = runCatching { episodesOf(type, item, sid, limit, missing, minutes, texts) }.getOrElse { missing.set(true); emptyList() }
            if (eps.isEmpty()) null
            else Season(sid, name, o.optString("cmd"), eps.map { it.first }, eps.associate { it.first to it.second }, minutes.toMap(), texts.toMap())
        } }.awaitAll().filterNotNull()
    }

    /** Episodes listed one by one under a season: (episode number, play command). */
    private suspend fun episodesOf(
        type: String, item: VodItem, seasonId: String, limit: Semaphore, missing: AtomicBoolean,
        minutes: MutableMap<Int, Int> = mutableMapOf(), texts: MutableMap<Int, EpisodeText> = mutableMapOf(),
    ): List<Pair<Int, String>> {
        suspend fun page(p: Int): JSONObject? = limit.withPermit { call(
            mapOf(
                "type" to type, "action" to "get_ordered_list", "movie_id" to item.id, "season_id" to seasonId,
                "episode_id" to "0", "category" to item.categoryId.removePrefix(VOD_PREFIX).ifBlank { "*" }, "sortby" to "added", "p" to "$p",
            )
        ) }.optJSONObject("js")

        // Portals send 14 episodes a page, and daily shows run to hundreds of episodes (one had 739).
        // The first page gives the total; the rest are fetched a few at a time in parallel.
        val first = page(1) ?: return emptyList()
        val rows = mutableListOf<JSONObject>()
        fun collect(js: JSONObject?) {
            val a = js?.optJSONArray("data") ?: return
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { rows += it }
        }
        collect(first)
        val perPage = first.optJSONArray("data")?.length() ?: 0
        val total = first.optString("total_items").toIntOrNull() ?: 0
        if (perPage > 0 && total > perPage) {
            val pages = ((total + perPage - 1) / perPage).coerceAtMost(MAX_EPISODE_PAGES)
            for (chunk in (2..pages).chunked(6)) {
                val got = coroutineScope { chunk.map { p -> async { runCatching { page(p) }.onFailure { missing.set(true) }.getOrNull() } }.awaitAll() }
                got.forEach { collect(it) }
                if (got.all { it?.optJSONArray("data")?.length() == 0 }) break
            }
        }

        val out = mutableListOf<Pair<Int, String>>()
        for (o in rows) {
            // Ministra 5 lists episodes without a play command: the file is one level further down,
            // fetched when the episode is played (see vodLink).
            val cmd = o.optString("cmd").takeIf { it.isNotBlank() && it != "null" }
                ?: o.optString("id").takeIf { it.isNotBlank() }?.let { "$EPISODE_PREFIX$type|${item.id}|$seasonId|$it|${item.categoryId.removePrefix(VOD_PREFIX)}" }
                ?: continue
            val n = o.optString("series_number").toIntOrNull()
                ?: Regex("""\d+""").findAll(o.optString("name")).lastOrNull()?.value?.toIntOrNull() ?: (out.size + 1)
            out += n to cmd
            runtimeMinutes(o)?.let { minutes[n] = it }
            episodeText(o, item)?.let { texts[n] = it }
        }
        dropRepeatedPictures(texts)
        return out.distinctBy { it.first }.sortedBy { it.first }
    }

    /** A picture sent for more than one episode is the season's or a stand-in, not a still from any of them. */
    internal fun dropRepeatedPictures(texts: MutableMap<Int, EpisodeText>) {
        val repeated = texts.values.map { it.image }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        for ((n, t) in texts.toMap()) if (t.image in repeated) {
            if (t.title.isEmpty() && t.plot.isEmpty()) texts.remove(n) else texts[n] = t.copy(image = "")
        }
    }

    /** An episode row's own picture, unless it is only the show's poster again. */
    private fun episodePicture(o: JSONObject, item: VodItem): String =
        listOf("screenshot_uri", "cover_big", "cover", "pic", "image", "still_path").firstNotNullOfOrNull { k ->
            val v = o.optString(k).trim()
            // A bare file name can't be told apart from an id or a logo: only full addresses and paths.
            if (v.startsWith("http") || (v.startsWith("/") && v.length > 1)) absolute(v).takeIf { it != item.poster } else null
        }.orEmpty()

    /** An episode row's own title, plot and picture. Titles that only repeat the show or "Episode 3" are dropped. */
    internal fun episodeText(o: JSONObject, item: VodItem): EpisodeText? {
        val plot = listOf("description", "descr", "plot", "overview").map { o.optString(it).trim() }
            .firstOrNull { it.isNotEmpty() && it != "null" && !it.equals(item.description.trim(), ignoreCase = true) }.orEmpty()
        val title = o.optString("name").trim().takeUnless { t ->
            t.isEmpty() || t == "null" || t.equals(item.name.trim(), ignoreCase = true) ||
                Regex("""(?i)^(episode|ep|e|серия|épisode|folge)?\s*\.?\s*\d+\s*$""").matches(t) ||
                // "Breaking Bad S01E01" / "1x01" only repeat the numbers.
                Regex("""(?i)\bS\d{1,2}\s*E\d{1,3}\b|\b\d{1,2}x\d{1,3}\b""").containsMatchIn(t)
        }.orEmpty()
        val image = episodePicture(o, item)
        return if (plot.isEmpty() && title.isEmpty() && image.isEmpty()) null else EpisodeText(title, plot, image)
    }

    /** An episode's length from whichever field the portal uses: minutes, seconds or "h:mm:ss". */
    private fun runtimeMinutes(o: JSONObject): Int? {
        for (k in listOf("time", "duration", "length", "runtime")) {
            val v = o.optString(k).trim()
            if (v.isEmpty() || v == "null" || v == "0") continue
            val parts = v.split(':').mapNotNull { it.trim().toIntOrNull() }
            val min = when {
                parts.size == 3 -> parts[0] * 60 + parts[1] + if (parts[2] >= 30) 1 else 0
                // "45:12" is minutes and seconds; "1:05" is hours and minutes.
                parts.size == 2 -> if (parts[0] >= 10) parts[0] + if (parts[1] >= 30) 1 else 0 else parts[0] * 60 + parts[1]
                else -> Regex("""\d+""").find(v)?.value?.toIntOrNull()?.let { if (it > 600) (it + 30) / 60 else it }
            }
            if (min != null && min in 1..600) return min
        }
        return null
    }

    /** The play command of an episode whose files are listed separately: the best-quality video file. */
    /** [pick] 0 is the best-quality file, 1 the next, and so on (a TV that can't play one may play another). */
    private suspend fun episodeFileCmd(ref: String, pick: Int = 0): String {
        val ranked = episodeFiles(ref)
        if (ranked.isEmpty()) throw PortalException("The portal has no video file for this episode")
        return ranked.getOrNull(pick) ?: throw PortalException("No other file for this episode")
    }

    /** Episode files and film copies looked up ahead of Play (2.16), each kept for [AHEAD_MS]. */
    private val files = ConcurrentHashMap<String, Pair<Long, List<String>>>()
    private val copies = ConcurrentHashMap<String, Pair<Long, List<VodItem>>>()
    private val filesLock = Mutex()
    private val copiesLock = Mutex()
    private fun <T> Map<String, Pair<Long, T>>.recent(key: String): T? = this[key]?.takeIf { System.currentTimeMillis() - it.first < AHEAD_MS }?.second

    /** Looks up an episode's video file before it is played, so Play has one request less to wait for. */
    suspend fun prepare(cmd: String) {
        if (cmd.startsWith(EPISODE_PREFIX)) episodeFiles(cmd)
    }

    /** Films the portal's search finds for [query]. Play waits for a lookup the film's page has already begun rather than starting another. */
    suspend fun filmsNamed(query: String): List<VodItem> = copies.recent(query) ?: copiesLock.withLock {
        copies.recent(query) ?: vodPage(VodKind.MOVIE, "*", 1, query).items.also { copies[query] = System.currentTimeMillis() to it }
    }

    /** The play commands of an episode's video files, best quality first. */
    private suspend fun episodeFiles(ref: String): List<String> = files.recent(ref) ?: filesLock.withLock {
        files.recent(ref) ?: fetchFiles(ref).also { if (it.isNotEmpty()) files[ref] = System.currentTimeMillis() to it }
    }

    private suspend fun fetchFiles(ref: String): List<String> {
        val (type, movie, season, episode, cat) = ref.removePrefix(EPISODE_PREFIX).split('|').let { it + List(5) { "" } }
        val js = call(
            mapOf(
                "type" to type, "action" to "get_ordered_list", "movie_id" to movie, "season_id" to season,
                "episode_id" to episode, "category" to cat.ifBlank { "*" }, "sortby" to "added", "p" to "1",
            )
        ).optJSONObject("js")
        val a = js?.optJSONArray("data") ?: JSONArray()
        val files = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .filter { it.optString("cmd").let { c -> c.isNotBlank() && c != "null" } && it.optString("file_type", "video") == "video" }
        return files.sortedByDescending { it.optString("quality").toIntOrNull() ?: 0 }.map { it.optString("cmd") }
    }

    /** [withSeries] false leaves out the episode number (some portals hand back a broken link for a file with it). */
    suspend fun vodLink(cmd0: String, episode: Int? = null, withSeries: Boolean = true, filePick: Int = 0): String {
        val cmd = if (cmd0.startsWith(EPISODE_PREFIX)) episodeFileCmd(cmd0, filePick) else cmd0
        return try { createLink(
            mapOf(
                "type" to "vod", "action" to "create_link", "cmd" to cmd, "series" to (episode?.takeIf { withSeries }?.toString() ?: ""),
                "forced_storage" to "", "disable_ad" to "0", "download" to "0", "force_ch_link_check" to "0",
            )
        ) } catch (e: Exception) {
            // A file looked up earlier may have moved since: the next try asks again.
            files.remove(cmd0)
            throw e
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun absolute(path: String): String {
        if (path.isBlank() || path == "null") return ""
        if (path.startsWith("http")) return path
        val base = endpoint.toHttpUrlOrNull() ?: return path
        return "${base.scheme}://${base.host}:${base.port}" + (if (path.startsWith("/")) path else "/stalker_portal/misc/logos/320/$path")
    }

    private fun String.clean() = if (this == "null" || this == "N/A") "" else this.trim()

    companion object {
        /** Marks a Series-tab category that really lives in the portal's VOD section. */
        const val VOD_PREFIX = "vod:"
        /** An episode whose video file is fetched at play time: "episode:type|movie|season|episode|category". */
        const val EPISODE_PREFIX = "episode:"

        private val SHOW_WORDS = Regex("""\b(tv ?shows?|web ?series|series|serials?|dramas|seasons?|shows|novelas?|dizi)\b""", RegexOption.IGNORE_CASE)
        fun isShowCategory(title: String) = SHOW_WORDS.containsMatchIn(title)

        /** How long the first refusal holds off new link requests; doubles each time, up to the max. */
        const val REFUSAL_WAIT_MS = 30_000L
        const val REFUSAL_MAX_WAIT_MS = 5 * 60_000L
        /** How many requests a show's page may have on their way at once (one long season already used six). */
        const val SEASON_REQUESTS = 6
        /** How long a lookup made ahead of Play is trusted. */
        const val AHEAD_MS = 10 * 60_000L
        /** A failed login isn't repeated for this long. */
        const val LOGIN_RETRY_MS = 20_000L

        /** A stream address that can't play: what portals send in place of a real link. */
        fun isPlaceholder(link: String): Boolean {
            val l = link.lowercase()
            return "://localhost" in l || "://127.0.0.1" in l || l.endsWith("://") || l.removePrefix("http://").removePrefix("https://").substringBefore('/').isBlank()
        }

        /** The error a portal put in its create_link answer, in plain words (null when there's none). */
        fun linkError(js: JSONObject?): LinkProblem? {
            js ?: return null
            val raw = listOf("error", "msg", "block_msg", "message").firstNotNullOfOrNull { k ->
                js.optString(k).trim().takeIf { it.isNotEmpty() && it != "null" && it != "0" && it != "false" }
            } ?: return null
            return when (raw.lowercase().replace(' ', '_')) {
                "limit", "max_connections", "too_many_connections", "user_limit" -> LinkProblem(
                    "Your provider says the account is already watching on as many screens as it allows (\"$raw\"). Stop playback on the other device or app using this account, then try again.")
                "nothing_to_play" -> LinkProblem(
                    "Your provider says there's nothing to play for this right now (\"$raw\"). It may be off air or removed.", accountWide = false)
                "link_fault" -> LinkProblem(
                    "Your provider's server couldn't make a link for this (\"$raw\"). It's a problem on their side; try again in a few minutes.", accountWide = false)
                "not_available", "access_denied", "forbidden", "not_allowed", "not_subscribed" -> LinkProblem(
                    "Your provider says your subscription doesn't include this (\"$raw\").", accountWide = false)
                "expired", "account_expired", "subscription_expired" -> LinkProblem(
                    "Your provider says the subscription has expired (\"$raw\").")
                "blocked", "account_blocked", "banned" -> LinkProblem(
                    "Your provider says this account or box is blocked (\"$raw\").")
                else -> LinkProblem("Your provider says: \"$raw\"")
            }
        }

        private fun httpReason(code: Int) = when (code) {
            404 -> "Your provider's server answered \"not found\" (HTTP 404) instead of a stream link. Providers often do this for a while after a box asks too many times, or when the account is logged in on another device."
            403 -> "Your provider refused the request (HTTP 403, forbidden). The account or this box may be blocked, or the subscription may have ended."
            429 -> "Your provider says there have been too many requests (HTTP 429). It should let the box back in after a short wait."
            401 -> "Your provider wouldn't accept this box's login (HTTP 401)."
            in 500..599 -> "Your provider's server has a problem (HTTP $code). It's on their side; try again in a few minutes."
            else -> "Your provider answered with an error (HTTP $code) instead of a stream link."
        }

        /** Why a create_link request failed, in plain words. */
        fun refusalReason(e: Exception): String = when (e) {
            is PortalHttpException -> httpReason(e.code)
            // A login that failed while getting the link: the portal's own words (blocked MAC, expired account).
            is PortalRefused -> "Your provider turned this box away: ${e.message}"
            is AuthExpired -> "Your provider ended this box's session and wouldn't start a new one (\"Authorization failed\"). The same account may be in use on another device."
            is PortalException -> Regex("HTTP (\\d{3})").find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                ?.let { "Lodestar couldn't log in to your provider again. ${httpReason(it)}" }
                ?: "Lodestar couldn't log in to your provider again (${e.message?.lineSequence()?.firstOrNull() ?: "no answer"})."
            else -> "Your provider sent back something Lodestar couldn't read (${e.message ?: e.javaClass.simpleName})."
        }

        fun cleanCmd(cmd: String): String {
            var c = cmd.trim()
            listOf("ffmpeg ", "ffrt ", "ffrt2 ", "ffrt3 ", "auto ").forEach { if (c.startsWith(it)) c = c.removePrefix(it) }
            return c.trim()
        }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        private fun hash(alg: String, s: String) =
            MessageDigest.getInstance(alg).digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        fun md5(s: String) = hash("MD5", s)
        fun sha1(s: String) = hash("SHA-1", s)
        fun sha256(s: String) = hash("SHA-256", s)
        /** What a blank serial number or device ID becomes for this MAC (shown in the profile editor too). */
        /** Up to 1,680 episodes a season (120 pages of 14). */
        const val MAX_EPISODE_PAGES = 120
        fun defaultSerial(mac: String) = md5(mac.trim().uppercase()).uppercase().take(13)
        fun defaultDeviceId(mac: String) = sha256(mac.trim().uppercase()).uppercase()
    }
}
