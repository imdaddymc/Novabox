package com.novabox.tv.ui

import android.graphics.Bitmap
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
import com.novabox.tv.data.WatchEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.2: mark one episode watched (or not), and every earlier episode in one go, with the D-pad. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class MarkWatchedTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; rule.waitForIdle() }

    private fun save(name: String) {
        if (System.getenv("SHOTS") != "1") return
        rule.mainClock.autoAdvance = false
        repeat(10) { rule.mainClock.advanceTimeBy(100) }
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d ->
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.mainClock.autoAdvance = true
    }

    @Test fun markOneAndAllEarlier() {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.favorites.switchProfile("t"); AppGraph.watchlist.switchProfile("t"); AppGraph.watch.switchProfile("t")
        AppGraph.watch.entries.value.keys.forEach { AppGraph.watch.remove(it) }
        val show = VodItem("77", VodKind.SERIES, "Kitchen Nights", "", "", "Chefs compete.", "2025", "", "", "", "", "", emptyList(), "1")
        val s1 = Season("77:1", "Season 1", "c", (1..8).toList())
        val s2 = Season("77:2", "Season 2", "c", (1..6).toList(), episodeText = mapOf(4 to EpisodeText("Blind Taste", "The teams cook without seeing.")))
        val vm = AppViewModel().apply { seasons = listOf(s1, s2) }
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, show) {} } } }
        rule.waitForIdle()
        press(Key.DirectionDown)                       // buttons → seasons
        press(Key.DirectionRight)                      // Season 2
        rule.waitUntil(2000) { runCatching { rule.onNodeWithText("Season 2").assertIsFocused() }.isSuccess }
        press(Key.DirectionDown)                       // episode row: episode 1
        repeat(3) { press(Key.DirectionRight) }        // episode 4
        rule.onNodeWithText("Episode 4 · Blind Taste").assertExists()
        press(Key.DirectionDown)                       // the buttons under it
        rule.onNodeWithText("Mark watched").assertIsFocused()
        save("01-episode-marks")

        press(Key.DirectionCenter)
        assertTrue(AppGraph.watch.get(WatchEntry.episodeKey(show, s2, 4))!!.watched)
        rule.onNodeWithText("Mark unwatched").assertIsFocused()

        press(Key.DirectionRight)
        // The count is in the label: 8 in season 1 + 3 before episode 4.
        rule.onNodeWithText("Mark 11 earlier watched").assertIsFocused()
        press(Key.DirectionCenter)
        rule.onNodeWithText("Mark all earlier watched").assertIsFocused()
        (1..8).forEach { assertTrue("S1E$it", AppGraph.watch.get(WatchEntry.episodeKey(show, s1, it))?.watched == true) }
        (1..3).forEach { assertTrue("S2E$it", AppGraph.watch.get(WatchEntry.episodeKey(show, s2, it))?.watched == true) }
        assertEquals(null, AppGraph.watch.get(WatchEntry.episodeKey(show, s2, 5)))
        // Episode 4 was already watched, so Next goes on to episode 5.
        assertEquals(5, nextEpisode(AppGraph.watch.entries.value.values, show, vm.seasons)!!.first.episode)
        save("02-earlier-marked")

        // ▲ goes back to the episode you were on.
        press(Key.DirectionUp)
        rule.waitForIdle()
        rule.onNodeWithText("Episode 4 · Blind Taste").assertExists()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)                     // unmark episode 4
        assertFalse(AppGraph.watch.get(WatchEntry.episodeKey(show, s2, 4))!!.watched)
    }

    /** 2.5.1: the earlier-episode count reads on one line at TV sizes and with large system text. */
    private fun countFitsOnOneLine(shot: String) {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.favorites.switchProfile("t"); AppGraph.watchlist.switchProfile("t"); AppGraph.watch.switchProfile("t")
        AppGraph.watch.entries.value.keys.forEach { AppGraph.watch.remove(it) }
        val show = VodItem("78", VodKind.SERIES, "Hospital Days", "", "", "Doctors.", "2001", "", "", "", "", "", emptyList(), "1")
        val s0 = Season("78:1", "Season 1", "c", (1..8).toList())
        val s1 = Season("78:2", "Season 2", "c", (1..22).toList(), episodeText = mapOf(11 to EpisodeText("My Wonderful Life",
            "Over Christmas, two doctors work together on a tricky case. Meanwhile, the ER overflows with patients and a surprising amount of holiday cheer.")))
        val vm = AppViewModel().apply { seasons = listOf(s0, s1) }
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, show) {} } } }
        rule.waitForIdle()
        press(Key.DirectionDown)                       // buttons → seasons
        press(Key.DirectionRight)                      // Season 2
        rule.waitUntil(2000) { runCatching { rule.onNodeWithText("Season 2").assertIsFocused() }.isSuccess }
        press(Key.DirectionDown)                       // episode row: episode 1
        repeat(10) { press(Key.DirectionRight) }       // episode 11: 8 + 10 earlier
        press(Key.DirectionDown)
        rule.onNodeWithText("Mark watched").assertIsFocused()
        save(shot)
        val label = rule.onNodeWithText("Mark 18 earlier watched", useUnmergedTree = true)
        label.assertExists()
        // One line: about as tall as one line of 16sp text, and inside the screen.
        val b = label.fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val density = rule.density.density
        val fontScale = rule.density.fontScale
        assertTrue("label wraps: ${b.height / density}dp tall", b.height / density < 30f * fontScale)
        assertTrue("label off screen: $b in $root", b.right <= root.right)
        save(shot)
    }

    @Test fun countFits960() = countFitsOnOneLine("03-count-960")

    @Test @Config(qualifiers = "w1280dp-h720dp-land-television-mdpi") fun countFits1280() = countFitsOnOneLine("04-count-1280")

    @Test @Config(fontScale = 1.3f) fun countFitsLargeText() = countFitsOnOneLine("05-count-large-text")
}
