package com.novabox.tv.player

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.Genre
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Multi-view's D-pad flow. No portal here, so pictures say they couldn't tune; the layout and menus are what's checked. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class MultiViewUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val chans = (1..6).map { Channel("$it", "Channel $it", it, "cmd", "", if (it <= 3) "1" else "2") }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        settle()
    }

    // Robolectric's looper and Compose's test clock keep their own time: move both on so delays in the screen run.
    private fun settle() {
        rule.waitForIdle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
    }

    private fun pick(name: String) {
        rule.onAllNodesWithText(name)[0].performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    @Test fun addPicturesMoveSoundAndRemove() {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.client = null
        AppGraph.channels = chans
        AppGraph.genres = listOf(Genre("1", "News"), Genre("2", "Sport"))
        MultiView.first = chans[0]; MultiView.freeList = null
        ActivityScenario.launch(MultiViewActivity::class.java).use {
            settle(); settle()
            rule.onNodeWithText("1  Channel 1").assertExists()
            rule.onNodeWithText("Add a channel").assertExists()
            // ▶ to the empty picture, OK opens the channel picker.
            press(Key.DirectionRight)
            rule.onNode(isFocused()).assertTextContains("Add a channel")
            press(Key.DirectionCenter)
            rule.onNodeWithText("PICK A CHANNEL").assertExists()
            rule.onNodeWithText("Sport").assertExists()
            pick("Channel 4")
            rule.onNodeWithText("4  Channel 4").assertExists()
            // Now a 2 × 2 grid with a third spot to add to.
            rule.onNodeWithText("Add a channel").assertExists()
            press(Key.DirectionDown)
            rule.onNode(isFocused()).assertTextContains("Add a channel")
            press(Key.DirectionCenter)
            pick("Channel 5")
            press(Key.DirectionRight)
            press(Key.DirectionCenter)
            pick("Channel 6")
            // Four pictures: nowhere left to add one.
            rule.onNodeWithText("Add a channel").assertDoesNotExist()
            // OK on a picture opens its menu; sound moves there.
            press(Key.DirectionCenter)
            rule.onNodeWithText("Sound from this picture").assertExists()
            pick("Sound from this picture")
            rule.onNodeWithText("Sound from this picture").assertDoesNotExist()
            it.onActivity { a -> assertEquals(3, a.audioTileForTests()) }
            // Change channel from the menu.
            press(Key.DirectionCenter)
            pick("Change channel")
            pick("Channel 2")
            rule.onNodeWithText("2  Channel 2").assertExists()
            rule.onNodeWithText("6  Channel 6").assertDoesNotExist()
            // Remove it: the sound goes back to the first picture.
            press(Key.DirectionCenter)
            pick("Remove from multi-view")
            rule.onNodeWithText("2  Channel 2").assertDoesNotExist()
            rule.onNodeWithText("Add a channel").assertExists()
            it.onActivity { a -> assertEquals(0, a.audioTileForTests()) }
        }
    }
}
