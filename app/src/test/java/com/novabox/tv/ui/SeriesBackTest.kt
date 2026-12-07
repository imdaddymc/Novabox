package com.novabox.tv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Genre
import com.novabox.tv.data.Profile
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 2.0.3: Back in the Series tab returns to the show categories, even when focus was lost (after a details page or the player). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SeriesBackTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun vm(): AppViewModel {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/")
        AppGraph.profiles.profiles.value.forEach { AppGraph.profiles.delete(it.id) }
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.client = com.novabox.tv.data.StalkerClient(p)
        return AppViewModel().apply {
            backStack.add(Route.Home)
            tab = HomeTab.SERIES
            val kind = VodKind.SERIES
            categories[kind] = listOf(Genre("1", "English TV Show"), Genre("2", "English TV Show | UK"), Genre("3", "Netflix"))
            selectedCategory[kind] = "2"
            val l = list(kind, "2"); l.hasMore = false
            l.items.addAll((1..6).map { VodItem("$it", kind, "Show $it", "", "", "", "2020", "7", "", "", "", "", emptyList(), "2") })
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun backFromLostFocusLandsOnCategory() {
        val vm = vm()
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle()
        // Right from the tab menu onto the categories, then into the shows.
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        rule.onNodeWithText("English TV Show | UK").assertIsFocused()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        // Focus lost, as when the poster wasn't redrawn in time after a details page.
        rule.runOnUiThread { rule.activity.window.decorView.findFocus()?.clearFocus() }
        rule.waitForIdle()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("English TV Show | UK").assertIsFocused()
        // Back again goes on to the tab bar.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("Series").assertIsFocused()
    }
}
