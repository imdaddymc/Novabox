package com.novabox.tv.data

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import java.net.Inet4Address
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The TV's Wi-Fi link. [rssi] in dBm. No network name or access point address is read. */
data class WifiState(val band: String, val linkMbps: Int, val rssi: Int) {
    val slowBand get() = band == "2.4 GHz"
    /** Signal or link too poor for steady HD, whatever the router answers. */
    val weak get() = rssi < -75 || linkMbps in 1..29

    override fun toString(): String {
        val signal = when { rssi >= -60 -> "strong"; rssi >= -70 -> "good"; rssi >= -80 -> "weak"; else -> "very weak" }
        return "Wi-Fi $band" + (if (linkMbps > 0) ", link $linkMbps Mbps" else "") + ", signal $signal ($rssi dBm)"
    }

    companion object {
        fun bandOf(mhz: Int): String? = when (mhz) {
            in 2400..2500 -> "2.4 GHz"
            in 4900..5924 -> "5 GHz"
            in 5925..7125 -> "6 GHz"
            else -> null
        }
    }
}

/** Free and total memory of the TV, in MB. [low]: Android is closing things to make room. */
data class MemoryState(val freeMb: Long, val totalMb: Long, val low: Boolean) {
    override fun toString() = "memory $freeMb of $totalMb MB free" + if (low) " (low)" else ""
}

/** What the network and the TV looked like at one moment. */
data class NetHealth(val connection: String, val wifi: WifiState?, val memory: MemoryState?) {
    override fun toString() = listOfNotNull(wifi?.toString() ?: connection, memory?.toString()).joinToString(", ")

    companion object {
        /** Quick system calls, but kept off the main thread. Also notes in the log when the Wi-Fi changed band. */
        fun read(context: Context): NetHealth {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = localNetwork(cm)
            val caps = net?.let { cm.getNetworkCapabilities(it) }
            val onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            val connection = when {
                caps == null -> "no network"
                onWifi -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "network cable"
                else -> "other network"
            }
            val wifi = if (onWifi) wifi(context) else null
            val memory = runCatching {
                val m = ActivityManager.MemoryInfo()
                (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(m)
                MemoryState(m.availMem shr 20, m.totalMem shr 20, m.lowMemory)
            }.getOrNull()?.takeIf { it.totalMb > 0 }
            return NetHealth(connection, wifi, memory).also { noteChange(context, it.wifi?.band ?: connection) }
        }

        @Suppress("DEPRECATION")
        private fun wifi(context: Context): WifiState? = runCatching {
            val info = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo
            WifiState.bandOf(info.frequency)?.let { WifiState(it, info.linkSpeed.coerceAtLeast(0), info.rssi) }
        }.getOrNull()

        /** The Wi-Fi or cable itself, also while a VPN is on. */
        @Suppress("DEPRECATION")
        private fun localNetwork(cm: ConnectivityManager): Network? {
            fun local(n: Network?) = n != null && cm.getNetworkCapabilities(n)?.let {
                !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
            } == true
            return cm.activeNetwork?.takeIf(::local) ?: cm.allNetworks.firstOrNull(::local) ?: cm.activeNetwork
        }

        private fun link(context: Context) = (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
            .let { cm -> localNetwork(cm)?.let { cm.getLinkProperties(it) } }

        /** The router's address on the home network. */
        fun router(context: Context): String? = runCatching {
            link(context)?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address && it.gateway?.isAnyLocalAddress == false }?.gateway?.hostAddress
        }.getOrNull()

        /** The TV's own address on the home network. */
        fun address(context: Context): String? = runCatching {
            link(context)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }?.hostAddress
        }.getOrNull()

        /** Kept between runs, so a move that happened while nothing played is noticed the next time something does. */
        @Synchronized
        private fun noteChange(context: Context, now: String) {
            val p = context.getSharedPreferences("nethealth", Context.MODE_PRIVATE)
            val before = p.getString("link", null)
            val seen = p.getLong("seen", 0)
            val t = System.currentTimeMillis()
            if (before != now) {
                if (before != null) {
                    val last = if (t - seen > 5 * 60_000) " (last seen ${SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(seen))})" else ""
                    PlaybackLog.add(LogKind.WIFI, "Connection changed from $before to $now$last")
                }
                p.edit().putString("link", now).putLong("seen", t).apply()
            } else if (t - seen > 60_000) p.edit().putLong("seen", t).apply()
        }

        /** About this TV, for the top of a shared log. */
        fun device() = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"
    }
}

/** Answer times from one address. */
data class Ping(val sent: Int, val received: Int, val avgMs: Double, val maxMs: Double) {
    val lossPercent get() = if (sent == 0) 0 else (sent - received) * 100 / sent

    override fun toString() = if (received == 0) "no answer" else
        "%.0f ms, slowest %.0f ms, %d%% lost".format(Locale.US, avgMs, maxMs, lossPercent)

    companion object {
        /** Blocks for up to [count] × 0.2 s, or 4 s when nothing answers. Null when the TV can't ping at all. */
        fun run(host: String, count: Int = 8): Ping? {
            // Only ever a numeric address, never text from a server.
            if (!Regex("[0-9.]{7,15}").matches(host)) return null
            return runCatching {
                val p = ProcessBuilder("ping", "-n", "-c", "$count", "-i", "0.2", "-w", "4", host).redirectErrorStream(true).start()
                try { parse(p.inputStream.bufferedReader().readText()) } finally { p.destroy() }
            }.getOrNull()
        }

        fun parse(out: String): Ping? {
            val m = Regex("(\\d+) packets transmitted, (\\d+) (?:packets )?received").find(out) ?: return null
            val t = Regex("= ?[\\d.]+/([\\d.]+)/([\\d.]+)").find(out)
            return Ping(m.groupValues[1].toInt(), m.groupValues[2].toInt(), t?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0, t?.groupValues?.get(2)?.toDoubleOrNull() ?: 0.0)
        }
    }
}

/** Where a stall most likely came from. An estimate: pings show delay and loss, not how much fits through. */
enum class StallCause(val label: String) {
    WIFI("Wi-Fi"), INTERNET("internet connection"), PROVIDER("provider"), TV("the TV itself"), UNKNOWN("unclear");

    companion object {
        /** [speed] and [needed] in Mbps; null when not known. */
        fun of(speed: Double?, needed: Double?, health: NetHealth?, router: Ping?, internet: Ping?): Pair<StallCause, String> {
            val wifi = health?.wifi
            val home = if (wifi != null) "Wi-Fi" else "home network"
            // A router that never answers pings says nothing when the internet behind it does answer.
            val routerKnown = router?.takeIf { it.received > 0 || (internet?.received ?: 0) == 0 }
            // The video itself is on the same connection and slows the answers a little: only clear trouble counts.
            fun bad(p: Ping, ms: Int, worst: Int) = p.lossPercent >= 20 || p.avgMs > ms || p.maxMs > worst
            return when {
                health?.connection == "no network" -> WIFI to "the TV had no network"
                speed != null && needed != null && speed >= needed * 1.3 ->
                    TV to "the video was arriving fast enough, so the TV may have been short of memory or unable to decode it in time"
                routerKnown != null && bad(routerKnown, 150, 1000) -> WIFI to "your router was slow to answer over the $home"
                wifi?.weak == true -> WIFI to "the signal or link speed was low"
                internet == null -> UNKNOWN to "not enough readings"
                bad(internet, 250, 1200) ->
                    (if (routerKnown == null) UNKNOWN to "the internet was slow to answer, and the router doesn't answer checks"
                    else INTERNET to "the router answered normally but the internet didn't")
                else -> PROVIDER to "the router and the internet answered normally while the video came too slowly" +
                    if (wifi?.slowBand == true) ". The TV is on the slower 2.4 GHz Wi-Fi, so that could still be part of it" else ""
            }
        }
    }
}
