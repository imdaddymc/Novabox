package com.novabox.tv.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration

/** 2.11: sound timing: the clock the picture follows, what is remembered, and the Audio panel. */
@OptIn(ExperimentalTestApi::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class AudioDelayTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private var act: ActivityScenario<PlayerActivity>? = null

    @Before fun up() {
        listOf("settings", "audio_delay").forEach { ctx.getSharedPreferences(it, 0).edit().clear().commit() }
        AudioDelay.ms = 0
        AppGraph.resetForTests(); AppGraph.init(ctx)
        AppGraph.settings.hdrOutput = false
    }
    @After fun down() { act?.close(); AudioDelay.ms = 0 }

    /** Where the speaker is, in µs of sound; the test moves it by hand. */
    @Volatile private var heardUs = AudioSink.CURRENT_POSITION_NOT_SET

    private fun fakeSink() = java.lang.reflect.Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, m, a ->
        when (m.name) {
            "getCurrentPositionUs" -> heardUs
            "supportsFormat", "hasPendingData" -> true
            "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
            "getFormatOffloadSupport" -> AudioOffloadSupport.DEFAULT_UNSUPPORTED
            "handleBuffer" -> { val b = a[0] as ByteBuffer; if (heardUs == AudioSink.CURRENT_POSITION_NOT_SET) heardUs = a[1] as Long; b.position(b.limit()); true }
            "getPlaybackParameters" -> PlaybackParameters.DEFAULT
            else -> when (m.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Long.TYPE -> 0L
                java.lang.Integer.TYPE -> 0
                else -> null
            }
        }
    } as AudioSink

    private fun wav(seconds: Int): File {
        val data = 8000 * 2 * seconds
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(8000).putInt(16000).putShort(2).putShort(16).put("data".toByteArray()).putInt(data)
        return File.createTempFile("quiet", ".wav").apply { writeBytes(b.array()); deleteOnExit() }
    }

    private fun run(ms: Int) = repeat(ms / 10) { ShadowSystemClock.advanceBy(Duration.ofMillis(10)); shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(3) }

    /** The real player: its clock, which places every video frame, against where the sound is. */
    @Test fun pictureClockMovesAgainstTheSound() {
        val p = ExoPlayer.Builder(ctx, { h, _, al, _, _ -> arrayOf(MediaCodecAudioRenderer(ctx, MediaCodecSelector.DEFAULT, h, al, DelayedAudioSink(fakeSink()))) }).build()
        try {
            p.setMediaItem(MediaItem.fromUri(Uri.fromFile(wav(60)))); p.prepare(); p.play()
            repeat(200) { if (!p.isPlaying) run(20) }
            assertTrue("playing; error ${p.playerError}", p.isPlaying)
            val base = heardUs
            fun gap(heardMs: Long): Long { heardUs = base + heardMs * 1000; run(200); return p.currentPosition - heardMs }
            assertEquals("in step", 0.0, gap(5_000).toDouble(), 30.0)
            AudioDelay.ms = 400
            assertEquals("sound later: the picture runs ahead", 400.0, gap(6_000).toDouble(), 30.0)
            AudioDelay.ms = -400
            // Back in time isn't possible: the picture holds until the sound is past it.
            val held = p.currentPosition
            assertTrue("never jumps back", gap(6_100).let { p.currentPosition } >= held - 30)
            assertEquals("sound earlier: the picture runs behind", -400.0, gap(8_000).toDouble(), 30.0)
            assertNull(p.playerError)
        } finally { p.release() }
    }

    @Test fun rememberedPerItemOverTheGeneralValue() {
        AudioDelay.set(ctx, "live:1", 150)
        assertEquals(150, AudioDelay.get(ctx, "live:1")); assertEquals(0, AudioDelay.get(ctx, "live:2"))
        AudioDelay.setGeneral(ctx, "live:3", 200)
        assertEquals(150, AudioDelay.get(ctx, "live:1")); assertEquals(200, AudioDelay.get(ctx, "live:2")); assertEquals(200, AudioDelay.get(ctx, "live:3"))
        AudioDelay.set(ctx, "live:2", 0)
        assertEquals("in step on purpose", 0, AudioDelay.get(ctx, "live:2"))
        AudioDelay.set(ctx, "live:2", 200); AudioDelay.setGeneral(ctx, null, 50)
        assertEquals("follows the general value again", 50, AudioDelay.get(ctx, "live:2"))
    }

    // ------------------------------------------------ the panel, on the real player screen

    private fun step(n: Int = 8) = repeat(n) { rule.mainClock.advanceTimeBy(60); shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
    private fun press(a: Key, b: Key? = null, c: Key? = null) = listOfNotNull(a, b, c).forEach { rule.onNode(isFocused()).performKeyInput { pressKey(it) }; step() }
    private fun focusedText() = runCatching { rule.onNode(isFocused()).fetchSemanticsNode().config.toString() }.getOrElse { "none" }
    private fun focused(t: String) { repeat(60) { if (t in focusedText()) return; step(2); Thread.sleep(20) }; throw AssertionError("wanted $t; focused ${focusedText()}") }
    private fun shows(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun open(r: PlayRequest) {
        act?.close()
        PlaybackHolder.request = r
        rule.mainClock.autoAdvance = false
        act = ActivityScenario.launch(Intent(ctx, PlayerActivity::class.java))
        step(20)
    }
    private fun save(name: String) {
        if (System.getenv("SHOTS") != "1") return
        step()
        act!!.onActivity { a ->
            val v = a.window.decorView
            fun hide(x: android.view.View) {
                if (x is android.view.TextureView) x.visibility = android.view.View.INVISIBLE
                if (x is android.view.ViewGroup) for (i in 0 until x.childCount) hide(x.getChildAt(i))
            }
            hide(v)
            val bmp = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888); v.draw(android.graphics.Canvas(bmp))
            File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        }
    }
    private fun episode(n: Int, show: String = "9") = PlayRequest.Vod("The Show", Uri.fromFile(wav(30)).toString(), n, direct = true, key = "s:$show:$n",
        item = VodItem(show, VodKind.SERIES, "The Show", "", "", "", "", "", "", "", "", "", emptyList(), ""))

    @Test fun setInAFilmAndRememberedForTheShow() {
        open(episode(1))
        press(Key.MediaAudioTrack); focused("In step")
        press(Key.DirectionRight, Key.DirectionRight, Key.DirectionRight); focused("Sound 0.15 s later")
        assertEquals("At once", 150, AudioDelay.ms)
        save("01-sound-later")
        press(Key.DirectionLeft); focused("Sound 0.1 s later")
        press(Key.DirectionCenter)
        assertFalse("OK closes the panel", shows("Sound timing"))
        open(episode(2)); assertEquals("The next episode too", 100, AudioDelay.ms)
        open(episode(1, show = "10")); assertEquals("Not another show", 0, AudioDelay.ms)
        open(episode(3)); press(Key.MediaAudioTrack); focused("Sound 0.1 s later")
        press(Key.DirectionDown); focused("Put back in step"); press(Key.DirectionCenter)
        focused("In step"); assertEquals(0, AudioDelay.ms); assertFalse(shows("Put back in step"))
    }

    @Test fun setOnAChannelThenEverywhere() {
        fun ch(id: String) = Channel(id = id, number = id.toInt(), name = "Channel $id", cmd = Uri.fromFile(wav(30)).toString(), logo = "", genreId = "")
        val list = listOf(ch("1"), ch("2"))
        open(PlayRequest.Live(list, 0, direct = true))
        press(Key.MediaAudioTrack); focused("In step")
        repeat(2) { press(Key.DirectionLeft) }; focused("Sound 0.1 s earlier"); assertEquals(-100, AudioDelay.ms)
        press(Key.Back); step(20)
        open(PlayRequest.Live(list, 1, direct = true)); assertEquals(0, AudioDelay.ms)
        open(PlayRequest.Live(list, 0, direct = true)); assertEquals(-100, AudioDelay.ms)
        press(Key.MediaAudioTrack); focused("Sound 0.1 s earlier")
        press(Key.DirectionDown, Key.DirectionDown); focused("Use for all channels and films")
        save("02-channel")
        press(Key.DirectionCenter); focused("Sound 0.1 s earlier"); assertFalse(shows("Use for all"))
        open(PlayRequest.Live(list, 1, direct = true)); assertEquals(-100, AudioDelay.ms)
    }
}
