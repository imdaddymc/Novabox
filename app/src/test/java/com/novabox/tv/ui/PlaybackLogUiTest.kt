package com.novabox.tv.ui

import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.CheckResult
import com.novabox.tv.data.CheckState
import com.novabox.tv.data.LogKind
import com.novabox.tv.data.NetworkDiagnostics
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.PlaybackHolder
import com.novabox.tv.data.PlaybackLog
import com.novabox.tv.player.PlayerActivity
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
import java.io.File

/** 2.14.0: the playback log screen, the longer network check, and the full player writing to the log. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlaybackLogUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun up() {
        AppGraph.resetForTests(); AppGraph.init(ApplicationProvider.getApplicationContext())
        PlaybackLog.clear(); PlaybackLog.flush()
    }

    private fun shot(name: String) {
        if (System.getenv("SHOTS") != "1") return
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun press(k: Key) { rule.onRoot().performKeyInput { pressKey(k) }; rule.waitForIdle() }
    private fun on(label: String) = rule.onAllNodes(isFocused() and (hasText(label, substring = true) or hasAnyDescendant(hasText(label, substring = true))), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun logScreenWithTheRemote() {
        PlaybackLog.add(LogKind.PLAY, "Hell's Kitchen, Season 25 · Episode 1, from tv.example.net (.m3u8). Wi-Fi 2.4 GHz, link 130 Mbps, signal good (-61 dBm), memory 412 of 1907 MB free")
        PlaybackLog.add(LogKind.READY, "after 19.0 s: link from the portal in 0.8 s; playlist answered in 0.4 s (HTTP 200), 2 KB in 0.1 s; video answered in 14.0 s (HTTP 200), 3.1 MB in 2.6 s; first picture at 19.0 s")
        PlaybackLog.add(LogKind.SAMPLE, "minute reading")
        PlaybackLog.add(LogKind.STALL, "Hell's Kitchen, Season 25 · Episode 1 at 12:34, video arriving at 2.1 Mbps, needs about 6.2 Mbps, Wi-Fi 2.4 GHz, link 130 Mbps, signal good (-61 dBm), memory 405 of 1907 MB free")
        PlaybackLog.add(LogKind.CAUSE, "Provider: the router and the internet answered normally while the video came too slowly. The TV is on the slower 2.4 GHz Wi-Fi, so that could still be part of it. Router 6 ms, slowest 21 ms, 0% lost; internet 14 ms, slowest 33 ms, 0% lost")
        PlaybackLog.add(LogKind.RESUME, "after 4.2 s")
        rule.setContent { NovaTheme { ScreenBackground { PlaybackLogScreen() } } }
        rule.waitForIdle()
        rule.onNodeWithText("1 stall in the last 24 hours. Likely causes: provider 1").assertExists()
        rule.onNodeWithText("minute reading").assertDoesNotExist()
        shot("playback-log")
        assertTrue("Opens on Clear log", on("Clear log"))
        press(Key.DirectionRight); assertTrue("▶ goes into the list", !on("Clear log"))
        repeat(6) { press(Key.DirectionDown) }
        assertTrue("▼ scrolls to the oldest", on("tv.example.net"))
        press(Key.DirectionLeft); assertTrue("◀ comes back", on("Clear log"))
    }

    @Test fun networkCheckFits() {
        val vm = AppViewModel()
        val d = NetworkDiagnostics(AppGraph.appContext)
        rule.setContent { NovaTheme { ScreenBackground { NetworkCheckScreen(vm) } } }
        rule.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); !vm.netRunning }
        assertTrue("The run is in the log", PlaybackLog.entries().any { it.kind == LogKind.CHECK })
        val sample = listOf("Wi-Fi · IP 192.168.1.20 · signal good (-61 dBm) · 2.4 GHz, 130 Mbps link. 5 GHz Wi-Fi is usually faster", "6 ms, slowest 21 ms, 0% lost", "Online · 31 ms response",
            "52 Mbps, dipping to 3.1 Mbps. Fast enough on average, but the dips can cause buffering", "Responding · 120 ms · address found in 14 ms", "Logged in · 340 ms",
            "CNN 4K: Receiving 9.1 Mbps, but this channel needs 18 Mbps. Expect buffering", "112 of 1907 MB free. Restarting the TV frees some")
        rule.runOnUiThread { vm.netChecks.clear(); vm.netChecks.addAll(d.titles.mapIndexed { i, t -> CheckResult(t, if (i in listOf(3, 6, 7)) CheckState.WARN else CheckState.OK, sample[i]) }) }
        rule.waitForIdle(); shot("network-check")
        val bottom = rule.onNodeWithText("TV memory", substring = true).fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("All eight rows are on screen ($bottom of ${rule.activity.window.decorView.height})", bottom < rule.activity.window.decorView.height - 60)
    }

    /** The real player, with a channel whose server refuses the video: the log says so and keeps the link out. */
    @Test fun playerWritesToTheLog() {
        val server = MockWebServer().apply { dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(r: okhttp3.mockwebserver.RecordedRequest) =
                if (".m3u8" in r.path!!) MockResponse().setBody("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\nseg1.ts\n") else MockResponse().setResponseCode(503)
        }; start(java.net.InetAddress.getByName("127.0.0.1"), 0) }
        AppGraph.settings.hdrOutput = false
        val c = Channel("1", "CP24", 1, "http://127.0.0.1:${server.port}/live/bob/hunter2/x.m3u8?token=abc123", "", "1")
        AppGraph.channels = listOf(c)
        PlaybackHolder.request = PlayRequest.Live(listOf(c), 0, direct = true)
        ActivityScenario.launch(PlayerActivity::class.java).use {
            val end = System.currentTimeMillis() + 20_000
            while (System.currentTimeMillis() < end && PlaybackLog.entries().none { it.kind == LogKind.ERROR }) {
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); rule.mainClock.advanceTimeBy(50); Thread.sleep(20)
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        val text = PlaybackLog.export(null)
        println(text)
        assertTrue(text, "CP24, from 127.0.0.1" in text && "(.m3u8)" in text && "HTTP 503" in text)
        assertTrue(text, "playlist answered in" in text && "never started" in text)
        for (secret in listOf("bob", "hunter2", "abc123")) assertFalse(text, secret in text)
        server.shutdown()
    }
}
