package com.novabox.tv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.EpgEntry
import com.novabox.tv.data.Genre
import com.novabox.tv.data.Profile
import com.novabox.tv.data.Reminder
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

// 2.0.1: reaching "TV guide" in Live opens the full-screen guide straight away; closing it comes back to "All channels".
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class GuideOpensOnFocusTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val on = true

    private fun vm(): AppViewModel {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/")
        AppGraph.profiles.profiles.value.forEach { AppGraph.profiles.delete(it.id) }
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.favorites.switchProfile(p.id); AppGraph.recent.switchProfile(p.id)
        AppGraph.client = com.novabox.tv.data.StalkerClient(p)
        return AppViewModel().apply {
            val names = listOf("CBC Toronto HD", "CTV", "Global", "TSN 1", "Sportsnet ONE", "CP24", "Discovery", "History", "Treehouse", "Much")
            genres = listOf(Genre("1", "Canadian TV"), Genre("2", "Sports"), Genre("3", "News"))
            channels = names.mapIndexed { i, n -> Channel("$i", n, 101 + i, "cmd", "", "${i % 3 + 1}", false) }
            AppGraph.channels = channels
            val now = System.currentTimeMillis()
            val h = now - Math.floorMod(now, 30 * 60_000L)
            val shows = listOf("The National", "Hockey Night", "Murdoch Mysteries", "SportsCentre", "Raptors Live", "Breaking News", "Gold Rush", "Forged in Fire", "PAW Patrol", "Video Hits")
            channels.forEachIndexed { i, c ->
                epg[c.id] = listOf(
                    EpgEntry(shows[i], "Tonight's top stories from across the country, with live reports and analysis.", h - 20 * 60_000, h + (20 + i * 5) * 60_000L),
                    EpgEntry(shows[(i + 3) % 10] + " Special", "An evening special.", h + (20 + i * 5) * 60_000L, h + (80 + i * 5) * 60_000L),
                    EpgEntry(shows[(i + 6) % 10], "", h + (80 + i * 5) * 60_000L, h + 200 * 60_000L),
                )
            }
            backStack.add(Route.Home)
        }
    }

    private fun save(name: String) {
        if (System.getenv("SHOTS") != "1") return
        rule.mainClock.autoAdvance = false
        repeat(20) { rule.mainClock.advanceTimeBy(100) }
        // captureToImage waits for a redraw that never comes under Robolectric: draw the window ourselves.
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d ->
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }



    private fun step() = repeat(6) { rule.mainClock.advanceTimeBy(100) }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun reachingTvGuideOpensIt() {
        val vm = vm()
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.mainClock.autoAdvance = false
        step()
        val root = rule.onRoot()
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }; step()
        org.junit.Assert.assertFalse("Entering Live lands on All channels, not the guide", vm.guideOpen)
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionUp) }; step(); step()
        org.junit.Assert.assertTrue("Reaching TV guide opens it", vm.guideOpen)
        repeat(10) { rule.mainClock.advanceTimeBy(100) }
        save("13-guide-opened-by-moving-to-it")
        // Back: guide → its categories; Back again closes it.
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Back) }; step()
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Back) }; step()
        org.junit.Assert.assertFalse(vm.guideOpen)
        org.junit.Assert.assertNull(vm.selectedGenre)
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun channelKeepsPlayingIntoTheGuideAndBack() {
        val vm = vm()
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.mainClock.autoAdvance = false
        step()
        // Back from the full player while on the Live tab: it hands its player over.
        val player = rule.runOnUiThread { androidx.media3.exoplayer.ExoPlayer.Builder(rule.activity).build() }
        org.junit.Assert.assertTrue(rule.runOnUiThread { LiveHandoff.offer(vm.channels[2], player) })
        step()
        val root = rule.onRoot()
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }; step()
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionUp) }; step(); step()
        org.junit.Assert.assertTrue(vm.guideOpen)
        org.junit.Assert.assertEquals("Still playing in the guide", "2", LiveHandoff.watching?.first?.id)
        org.junit.Assert.assertTrue(LiveHandoff.accepting)
        repeat(10) { rule.mainClock.advanceTimeBy(100) }
        // (No picture here: the video view can't be drawn off screen under Robolectric.)
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Back) }; step()
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Back) }; step()
        org.junit.Assert.assertFalse(vm.guideOpen)
        org.junit.Assert.assertEquals("Still playing back in Live", "2", LiveHandoff.watching?.first?.id)
        rule.runOnUiThread { LiveHandoff.stop() }
    }
}
