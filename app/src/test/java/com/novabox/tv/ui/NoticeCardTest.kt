package com.novabox.tv.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.Genre
import com.novabox.tv.data.Notice
import com.novabox.tv.data.Notices
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.Season
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class NoticeCardTest {
    @get:Rule val rule = createComposeRule()

    private val show = VodItem("102", VodKind.SERIES, "The Quiet Valley", "", "", "", "2023", "", "", "", "", "", emptyList(), "1")
    private val film = VodItem("3", VodKind.MOVIE, "Glass City", "", "", "", "2024", "", "", "", "", "", emptyList(), "1")
    private val season = Season("102:2", "Season 2", "cmd", (1..8).toList())
    private var played: PlayRequest? = null

    @Before fun setUp() {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.favorites.switchProfile("t"); AppGraph.watchlist.switchProfile("t")
        Notices.clear()
    }

    private fun show(): AppViewModel {
        val vm = AppViewModel().apply {
            channels = listOf(Channel("1", "Demo News", 1, "cmd", "", "1", false))
            genres = listOf(Genre("1", "News"))
            backStack.add(Route.Home)
        }
        rule.mainClock.autoAdvance = false
        rule.setContent { NovaTheme { ScreenBackground { Box { HomeScreen(vm, {}, {}); NoticeCard(vm, true) { played = it } } } } }
        rule.mainClock.advanceTimeBy(1_000)
        return vm
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(600)
    }

    @Test fun newEpisodeCardTakesFocusAndHidesAfterSevenSeconds() {
        Notices.post(Notice.NewEpisodes(show, season, 8, 1))
        show()
        rule.onNodeWithText("NEW EPISODE").assertExists()
        rule.onNodeWithText("The Quiet Valley · S2 · E8").assertExists()
        rule.onNode(isFocused()).assertTextContains("Watch")
        rule.mainClock.advanceTimeBy(NOTICE_MS + 1_000)
        assertTrue(Notices.queue.value.isEmpty())
        rule.onNodeWithText("NEW EPISODE").assertDoesNotExist()
        // Focus went back to the tab bar.
        rule.onNode(isFocused()).assertTextContains("TV Guide")
    }

    @Test fun watchGoesStraightToTheEpisode() {
        Notices.post(Notice.NewEpisodes(show, season, 8, 2))
        show()
        rule.onNodeWithText("2 NEW EPISODES").assertExists()
        press(Key.DirectionCenter)
        val r = played as PlayRequest.Vod
        assertEquals(8, r.episode)
        assertEquals("102:2", season.id)
        assertEquals(season.cmdFor(8), r.cmd)
        assertTrue(Notices.queue.value.isEmpty())
    }

    @Test fun dismissClosesAndShowsTheNextCard() {
        Notices.post(Notice.NewEpisodes(show, season, 8, 1))
        Notices.post(Notice.FilmFinished(film))
        show()
        press(Key.DirectionRight)
        rule.onNode(isFocused()).assertTextContains("Dismiss")
        press(Key.DirectionCenter)
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("Glass City is off your watchlist").assertExists()
        rule.onNode(isFocused()).assertTextContains("Favourite")
        press(Key.DirectionCenter)
        assertTrue(AppGraph.favorites.isFavorite(film))
        assertTrue(Notices.queue.value.isEmpty())
    }

    @Test fun planWarningShowsDateAndCloses() {
        val end = System.currentTimeMillis() + 5 * 86_400_000L
        val n = Notice.PlanEnding("t", end)
        Notices.post(n)
        show()
        rule.onNodeWithText("PLAN ENDING SOON").assertExists()
        rule.onNodeWithText(planEndingLine(end)).assertExists()
        assertTrue(planEndingLine(end).contains("in 5 days, on "))
        rule.onNode(isFocused()).assertTextContains("OK")
        press(Key.DirectionCenter)
        assertTrue(Notices.queue.value.isEmpty())
        // Seen, so not posted again for this step.
        com.novabox.tv.data.PlanEnd.check(AppGraph.appContext, "t", end)
        assertTrue(Notices.queue.value.isEmpty())
    }
}
