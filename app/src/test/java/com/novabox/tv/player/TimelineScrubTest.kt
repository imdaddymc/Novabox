package com.novabox.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.novabox.tv.data.PlayRequest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// 2.6.2: ◀ ▶ in the film/series player stay on the timeline and scrub; the buttons are under ▼.
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TimelineScrubTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val seeks = mutableListOf<Long>()
    private var buttons = 0
    private var toggles = 0
    private var hides = 0
    private var nexts = 0

    private fun show(scrubStart: Int) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                VodControls(
                    PlayRequest.Vod("Test film", "cmd", null), playing = true,
                    position = 600_000, duration = 3_600_000, resumedAt = 0, scrubStart = scrubStart,
                    onBack10 = { buttons++ }, onToggle = { toggles++ }, onFwd30 = { buttons++ }, onStartOver = { buttons++ },
                    onTracks = { buttons++ }, onExit = {}, onSeekTo = { seeks += it },
                    onNextEpisode = { nexts++ }, onHide = { hides++ },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        rule.mainClock.advanceTimeBy(300)
    }

    private fun press(k: Key) {
        rule.onRoot().performKeyInput { pressKey(k) }
        // Robolectric's paused main looper holds Compose's snapshot notifications until idled.
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(100)
    }

    @Test fun rightOpensOnTimelineAndKeepsScrubbing() {
        show(scrubStart = 1) // the ▶ that opened the controls counts as the first step
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        rule.mainClock.advanceTimeBy(1200)
        assertEquals(listOf(630_000L), seeks)
        assertEquals(0, buttons)
        press(Key.DirectionLeft)
        rule.mainClock.advanceTimeBy(1200)
        assertEquals(listOf(630_000L, 590_000L), seeks)
        assertEquals(0, buttons)
    }

    @Test fun okOnTimelinePausesAndDownReachesButtons() {
        show(scrubStart = 0)
        press(Key.DirectionCenter)
        assertEquals(1, toggles)
        assertEquals(0, buttons)
        // ▼ goes to the buttons; ◀ ▶ there move between them, OK presses one.
        press(Key.DirectionDown)
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        assertEquals(1, buttons + toggles - 1)
        // ▲ comes back to the timeline and scrubs again.
        press(Key.DirectionUp)
        press(Key.DirectionLeft)
        rule.mainClock.advanceTimeBy(1200)
        assertEquals(listOf(590_000L), seeks)
    }

    // 2.13: ▼ lands on Play, Next episode is among the buttons, and one Back hides the controls.
    @Test fun downLandsOnPlayAndBackHides() {
        show(scrubStart = 0)
        press(Key.DirectionDown); press(Key.DirectionCenter)
        assertEquals(1, toggles)
        press(Key.DirectionRight); press(Key.DirectionRight); press(Key.DirectionCenter)
        assertEquals(1, nexts)
        press(Key.Back)
        assertEquals(1, hides)
        // While scrubbing, Back only drops the new spot.
        press(Key.DirectionUp); press(Key.DirectionRight); press(Key.Back)
        rule.mainClock.advanceTimeBy(1200)
        assertEquals(1, hides); assertEquals(emptyList<Long>(), seeks)
    }
}
