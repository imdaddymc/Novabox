package com.novabox.tv.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

enum class CheckState { PENDING, RUNNING, OK, WARN, FAIL, SKIPPED }

data class CheckResult(val title: String, val state: CheckState = CheckState.PENDING, val detail: String = "")

/**
 * Step-by-step connection check: local network (with the Wi-Fi band), router, internet, internet speed
 * and its dips, portal address and server, portal login, a live stream test and the TV's free memory.
 * Every finished run is also written to the [PlaybackLog].
 */
class NetworkDiagnostics(private val context: Context) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val titles = listOf(
        "Network connection",
        "Router response",
        "Internet access",
        "Internet speed",
        "Portal server",
        "Portal login",
        "Live stream test",
        "TV memory",
    )

    suspend fun run(profile: Profile?, sampleChannel: Channel?, update: (Int, CheckResult) -> Unit) = withContext(Dispatchers.IO) {
        val results = arrayOfNulls<CheckResult>(titles.size)
        fun set(i: Int, s: CheckState, d: String) { CheckResult(titles[i], s, d).let { results[i] = it; update(i, it) } }
        val health = runCatching { NetHealth.read(context) }.getOrNull()
        set(7, memoryState(health?.memory).first, memoryState(health?.memory).second)
        steps(profile, sampleChannel, health, ::set)
        PlaybackLog.add(LogKind.CHECK, results.filterNotNull().filter { it.state != CheckState.SKIPPED }.joinToString("; ") { "${it.title} ${it.state.name}: ${it.detail}" })
    }

    private suspend fun steps(profile: Profile?, sampleChannel: Channel?, health: NetHealth?, set: (Int, CheckState, String) -> Unit) {
        // 1. Local network
        set(0, CheckState.RUNNING, "Checking…")
        val local = localNetwork(health?.wifi)
        set(0, local.first, local.second)
        if (local.first == CheckState.FAIL) {
            for (i in 1..6) set(i, CheckState.SKIPPED, "Skipped: no network connection")
            return
        }

        // 2. Router: slow or lost answers here are the Wi-Fi's doing, not the provider's.
        set(1, CheckState.RUNNING, "Checking how quickly your router answers…")
        val routerAt = NetHealth.router(context)
        val router = routerAt?.let { Ping.run(it, 15) }
        val routerResult = routerState(router, health?.wifi != null)
        set(1, routerResult.first, routerResult.second)

        // 3. Internet reachability
        set(2, CheckState.RUNNING, "Contacting Google…")
        val internet = timed {
            http.newCall(Request.Builder().url("http://connectivitycheck.gstatic.com/generate_204").build()).execute().use { it.code }
        }
        set(
            2,
            if (internet.value == 204) CheckState.OK else CheckState.FAIL,
            when {
                internet.error != null -> "Not reachable (${internet.error})"
                internet.value == 204 -> "Online · ${internet.ms} ms response"
                else -> "Unexpected reply (HTTP ${internet.value}). A captive portal or filter may be in the way"
            },
        )

        // 4. Download speed
        if (internet.value == 204) {
            set(3, CheckState.RUNNING, "Measuring download speed…")
            val speed = download("https://speed.cloudflare.com/__down?bytes=25000000", seconds = 8)
            set(3, speed.first, speed.second)
        } else {
            set(3, CheckState.SKIPPED, "Skipped: no internet access")
        }

        // 5–7. Portal
        val url = profile?.portalUrl?.trim().orEmpty()
        val portalUrl = (if (url.startsWith("http")) url else "http://$url").toHttpUrlOrNull()
        if (profile == null || portalUrl == null) {
            for (i in 4..6) set(i, CheckState.SKIPPED, "No portal profile set up")
            return
        }
        set(4, CheckState.RUNNING, "Looking up ${portalUrl.host}…")
        val dns = timed { InetAddress.getAllByName(portalUrl.host).map { it.hostAddress }.distinct() }
        if (dns.error != null) {
            set(4, CheckState.FAIL, "Can't find ${portalUrl.host} (${dns.error})")
            for (i in 5..6) set(i, CheckState.SKIPPED, "Skipped: portal address not found")
            return
        }
        set(4, CheckState.RUNNING, "Connecting to ${portalUrl.host}:${portalUrl.port}…")
        val server = timed {
            http.newCall(Request.Builder().url(portalUrl).header("User-Agent", "Mozilla/5.0 (QtEmbedded; U; Linux; C) MAG250 stbapp").build())
                .execute().use { it.code }
        }
        set(
            4,
            when {
                server.error != null -> CheckState.FAIL
                server.value!! >= 500 -> CheckState.WARN
                server.ms > 1500 -> CheckState.WARN
                else -> CheckState.OK
            },
            if (server.error != null) "No response (${server.error})"
            else "Responding · ${server.ms} ms · address found in ${dns.ms} ms" + if (server.ms > 1500) " (slow)" else "",
        )
        if (server.error != null) {
            for (i in 5..6) set(i, CheckState.SKIPPED, "Skipped: portal not responding")
            return
        }

        set(5, CheckState.RUNNING, "Logging in with MAC ${profile.mac}…")
        val client = StalkerClient(profile)
        val login = timed { client.login() }
        set(
            5,
            if (login.error == null) CheckState.OK else CheckState.FAIL,
            if (login.error == null) "Logged in · ${login.ms} ms"
            else "Login refused: ${login.error.lineSequence().first()}",
        )
        if (login.error != null) {
            set(6, CheckState.SKIPPED, "Skipped: not logged in")
            return
        }

        val channel = sampleChannel ?: runCatching { client.allChannels().firstOrNull() }.getOrNull()
        if (channel == null) {
            set(6, CheckState.SKIPPED, "No channels to test")
            return
        }
        set(6, CheckState.RUNNING, "Opening ${channel.name}…")
        val link = timed { client.liveLink(channel) }
        if (link.error != null || link.value.isNullOrBlank()) {
            set(6, CheckState.FAIL, link.error?.let { "${channel.name}: $it" } ?: "Couldn't get a stream link for ${channel.name}")
            return
        }
        val stream = try {
            StreamTest(http, client.playbackHeaders()).run(link.value)
        } catch (e: Exception) {
            CheckState.FAIL to "Failed (${friendly(e)})"
        }
        set(6, stream.first, "${channel.name}: ${stream.second}")
    }

    private fun localNetwork(wifi: WifiState?): Pair<CheckState, String> {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return CheckState.FAIL to "Not connected. Check Wi-Fi or the network cable"
        val caps = cm.getNetworkCapabilities(net) ?: return CheckState.FAIL to "Not connected"
        val type = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Connected"
        }
        val ip = cm.getLinkProperties(net)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }?.hostAddress
        val signal = if (Build.VERSION.SDK_INT >= 29 && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            caps.signalStrength != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED
        ) {
            val dbm = caps.signalStrength
            " · signal ${if (dbm >= -60) "strong" else if (dbm >= -70) "good" else if (dbm >= -80) "weak" else "very weak"} ($dbm dBm)"
        } else ""
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val detail = "$type${ip?.let { " · IP $it" } ?: ""}$signal"
        val link = wifi?.let { " · ${it.band}" + if (it.linkMbps > 0) ", ${it.linkMbps} Mbps link" else "" }.orEmpty()
        return when {
            !validated -> CheckState.WARN to "$detail$link · no internet reported"
            wifi?.weak == true -> CheckState.WARN to "$detail$link. The Wi-Fi is weak here"
            // Often fast enough (52 Mbps on a real TV), so it is said without calling it a fault.
            wifi?.slowBand == true -> CheckState.OK to "$detail$link. 5 GHz Wi-Fi is usually faster"
            else -> CheckState.OK to detail + link
        }
    }

    internal fun routerState(p: Ping?, wifi: Boolean): Pair<CheckState, String> = when {
        p == null -> CheckState.SKIPPED to "Couldn't be checked on this TV"
        // Some routers ignore these checks, so silence alone isn't a fault.
        p.received == 0 -> CheckState.SKIPPED to "Your router doesn't answer this kind of check"
        p.lossPercent >= 10 || p.avgMs > 50 || p.maxMs > 300 ->
            CheckState.WARN to "$p. ${if (wifi) "The Wi-Fi" else "Your home network"} is unsteady, which can cause buffering"
        else -> CheckState.OK to "$p"
    }

    internal fun memoryState(m: MemoryState?): Pair<CheckState, String> = when {
        m == null -> CheckState.SKIPPED to "Couldn't be read"
        m.low || m.freeMb * 100 < m.totalMb * 10 -> CheckState.WARN to "${m.freeMb} of ${m.totalMb} MB free. Restarting the TV frees some"
        else -> CheckState.OK to "${m.freeMb} of ${m.totalMb} MB free"
    }

    private class Timed<T>(val value: T?, val ms: Long, val error: String?)

    private inline fun <T> timed(block: () -> T): Timed<T> {
        val start = System.nanoTime()
        return try {
            val v = block()
            Timed(v, (System.nanoTime() - start) / 1_000_000, null)
        } catch (e: Exception) {
            Timed(null, (System.nanoTime() - start) / 1_000_000, friendly(e))
        }
    }

    private fun friendly(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> "name lookup failed"
        is java.net.SocketTimeoutException -> "timed out"
        is java.net.ConnectException -> "connection refused"
        is javax.net.ssl.SSLException -> "secure connection failed"
        is PortalException -> e.message?.lineSequence()?.firstOrNull() ?: "portal error"
        else -> e.message?.take(80) ?: e.javaClass.simpleName
    }

    /** Downloads for up to [seconds] and reports the average speed. */
    private fun download(url: String, seconds: Int): Pair<CheckState, String> {
        val req = Request.Builder().url(url).build()
        return try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return CheckState.FAIL to "Server refused (HTTP ${resp.code})"
                val src = resp.body!!.byteStream()
                val buf = ByteArray(64 * 1024)
                var total = 0L
                val t0 = System.nanoTime()
                val limit = seconds * 1_000_000_000L
                // Speed of each whole second, to show dips. The first is left out: every download starts slowly.
                val each = mutableListOf<Double>()
                var mark = t0; var atMark = 0L
                while (System.nanoTime() - t0 < limit) {
                    val n = src.read(buf)
                    if (n < 0) break
                    total += n
                    val now = System.nanoTime()
                    if (now - mark >= 1_000_000_000L) { each += (total - atMark) * 8 / ((now - mark) / 1e9) / 1e6; mark = now; atMark = total }
                }
                val secs = ((System.nanoTime() - t0) / 1e9).coerceAtLeast(0.2)
                val mbps = total * 8 / secs / 1_000_000
                val low = each.drop(1).minOrNull()
                val dips = low != null && low < 8 && low < mbps / 3
                val speed = speedText(mbps) + if (dips) ", dipping to ${speedText(low!!)}" else ""
                when {
                    mbps < 5 -> CheckState.FAIL to "$speed. Too slow for HD; SD may buffer"
                    mbps < 15 -> CheckState.WARN to "$speed. Fine for SD and HD, not enough for 4K"
                    dips -> CheckState.WARN to "$speed. Fast enough on average, but the dips can cause buffering"
                    mbps < 25 -> CheckState.OK to "$speed. Good for HD, borderline for 4K"
                    else -> CheckState.OK to "$speed. Good for HD and 4K"
                }
            }
        } catch (e: Exception) {
            CheckState.FAIL to "Failed (${friendly(e)})"
        }
    }
}
