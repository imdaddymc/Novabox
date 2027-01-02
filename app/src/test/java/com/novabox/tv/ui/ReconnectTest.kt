package com.novabox.tv.ui

import android.content.Context
import android.net.ConnectivityManager
import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.*
import com.novabox.tv.player.PlayerActivity
import com.novabox.tv.player.Reconnect
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

/** The Wi-Fi goes away while something plays: wait for it and carry on, instead of an error. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ReconnectTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifi = cm.activeNetworkInfo
    // A port with nothing on it until the "router" is back.
    private val port = java.net.ServerSocket(0).use { it.localPort }
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) }
    }

    @Before fun up() {
        AppGraph.resetForTests(); AppGraph.init(ctx); AppGraph.settings.hdrOutput = false
        ShadowLog.clear()
        assertTrue(Reconnect.online(ctx))
        shadowOf(cm).setActiveNetworkInfo(null)
        assertFalse(Reconnect.online(ctx))
    }
    @After fun down() { shadowOf(cm).setActiveNetworkInfo(wifi); runCatching { server.shutdown() } }

    private fun until(ms: Long, c: () -> Boolean): Boolean {
        val e = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < e) {
            if (c()) return true
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); rule.mainClock.advanceTimeBy(50); Thread.sleep(10)
        }
        return c()
    }
    private fun shown(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun plays() = ShadowLog.getLogsForTag("NovaPlay").count { it.msg.startsWith("play ") }
    private fun back() { server.start(java.net.InetAddress.getByName("127.0.0.1"), port); shadowOf(cm).setActiveNetworkInfo(wifi) }

    @Test fun filmCarriesOnFromTheSameSpot() {
        PlaybackHolder.request = PlayRequest.Vod("Some film", "http://127.0.0.1:$port/film.mp4", null, direct = true, startAtMs = 600_000)
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            assertTrue("says it's waiting", until(20_000) { shown("Connection lost") })
            until(2000) { false }
            assertTrue("still waiting, no error", shown("Connection lost") && !shown("Try again"))
            back()
            assertTrue("asks again", until(15_000) { server.requestCount > 0 })
            assertTrue(until(3000) { !shown("Connection lost") })
            assertEquals("the same stream, not started over", 1, plays())
            sc.onActivity { a ->
                val p = PlayerActivity::class.java.getDeclaredField("player").apply { isAccessible = true }.get(a) as ExoPlayer
                assertEquals(600_000L, p.currentPosition); assertTrue(p.playWhenReady)
            }
        }
    }

    @Test fun channelComesBack() {
        val c = Channel("1", "CP24", 1, "http://127.0.0.1:$port/live.ts", "", "1")
        PlaybackHolder.request = PlayRequest.Live(listOf(c), 0, direct = true)
        ActivityScenario.launch(PlayerActivity::class.java).use {
            assertTrue("says it's waiting", until(40_000) { shown("Connection lost") })
            until(3000) { false }
            assertTrue("still waiting, no error", shown("Connection lost") && !shown("Try again"))
            back()
            assertTrue("tunes again", until(15_000) { server.requestCount > 0 && plays() == 2 })
        }
    }
}
