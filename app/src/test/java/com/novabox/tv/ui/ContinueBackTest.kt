package com.novabox.tv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.Season
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import com.novabox.tv.data.WatchEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 2.6.5: an episode started from Continue watching comes back to its show's page, on that episode. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class ContinueBackTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun idle() { shadowOf(android.os.Looper.getMainLooper()).idle(); rule.waitForIdle() }
    private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; idle() }
    private fun focused(text: String) = rule.waitUntil(3000) { runCatching { rule.onNodeWithText(text).assertIsFocused() }.isSuccess }

    private val show = VodItem("88", VodKind.SERIES, "Kitchen Nights", "", "", "Chefs compete.", "2025", "", "", "", "", "", emptyList(), "1")
    private val seasons = (1..4).map { n -> Season("88:$n", "Season $n", "c", (1..12).toList()) }
    private fun entry(s: Season, ep: Int, at: Long, watched: Boolean = false) =
        WatchEntry(WatchEntry.episodeKey(show, s, ep), show.name, "${s.name} · Episode $ep", "", "cmd$ep", ep, false, if (watched) 2_400_000 else 600_000, 2_400_000, at, watched, show)

    private fun setUp() {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.favorites.switchProfile("t"); AppGraph.watchlist.switchProfile("t"); AppGraph.watch.switchProfile("t")
        AppGraph.watch.entries.value.keys.forEach { AppGraph.watch.remove(it) }
    }

    @Test fun continueOpensPageUnderPlayer() {
        setUp()
        val vm = AppViewModel().apply { push(Route.Home) }
        val e = entry(seasons[1], 7, 1000)
        var played: PlayRequest? = null
        rule.runOnUiThread { openContinue(vm, e) { played = it } }
        assertTrue(vm.route is Route.Details)
        assertEquals("88", vm.episodeFocus)
        assertEquals(e.key, (played as PlayRequest.Vod).key)
        rule.runOnUiThread { vm.pop() }
        assertNull(vm.episodeFocus)
    }

    @Test fun backLandsOnEpisodeWatchedLast() {
        setUp()
        AppGraph.settings.seasonsLatestFirst = true
        AppGraph.watch.save(entry(seasons[1], 7, 1000))
        val vm = AppViewModel().apply { this.seasons = this@ContinueBackTest.seasons; episodeFocus = show.id }
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, show) {} } } }
        idle()
        focused("RESUME")                            // Season 2, episode 7
        press(Key.DirectionRight)                    // another episode of the same season is a step away
        rule.waitUntil(3000) { rule.onAllNodes(isFocused() and androidx.compose.ui.test.hasText("8")).fetchSemanticsNodes().isNotEmpty() }

        // The player autoplayed on into season 3 while the app was covered; coming back lands there.
        Thread.sleep(5); AppGraph.watch.save(entry(seasons[1], 7, 1500, watched = true))
        Thread.sleep(5)
        AppGraph.watch.save(entry(seasons[2], 2, 2000))
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        idle()
        focused("RESUME")
        press(Key.DirectionUp)                       // ▲ from the episode goes up to the season it's in
        focused("Season 3")
        AppGraph.settings.seasonsLatestFirst = false
    }

    @Test fun plainPageStillOpensOnButtons() {
        setUp()
        AppGraph.watch.save(entry(seasons[0], 3, 1000))
        val vm = AppViewModel().apply { this.seasons = this@ContinueBackTest.seasons }
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, show) {} } } }
        idle()
        rule.waitUntil(3000) { runCatching { rule.onNodeWithText("Resume", substring = true).assertIsFocused() }.isSuccess }
    }
}
