package com.novabox.tv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Debugging pass after 2.6.5: the season order button stays on screen on a show with many seasons. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class DebugPass265Test {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; shadowOf(android.os.Looper.getMainLooper()).idle(); rule.waitForIdle() }
    private fun focused(text: String) = rule.waitUntil(2000) { runCatching { rule.onNodeWithText(text).assertIsFocused() }.isSuccess }

    private fun open(latestFirst: Boolean) {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.favorites.switchProfile("t"); AppGraph.watchlist.switchProfile("t"); AppGraph.watch.switchProfile("t")
        AppGraph.watch.entries.value.keys.forEach { AppGraph.watch.remove(it) }
        AppGraph.settings.seasonsLatestFirst = latestFirst
        val show = VodItem("90", VodKind.SERIES, "Long Runner", "", "", "", "2001", "", "", "", "", "", emptyList(), "1")
        val vm = AppViewModel().apply { seasons = (1..14).map { n -> Season("90:$n", "Season $n", "c", (1..8).toList()) } }
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, show) {} } } }
        rule.waitForIdle()
        shadowOf(android.os.Looper.getMainLooper()).idle(); rule.waitForIdle()
    }

    @Test fun orderButtonShownOnOpenLatestFirst() {
        open(latestFirst = true)
        rule.onNodeWithText("Latest first").assertIsDisplayed()
        AppGraph.settings.seasonsLatestFirst = false
    }

    @Test fun orderButtonShownOnOpenFirstSeasonFirst() {
        open(latestFirst = false)
        rule.onNodeWithText("First season first").assertIsDisplayed()
    }

    @Test fun orderButtonStaysOnScreenAfterToggle() {
        open(latestFirst = false)
        press(Key.DirectionDown)
        focused("Season 1")
        press(Key.DirectionLeft)
        focused("First season first")
        press(Key.DirectionCenter)
        focused("Latest first")
        shadowOf(android.os.Looper.getMainLooper()).idle(); rule.waitForIdle()
        rule.onNodeWithText("Latest first").assertIsDisplayed()
        press(Key.DirectionCenter)
        focused("First season first")
        shadowOf(android.os.Looper.getMainLooper()).idle(); rule.waitForIdle()
        rule.onNodeWithText("First season first").assertIsDisplayed()
        AppGraph.settings.seasonsLatestFirst = false
    }

    @Test fun pickingLateSeasonFromRowKeepsItVisible() {
        open(latestFirst = false)
        press(Key.DirectionDown)
        focused("Season 1")
        repeat(10) { press(Key.DirectionRight) }
        focused("Season 11")
        rule.onNodeWithText("Season 11").assertIsDisplayed()
    }
}
