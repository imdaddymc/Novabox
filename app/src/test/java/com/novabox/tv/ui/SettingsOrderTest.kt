package com.novabox.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Profile
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 2.9.1: App updates is the first section of the Settings list, on screen without scrolling. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SettingsOrderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun top(text: String) = rule.onAllNodesWithText(text, substring = true).onFirst().fetchSemanticsNode().positionInRoot.y

    @Test fun updatesComeFirstAndTheRemoteReachesThem() {
        AppGraph.resetForTests(); AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/", mac = "00:1A:79:4F:22:10")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        val vm = AppViewModel()
        rule.setContent { NovaTheme { ScreenBackground { SettingsScreen(vm) } } }

        // Opens on App updates, the first section.
        rule.onNodeWithText("Check for updates").assertIsDisplayed()
        assertTrue(top("App updates") < top("Portal profiles"))
        assertTrue(top("Portal profiles") < top("Sync and backup"))
        assertTrue(top("Check for updates") < top("Automatic updates:"))

        fun press(k: Key) { rule.onRoot().performKeyInput { pressKey(k) }; rule.waitForIdle() }
        fun on(label: String) = rule.onAllNodes(isFocused() and (hasText(label, substring = true) or hasAnyDescendant(hasText(label, substring = true))), useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty()
        press(Key.DirectionDown) // first focus: the section list
        assertTrue("Focus starts on App updates", on("App updates"))
        press(Key.DirectionRight)
        assertTrue("Right goes to Check for updates", on("Check for updates"))
        press(Key.DirectionDown)
        assertTrue("Down goes on to Automatic updates", on("Automatic updates:"))
        press(Key.DirectionLeft)
        assertTrue("Left comes back to the section", on("App updates"))
        // Every section shows as the remote moves along the list, and Back returns to it.
        for (s in SettingsSection.entries.drop(1)) {
            press(Key.DirectionDown); assertTrue("Down reaches ${s.label}", on(s.label) && vm.settingsSection == s)
            if (s == SettingsSection.PICTURE) {
                press(Key.DirectionRight); rule.waitUntil("Right goes to its first setting", 3000) { on("Best quality") }
                press(Key.DirectionLeft); assertTrue(on(s.label))
            }
        }
        press(Key.DirectionRight)
        assertTrue("Right goes into Developer tools", on("developer tools"))
        press(Key.Back)
        assertTrue("Back returns to the list", on("Developer tools") && vm.settingsSection == SettingsSection.DEVELOPER)
        press(Key.Back)
        rule.waitUntil(3000) { on("App updates") }
        assertTrue("and then to the top of it", vm.settingsSection == SettingsSection.UPDATES)
    }
}
