package com.novabox.tv.ui

import android.graphics.Bitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Genre
import com.novabox.tv.data.Profile
import com.novabox.tv.data.StalkerClient
import com.novabox.tv.data.VodKind
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.8: the search at the top of Movies and Series only finds titles of that section. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class SectionSearchTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private lateinit var server: MockWebServer
    private val searches = java.util.Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var broken = false

    // A portal like Hussain's: no Series section, shows filed among the films. "star" fills two pages,
    // and its shows are only on the second.
    private val star1 = (1..14).map { Triple("f$it", "Star Film $it", false) }
    private val star2 = listOf(Triple("f15", "Star Film 15", false), Triple("s1", "Star Voyage", true), Triple("s2", "Stargazers", true))

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val u = request.requestUrl!!
                if (u.encodedPath != "/portal.php") return MockResponse().setResponseCode(404)
                val q = u.queryParameter("search")
                val p = u.queryParameter("p")
                return when (u.queryParameter("type") + "/" + u.queryParameter("action")) {
                    "stb/handshake" -> MockResponse().setBody("""{"js":{"token":"T"}}""")
                    "stb/get_profile" -> MockResponse().setBody("""{"js":{"id":"1","status":0}}""")
                    "series/get_ordered_list" -> MockResponse().setResponseCode(500)
                    "vod/get_ordered_list" -> {
                        if (q != null) searches += "$q/$p"
                        if (broken) return MockResponse().setResponseCode(500)
                        val rows = if (q != "star") emptyList() else if (p == "1") star1 else if (p == "2") star2 else emptyList()
                        val data = rows.joinToString(",") { (id, n, show) -> """{"id":"$id","name":"$n","cmd":"c","year":"2024","rating_imdb":"7.4","is_series":"${if (show) 1 else 0}"}""" }
                        MockResponse().setBody("""{"js":{"total_items":${if (q == "star") 17 else 0},"max_page_items":14,"data":[$data]}}""")
                    }
                    else -> MockResponse().setBody("""{"js":[]}""")
                }
            }
        }
        server.start()
    }

    @After fun tearDown() = server.shutdown()

    /** Compose's own watcher for state written outside a frame stays tied to the first test's main thread in a test run. */
    private fun told() = rule.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
    private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; told(); rule.waitForIdle() }
    private fun focusedText() = runCatching { rule.onNode(isFocused()).fetchSemanticsNode().config.toString() }.getOrElse { "none" }
    private fun focused(t: String) {
        val ok = runCatching { rule.waitUntil(8000) { told(); t in focusedText() } }.isSuccess
        if (!ok) throw AssertionError("wanted $t; focused ${focusedText()}")
    }
    private fun shown(t: String) = rule.waitUntil(8000) { rule.onAllNodesWithText(t).fetchSemanticsNodes().isNotEmpty() }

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

    private fun open(tab: HomeTab): AppViewModel {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Living room", portalUrl = server.url("/c/").toString(), mac = "00:1a:79:12:34:56")
        AppGraph.profiles.profiles.value.forEach { AppGraph.profiles.delete(it.id) }
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.watchlist.switchProfile(p.id); AppGraph.favorites.switchProfile(p.id); AppGraph.watch.switchProfile(p.id)
        AppGraph.watchlist.items.value.forEach { AppGraph.watchlist.remove(it) }
        AppGraph.watch.entries.value.keys.forEach { AppGraph.watch.remove(it) }
        AppGraph.client = StalkerClient(p)
        val vm = AppViewModel().apply { backStack.add(Route.Home); this.tab = tab }
        val kind = if (tab == HomeTab.MOVIES) VodKind.MOVIE else VodKind.SERIES
        vm.categories[kind] = listOf("Action", "Comedy", "Drama", "Family").mapIndexed { i, n -> Genre("$i", n) }
        vm.selectedCategory[kind] = "0"
        rule.setContent {
            NovaTheme { ScreenBackground {
                when (val r = vm.route) { is Route.Details -> DetailsScreen(vm, r.item) {}; else -> HomeScreen(vm, {}, {}) }
            } }
        }
        rule.waitForIdle()
        return vm
    }

    /** OK opens the keyboard, then [text] and Done. The clock is stepped by hand: the blinking cursor never lets it go idle. */
    private fun type(text: String) {
        rule.mainClock.autoAdvance = false
        fun step() = repeat(10) { told(); rule.mainClock.advanceTimeBy(50); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        step()
        rule.onNode(hasSetTextAction()).performTextInput(text); step()
        rule.onNode(hasSetTextAction()).performImeAction(); step()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test fun moviesSearchFindsOnlyFilms() {
        val vm = open(HomeTab.MOVIES)
        press(Key.DirectionRight); focused("Action")
        press(Key.DirectionUp); focused("Recently added")
        press(Key.DirectionUp); focused("Search movies")
        save("01-search-row")
        type("star")
        focused("Star Film 1")
        save("02-movies-results")
        rule.waitUntil(8000) { vm.sectionList(VodKind.MOVIE).items.size == 15 }   // page 2 follows on its own
        assertTrue(vm.sectionList(VodKind.MOVIE).items.all { it.kind == VodKind.MOVIE })
        // Search tab untouched.
        assertEquals("", vm.searchQuery)
        // A details page and Back: the same poster again.
        press(Key.DirectionRight); focused("Star Film 2")
        press(Key.DirectionCenter)
        rule.waitUntil(5000) { vm.route is Route.Details }
        rule.runOnUiThread { vm.pop() }; told()
        focused("Star Film 2")
        // ▲ reaches the search box, OK types another; nothing found puts focus back on the box.
        press(Key.DirectionUp); focused("star")
        type("xyz")
        shown("No movies found for “starxyz”")
        focused("starxyz")
        // ◀ back to the row.
        press(Key.DirectionLeft); focused("Search movies")
    }

    @Test fun seriesSearchFindsOnlyShows() {
        val vm = open(HomeTab.SERIES)
        press(Key.DirectionRight); press(Key.DirectionUp); press(Key.DirectionUp); focused("Search series")
        type("star")
        focused("Star Voyage")                       // from page 2: page 1 held only films
        save("03-series-results")
        assertEquals(listOf("Star Voyage", "Stargazers"), vm.sectionList(VodKind.SERIES).items.map { it.name })
        // The Movies search is its own.
        assertEquals(null, vm.sectionQuery[VodKind.MOVIE])
    }

    @Test fun failedSearchCanBeRepeated() {
        broken = true
        val vm = open(HomeTab.MOVIES)
        press(Key.DirectionRight); press(Key.DirectionUp); press(Key.DirectionUp)
        type("star")
        rule.waitUntil(20000) { vm.sectionList(VodKind.MOVIE).error != null }
        broken = false
        rule.runOnUiThread { vm.searchSection(VodKind.MOVIE, "star", now = true) }
        // Nothing composes here, so the main thread's queue is run by hand.
        rule.waitUntil(8000) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); vm.sectionList(VodKind.MOVIE).items.isNotEmpty() }
    }
}
