package com.novabox.tv.ui

import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.*
import com.novabox.tv.player.PlayerActivity
import org.junit.*
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.13.1: a button that is only an icon shows its name while it has focus, and only then. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class IconNamesTest {
    @get:Rule val rule = createEmptyComposeRule()

    @Before fun up() {
        AppGraph.resetForTests(); AppGraph.init(ApplicationProvider.getApplicationContext()); AppGraph.settings.hdrOutput = false
        val p = Profile(name = "t", portalUrl = "http://portal.example/c/", mac = "00:1a:79:12:34:56")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
    }

    private fun step(ms: Long) { repeat((ms / 100).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); rule.mainClock.advanceTimeBy(100); Thread.sleep(10) }; rule.waitForIdle() }
    private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; step(400) }
    private fun shown(t: String) = rule.onAllNodesWithText(t, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun onScreen(t: String) {
        val n = rule.onNodeWithText(t, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue("$t is on screen", !n.boundsInRoot.isEmpty)
    }
    private fun save(a: ComponentActivity, name: String) {
        if (System.getenv("SHOTS") != "1") return
        val v = a.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(bmp))
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test fun showPage() {
        val show = VodItem("9", VodKind.SERIES, "Night Shift", "A demo show.", "", "2021", "", "", "", "", "", "", emptyList(), "1")
        val vm = AppViewModel().apply { seasons = listOf(Season("s1", "Season 1", "c", listOf(1, 2, 3)), Season("s2", "Season 2", "c", listOf(1, 2))) }
        ActivityScenario.launch(ComponentActivity::class.java).use { sc ->
            sc.onActivity { it.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, show) {} } } } }
            step(800); assertTrue(!shown("Add to watchlist"))
            press(Key.DirectionRight); onScreen("Add to watchlist"); sc.onActivity { save(it, "names-watchlist") }
            press(Key.DirectionCenter); onScreen("Remove from watchlist")
            press(Key.DirectionRight); onScreen("Add to favourites"); assertTrue(!shown("Remove from watchlist")); sc.onActivity { save(it, "names-favourite") }
        }
    }

    @Test fun editCategories() {
        val vm = AppViewModel().apply { categories[VodKind.MOVIE] = listOf(Genre("1", "Action"), Genre("2", "Comedy")) }
        ActivityScenario.launch(ComponentActivity::class.java).use { sc ->
            sc.onActivity { it.setContent { NovaTheme { ScreenBackground { VodScreen(vm, VodKind.MOVIE) {} } } } }
            step(500)
            rule.onNode(hasClickAction() and hasContentDescription("Edit categories")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus); step(400)
            // Coming in lands on the selected category; the button is above the list.
            repeat(4) { if (!shown("Edit categories")) press(Key.DirectionUp) }
            onScreen("Edit categories"); sc.onActivity { save(it, "names-edit") }
        }
    }

    @Test fun livePlayer() {
        val c = Channel("1", "Arena Sports", 1, "ffmpeg http://127.0.0.2:9/x", "", "1"); val b = Channel("2", "World Report", 2, "ffmpeg http://127.0.0.2:9/y", "", "1")
        AppGraph.channels = listOf(c, b); AppGraph.recent.add(b)
        PlaybackHolder.request = PlayRequest.Live(listOf(c, b), 0)
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            step(800); press(Key.DirectionRight)
            repeat(6) { press(Key.DirectionRight) }
            onScreen("Add to favourites"); sc.onActivity { save(it, "names-live") }
            press(Key.DirectionLeft); assertTrue(!shown("Add to favourites"))
        }
    }
}
