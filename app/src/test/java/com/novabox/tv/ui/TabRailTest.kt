package com.novabox.tv.ui

import android.graphics.Bitmap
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
import com.novabox.tv.data.Season
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import com.novabox.tv.data.WatchEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.5: the tab menu down the left side folds away in a tab and comes back with ◀ or Back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class TabRailTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; rule.waitForIdle() }
    private fun focused(t: String) {
        val ok = runCatching { rule.waitUntil(3000) { runCatching { rule.onNode(isFocused() and androidx.compose.ui.test.hasText(t)).assertIsFocused() }.isSuccess } }.isSuccess
        if (!ok) throw AssertionError("wanted $t; focused " + runCatching { rule.onNode(isFocused()).fetchSemanticsNode().config.toString().substringAfter("Text : ").take(50) }.getOrElse { "none" })
    }

    private fun save(name: String) {
        if (System.getenv("SHOTS") != "1") return
        rule.mainClock.autoAdvance = false
        repeat(10) { rule.mainClock.advanceTimeBy(100) }
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d ->
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.mainClock.autoAdvance = true
    }

    private fun show(id: String, name: String, kind: VodKind = VodKind.SERIES) =
        VodItem(id, kind, name, "", "", "A story.", "2024", "7", "", "", "", "", emptyList(), "1")

    private fun vm(tab: HomeTab): AppViewModel {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/")
        AppGraph.profiles.profiles.value.forEach { AppGraph.profiles.delete(it.id) }
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.watchlist.switchProfile(p.id); AppGraph.favorites.switchProfile(p.id); AppGraph.watch.switchProfile(p.id)
        AppGraph.watchlist.items.value.forEach { AppGraph.watchlist.remove(it) }
        AppGraph.watch.entries.value.keys.forEach { AppGraph.watch.remove(it) }
        AppGraph.settings.watchlistSortAz = false
        AppGraph.client = com.novabox.tv.data.StalkerClient(p)
        return AppViewModel().apply { backStack.add(Route.Home); this.tab = tab }
    }

    @Test fun railFoldsAndReturns() {
        val vm = vm(HomeTab.MOVIES)
        vm.categories[VodKind.MOVIE] = listOf("Action", "Comedy", "Drama").mapIndexed { i, n -> Genre("$i", n) }
        vm.selectedCategory[VodKind.MOVIE] = "1"
        listOf("0", "1", "2").forEach { c ->
            vm.list(VodKind.MOVIE, c).apply { hasMore = false; items.addAll((1..12).map { show("$c-$it", "Film $c-$it", VodKind.MOVIE) }) }
        }
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle()
        focused("Movies"); assertTrue(vm.tabsHaveFocus)
        save("60-tab-menu-open")
        press(Key.DirectionDown); focused("Series"); assertEquals(HomeTab.SERIES, vm.tab)
        press(Key.DirectionUp); focused("Movies"); assertEquals(HomeTab.MOVIES, vm.tab)
        press(Key.DirectionRight); focused("Comedy"); assertFalse(vm.tabsHaveFocus)
        press(Key.DirectionRight); focused("Film 1-1")
        save("61-tab-menu-folded")
        press(Key.DirectionLeft); focused("Comedy")
        press(Key.DirectionLeft); focused("Movies"); assertTrue(vm.tabsHaveFocus); assertEquals(HomeTab.MOVIES, vm.tab)
        // Back: posters → their category → the tab menu, still on Movies.
        press(Key.DirectionRight); press(Key.DirectionRight); focused("Film 1-1")
        press(Key.Back); focused("Comedy")
        // (Back past the categories goes through the activity's back dispatcher, as on the TV.)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        focused("Movies"); assertEquals(HomeTab.MOVIES, vm.tab)
        // Into the page again lands on the category you were in.
        press(Key.DirectionRight); focused("Comedy")
    }

    /** 2.7.1: Back further down the categories goes to the first one, and only from there to the tab menu. */
    @Test fun backInCategoriesGoesToTheTopFirst() {
        val vm = vm(HomeTab.MOVIES)
        vm.categories[VodKind.MOVIE] = (0..40).map { Genre("$it", "Category $it") }
        vm.selectedCategory[VodKind.MOVIE] = "30"
        ((0..40).map { "$it" } + AppViewModel.ADDED).forEach { c ->
            vm.list(VodKind.MOVIE, c).apply { hasMore = false; items.addAll((1..6).map { show("$c-$it", "Film $c-$it", VodKind.MOVIE) }) }
        }
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle()
        press(Key.DirectionRight); focused("Category 30")
        press(Key.DirectionDown); focused("Category 31")
        // Posters → their category → the top of the list → the tab menu.
        press(Key.DirectionRight); focused("Film 31-1")
        press(Key.Back); focused("Category 31")
        press(Key.Back); focused("Search movies")
        assertEquals(AppViewModel.SEARCH, vm.selectedCategory[VodKind.MOVIE]); assertFalse(vm.tabsHaveFocus)
        press(Key.Back)
        if (!vm.tabsHaveFocus) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        focused("Movies"); assertTrue(vm.tabsHaveFocus)
    }

    /** 2.5.1: OK on a tab goes into its categories, like ▶, instead of waiting on the menu. */
    @Test fun okOnTabEntersCategories() {
        val vm = vm(HomeTab.MOVIES)
        vm.categories[VodKind.MOVIE] = listOf("Action", "Comedy", "Drama").mapIndexed { i, n -> Genre("$i", n) }
        vm.selectedCategory[VodKind.MOVIE] = "1"
        vm.categories[VodKind.SERIES] = listOf("Drama shows", "Kids").mapIndexed { i, n -> Genre("s$i", n) }
        vm.selectedCategory[VodKind.SERIES] = "s1"
        listOf("0", "1", "2").forEach { c ->
            vm.list(VodKind.MOVIE, c).apply { hasMore = false; items.addAll((1..6).map { show("$c-$it", "Film $c-$it", VodKind.MOVIE) }) }
        }
        listOf("s0", "s1").forEach { c ->
            vm.list(VodKind.SERIES, c).apply { hasMore = false; items.addAll((1..6).map { show("$c-$it", "Show $c-$it") }) }
        }
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle()
        focused("Movies")
        press(Key.DirectionCenter); focused("Comedy"); assertFalse(vm.tabsHaveFocus)
        press(Key.DirectionLeft); press(Key.DirectionLeft); focused("Movies")
        press(Key.DirectionDown); focused("Series")
        press(Key.Enter); focused("Kids"); assertEquals(HomeTab.SERIES, vm.tab)
    }
}
