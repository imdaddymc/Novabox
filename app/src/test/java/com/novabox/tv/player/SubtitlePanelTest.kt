package com.novabox.tv.player

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.*
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.10: the player's own Subtitles panel, on the real player screen: find, show, retime, size, off. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SubtitlePanelTest {
    @get:Rule val rule = createEmptyComposeRule()
    private lateinit var server: MockWebServer
    private lateinit var act: ActivityScenario<PlayerActivity>
    private val asked = java.util.Collections.synchronizedList(mutableListOf<String>())

    @Before fun up() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest): MockResponse {
                val path = r.requestUrl!!.encodedPath; if ("api" in path) asked += r.path!!
                return when (path) {
                    "/api/v1/subtitles" -> MockResponse().setBody("""{"data":[${listOf("Dune.2021.1080p.BluRay.x264" to 84211, "Dune.2021.2160p.WEB-DL.DDP5.1" to 40210, "Dune.Part.One.2021.HDRip" to 9120).mapIndexed { i, (n, d) -> """{"attributes":{"language":"en","download_count":$d,"release":"$n","feature_details":{"title":"Dune","year":2021},"files":[{"file_id":${i + 1}}]}}""" }.joinToString(",")}]}""")
                    "/api/v1/download" -> MockResponse().setBody("""{"link":"${server.url("/s.srt")}"}""")
                    "/s.srt" -> MockResponse().setBody("1\n00:00:00,000 --> 00:10:00,000\nDreams are messages from the deep.")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        AppGraph.resetForTests(); SettingsStore.builtInSubsKey = ""
        val ctx: android.content.Context = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("settings", 0).edit().clear().commit()
        AppGraph.init(ctx)
        OpenSubtitles.server = server.url("/").toString().trimEnd('/')
        AppGraph.settings.subsSearchLang = "en"; AppGraph.settings.hdrOutput = false
        val item = VodItem("9", VodKind.MOVIE, "Dune (2021)", "", "", "", "2021", "", "", "", "", "", emptyList(), "")
        PlaybackHolder.request = PlayRequest.Vod("Dune", server.url("/film.mp4").toString(), null, direct = true, key = "m:9", item = item)
        rule.mainClock.autoAdvance = false
        act = ActivityScenario.launch(Intent(ctx, PlayerActivity::class.java))
        step()
    }
    @After fun down() { if (::act.isInitialized) act.close(); server.shutdown(); OpenSubtitles.server = "https://api.opensubtitles.com" }

    private fun step(n: Int = 8) = repeat(n) { rule.mainClock.advanceTimeBy(60); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5) }
    private fun press(a: Key, b: Key? = null, c: Key? = null) = listOfNotNull(a, b, c).forEach { k -> rule.onNode(isFocused()).performKeyInput { pressKey(k) }; step() }
    private fun focusedText() = runCatching { rule.onNode(isFocused()).fetchSemanticsNode().config.toString() }.getOrElse { "none" }
    private fun focused(t: String) { repeat(60) { if (t in focusedText()) return; step(2); Thread.sleep(20) }; throw AssertionError("wanted $t; focused ${focusedText()}") }
    private fun shows(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun save(name: String) {
        if (System.getenv("SHOTS") != "1") return
        step()
        act.onActivity { a ->
            val v = a.window.decorView
            fun hideVideo(x: android.view.View) { // Robolectric can't draw a TextureView
                if (x is android.view.TextureView) x.visibility = android.view.View.INVISIBLE
                if (x is android.view.ViewGroup) for (i in 0 until x.childCount) hideVideo(x.getChildAt(i))
            }
            hideVideo(v)
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(android.graphics.Canvas(bmp))
            File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
    }

    @Test fun findShowRetimeAndTurnOff() {
        press(Key.Captions); focused("Find subtitles online")
        press(Key.DirectionCenter); focused("Enter key")
        assertTrue(shows("opensubtitles.com")); assertTrue("Nothing asked without a key", asked.isEmpty())
        save("05-no-key")
        press(Key.Back); focused("Find subtitles online")
        AppGraph.settings.openSubsKey = "K"
        press(Key.DirectionCenter); focused("Dune.2021.1080p")
        save("06-find-subtitles")
        press(Key.DirectionUp, Key.DirectionUp); focused("Language: English")
        press(Key.DirectionCenter); focused("English")
        press(Key.Back); focused("Find subtitles online")   // Back leaves the search, not the panel
        press(Key.DirectionCenter); focused("Dune.2021.1080p")
        press(Key.DirectionCenter)
        repeat(100) { if (AppGraph.subtitles.load("m:9") == null) { step(1); Thread.sleep(20) } }
        assertEquals("Dreams are messages from the deep.", AppGraph.subtitles.load("m:9")!!.lines.single().text)
        step(20)
        assertFalse("The panel closed", shows("Find subtitles"))
        press(Key.Captions); focused("English · found online")
        press(Key.DirectionDown); focused("Later"); press(Key.DirectionLeft); focused("Earlier")
        press(Key.DirectionRight); focused("Later"); press(Key.DirectionCenter, Key.DirectionCenter); focused("Later")
        assertTrue(shows("Timing: 1.0 s later"))
        assertEquals(1000, AppGraph.subtitles.load("m:9")!!.shiftMs)
        press(Key.DirectionDown, Key.DirectionDown); focused("Size: Normal")
        press(Key.DirectionCenter); focused("Size: Large"); assertEquals(2, AppGraph.settings.subtitleSize)
        save("07-found-panel")
        repeat(5) { if ("Off" !in focusedText()) press(Key.DirectionUp) }
        press(Key.DirectionCenter)
        assertFalse(AppGraph.subtitles.load("m:9")!!.on)
        assertEquals("One download only", 1, asked.count { "/v1/download" in it })
    }
}
