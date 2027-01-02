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

/** The end of an episode with the remote: the Up next prompt, and the Next episode pill. */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class UpNextTest {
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
                val all = if ("short" in r.path!!) wav(2) else long
                val from = r.getHeader("Range")?.substringAfter("bytes=")?.substringBefore("-")?.toInt() ?: 0
                return MockResponse().setResponseCode(if (from > 0) 206 else 200)
                    .setHeader("Content-Range", "bytes $from-${all.size - 1}/${all.size}")
                    .setBody(Buffer().write(all, from, all.size - from))
            }
        }
        server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        AppGraph.resetForTests(); AppGraph.init(ApplicationProvider.getApplicationContext()); AppGraph.settings.hdrOutput = false
        org.robolectric.shadows.ShadowLog.clear()
    }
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

    @Test fun leftAndRightMoveBetweenPlayNowAndCancel() {
        PlaybackHolder.request = episode("short", 1)
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            assertTrue("prompt", until(30_000) { shown("UP NEXT") })
            assertTrue("starts on Play now", until(3000) { focused("Play now") })
            press(Key.DirectionRight)
            assertTrue("right goes to Cancel", focused("Cancel"))
            press(Key.DirectionLeft)
            assertTrue("left goes back", focused("Play now"))
            press(Key.DirectionUp); press(Key.DirectionDown)
            assertTrue("up and down stay", focused("Play now"))
            press(Key.DirectionRight); press(Key.DirectionCenter)
            sc.onActivity { assertTrue("Cancel leaves", it.isFinishing) }
        }
    }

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

    /** The credits aren't known by their sound: OK on the pill near the end goes on to the next episode. */
    @Test fun nextEpisodeComesUpNearTheEnd() {
        PlaybackHolder.request = episode("long", 1)
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            sc.holdAt(1_180_000)
            assertTrue("the pill", until(3000) { shown("Next episode") })
            press(Key.DirectionCenter)
            assertTrue("plays the next one", until(8000) { links().last().endsWith("long2.wav") })
            assertTrue("counts as watched", AppGraph.watch.get("d:show.s01e01")!!.watched)
        }
    }

    /** It stays away in the middle of an episode, where OK opens the controls as ever. */
    @Test fun noPillInTheMiddle() {
        PlaybackHolder.request = episode("long", 1)
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            sc.holdAt(1_180_000)
            assertTrue("the pill", until(3000) { shown("Next episode") })
            sc.holdAt(600_000)
            assertFalse("gone", shown("Next episode"))
            press(Key.DirectionCenter)
            assertTrue("controls", until(3000) { shown("Show.S01E01") })
            assertEquals("still the same episode", 1, links().size)
        }
    }

    /** Credits recognised on screen bring the prompt up; a scene after them takes it away again. */
    @Test fun creditsOnScreenBringThePromptUp() {
        fun picture(draw: android.graphics.Canvas.(android.graphics.Paint) -> Unit) = android.graphics.Bitmap.createBitmap(320, 180, android.graphics.Bitmap.Config.ARGB_8888)
            .also { android.graphics.Canvas(it).draw(android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = -1; textSize = 9f }) }
        val credits = picture { p -> drawColor(android.graphics.Color.BLACK); for (i in 0 until 7) drawText("Camera Operator  Jonathan Whitfield", 80f, 30f + i * 18, p) }
        val scene = picture { drawColor(android.graphics.Color.rgb(120, 140, 160)) }
        var now = scene
        PlaybackHolder.request = episode("long", 1)
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            sc.onActivity { it.pictureForTests = { now } }
            // Without its sound the player keeps time by the clock.
            sc.onActivity { a -> (PlayerActivity::class.java.getDeclaredField("player").apply { isAccessible = true }.get(a) as androidx.media3.exoplayer.ExoPlayer).let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true).build() } }
            sc.holdAt(1_010_000)
            sc.onActivity { a -> (PlayerActivity::class.java.getDeclaredField("player").apply { isAccessible = true }.get(a) as androidx.media3.exoplayer.ExoPlayer).play() }
            until(3000) { false }
            assertFalse("not over the story", shown("UP NEXT"))
            now = credits
            assertTrue("the prompt", until(15_000) { shown("UP NEXT") })
            assertEquals("still the same episode", 1, links().size)
            now = scene
            assertTrue("the story is back", until(5000) { !shown("UP NEXT") })
            assertEquals("still the same episode", 1, links().size)
            now = credits
            assertTrue("and again", until(15_000) { shown("UP NEXT") })
            assertTrue("on Play now", until(3000) { focused("Play now") })
            press(Key.DirectionCenter)
            assertTrue("plays the next one", until(8000) { links().last().endsWith("long2.wav") })
            assertTrue("counts as watched", AppGraph.watch.get("d:show.s01e01")!!.watched)
        }
    }

    /** 2.17: leaving while the credits are on screen finishes the episode, also after Cancel; going back into the story first doesn't. */
    private fun leaveAfterCredits(rewind: Boolean) {
        fun picture(draw: android.graphics.Canvas.(android.graphics.Paint) -> Unit) = android.graphics.Bitmap.createBitmap(320, 180, android.graphics.Bitmap.Config.ARGB_8888)
            .also { android.graphics.Canvas(it).draw(android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = -1; textSize = 9f }) }
        val credits = picture { p -> drawColor(android.graphics.Color.BLACK); for (i in 0 until 7) drawText("Camera Operator  Jonathan Whitfield", 80f, 30f + i * 18, p) }
        val scene = picture { drawColor(android.graphics.Color.rgb(120, 140, 160)) }
        var now = scene
        PlaybackHolder.request = episode("long", 1)
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            sc.onActivity { it.pictureForTests = { now } }
            fun player(f: (androidx.media3.exoplayer.ExoPlayer) -> Unit) { sc.onActivity { a -> f(PlayerActivity::class.java.getDeclaredField("player").apply { isAccessible = true }.get(a) as androidx.media3.exoplayer.ExoPlayer) } }
            player { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true).build() }
            sc.holdAt(1_010_000)   // 84 %: not finished by position alone
            player { it.play() }
            now = credits
            assertTrue("the prompt", until(15_000) { shown("UP NEXT") })
            assertTrue(until(3000) { focused("Play now") })
            press(Key.DirectionRight)
            assertTrue("on Cancel", until(3000) { focused("Cancel") })
            press(Key.DirectionCenter)
            assertTrue("carries on", until(3000) { !shown("UP NEXT") })
            player { it.pause(); if (rewind) it.seekTo(600_000) }
            until(500) { false }
            assertEquals("still the same episode", 1, links().size)
            assertTrue("not finished yet", AppGraph.watch.get("d:show.s01e01")?.watched != true)
            sc.onActivity { it.finish() }
            until(500) { false }
        }
        assertEquals(!rewind, AppGraph.watch.get("d:show.s01e01")!!.watched)
    }
    @Test fun leavingDuringTheCreditsFinishesIt() = leaveAfterCredits(rewind = false)
    @Test fun leavingBackInTheStoryDoesNot() = leaveAfterCredits(rewind = true)

    /** An episode that follows straight on must see what the one before it taught. */
    @Test fun theNextEpisodeKnowsWhatWasJustLearned() {
        val r = java.util.Random(1)
        val intro = IntArray(2800) { r.nextInt() or 1 }
        fun region(at: Int) = IntArray(com.novabox.tv.data.SkipPrints.INTRO_FRAMES) { r.nextInt() or 1 }.also { intro.copyInto(it, at) }
        fun heard(e: String, at: Int) = com.novabox.tv.data.SkipPrints.Heard(e, region(at), null, false, false)
        com.novabox.tv.data.SkipStore.clear()
        com.novabox.tv.data.SkipStore.learnLater("p:1", heard("1", 3000))
        com.novabox.tv.data.SkipStore.learnLater("p:1", heard("2", 5000))
        assertEquals(2800.0, com.novabox.tv.data.SkipStore.loadLearned("p:1")!!.intro!!.size.toDouble(), 64.0)
    }
}
