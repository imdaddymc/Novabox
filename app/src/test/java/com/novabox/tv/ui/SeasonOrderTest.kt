package com.novabox.tv.ui

import android.graphics.Bitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Season
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.6.3: a show's seasons can be listed newest first with the D-pad, and the choice is remembered. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class SeasonOrderTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; shadowOf(android.os.Looper.getMainLooper()).idle(); rule.waitForIdle() }
    private fun focused(text: String) = rule.waitUntil(2000) { runCatching { rule.onNodeWithText(text).assertIsFocused() }.isSuccess }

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

    @Test fun latestFirstToggle() {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.favorites.switchProfile("t"); AppGraph.watchlist.switchProfile("t"); AppGraph.watch.switchProfile("t")
        AppGraph.watch.entries.value.keys.forEach { AppGraph.watch.remove(it) }
        AppGraph.settings.seasonsLatestFirst = false
        val show = VodItem("78", VodKind.SERIES, "Kitchen Nights", "", "", "Chefs compete.", "2025", "", "", "", "", "", emptyList(), "1")
        val seasons = (1..4).map { n -> Season("78:$n", "Season $n", "c", (1..(5 + n)).toList()) }
        val vm = AppViewModel().apply { this.seasons = seasons }
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, show) {} } } }
        rule.waitForIdle()

        press(Key.DirectionDown)                    // buttons → the season shown (Season 1), not the order button
        focused("Season 1")
        press(Key.DirectionLeft)                    // ◀ reaches the order button
        focused("First season first")
        save("01-first-season-first")
        press(Key.DirectionCenter)                  // OK flips it
        focused("Latest first")
        assertTrue(AppGraph.settings.seasonsLatestFirst)
        press(Key.DirectionRight)
        focused("Season 4")
        press(Key.DirectionRight)
        focused("Season 3")
        save("02-latest-first")
    }

    @Test fun rememberedForNextShow() {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.favorites.switchProfile("t"); AppGraph.watchlist.switchProfile("t"); AppGraph.watch.switchProfile("t")
        AppGraph.settings.seasonsLatestFirst = true
        val show = VodItem("79", VodKind.SERIES, "Hell Desk", "", "", "", "2024", "", "", "", "", "", emptyList(), "1")
        val vm = AppViewModel().apply { seasons = (1..3).map { n -> Season("79:$n", "Season $n", "c", (1..(n * 3)).toList()) } }
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, show) {} } } }
        rule.waitForIdle()
        press(Key.DirectionDown)
        focused("Season 3")                         // newest first: opens on the latest season
        press(Key.DirectionLeft)
        focused("Latest first")
        press(Key.DirectionCenter)
        assertFalse(AppGraph.settings.seasonsLatestFirst)
        AppGraph.settings.seasonsLatestFirst = false
    }
}
