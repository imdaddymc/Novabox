package com.novabox.tv.player

import com.novabox.tv.data.LogKind
import com.novabox.tv.data.MemoryState
import com.novabox.tv.data.NetHealth
import com.novabox.tv.data.Ping
import com.novabox.tv.data.StallCause
import com.novabox.tv.data.WifiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.14.0: what counts as a stall, the speeds written with it, and the likely cause. */
class PlaybackSessionTest {
    private val log = mutableListOf<Pair<LogKind, String>>()
    private var asked: Pair<Double?, Double?>? = null
    private val wifi24 = NetHealth("Wi-Fi", WifiState("2.4 GHz", 130, -61), MemoryState(300, 1900, false))
    private val s = PlaybackSession("Film", { k, t -> log += k to t }, { wifi24 }, { a, b -> asked = a to b })
    private var t = 0L
    private var bytes = 0L

    /** [n] seconds in which [mbps] arrive. */
    private fun run(n: Int, mbps: Double, buffered: Long, loading: Boolean = true, playing: Boolean = true) =
        repeat(n) { t += 1000; bytes += (mbps * 125_000).toLong(); s.tick(t, bytes, buffered, loading, playing) }

    private fun count(k: LogKind) = log.count { it.first == k }

    @Test fun stallWithSpeedsAndLength() {
        s.open(t, "host (.mkv)"); s.buffering(t, 0, false)
        assertEquals("The first load isn't a stall", 0, count(LogKind.STALL))
        t += 2000; s.ready(t)
        // 580 Mbit in all for the 79 s played, less the 25 s the buffer shrank by: 10.6 Mbps.
        run(70, 8.0, 30_000)
        run(10, 2.0, 5_000)
        s.buffering(t, 754_000, false)
        val line = log.last { it.first == LogKind.STALL }.second
        assertTrue(line, "at 12:34" in line && "arriving at 2.0 Mbps" in line && "2.4 GHz" in line && "300 of 1900 MB" in line)
        assertEquals(2.0, asked!!.first!!, 0.1)
        assertTrue("needs ${asked!!.second}", asked!!.second!! in 10.0..11.0)
        t += 4200; s.ready(t)
        assertEquals("after 4.2 s", log.last().second)
        s.end(t)
        assertTrue(log.last().second, "1 stall, 4.2 s waiting" in log.last().second)
        assertEquals("One reading a minute", 1, count(LogKind.SAMPLE))
    }

    @Test fun jumpsAndPausesAreNotStalls() {
        s.open(t, "h"); s.ready(t); run(5, 8.0, 30_000)
        s.jumped(); s.buffering(t, 0, false); t += 3000; s.ready(t)
        assertEquals(0, count(LogKind.STALL))
        run(5, 8.0, 30_000)
        s.buffering(t, 0, false); s.paused(t + 500, 0)
        assertEquals(1, count(LogKind.STALL))
        s.ready(t + 60_000); s.continued(t + 60_000)
        assertEquals(LogKind.PAUSE to "for 59.5 s at 0:00", log.last())
        s.end(t + 60_000)
        assertTrue(log.last().second, "0.5 s waiting" in log.last().second)
    }

    /** A jump inside what is already loaded may bring no "ready": later stalls must still count. */
    @Test fun stallAfterAJumpWithoutWaiting() {
        s.open(t, "h"); s.ready(t); run(3, 8.0, 30_000)
        s.jumped(); run(3, 8.0, 30_000)
        s.buffering(t, 0, false)
        assertEquals(1, count(LogKind.STALL))
    }

    /** Full buffer: nothing downloads, which must not look like a slow connection. */
    @Test fun restingIsNotSlow() {
        s.open(t, "h"); s.ready(t)
        run(10, 20.0, 60_000); run(20, 0.0, 60_000, loading = false)
        assertEquals(null, s.speed(10))
        assertEquals(20.0, s.speed(60)!!, 2.5)
    }

    /** The start as steps, which showed a server that took 14 s on the real TV. */
    @Test fun startSteps() {
        val s = PlaybackSession("Show", { k, t -> log += k to t }, { null }, linkMs = 800)
        val list = Any(); val seg = Any()
        s.open(0, "h (.m3u8)")
        s.requests.asked(list, "/a/index.m3u8", 0); s.requests.answered(list, 200, 400); s.requests.bytes(list, 2000); s.requests.ended(list, 500)
        s.requests.asked(seg, "/a/1.ts", 500); assertEquals(2500L, s.requests.waiting(3000)); s.requests.failed("/a/1.ts", 503, 3000)
        s.requests.asked(seg, "/a/1.ts", 4000); s.requests.answered(seg, 200, 18_000); s.requests.bytes(seg, 3_100_000); assertEquals(null, s.requests.waiting(18_100))
        s.picture(18_200); s.ready(18_200)
        assertEquals("after 19.0 s: link from the portal in 0.8 s; playlist answered in 0.4 s (HTTP 200), 2 KB in 0.1 s; " +
            "video failed after 2.5 s (HTTP 503); video answered in 14.0 s (HTTP 200), 3.1 MB so far; first picture at 19.0 s", log.last().second)
    }

    @Test fun causes() {
        val good = Ping(8, 8, 4.0, 12.0); val lossy = Ping(8, 5, 90.0, 600.0); val silent = Ping(8, 0, 0.0, 0.0)
        val five = NetHealth("Wi-Fi", WifiState("5 GHz", 780, -50), null)
        fun cause(speed: Double?, need: Double?, h: NetHealth?, r: Ping?, i: Ping?) = StallCause.of(speed, need, h, r, i)
        assertEquals(StallCause.PROVIDER, cause(2.0, 8.0, five, good, good).first)
        assertTrue("2.4 GHz" in cause(2.0, 8.0, wifi24, good, good).second)
        assertEquals(StallCause.WIFI, cause(2.0, 8.0, five, lossy, lossy).first)
        assertEquals(StallCause.WIFI, cause(2.0, 8.0, NetHealth("Wi-Fi", WifiState("5 GHz", 20, -82), null), good, good).first)
        assertEquals(StallCause.WIFI, cause(0.0, 8.0, NetHealth("no network", null, null), null, null).first)
        assertEquals(StallCause.INTERNET, cause(2.0, 8.0, five, good, silent).first)
        assertEquals("A router that ignores pings isn't to blame", StallCause.PROVIDER, cause(2.0, 8.0, five, silent, good).first)
        assertEquals(StallCause.TV, cause(20.0, 8.0, five, good, good).first)
        assertEquals(StallCause.UNKNOWN, cause(2.0, null, five, null, null).first)
    }
}
