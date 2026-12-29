package com.novabox.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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

    private fun top(text: String) = rule.onNodeWithText(text, substring = true).fetchSemanticsNode().positionInRoot.y

    @Test fun updatesComeFirstAndTheRemoteReachesThem() {
        AppGraph.resetForTests(); AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/", mac = "00:1A:79:4F:22:10")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        val vm = AppViewModel()
        rule.setContent { NovaTheme { ScreenBackground { SettingsScreen(vm) } } }

        rule.onNodeWithText("Check for updates").assertIsDisplayed()
        assertTrue(top("APP UPDATES") < top("Check for updates"))
        assertTrue(top("Check for updates") < top("Automatic updates:"))
        assertTrue(top("Automatic updates:") < top("SYNC AND BACKUP"))
        assertTrue(top("SYNC AND BACKUP") < top("NETWORK"))

        fun press(k: Key) { rule.onRoot().performKeyInput { pressKey(k) }; rule.waitForIdle() }
        fun on(label: String) = rule.onAllNodes(isFocused() and (hasText(label, substring = true) or hasAnyDescendant(hasText(label, substring = true))), useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty()
        press(Key.DirectionDown) // first focus: the profile's buttons
        repeat(3) { if (!on("Check for updates")) press(Key.DirectionRight) }
        repeat(6) { if (!on("Check for updates")) press(Key.DirectionUp) }
        assertTrue("The remote reaches Check for updates", on("Check for updates"))
        press(Key.DirectionDown)
        assertTrue("Down goes on to Automatic updates", on("Automatic updates:"))
        press(Key.DirectionDown)
        assertTrue("then on to Sync", on("Turn on sync"))
    }
}
