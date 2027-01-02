package com.novabox.tv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.EpgEntry
import com.novabox.tv.data.EpisodeText
import com.novabox.tv.data.Genre
import com.novabox.tv.data.ListCache
import com.novabox.tv.data.Profile
import com.novabox.tv.data.Saved
import com.novabox.tv.data.Season
import com.novabox.tv.data.StalkerClient
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Collections

/** 2.16: saved posters, episodes and guide show at once; categories only passed through ask the portal for nothing. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class QuickStartTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val kind = VodKind.MOVIE
    private val server = MockWebServer()
    private val cats = Collections.synchronizedList(mutableListOf<String>())
    private val guideAsked = Collections.synchronizedList(mutableListOf<String>())
    /** What the portal lists, and how long it takes. */
    @Volatile private var ids = (1..14).toList()
    @Volatile private var slow = 0L
    private lateinit var p: Profile

    private fun film(id: Int, cat: String = "1") = VodItem("$id", kind, "Film $id", "c$id", "", "", "2024", "", "", "", "", "", emptyList(), cat)

    @Before fun setUp() {
        rule.mainClock.autoAdvance = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest): MockResponse {
                val u = r.requestUrl!!
                if (u.encodedPath != "/portal.php") return MockResponse().setResponseCode(404)
                return MockResponse().setBody(when (u.queryParameter("action")) {
                    "handshake" -> """{"js":{"token":"T"}}"""
                    "get_profile" -> """{"js":{"id":"1","status":0}}"""
                    "get_short_epg" -> { guideAsked += u.queryParameter("ch_id")!!; """{"js":[]}""" }
                    "get_ordered_list" -> {
                        cats += u.queryParameter("category").orEmpty()
                        Thread.sleep(slow)
                        """{"js":{"total_items":${ids.size},"max_page_items":14,"data":[${ids.joinToString(",") { """{"id":"$it","name":"Film $it","cmd":"c$it","year":"2024"}""" }}]}}"""
                    }
                    else -> """{"js":[]}"""
                })
            }
        }
        server.start()
        AppGraph.resetForTests(); AppGraph.init(ApplicationProvider.getApplicationContext())
        p = Profile(name = "Quick", portalUrl = server.url("/c/").toString())
        AppGraph.profiles.profiles.value.forEach { AppGraph.profiles.delete(it.id) }
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.client = StalkerClient(p)
    }
    @After fun tearDown() = server.shutdown()

    private fun vm() = AppViewModel().apply {
        backStack.add(Route.Home); tab = HomeTab.MOVIES
        categories[kind] = (1..20).map { Genre("$it", "Category $it") }
        selectedCategory[kind] = "1"
    }
    private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; pump(60) }
    /** Real and test time together, as on the TV. */
    private fun pump(ms: Long) { var l = ms; while (l > 0) {
        rule.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeBy(20); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20)); Thread.sleep(20); l -= 20 } }
    private fun until(what: String, c: () -> Boolean) { repeat(500) { if (c()) return; pump(20) }; throw AssertionError("never: $what; focused " + rule.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString() }) }
    private fun focusedOn(t: String) = rule.onAllNodes(isFocused() and hasText(t)).fetchSemanticsNodes().isNotEmpty()

    @Test fun passedCategoriesAskForNothing() {
        val vm = vm()
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        pump(200)
        press(Key.DirectionRight)
        repeat(8) { press(Key.DirectionDown) }
        until("vm.list(kind, '9').items.isNotEmpty()") { vm.list(kind, "9").items.isNotEmpty() }
        assertTrue("asked for $cats", cats.distinct().filter { it in (2..8).map { n -> "$n" } }.size <= 2)
        assertTrue("9" in cats)
    }

    @Test fun savedPostersShowFirstAndTheRemoteStaysOnItsFilm() {
        Saved.savePosters(p, "$kind/1", (1..14).map { film(it) })
        ids = listOf(99) + (1..13); slow = 2500
        val vm = vm()
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        until("vm.list(kind, '1').items.size == 14") { vm.list(kind, "1").items.size == 14 }
        assertTrue(vm.list(kind, "1").saved)
        press(Key.DirectionRight); press(Key.DirectionRight); press(Key.DirectionRight)
        until("focusedOn('Film 2')") { focusedOn("Film 2") }
        until("!vm.list(kind, '1').saved") { !vm.list(kind, "1").saved }
        assertEquals("99", vm.list(kind, "1").items[0].id)
        until("focusedOn('Film 2')") { focusedOn("Film 2") }
        pump(200)
        assertFalse(vm.tabsHaveFocus)
        assertEquals(14, vm.list(kind, "1").items.size)
    }

    @Test fun savedEpisodesAndGuideComeBack() {
        val show = film(7).copy(kind = VodKind.SERIES)
        val s = Season("s1", "Season 1", "c", listOf(1, 2), mapOf(1 to "episode:a", 2 to "episode:b"), mapOf(1 to 42), mapOf(2 to EpisodeText("Title", "Plot", "http://x/y.jpg")))
        val c = AppGraph.client!!
        Saved.saveSeasons(c, show, listOf(s))
        assertEquals(listOf(s), Saved.seasons(c, show)!!.second)
        val now = System.currentTimeMillis()
        val on = EpgEntry("On now", "About", now - 60_000, now + 600_000)
        Saved.saveGuide(p, mapOf("1" to (now to listOf(EpgEntry("Over", "", 1, now - 1), on)), "2" to (now to listOf(EpgEntry("Over", "", 1, now - 1)))))
        assertEquals(mapOf("1" to (now to listOf(on))), Saved.guide(p))
    }

    @Test fun startShowsSavedGuideAndAsksOnlyForWhatIsOld() {
        val now = System.currentTimeMillis(); val long = listOf(EpgEntry("Marathon", "", now - 60_000, now + 9 * 3_600_000))
        val ch = (1..2).map { Channel("$it", "Ch $it", it, "c", "", "1") }
        ListCache.save(p.id, ListCache.Lists(listOf(Genre("1", "News")), ch, owner = ListCache.ownerOf(p)))
        Saved.saveGuide(p, mapOf("1" to (now - 60_000 to long), "2" to (now - 5 * 3_600_000 to long)))
        val vm = AppViewModel()
        rule.runOnUiThread { vm.connect(p) }
        until("vm.route == Route.Home && vm.epg.size == 2") { vm.route == Route.Home && vm.epg.size == 2 }
        rule.runOnUiThread { ch.forEach(vm::loadGuide) }
        until("guideAsked.isNotEmpty()") { guideAsked.isNotEmpty() }
        pump(400)
        assertEquals(listOf("2"), guideAsked.toList())
        assertEquals(long, vm.epg["1"])
    }
}
