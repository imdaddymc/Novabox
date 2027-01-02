package com.novabox.tv.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Sync and backup: favourites, watchlist, Continue watching, profiles and settings shared with
 * Lodestar Web and other TVs under a short code like "K7QM-2XRA", kept by a Lodestar Web server
 * (web/lib/sync.js merges what each device sends). The code is also the backup: a new TV that
 * enters it gets everything back.
 *
 * Nothing in the stores needs to know about this: what changed since the last sync is found by
 * comparing each list with a snapshot of it taken then.
 */
object SyncFormat {
    const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    val PROFILE_FIELDS = listOf("name", "portalUrl", "mac", "stbModel", "serial", "deviceId", "deviceId2", "signature", "login", "password", "timezone", "language", "userAgent", "firmware", "imageVersion", "hwVersion", "resolution")
    /** Settings that follow the user to another TV. */
    val SETTINGS = listOf("buffer", "freeTvCountry", "autoUpdate", "devTools", "audioLang", "subtitleLang", "bestQuality", "matchFrameRate", "hdrOutput", "livePreview", "skipIntros", "sharpen", "sharpenLevel", "bestVariant", "favSortAz", "watchlistSortAz", "seasonsLatestFirst", "startTab", "scheme",
        "subtitleSize", "subsSearchLang", "openSubsKey", CategoryStore.KEY)
    const val DEBRID = "debrid"

    /** "k7qm 2xra" → "K7QM2XRA", or null. */
    fun normalizeCode(s: String): String? {
        val c = s.uppercase().filter { it.isLetterOrDigit() }
        return c.takeIf { it.length == 8 && it.all { ch -> ch in ALPHABET } }
    }

    fun format(code: String) = if (code.length == 8) "${code.take(4)}-${code.drop(4)}" else code

    fun newCode(): String {
        val r = SecureRandom()
        return (1..8).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("")
    }

    /** The same account on any device: the portal's host and the MAC ("z1.example.net|00:1A:79:12:34:56"). */
    fun profileKey(p: Profile): String {
        val raw = p.portalUrl.trim()
        val host = runCatching {
            val u = java.net.URI(if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(raw)) raw else "http://$raw")
            val h = u.host?.lowercase() ?: error("no host")
            val scheme = u.scheme.lowercase()
            if (u.port == -1 || (scheme == "http" && u.port == 80) || (scheme == "https" && u.port == 443)) h else "$h:${u.port}"
        }.getOrElse { raw.lowercase() }
        return "$host|${Profile.normalizeMac(p.mac)}"
    }

    fun profileData(p: Profile): JSONObject {
        val all = p.toJson()
        return JSONObject().apply { PROFILE_FIELDS.forEach { put(it, all.optString(it)) } }
    }

    fun hash(s: String): String {
        var h = 1125899906842597L
        for (c in s) h = 31 * h + c.code
        return java.lang.Long.toString(h, 36)
    }

    fun idsHash(items: JSONArray): String = hash((0 until items.length()).joinToString(",") {
        val o = items.getJSONObject(it); "${o.optString("kind").lowercase()}:${o.optString("id")}"
    })

    /** Films and series go out with lower-case kinds, as the web app writes them. */
    fun vodOut(v: VodItem): JSONObject = v.toJson().apply { put("kind", v.kind.name.lowercase()); put("source", v.source.name.lowercase()) }
    fun vodIn(o: JSONObject): VodItem = VodItem.fromJson(JSONObject(o.toString()).apply {
        put("kind", optString("kind", "movie").uppercase()); if (has("source")) put("source", optString("source").uppercase())
    })

    fun progressOut(e: WatchEntry): JSONObject = JSONObject().apply {
        put("at", e.updatedAt); put("pos", e.positionMs / 1000.0); put("dur", e.durationMs / 1000.0); put("watched", e.watched)
        put("title", e.title); put("subtitle", e.subtitle); put("poster", e.poster); put("direct", e.direct)
        if (e.cmd.isNotEmpty()) put("cmd", e.cmd)
        e.episode?.let { put("episode", it) }
        e.item?.let { put("item", vodOut(it)) }
        if (e.key.startsWith("e:")) {
            val parts = e.key.split(":")
            put("season", JSONObject().put("id", parts.getOrElse(2) { "" }).put("name", e.subtitle.substringBefore(" · ").ifBlank { "Season" }))
            put("ep", JSONObject().put("n", parts.getOrElse(3) { "0" }.toIntOrNull() ?: 0))
        }
    }

    fun progressIn(key: String, o: JSONObject): WatchEntry {
        val item = o.optJSONObject("item")?.let { vodIn(it) }
        val epN = o.optJSONObject("ep")?.optInt("n")
        val season = o.optJSONObject("season")?.optString("name").orEmpty()
        // On the TV an episode's number is the last part of its key.
        val episode = if (key.startsWith("e:")) key.substringAfterLast(':').toIntOrNull() ?: epN else if (o.has("episode")) o.optInt("episode") else null
        return WatchEntry(
            key = key,
            title = o.optString("title").ifBlank { item?.name.orEmpty() },
            subtitle = o.optString("subtitle").ifBlank { if (key.startsWith("e:")) "${season.ifBlank { "Season" }} · Episode ${epN ?: episode}" else "" },
            poster = o.optString("poster").ifBlank { item?.poster.orEmpty() },
            // A film's own command; an episode the web app saved has none, so the TV opens its page instead.
            cmd = o.optString("cmd").ifBlank { if (key.startsWith("m:")) item?.cmd.orEmpty() else "" },
            episode = episode,
            direct = o.optBoolean("direct"),
            positionMs = (o.optDouble("pos", 0.0) * 1000).toLong(),
            durationMs = (o.optDouble("dur", 0.0) * 1000).toLong(),
            updatedAt = o.optLong("at"),
            watched = o.optBoolean("watched"),
            item = item,
        )
    }
}

class SyncManager(private val context: Context, private val defaultServer: String) {
    data class Status(val code: String, val server: String, val lastSync: Long, val error: String?, val busy: Boolean, val storage: String)

    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val favPrefs = context.getSharedPreferences("favorites", Context.MODE_PRIVATE)
    private val wlPrefs = context.getSharedPreferences("watchlist", Context.MODE_PRIVATE)
    private val watchPrefs = context.getSharedPreferences("watch", Context.MODE_PRIVATE)
    private val settingsPrefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val profilePrefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private var applying = false
    private var pending: Job? = null
    private var lastRun = 0L
    private val http = OkHttpClient.Builder()
        // A free server can take a minute to wake up.
        .connectTimeout(30, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build()

    private val _status = MutableStateFlow(readStatus(false))
    val status: StateFlow<Status> = _status

    /** Called with the profiles that arrived when sync added the first one (to connect it). */
    var onProfilesChanged: (() -> Unit)? = null
    /** Called after a sync changed this TV's lists, to refresh what's on screen. */
    var onDataChanged: (() -> Unit)? = null

    // Any change to the synced stores schedules a sync. Android holds these weakly, so keep them here (@Keep: the release build drops fields nothing reads).
    @androidx.annotation.Keep private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!applying && key != null) soon()
    }
    @androidx.annotation.Keep private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!applying && key in SyncFormat.SETTINGS) soon()
    }

    init {
        listOf(favPrefs, wlPrefs, watchPrefs, profilePrefs).forEach { it.registerOnSharedPreferenceChangeListener(listener) }
        settingsPrefs.registerOnSharedPreferenceChangeListener(settingsListener)
    }

    val code: String get() = prefs.getString("code", "") ?: ""
    val server: String get() = prefs.getString("server", null)?.takeIf { it.isNotBlank() } ?: defaultServer
    val on: Boolean get() = code.isNotEmpty() && server.isNotEmpty()

    fun setServer(url: String) {
        var u = url.trim().trimEnd('/')
        if (u.isNotEmpty() && !Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(u)) u = "https://$u"
        prefs.edit().putString("server", u).apply()
        _status.value = readStatus(false)
    }

    private fun readStatus(busy: Boolean) = Status(code, server, prefs.getLong("last", 0), prefs.getString("error", null), busy, prefs.getString("storage", "") ?: "")

    // ------------------------------------------------------------------ snapshot

    private fun snap(): JSONObject = runCatching { JSONObject(prefs.getString("snap", "{}")!!) }.getOrDefault(JSONObject())

    private fun readArray(p: SharedPreferences, key: String): JSONArray = runCatching { JSONArray(p.getString(key, "[]")) }.getOrDefault(JSONArray())

    private fun settingsValues(): JSONObject = JSONObject().apply {
        val all = settingsPrefs.all
        SyncFormat.SETTINGS.forEach { k -> all[k]?.let { put(k, it) } }
    }

    /** Everything on this TV, in the shared format. */
    fun buildDoc(): JSONObject {
        val snap = snap()
        val snapProfiles = snap.optJSONObject("profiles") ?: JSONObject()
        val snapLists = snap.optJSONObject("lists") ?: JSONObject()
        val now = System.currentTimeMillis()
        val profiles = JSONObject(); val lists = JSONObject(); val progress = JSONObject()
        val seen = HashSet<String>()
        for (p in AppGraph.profiles.profiles.value) {
            val k = SyncFormat.profileKey(p)
            if (!seen.add(k)) continue
            val data = SyncFormat.profileData(p)
            val h = SyncFormat.hash(data.toString())
            val was = snapProfiles.optJSONObject(k)
            profiles.put(k, JSONObject().put("at", if (was != null && was.optString("h") == h) was.optLong("at") else now).put("data", data))

            val fav = readArray(favPrefs, "ch_${p.id}")
            val vod = JSONArray().apply { readArray(favPrefs, "vod_${p.id}").let { a -> for (i in 0 until a.length()) put(SyncFormat.vodOut(VodItem.fromJson(a.getJSONObject(i)))) } }
            val wl = JSONArray().apply { readArray(wlPrefs, "wl_${p.id}").let { a -> for (i in 0 until a.length()) put(SyncFormat.vodOut(VodItem.fromJson(a.getJSONObject(i)))) } }
            val sl = snapLists.optJSONObject(k)
            val pl = JSONObject()
            for ((name, items) in listOf("favCh" to fav, "favVod" to vod, "watchlist" to wl)) {
                val s = sl?.optJSONObject(name)
                val h2 = SyncFormat.idsHash(items)
                pl.put(name, if (s != null) JSONObject().put("at", if (s.optString("h") == h2) s.optLong("at") else now).put("items", items)
                // Never synced: added to what the code has instead of replacing it.
                else JSONObject().put("at", if (items.length() > 0) now else 0).put("items", items).put("join", true))
            }
            lists.put(k, pl)
            progress.put(k, progressOf(p.id))
        }
        progress.put(SyncFormat.DEBRID, progressOf(SyncFormat.DEBRID))
        snapProfiles.keys().forEach { k ->
            if (k !in seen && !snapProfiles.getJSONObject(k).optBoolean("del")) profiles.put(k, JSONObject().put("at", now).put("del", true))
        }
        val values = settingsValues()
        val sh = SyncFormat.hash(values.toString())
        val ss = snap.optJSONObject("settings")
        val settings = JSONObject().put("tv", JSONObject().put("at", if (ss == null) 0 else if (ss.optString("h") == sh) ss.optLong("at") else now).put("values", values))
        return JSONObject().put("v", 1).put("profiles", profiles).put("lists", lists).put("progress", progress).put("settings", settings)
    }

    private fun progressOf(pid: String): JSONObject = JSONObject().apply {
        val a = readArray(watchPrefs, "w_$pid")
        for (i in 0 until a.length()) {
            val e = WatchEntry.fromJson(a.getJSONObject(i))
            put(e.key, SyncFormat.progressOut(e))
        }
    }

    /** Makes this TV match the merged copy. Returns true when profiles were added or removed. */
    fun applyDoc(doc: JSONObject): Boolean {
        applying = true
        try {
            val store = AppGraph.profiles
            val activeId = store.activeId
            val snapProfiles = JSONObject(); val snapLists = JSONObject()
            var profilesChanged = false
            val remoteProfiles = doc.optJSONObject("profiles") ?: JSONObject()
            remoteProfiles.keys().forEach { k ->
                val e = remoteProfiles.getJSONObject(k)
                val local = store.profiles.value.firstOrNull { SyncFormat.profileKey(it) == k }
                if (e.optBoolean("del")) {
                    if (local != null && local.id != activeId) { store.delete(local.id); ListCache.delete(local.id); profilesChanged = true }
                    // The profile in use stays; it goes back to the code at the next sync.
                    if (local == null || local.id != activeId) snapProfiles.put(k, JSONObject().put("at", e.optLong("at")).put("del", true))
                    return@forEach
                }
                val data = e.optJSONObject("data") ?: return@forEach
                if (local == null) {
                    store.upsert(Profile.fromJson(JSONObject(data.toString()).apply { remove("id") }))
                    profilesChanged = true
                } else if (SyncFormat.profileData(local).toString() != SyncFormat.profileData(Profile.fromJson(data)).toString()) {
                    store.upsert(Profile.fromJson(JSONObject(data.toString()).put("id", local.id)))
                }
                snapProfiles.put(k, JSONObject().put("at", e.optLong("at")).put("h", SyncFormat.hash(SyncFormat.profileData(Profile.fromJson(data)).toString())))
            }
            if (store.activeId == null || store.profiles.value.none { it.id == store.activeId }) store.profiles.value.firstOrNull()?.let { store.activeId = it.id }

            val remoteLists = doc.optJSONObject("lists") ?: JSONObject()
            val remoteProgress = doc.optJSONObject("progress") ?: JSONObject()
            val fe = favPrefs.edit(); val we = wlPrefs.edit(); val pe = watchPrefs.edit()
            for (p in store.profiles.value) {
                val k = SyncFormat.profileKey(p)
                val l = remoteLists.optJSONObject(k)
                val sl = JSONObject()
                if (l != null) {
                    l.optJSONObject("favCh")?.let { fe.putString("ch_${p.id}", JSONArray().apply { it.optJSONArray("items")?.let { a -> for (i in 0 until a.length()) put(Channel.fromJson(a.getJSONObject(i)).toJson()) } }.toString()) }
                    l.optJSONObject("favVod")?.let { fe.putString("vod_${p.id}", vodArray(it.optJSONArray("items")).toString()) }
                    l.optJSONObject("watchlist")?.let { we.putString("wl_${p.id}", vodArray(it.optJSONArray("items")).toString()) }
                    for (name in listOf("favCh", "favVod", "watchlist")) l.optJSONObject(name)?.let {
                        sl.put(name, JSONObject().put("at", it.optLong("at")).put("h", SyncFormat.idsHash(it.optJSONArray("items") ?: JSONArray())))
                    }
                }
                snapLists.put(k, sl)
                remoteProgress.optJSONObject(k)?.let { pe.putString("w_${p.id}", mergeProgress(p.id, it)) }
            }
            remoteProgress.optJSONObject(SyncFormat.DEBRID)?.let { pe.putString("w_${SyncFormat.DEBRID}", mergeProgress(SyncFormat.DEBRID, it)) }
            fe.commit(); we.commit(); pe.commit()

            val tv = doc.optJSONObject("settings")?.optJSONObject("tv")
            if (tv != null && tv.optLong("at") > 0) {
                val v = tv.optJSONObject("values") ?: JSONObject()
                val ed = settingsPrefs.edit()
                v.keys().forEach { key ->
                    if (key !in SyncFormat.SETTINGS) return@forEach
                    when (val x = v.get(key)) {
                        is Boolean -> ed.putBoolean(key, x)
                        is Int -> ed.putInt(key, x)
                        is Long -> if (key == "buffer") ed.putInt(key, x.toInt()) else ed.putLong(key, x)
                        is Double -> ed.putInt(key, x.toInt())
                        is String -> ed.putString(key, x)
                    }
                }
                ed.commit()
            }
            val snap = JSONObject().put("profiles", snapProfiles).put("lists", snapLists)
                .put("settings", JSONObject().put("at", tv?.optLong("at") ?: 0).put("h", SyncFormat.hash(settingsValues().toString())))
            prefs.edit().putString("snap", snap.toString()).commit()
            return profilesChanged
        } finally { applying = false }
    }

    private fun vodArray(a: JSONArray?): JSONArray = JSONArray().apply {
        if (a != null) for (i in 0 until a.length()) put(SyncFormat.vodIn(a.getJSONObject(i)).toJson())
    }

    /** This TV's entries, each replaced by the code's copy when that one is newer. */
    private fun mergeProgress(pid: String, remote: JSONObject): String {
        val mine = LinkedHashMap<String, WatchEntry>()
        readArray(watchPrefs, "w_$pid").let { a -> for (i in 0 until a.length()) WatchEntry.fromJson(a.getJSONObject(i)).let { mine[it.key] = it } }
        remote.keys().forEach { key ->
            val o = remote.getJSONObject(key)
            val local = mine[key]
            if (local != null && local.updatedAt >= o.optLong("at")) return@forEach
            if (key.startsWith("d:") || o.has("item")) mine[key] = SyncFormat.progressIn(key, o).let { if (local != null && it.cmd.isEmpty()) it.copy(cmd = local.cmd) else it }
        }
        val keep = mine.values.sortedByDescending { it.updatedAt }.take(300)
        return JSONArray(keep.map { it.toJson() }).toString()
    }

    // ------------------------------------------------------------------ talking to the server

    class SyncError(message: String) : Exception(message)

    /** Sends this TV's copy and takes the merged one back. */
    suspend fun run(mustExist: Boolean = false): Result<Unit> = lock.withLock {
        val code = code
        val server = server
        if (code.isEmpty()) return Result.success(Unit)
        if (server.isEmpty()) return Result.failure(SyncError("Set the Lodestar Web address first."))
        pending?.cancel(); pending = null
        _status.value = readStatus(true)
        val result = runCatching {
            val body = JSONObject().put("doc", buildDoc()).put("mustExist", mustExist).toString()
            val resp = withContext(Dispatchers.IO) {
                val req = Request.Builder().url("$server/api/sync/$code").post(body.toRequestBody("application/json".toMediaType())).build()
                http.newCall(req).execute().use { r ->
                    val text = r.body?.string().orEmpty()
                    val json = runCatching { JSONObject(text) }.getOrNull()
                    if (!r.isSuccessful) throw SyncError(json?.optString("error")?.takeIf { it.isNotBlank() }
                        ?: if (r.code == 404) "The server at $server doesn't do sync. Update Lodestar Web." else "Sync failed (${r.code})")
                    json ?: throw SyncError("The server sent something Lodestar didn't understand.")
                }
            }
            if (this.code != code) return@runCatching
            val before = favPrefs.all.toString().hashCode() + wlPrefs.all.toString().hashCode() * 31
            val profiles = applyDoc(resp.getJSONObject("doc"))
            prefs.edit().putLong("last", System.currentTimeMillis()).remove("error").putString("storage", resp.optString("storage")).apply()
            lastRun = System.currentTimeMillis()
            AppGraph.reloadStores()
            if (profiles) onProfilesChanged?.invoke()
            if (before != favPrefs.all.toString().hashCode() + wlPrefs.all.toString().hashCode() * 31) onDataChanged?.invoke()
        }
        result.exceptionOrNull()?.let { e ->
            val msg = when (e) {
                is SyncError -> e.message
                is java.net.UnknownHostException, is java.net.ConnectException -> "Can't reach $server. Check the address and the internet connection."
                is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "The server didn't answer in time. Free servers can take a minute to wake up, so try again."
                else -> e.message ?: e.javaClass.simpleName
            }
            prefs.edit().putString("error", msg).apply()
            _status.value = readStatus(false)
            return Result.failure(SyncError(msg ?: "Sync failed"))
        }
        _status.value = readStatus(false)
        AppGraph.settings.keepBuiltInSubsKey()
        Result.success(Unit)
    }

    /** A change was saved: sync a little later, at most once a minute. */
    fun soon() {
        if (!on || applying || pending?.isActive == true) return
        val wait = maxOf(5_000L, lastRun + 60_000L - System.currentTimeMillis())
        pending = scope.launch { delay(wait); pending = null; run() }
    }

    /** Starts syncing under [code], or a new code when it is null. */
    suspend fun start(code: String?, mustExist: Boolean): Result<Unit> {
        val c = if (code == null) SyncFormat.newCode() else SyncFormat.normalizeCode(code)
            ?: return Result.failure(SyncError("A sync code has 8 letters and numbers, like K7QM-2XRA."))
        prefs.edit().putString("code", c).remove("snap").remove("last").remove("error").commit()
        val r = run(mustExist)
        if (r.isFailure && mustExist) prefs.edit().remove("code").commit()
        _status.value = readStatus(false)
        return r
    }

    fun stop() {
        pending?.cancel()
        prefs.edit().remove("code").remove("snap").remove("last").remove("error").remove("storage").apply()
        _status.value = readStatus(false)
    }

    /** Back from the player or another app: pick up what changed elsewhere. */
    fun onAppResumed() {
        if (on && lastRun > 0 && System.currentTimeMillis() - lastRun > 120_000L && pending?.isActive != true) scope.launch { run() }
    }

    /** Syncs now and then every 15 minutes while the app is open. */
    fun startPeriodic() {
        scope.launch {
            while (true) {
                if (on) run()
                delay(15 * 60_000L)
            }
        }
    }
}
