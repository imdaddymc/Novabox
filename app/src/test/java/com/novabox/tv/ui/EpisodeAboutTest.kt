package com.novabox.tv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.EpisodeText
import com.novabox.tv.data.Season
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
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
class EpisodeAboutTest {
    @get:Rule val rule = createComposeRule()

    @Before fun setUp() {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.favorites.switchProfile("t"); AppGraph.watchlist.switchProfile("t")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun focusedEpisodeShowsItsDescription() {
        val show = VodItem("55", VodKind.SERIES, "The Quiet Valley", "", "", "A town keeps a secret.", "2023", "", "", "", "", "", emptyList(), "1")
        val vm = AppViewModel().apply {
            seasons = listOf(Season("55:1", "Season 1", "c", listOf(1, 2, 3), episodeText = mapOf(
                1 to EpisodeText("Arrival", "Mara comes home for the funeral."),
                2 to EpisodeText("", "The well is opened."),
            )))
        }
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, show) {} } } }
        rule.waitForIdle()
        // Before you reach the episodes, the first one is described.
        rule.onNodeWithText("Episode 1 · Arrival").assertExists()
        rule.onNodeWithText("Mara comes home for the funeral.").assertExists()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        rule.onNodeWithText("Episode 2").assertExists()
        rule.onNodeWithText("The well is opened.").assertExists()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        rule.onNodeWithText("Episode 3").assertExists()
        rule.onNodeWithText("No description for this episode").assertExists()
    }
}
