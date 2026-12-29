package com.novabox.tv.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.EpisodeText
import com.novabox.tv.data.Season
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.9: a still from each episode on its card, with the number under it. Stand-in pictures, drawn here. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class EpisodePicturesTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; rule.waitForIdle() }

    private fun shot(name: String): Bitmap {
        rule.mainClock.autoAdvance = false
        repeat(10) { rule.mainClock.advanceTimeBy(100) }
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(bmp)) }
        rule.mainClock.autoAdvance = true
        if (System.getenv("SHOTS") == "1") File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d ->
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return bmp
    }

    private fun picture(i: Int): String {
        val b = Bitmap.createBitmap(250, 140, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val top = android.graphics.Color.HSVToColor(floatArrayOf(i * 47f % 360, 0.5f, 0.95f))
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, 140f, top, 0xFF223344.toInt(), Shader.TileMode.CLAMP) })
        c.drawCircle(60f + i * 20, 45f, 16f, Paint().apply { color = 0xFFFFF2C0.toInt() })
        c.drawRect(0f, 105f, 250f, 140f, Paint().apply { color = 0xFF16202C.toInt() })
        val f = File(rule.activity.cacheDir, "ep$i.png")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return "file://${f.path}"
    }

    private val show = VodItem("91", VodKind.SERIES, "The Quiet Valley", "", "", "A town keeps a secret, and the new doctor finds out why.", "2023", "7.9", "Drama", "", "", "45 min", emptyList(), "1")

    private fun open(eps: Int, text: Map<Int, EpisodeText>) {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.favorites.switchProfile("t"); AppGraph.watchlist.switchProfile("t"); AppGraph.watch.switchProfile("t")
        AppGraph.watch.entries.value.keys.forEach { AppGraph.watch.remove(it) }
        val s1 = Season("91:1", "Season 1", "c", (1..eps).toList(), episodeText = text)
        val s2 = Season("91:2", "Season 2", "c", (1..4).toList())
        val vm = AppViewModel().apply { seasons = listOf(s1, s2) }
        AppGraph.watch.mark(listOf(episodeMark(show, s1, 1, withItem = true)), watched = true)
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, show) {} } } }
        rule.waitForIdle()
    }

    private fun toEpisodes() { press(Key.DirectionDown); press(Key.DirectionDown) }

    private fun check(shot: String) {
        // Episode 5 has no picture and 6 has one that won't load: both keep their number card.
        open(8, (1..8).associateWith { EpisodeText("Chapter $it", "Mara follows the river to the old mill and finds the letters her father hid there.",
            when (it) { 5 -> ""; 6 -> "file:///nowhere.png"; else -> picture(it) }) })
        toEpisodes()
        repeat(2) { press(Key.DirectionRight) }
        // Images load on other threads.
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline && rule.onAllNodes(androidx.compose.ui.test.hasText("3"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) { Thread.sleep(50); rule.waitForIdle() }
        rule.onNodeWithText("EP 3", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("3", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("Episode 3 · Chapter 3").assertExists()
        shot("$shot-episode-pictures")
        press(Key.DirectionDown)
        rule.onNodeWithText("Mark watched").assertIsFocused()
        shot("$shot-buttons-under-pictures")
        val b = rule.onNodeWithText("Mark watched").fetchSemanticsNode().boundsInRoot
        assertTrue("buttons cut off", b.bottom <= rule.onRoot().fetchSemanticsNode().boundsInRoot.bottom)
        press(Key.DirectionUp)
        rule.onNodeWithText("Episode 3 · Chapter 3").assertExists()
        repeat(3) { press(Key.DirectionRight) }
        rule.onNodeWithText("Episode 6 · Chapter 6").assertExists()
        rule.waitUntil(5000) { rule.onAllNodes(androidx.compose.ui.test.hasText("6"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        shot("$shot-missing-pictures")
    }

    @Test fun pictures960() = check("960")
    @Test @Config(qualifiers = "w1280dp-h720dp-land-television-mdpi") fun pictures1280() = check("1280")
    @Test @Config(fontScale = 1.3f) fun picturesLargeText() = check("large")

    @Test fun seasonWithoutPicturesKeepsNumbers() {
        open(4, emptyMap())
        rule.onNodeWithText("EP 2", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("✓ WATCHED", useUnmergedTree = true).assertExists()
        shot("no-pictures")
    }
}
