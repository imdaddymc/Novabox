package com.novabox.tv.ui

import android.os.Looper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.PlaybackHolder
import com.novabox.tv.data.Channel
import com.novabox.tv.data.LogServer
import com.novabox.tv.data.Profile
import com.novabox.tv.data.StalkerClient
import com.novabox.tv.data.VodKind
import com.novabox.tv.player.PlayerActivity
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Bugs found in the 2.16.1 debug pass, fixed in 2.16.2. */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class Fixes2162Test {
    @get:Rule val rule = createEmptyComposeRule()
    private val server = MockWebServer()
    private var lookups = 0

    /** A silent sound file standing for an episode. */
    private fun wav(seconds: Int): ByteArray {
        val n = seconds * 8000
        return ByteBuffer.allocate(44 + n).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + n); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8000); putInt(8000); putShort(1); putShort(8)
            put("data".toByteArray()); putInt(n); repeat(n) { put(128.toByte()) }
        }.array()
    }
    private val long by lazy { wav(1200) }

    @Before fun up() {
        rule.mainClock.autoAdvance = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest): MockResponse {
                if (r.requestUrl!!.encodedPath == "/portal.php") return portal(r.requestUrl!!)
                if ("hang" in r.path!!) return MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE)
                val all = if ("short" in r.path!!) wav(2) else long
                val from = r.getHeader("Range")?.substringAfter("bytes=")?.substringBefore("-")?.toInt() ?: 0
                return MockResponse().setResponseCode(if (from > 0) 206 else 200)
                    .setHeader("Content-Range", "bytes $from-${all.size - 1}/${all.size}")
                    .setBody(Buffer().write(all, from, all.size - from))
            }
        }
        server.start(java.net.InetAddress.getByName("0.0.0.0"), 0)
        AppGraph.resetForTests(); AppGraph.init(ApplicationProvider.getApplicationContext()); AppGraph.settings.hdrOutput = false
        org.robolectric.shadows.ShadowLog.clear()
    }
    @Volatile private var linkWorks = false
    private val asked = java.util.concurrent.ConcurrentLinkedQueue<String>()

    private fun portal(u: okhttp3.HttpUrl): MockResponse {
        fun js(s: String) = MockResponse().setBody("""{"js":$s}""")
        val now = System.currentTimeMillis() / 1000
        return when (u.queryParameter("action")) {
            "handshake" -> js("""{"token":"T"}""")
            "get_profile" -> js("""{"id":"1","status":0}""")
            "create_link" -> if (linkWorks) js("""{"cmd":"ffmpeg http://127.0.0.2:${server.port}/long2.wav"}""") else MockResponse().setResponseCode(404)
            "get_categories" -> { asked += "categories"; js("""[{"id":"7","title":"Old portal"}]""").setHeadersDelay(800, java.util.concurrent.TimeUnit.MILLISECONDS) }
            "get_short_epg" -> { asked += "epg" + u.queryParameter("ch_id")
                js("""[{"name":"On now","descr":"","start_timestamp":${now - 600},"stop_timestamp":${now + 600}}]""").setHeadersDelay(800, java.util.concurrent.TimeUnit.MILLISECONDS) }
            else -> js("[]")
        }
    }
    private fun client() = StalkerClient(Profile(name = "t", portalUrl = server.url("/c/").toString(), mac = "00:1a:79:12:34:56"))

    @After fun down() { runCatching { server.shutdown() } }

    private fun until(ms: Long, c: () -> Boolean): Boolean {
        val e = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < e) {
            if (c()) return true
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); rule.mainClock.advanceTimeBy(50); Thread.sleep(10)
        }
        return c()
    }
    private fun pass(ms: Long) { repeat((ms / 50).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); rule.mainClock.advanceTimeBy(50) } }
    private fun shown(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun focused(t: String) = runCatching { rule.onNode(androidx.compose.ui.test.hasText(t) and androidx.compose.ui.test.isFocusable()).assertIsFocused() }.isSuccess
    private fun press(k: Key) { rule.onRoot().performKeyInput { pressKey(k) }; pass(200) }

    private fun episode(file: String, n: Int, startAt: Long? = null): PlayRequest.Vod = PlayRequest.Vod(
        "Show.S01E0$n", "http://127.0.0.1:${server.port}/$file$n.wav", null, direct = true, startAtMs = startAt,
        key = "d:show.s01e0$n", releaseName = "Show.S01E0$n.1080p.WEB",
        next = { lookups++; episode("long", n + 1) },
    )

    private fun links() = org.robolectric.shadows.ShadowLog.getLogsForTag("NovaPlay").map { it.msg }.filter { it.startsWith("play ") }

    /** Paused at [ms] with the controls hidden: the simulated sound runs far too fast to play on. */
    private fun ActivityScenario<PlayerActivity>.holdAt(ms: Long) {
        var p: androidx.media3.exoplayer.ExoPlayer? = null
        onActivity { a -> p = PlayerActivity::class.java.getDeclaredField("player").apply { isAccessible = true }.get(a) as androidx.media3.exoplayer.ExoPlayer; p!!.playWhenReady = false }
        assertTrue("loaded", until(10_000) { if (p!!.playWhenReady) p!!.playWhenReady = false; p!!.duration > 0 })
        onActivity { a -> p!!.pause(); p!!.seekTo(ms); if (shown("Show.S01E01")) a.onBackPressedDispatcher.onBackPressed() }
        until(2000) { false }
        assertEquals(ms, p!!.currentPosition)
        assertEquals("the first episode", 1, links().size)
        assertFalse("controls hidden", shown("Show.S01E0"))
    }


    private fun player(a: PlayerActivity) = PlayerActivity::class.java.getDeclaredField("player").apply { isAccessible = true }.get(a) as androidx.media3.exoplayer.ExoPlayer

    /** Episode 1 from a direct link, followed by one whose link comes from the portal. */
    private fun thenPortal() = episode("long", 1).copy(next = { PlayRequest.Vod("Show two", "two", 2, key = "e:1:1:2") })

    /** The next episode's link fails: it was marked watched, because the old one's place was saved for it. */
    @Test fun anEpisodeThatNeverStartedIsNotWatched() {
        AppGraph.client = client()
        PlaybackHolder.request = thenPortal()
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            sc.holdAt(1_180_000)
            assertTrue("the pill", until(3000) { shown("Next episode") })
            press(Key.DirectionCenter)
            assertTrue("it can't play", until(10_000) { shown("won't play") })
            sc.onActivity { it.finish() }
            until(500) { false }
        }
        assertEquals("nothing saved for it", null, AppGraph.watch.get("e:1:1:2"))
    }

    /** ...and Try again opened it at the old one's place, near the end. */
    @Test fun tryAgainStartsTheNextEpisodeFromTheBeginning() {
        AppGraph.client = client()
        PlaybackHolder.request = thenPortal()
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            sc.holdAt(1_180_000)
            assertTrue("the pill", until(3000) { shown("Next episode") })
            press(Key.DirectionCenter)
            assertTrue("it can't play", until(10_000) { shown("won't play") })
            linkWorks = true
            assertTrue("on Try again", until(3000) { focused("Try again") })
            press(Key.DirectionCenter)
            var at = -1L
            assertTrue("plays", until(8000) { links().last().endsWith("long2.wav").also { if (it) sc.onActivity { a -> at = player(a).currentPosition } } })
            assertTrue("from the beginning, not $at", at < 600_000)
        }
    }

    /** Pausing at the credits holds the countdown too. */
    @Test fun pausingHoldsTheCountdown() {
        val credits = android.graphics.Bitmap.createBitmap(320, 180, android.graphics.Bitmap.Config.ARGB_8888).also {
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = -1; textSize = 9f }
            android.graphics.Canvas(it).apply { drawColor(android.graphics.Color.BLACK); for (i in 0 until 7) drawText("Camera Operator  Jonathan Whitfield", 80f, 30f + i * 18, p) }
        }
        PlaybackHolder.request = episode("long", 1)
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            sc.onActivity { a -> a.pictureForTests = { credits }; player(a).let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true).build() } }
            sc.holdAt(1_010_000)
            sc.onActivity { player(it).play() }
            assertTrue("the prompt", until(15_000) { shown("UP NEXT") })
            press(Key.MediaPlayPause)
            sc.onActivity { assertFalse("paused", player(it).playWhenReady) }
            assertFalse("no controls over the prompt", shown("Forward 30"))
            pass(25_000)
            assertTrue("still there", shown("UP NEXT"))
            assertEquals("still the same episode", 1, links().size)
            press(Key.MediaPlayPause)
            assertTrue("goes on", until(8000) { links().size == 2 })
        }
    }

    /** Play/pause while the video is still loading did nothing. */
    @Test fun pausesWhileLoading() {
        PlaybackHolder.request = episode("hang", 1)
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            assertTrue("asked for", until(5000) { links().size == 1 })
            pass(600)
            press(Key.MediaPlayPause)
            sc.onActivity { assertFalse("paused", player(it).playWhenReady) }
            pass(600)
            press(Key.MediaPlayPause)
            sc.onActivity { assertTrue("plays", player(it).playWhenReady) }
        }
    }

    /** One failed look for the next episode ended the evening: the player closed at the end instead of going on. */
    @Test fun looksForTheNextEpisodeAgain() {
        var n = 0
        PlaybackHolder.request = episode("short", 1).copy(next = { if (n++ == 0) null else episode("long", 2) })
        ActivityScenario.launch(PlayerActivity::class.java).use { assertTrue("prompt", until(20_000) { shown("UP NEXT") }) }
    }

    private fun ch(id: String) = Channel(id, "Channel $id", id.toInt(), "x", "", "1")

    /** Moving on before a channel's guide arrived left it with "No guide data" for good. */
    @Test fun movingOnDoesNotLoseTheGuide() {
        AppGraph.client = client()
        val vm = AppViewModel()
        vm.loadEpg(ch("1"))
        assertTrue(until(5000) { "epg1" in asked })
        vm.loadEpg(ch("2"))
        assertTrue(until(5000) { vm.epg["2"]?.size == 1 })
        vm.loadEpg(ch("1"))
        assertTrue("asked again", until(5000) { vm.epg["1"]?.size == 1 })
    }

    /** An answer still on its way when the profile changes belongs to the old one. */
    @Test fun anOldPortalsCategoriesStayOut() {
        AppGraph.client = client()
        val vm = AppViewModel()
        vm.ensureCategories(VodKind.MOVIE)
        assertTrue(until(5000) { "categories" in asked })
        AppGraph.client = client()
        until(3000) { false }
        assertTrue("not in the new profile", vm.categories[VodKind.MOVIE].isNullOrEmpty())
    }

    /** The log's page is only there while its screen is: also when the screen closes before it was ready. */
    @Test fun theLogServerStaysStopped() {
        val s = LogServer { "log" }
        s.stop()
        assertEquals(null, s.start("127.0.0.1", 0))
    }
}
