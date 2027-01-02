package com.novabox.tv.ui

import android.graphics.Bitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.filter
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

/** 2.3: the seven UX additions, driven with the remote's keys. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class UxPackTest {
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

    @Test fun removeTitlesFromWatchlist() {
        val vm = vm(HomeTab.SERIES)
        listOf("Alpha", "Bravo", "Charlie").forEach { AppGraph.watchlist.toggle(show(it, it)) }
        vm.categories[VodKind.SERIES] = listOf(Genre("1", "Drama"))
        vm.selectedCategory[VodKind.SERIES] = "__watchlist"
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle()
        press(Key.DirectionRight)                    // tabs → Watchlist category
        press(Key.DirectionRight)                    // → first poster (Charlie, newest)
        press(Key.DirectionUp)                       // → the buttons above
        rule.onNodeWithText("Remove titles").let { press(Key.DirectionRight); press(Key.DirectionRight); press(Key.DirectionRight) }
        focused("Remove titles")
        press(Key.DirectionCenter)
        focused("Done")
        save("01-watchlist-remove-mode")
        press(Key.DirectionDown)                     // a poster
        press(Key.DirectionCenter)                   // removes it
        assertEquals(2, AppGraph.watchlist.items.value.size)
    }

    /** 2.6: no Jump row in the category list; each category has Sort + "starts with" above its posters. */
    @Test fun letterFilterInsideCategory() {
        val vm = vm(HomeTab.MOVIES)
        AppGraph.settings.categorySortAz = false
        val names = listOf("Action", "Bollywood", "Comedy", "Documentary", "Drama", "Family", "Hindi Movies", "Horror", "Kids", "Netflix", "Punjabi", "Sci-Fi", "Thriller", "Western")
        vm.categories[VodKind.MOVIE] = names.mapIndexed { i, n -> Genre("$i", n) }
        vm.selectedCategory[VodKind.MOVIE] = "0"
        names.indices.forEach { vm.list(VodKind.MOVIE, "$it").hasMore = false }
        val films = listOf("Zodiac", "Speed", "Alien", "Skyfall", "Brave", "The Sting").mapIndexed { i, n -> show("f$i", n, VodKind.MOVIE) }
        vm.list(VodKind.MOVIE, "0").items.addAll(films)
        // What the portal would send for "starts with S" in A–Z and newest-first order.
        vm.list(VodKind.MOVIE, "0", VodView(letter = 'S')).apply { items.addAll(films.filter { letterOf(it.name) == 'S' }); hasMore = false }
        vm.list(VodKind.MOVIE, "0", VodView(az = true, letter = 'S')).apply { items.addAll(films.filter { letterOf(it.name) == 'S' }.sortedBy { sortKey(it.name) }); hasMore = false }
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle()
        press(Key.DirectionRight)                    // → Action
        focused("Action")
        press(Key.DirectionUp); focused("Recently added")
        press(Key.DirectionUp); focused("Search movies")   // the top of the list (2.8), no Jump row
        rule.onNodeWithText("Jump to letter").assertDoesNotExist()
        press(Key.DirectionDown); press(Key.DirectionDown)
        focused("Action")
        press(Key.DirectionCenter)                   // OK opens the category on its posters, not the bar
        focused("Zodiac")
        press(Key.DirectionUp)                       // ▲ → the filter bar
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        focused("All titles")
        save("01-category-filter-bar")
        press(Key.DirectionCenter)
        rule.waitForIdle()
        // The dialog opens on the current choice. Posters show their title's letter, and the bar's pill
        // says "All titles" too: look only at the focused node in the dialog.
        val inDialog = androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("letters"))
        fun dlg(t: String) = rule.waitUntil(3000) { rule.onAllNodes(androidx.compose.ui.test.hasText(t) and isFocused() and inDialog).fetchSemanticsNodes().isNotEmpty() }
        // The dialog is its own window, after the screen: send keys to its focused node.
        fun at(t: String, k: Key) { rule.onNode(androidx.compose.ui.test.hasText(t) and isFocused() and inDialog).performKeyInput { pressKey(k) }; rule.waitForIdle() }
        dlg("All titles")
        // Letters A–G / H–N / O–U / V–Z #: down 3 rows from All titles and right 4 = S.
        at("All titles", Key.DirectionDown); dlg("A")
        at("A", Key.DirectionDown); dlg("H")
        at("H", Key.DirectionDown); dlg("O")
        repeat(4) { at(listOf("O", "P", "Q", "R")[it], Key.DirectionRight) }
        dlg("S")
        at("S", Key.DirectionCenter)
        assertEquals('S', vm.viewOf(VodKind.MOVIE, "0").letter)
        rule.onNodeWithText("Starting with S").assertExists()
        rule.onNodeWithText("Zodiac").assertDoesNotExist()
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasText("Speed")).fetchSemanticsNodes().isNotEmpty())
        // A–Z keeps the letter.
        focused("Starting with S")                   // focus stays on the pill
        press(Key.DirectionLeft)
        focused("A–Z")
        press(Key.DirectionCenter)
        assertEquals(VodView(az = true, letter = 'S'), vm.viewOf(VodKind.MOVIE, "0"))
        assertTrue(AppGraph.settings.categorySortAz)
        save("03-starting-with-s-az")
        press(Key.DirectionDown)
        focused("Skyfall")
    }

    @Test fun pastLetterStopsPaging() {
        fun page(last: String) = com.novabox.tv.data.Page<VodItem>(emptyList(), 100, 1, 10, 10, last)
        assertTrue(page("Titanic").pastLetter('S', az = true))
        assertFalse(page("Superman").pastLetter('S', az = true))
        assertFalse(page("Titanic").pastLetter('S', az = false))
        assertTrue(page("Avatar").pastLetter('#', az = true))
        assertFalse(page("2012").pastLetter('#', az = true))
    }

    @Test fun newEpisodesCategory() {
        val vm = vm(HomeTab.SERIES)
        val s = show("9", "Hells Kitchen")
        val s25 = Season("9:25", "Season 25", "c", listOf(1, 2, 3))
        AppGraph.episodes.update(AppGraph.profiles.activeId!!, s, listOf(s25))       // first look: records
        val s25b = s25.copy(episodes = listOf(1, 2, 3, 4, 5))
        AppGraph.episodes.update(AppGraph.profiles.activeId!!, s, listOf(s25b))      // 4 and 5 are new
        vm.categories[VodKind.SERIES] = listOf(Genre("1", "Reality"))
        vm.selectedCategory[VodKind.SERIES] = NEW_EPISODES
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle()
        rule.onNodeWithText("New episodes").assertExists()
        rule.onNodeWithText("2 new episodes").assertExists()
        save("03-new-episodes")
        // Watching one leaves one.
        rule.runOnIdle { AppGraph.watch.mark(listOf(episodeMark(s, s25b, 4, true)), true) }
        rule.waitForIdle()
        rule.onNodeWithText("1 new episode").assertExists()
    }

    @Test fun seasonCountsAndShowTracks() {
        val vm = vm(HomeTab.SERIES)
        val s = show("5", "Kitchen Nights")
        val s1 = Season("5:1", "Season 1", "c", (1..16).toList())
        val s2 = Season("5:2", "Season 2", "c", (1..4).toList())
        vm.seasons = listOf(s1, s2)
        AppGraph.watch.mark((1..8).map { episodeMark(s, s1, it, false) }, true)
        AppGraph.watch.mark((1..4).map { episodeMark(s, s2, it, false) }, true)
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, s) {} } } }
        rule.waitForIdle()
        rule.onNodeWithText("  8/16", substring = false, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("  ✓", useUnmergedTree = true).assertExists()
        save("04-season-counts")
        // Per-show languages.
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        com.novabox.tv.player.ShowTracks.save(ctx, "5", androidx.media3.common.C.TRACK_TYPE_AUDIO, "hi")
        com.novabox.tv.player.ShowTracks.save(ctx, "5", androidx.media3.common.C.TRACK_TYPE_TEXT, "en")
        assertEquals("hi" to "en", com.novabox.tv.player.ShowTracks.get(ctx, "5"))
        assertEquals(null to null, com.novabox.tv.player.ShowTracks.get(ctx, "6"))
    }

    @Test fun startTabAndVoiceButton() {
        val vm0 = vm(HomeTab.LIVE)
        AppGraph.settings.startTab = "SERIES"
        val vm = AppViewModel()
        vm.start()
        assertEquals(HomeTab.SERIES, vm.tab)
        AppGraph.settings.startTab = "LIVE"
        vm0.tab = HomeTab.SEARCH
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm0, {}, {}) } } }
        rule.waitForIdle()
        rule.onNodeWithText("Voice").assertExists()
        save("05-voice-search")
    }

    /** 2.3.1: back from a details page to a list that became empty lands on the tab bar, not nowhere. */
    @Test fun emptiedListsHandFocusToTabs() {
        val vm = vm(HomeTab.SERIES)
        vm.selectedCategory[VodKind.SERIES] = "__continue"
        assertFalse(gridCanRestore(vm, VodKind.SERIES))
        val s = show("3", "Gold Rush")
        val s1 = Season("3:1", "Season 1", "c", listOf(1, 2))
        AppGraph.watch.save(WatchEntry(WatchEntry.episodeKey(s, s1, 1), s.name, "Season 1 · Episode 1", "", "cmd", 1, false, 120_000, 2_400_000, 0, false, s))
        assertTrue(gridCanRestore(vm, VodKind.SERIES))
        val pid = AppGraph.profiles.activeId!!
        AppGraph.episodes.load(pid)
        AppGraph.episodes.fresh.value.forEach { AppGraph.episodes.dismissFresh(pid, it.show) }   // left by another test
        vm.selectedCategory[VodKind.SERIES] = NEW_EPISODES
        assertFalse(gridCanRestore(vm, VodKind.SERIES))
        vm.selectedCategory[VodKind.SERIES] = "1"
        assertTrue(gridCanRestore(vm, VodKind.SERIES))
    }
}
