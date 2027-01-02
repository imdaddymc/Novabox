package com.novabox.tv.data

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.HttpURLConnection
import java.net.URL

/** 2.14.0: the log keeps secrets out, survives a restart and can be read from another device. */
@RunWith(RobolectricTestRunner::class)
class PlaybackLogTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun nothingSecretIsKept() {
        fun gone(raw: String, vararg secrets: String) { val c = PlaybackLog.clean(raw); secrets.forEach { assertFalse("$it in: $c", it in c) } }
        gone("x http://user1:pw2@z1.example.net:8080/live/bob/hunter2/55.ts?play_token=AbC9&mac=00:1A:79:12:34:56 y", "user1", "pw2", "bob", "hunter2", "AbC9", "00:1A")
        gone("rtmp://h.example/live/secret9", "secret9")
        gone("Login refused for 00:1a:79:12:34:56 and 00-1A-79-12-34-56, mac=00%3A1A%3A79%3A12%3A34%3A56", "12:34", "12-34", "3A79")
        gone("Authorization: Bearer 7F3A99, token=q1w2e3; password: swordfish", "7F3A99", "q1w2e3", "swordfish")
        gone("device 9F86D081884C7D659A2FEAA0C55AD015A3BF4F1B", "9F86D081")
        assertEquals("from z1.example.net (.mkv).", PlaybackLog.clean("from ${PlaybackLog.source("https://z1.example.net/a/b/c.mkv?t=1")}."))
        // Ordinary words stay.
        for (ok in listOf("Hell's Kitchen, Season 25 · Episode 1 at 1:02:03", "Boarding Pass 57", "InvalidResponseCodeException", "Router 4 ms, slowest 12 ms, 0% lost"))
            assertEquals(ok, PlaybackLog.clean(ok))
    }

    @Test fun survivesARestart() {
        PlaybackLog.init(context); PlaybackLog.clear()
        PlaybackLog.add(LogKind.PLAY, "Film"); PlaybackLog.add(LogKind.STALL, "Film at 1:00\tx")
        PlaybackLog.add(LogKind.CAUSE, "Provider: slow"); PlaybackLog.flush()
        PlaybackLog.init(context); PlaybackLog.flush()
        assertEquals(listOf(LogKind.PLAY, LogKind.STALL, LogKind.CAUSE), PlaybackLog.entries().map { it.kind })
        assertEquals("1 stall in the last 24 hours. Likely causes: provider 1", PlaybackLog.summary())
        PlaybackLog.clear(); PlaybackLog.flush(); PlaybackLog.init(context); PlaybackLog.flush()
        assertTrue(PlaybackLog.entries().isEmpty())
        assertNull(PlaybackLog.parse("half a li"))
    }

    @Test fun readFromAnotherDevice() {
        val server = LogServer { "line <b>1</b>" }
        val port = server.start("127.0.0.1", 0)!!
        fun get(path: String, method: String = "GET") = (URL("http://127.0.0.1:$port$path").openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection).apply { requestMethod = method }
        assertTrue("&lt;b&gt;1" in get("/").inputStream.bufferedReader().readText())
        assertEquals("line <b>1</b>", get("/lodestar-log.txt").inputStream.bufferedReader().readText())
        assertEquals(404, get("/../secrets").responseCode)
        assertEquals(405, get("/", "DELETE").responseCode)
        server.stop()
        assertTrue("Closed with the screen", runCatching { get("/").responseCode }.getOrDefault(-1) != 200)
    }

    @Test fun pingOutput() {
        val p = Ping.parse("8 packets transmitted, 6 received, 25% packet loss, time 1410ms\nrtt min/avg/max/mdev = 1.9/42.5/310.0/80.1 ms")!!
        assertEquals(25, p.lossPercent); assertEquals(42.5, p.avgMs, 0.01); assertEquals(310.0, p.maxMs, 0.01)
        assertEquals(0, Ping.parse("8 packets transmitted, 0 received, 100% packet loss, time 1ms")!!.received)
        assertNull(Ping.parse("ping: not permitted")); assertNull(Ping.run("1.1.1.1; reboot"))
        val d = NetworkDiagnostics(context)
        assertEquals(CheckState.WARN, d.routerState(p, true).first)
        assertEquals(CheckState.WARN, d.memoryState(MemoryState(100, 1900, false)).first)
        assertEquals("2.4 GHz", WifiState.bandOf(2437)); assertEquals("5 GHz", WifiState.bandOf(5745)); assertEquals("6 GHz", WifiState.bandOf(5955))
    }
}
