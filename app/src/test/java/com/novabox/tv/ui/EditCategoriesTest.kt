package com.novabox.tv.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.10: hiding and moving categories with the arrows, OK and Back. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class EditCategoriesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var vm: AppViewModel
    private val names = listOf("ENTERTAINMENT", "SPORTS | DAZN", "NEWS", "KIDS", "MUSIC", "DOCUMENTARY", "FRENCH", "GERMAN", "ITALIAN", "SPANISH", "PORTUGUESE", "POLISH", "DUTCH", "GREEK", "TURKISH", "ROMANIAN")

    @Before fun up() {
        AppGraph.resetForTests()
        val ctx: android.content.Context = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("settings", 0).edit().clear().commit()
        AppGraph.init(ctx)
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/", mac = "00:1A:79:4F:22:10")
        AppGraph.profiles.profiles.value.forEach { AppGraph.profiles.delete(it.id) }
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.client = StalkerClient(p.copy(portalUrl = "http://127.0.0.1:9/c/"))
        vm = AppViewModel()
        vm.genres = names.mapIndexed { i, n -> Genre("$i", n) }
        vm.channels = names.indices.map { Channel("c$it", "Channel $it", it + 1, "x", "", "$it") }
        for (k in VodKind.entries) vm.categories[k] = listOf("Action", "Comedy", "Drama").mapIndexed { i, n -> Genre("$i", n) }
        vm.backStack.add(Route.Home)
    }

    private fun press(a: Key, b: Key? = null, c: Key? = null) = listOfNotNull(a, b, c).forEach { k -> rule.onNode(isFocused()).performKeyInput { pressKey(k) }; rule.waitForIdle(); rule.mainClock.advanceTimeBy(300); rule.waitForIdle() }
    private fun focusedText() = runCatching { rule.onNode(isFocused()).fetchSemanticsNode().config.toString() }.getOrElse { "none" }
    private fun focused(t: String) { if (runCatching { rule.waitUntil(5000) { t in focusedText() } }.isFailure) throw AssertionError("wanted $t; focused ${focusedText()}") }
    private fun live() = AppGraph.categories.get(CategorySection.LIVE)
    private fun save(name: String) {
        if (System.getenv("SHOTS") != "1") return
        repeat(5) { rule.mainClock.advanceTimeBy(100) }; rule.waitForIdle()
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun app() = rule.setContent { NovaTheme { ScreenBackground {
        androidx.activity.compose.BackHandler(enabled = vm.backStack.size > 1) { vm.pop() }
        when (val r = vm.route) { is Route.EditCategories -> EditCategoriesScreen(vm, r.section); else -> HomeScreen(vm, {}, {}) }
    } } }

    @Test fun hideMoveAndToTop() {
        vm.backStack.add(Route.EditCategories(CategorySection.LIVE)); app()
        focused("Live TV")
        press(Key.DirectionRight); focused("ENTERTAINMENT")
        press(Key.DirectionDown, Key.DirectionDown); focused("NEWS")
        press(Key.DirectionCenter); focused("NEWS"); focused("Hidden")
        assertEquals(setOf("2"), live().hidden)
        assertFalse(vm.channelsFor(null).any { it.genreId == "2" })
        save("01-edit-categories")
        // Move: carry NEWS down past the bottom of the screen and back up to the top.
        press(Key.DirectionRight); focused("Move"); press(Key.DirectionCenter); focused("Drop")
        repeat(12) { press(Key.DirectionDown); focused("Drop") }
        assertEquals("2", live().order[14])
        assertTrue("The one being moved stays in view", rule.onAllNodesWithText("NEWS").fetchSemanticsNodes().isNotEmpty())
        repeat(20) { press(Key.DirectionUp); focused("Drop") }
        assertEquals("2", live().order[0])
        press(Key.DirectionDown); save("02-moving"); assertEquals("2", live().order[1])
        press(Key.Back); focused("Move")
        assertTrue("Back only drops it", vm.route is Route.EditCategories)
        // To top, then on to the next row's own To top.
        press(Key.DirectionDown, Key.DirectionRight); focused("To top")
        press(Key.DirectionCenter)
        assertEquals(listOf("1", "0", "2", "3"), live().order.take(4))
        focused("To top"); press(Key.DirectionCenter)
        assertEquals(listOf("3", "1", "0", "2"), live().order.take(4))
    }

    @Test fun hideAllThenShowAFewAndReset() {
        vm.backStack.add(Route.EditCategories(CategorySection.LIVE)); app()
        focused("Live TV"); press(Key.DirectionDown); focused("Movies"); press(Key.DirectionUp); focused("Live TV")
        press(Key.DirectionDown, Key.DirectionDown, Key.DirectionDown); focused("Hide all")
        press(Key.DirectionCenter); focused("Show all")
        // Passing Movies and Series on the way changes nothing there.
        assertEquals(names.size, live().hidden.size)
        assertTrue(AppGraph.categories.get(CategorySection.SERIES).isDefault)
        press(Key.DirectionUp); focused("Series"); press(Key.DirectionCenter)
        press(Key.DirectionDown); focused("Hide all"); press(Key.DirectionCenter); focused("Show all")
        assertEquals(3, AppGraph.categories.get(CategorySection.SERIES).hidden.size)
        assertEquals(AppViewModel.ADDED, vm.run { selectedCategory.clear(); selectDefaultCategory(VodKind.SERIES); selectedCategory[VodKind.SERIES] })
        press(Key.DirectionDown); focused("Reset"); press(Key.DirectionCenter)
        assertTrue(AppGraph.categories.get(CategorySection.SERIES).isDefault)
    }

    @Test fun moviesListOpensTheEditorAndFollowsIt() {
        AppGraph.categories.set(CategorySection.MOVIES, CategoryLayout(listOf("2", "0", "1"), setOf("0")))
        vm.tab = HomeTab.MOVIES; vm.selectedCategory[VodKind.MOVIE] = "0"
        app(); rule.waitForIdle()
        assertEquals("The hidden one isn't left selected", "2", vm.selectedCategory[VodKind.MOVIE])
        assertTrue(rule.onAllNodesWithText("Action").fetchSemanticsNodes().isEmpty())
        press(Key.DirectionRight); focused("Drama")
        press(Key.DirectionDown); focused("Comedy")
        press(Key.DirectionUp, Key.DirectionUp, Key.DirectionUp); focused("Search movies")
        press(Key.DirectionUp); focused("Edit categories")
        save("03-movies-edit-button")
        press(Key.DirectionDown); focused("Search movies")
        press(Key.DirectionUp, Key.DirectionCenter)
        assertEquals(Route.EditCategories(CategorySection.MOVIES), vm.route)
        focused("Movies"); press(Key.DirectionRight); focused("Drama")
        press(Key.Back); assertEquals(Route.Home, vm.route)
    }

    @Test fun guideLeavesOutHiddenOnesAndHasTheButton() {
        AppGraph.categories.set(CategorySection.LIVE, CategoryLayout(listOf("3"), setOf("0")))
        vm.guideOpen = true
        app()
        repeat(15) { rule.mainClock.advanceTimeBy(100) }; rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("ENTERTAINMENT").fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithText("Channel 0").fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithText("KIDS").fetchSemanticsNodes().isNotEmpty())
        press(Key.DirectionLeft); focused("All channels")
        save("04-guide")
        press(Key.DirectionUp)
        repeat(5) { if ("Edit categories" !in focusedText()) press(Key.DirectionRight) }
        focused("Edit categories")
    }

    @Test fun settingsHasSizeAndKey() {
        AppGraph.settings.openSubsKey = "K"
        vm.settingsSection = SettingsSection.SUBTITLES
        rule.setContent { NovaTheme { ScreenBackground { SettingsScreen(vm) } } }
        repeat(20) { rule.mainClock.advanceTimeBy(100) }; rule.waitForIdle()
        rule.onNode(androidx.compose.ui.test.hasText("Subtitle size: Normal")).requestFocusNow()
        press(Key.DirectionCenter); focused("Subtitle size: Large"); assertEquals(2, AppGraph.settings.subtitleSize)
        press(Key.DirectionDown); focused("OpenSubtitles key: saved")
        press(Key.DirectionDown); focused("Username"); press(Key.DirectionDown); focused("Password")
        save("08-settings")
    }
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.requestFocusNow() { performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus); rule.waitForIdle() }
}
