package com.novabox.tv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.input.key.Key
import com.novabox.tv.player.ProviderRefused
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

// 2.5.1: the card shown when the provider refuses a stream link. Screenshots with SHOTS=1.
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class RefusalShotTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val why = "Your provider's server answered \"not found\" (HTTP 404) instead of a stream link. Providers often do this for a while after a box asks too many times, or when the account is logged in on another device."

    private fun save(name: String) {
        if (System.getenv("SHOTS") != "1") return
        repeat(10) { rule.mainClock.advanceTimeBy(100) }
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d ->
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun retryWaitsOutTheHoldOff() {
        var wait = 25
        var retried = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Box(Modifier.fillMaxSize().background(Color(0xFF0B0F2A))) {
                ProviderRefused("TSN 1", why, Modifier.align(Alignment.Center), waitSeconds = { wait }) { retried++ }
            }
        }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Your provider won't play TSN 1").assertIsDisplayed()
        rule.onNodeWithText("Try again (wait 0:25)").assertIsDisplayed()
        save("refused-waiting")
        // OK while waiting queues one try for when the wait is over; nothing is asked before then.
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.mainClock.advanceTimeBy(1500)
        rule.onNodeWithText("Trying in 0:25…").assertIsDisplayed()
        save("refused-queued")
        assertEquals(0, retried)
        wait = 0
        rule.mainClock.advanceTimeBy(1500)
        assertEquals(1, retried)
    }
}
