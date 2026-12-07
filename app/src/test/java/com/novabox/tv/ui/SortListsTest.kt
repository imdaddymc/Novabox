package com.novabox.tv.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.Profile
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.1: Favourites and the Watchlist sort by Recently added (default) or A–Z, and remember it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SortListsTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun vm(): AppViewModel {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/")
        AppGraph.profiles.profiles.value.forEach { AppGraph.profiles.delete(it.id) }
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.favorites.switchProfile(p.id)
        AppGraph.settings.livePreview = false
        AppGraph.settings.favSortAz = false; AppGraph.settings.watchlistSortAz = false
        AppGraph.client = com.novabox.tv.data.StalkerClient(p)
        // Added in this order: CTV first, Alpha last.
        listOf("CTV", "Zeta News", "Alpha Sports").forEachIndexed { i, n -> AppGraph.favorites.toggle(Channel("$i", n, 100 + i, "cmd", "", "1", false)) }
        listOf("The Long Road", "Breaking Point", "Wildfire").forEachIndexed { i, n ->
            val v = VodItem("m$i", VodKind.MOVIE, n, "", "", "A story.", "2024", "7", "", "", "", "", emptyList(), "1")
            AppGraph.favorites.toggle(v)
            if (!AppGraph.watchlist.contains(v)) AppGraph.watchlist.toggle(v)
        }
        return AppViewModel().apply { backStack.add(Route.Home) }
    }

    private fun left(text: String) = rule.onAllNodesWithText(text)[0].fetchSemanticsNode().boundsInRoot.left

    private fun save(name: String) {
        if (System.getenv("SHOTS") != "1") return
        rule.mainClock.autoAdvance = false
        repeat(20) { rule.mainClock.advanceTimeBy(100) }
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d ->
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.mainClock.autoAdvance = true
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun favouritesSort() {
        val vm = vm().apply { tab = HomeTab.FAVORITES }
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle()
        // Into the page, so the tab menu folds away (2.5).
        rule.onNode(androidx.compose.ui.test.isFocused()).performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionRight) }
        rule.waitForIdle()
        // Recently added: Alpha (added last) comes first.
        assertTrue(left("Alpha Sports") < left("Zeta News") && left("Zeta News") < left("CTV"))
        assertTrue(left("Wildfire") < left("Breaking Point") && left("Breaking Point") < left("The Long Road"))
        save("01-favourites-recent")
        rule.onNodeWithText("A–Z").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
        assertTrue(left("Alpha Sports") < left("CTV") && left("CTV") < left("Zeta News"))
        // "The Long Road" sorts under L.
        assertTrue(left("Breaking Point") < left("The Long Road") && left("The Long Road") < left("Wildfire"))
        assertTrue(AppGraph.settings.favSortAz)
        save("02-favourites-az")
    }

    @Test fun watchlistSort() {
        val vm = vm().apply {
            tab = HomeTab.MOVIES
            categories[VodKind.MOVIE] = listOf(com.novabox.tv.data.Genre("1", "Action"))
            selectedCategory[VodKind.MOVIE] = "__watchlist"
        }
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle()
        rule.onNodeWithText("A–Z").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
        assertTrue(left("Breaking Point") < left("The Long Road") && left("The Long Road") < left("Wildfire"))
        assertEquals(true, AppGraph.settings.watchlistSortAz)
        save("03-watchlist-az")
    }
}
