package com.novabox.tv.ui

import android.os.Looper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.*
import com.novabox.tv.player.PlayerActivity
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
/** The bugs found in 2.12.0, fixed in 2.13. */
class Fixes213Test {
    @get:Rule val rule = createEmptyComposeRule()
    private lateinit var server: MockWebServer
    @Volatile private var failVod = true
    private var vodCalls = 0

    private fun item(id: String, name: String, extra: String = "") = """{"id":"$id","name":"$name","cmd":"x$id"$extra}"""

    @Before fun up() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest): MockResponse {
                val u = r.requestUrl!!
                if (u.encodedPath.startsWith("/hang")) return MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                if (u.encodedPath.startsWith("/bad")) return MockResponse().setResponseCode(404)
                if (u.encodedPath != "/portal.php") return MockResponse().setResponseCode(404)
                fun js(s: String) = MockResponse().setBody("""{"js":$s}""")
                val t = u.queryParameter("type")
                return when (u.queryParameter("action")) {
                    "handshake" -> js("""{"token":"T"}""")
                    "get_profile" -> js("""{"id":"1","status":0}""")
                    "get_ordered_list" -> {
                        val movie = u.queryParameter("movie_id")
                        if (movie != null) {
                            val s = js("""{"total_items":1,"data":[{"id":"$movie:1","name":"Season 1","season_number":"1","is_season":true,"cmd":"cmd-of-$movie","series":[1,2]}]}""")
                            return if (movie == "A") s.setHeadersDelay(1500, java.util.concurrent.TimeUnit.MILLISECONDS) else s
                        }
                        if (u.queryParameter("search") != null) return if (t == "vod") js("""{"total_items":1,"max_page_items":14,"data":[${item("12", "Show from films", ""","is_series":"1"""")}]}""")
                            else js("""{"total_items":1,"max_page_items":14,"data":[${item("12", "Show from series")}]}""")
                        vodCalls++
                        if (failVod) MockResponse().setResponseCode(503) else js("""{"total_items":1,"max_page_items":14,"data":[${item("1", "Film")}]}""")
                    }
                    else -> js("[]")
                }
            }
        }
        server.start(java.net.InetAddress.getByName("0.0.0.0"), 0)
        AppGraph.resetForTests(); AppGraph.init(ApplicationProvider.getApplicationContext()); AppGraph.settings.hdrOutput = false
        val p = Profile(name = "t", portalUrl = server.url("/c/").toString(), mac = "00:1a:79:12:34:56")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.client = StalkerClient(p)
        ShadowLog.clear()
    }
    @After fun down() { runCatching { server.shutdown() } }

    private fun until(ms: Long = 8000, c: () -> Boolean) { val e = System.currentTimeMillis() + ms; while (!c() && System.currentTimeMillis() < e) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20)); Thread.sleep(20) } }
    private fun step(ms: Long) { var l = ms; while (l > 0) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)); rule.mainClock.advanceTimeBy(100); Thread.sleep(15); l -= 100 } ; rule.waitForIdle() }
    private fun plays() = ShadowLog.getLogsForTag("NovaPlay").map { it.msg }.filter { it.startsWith("play ") }.map { it.substringAfterLast('/') }
    private fun ch(id: String, name: String, path: String) = Channel(id, name, id.toInt(), "ffmpeg http://127.0.0.2:${server.port}$path", "", "1")
    @OptIn(ExperimentalTestApi::class) private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; rule.waitForIdle() }

    /** Zapping away from a failing channel while it waits 2 s to retry. */
    @Test fun zapDuringRetry() {
        val a = ch("1", "CP24", "/bad/A"); val b = ch("2", "News", "/hang/B")
        AppGraph.channels = listOf(a, b)
        PlaybackHolder.request = PlayRequest.Live(listOf(a, b), 0, direct = true)
        ActivityScenario.launch(PlayerActivity::class.java).use {
            until(6000) { rule.mainClock.advanceTimeBy(20); rule.onAllNodesWithText("Trying again", substring = true).fetchSemanticsNodes().isNotEmpty() }
            press(Key.DirectionUp); step(500)
            step(4000)
            assertEquals("B", plays().last())
        }
    }
    /** "Back to" a channel outside the category that sits at the same position in the full list. */
    @Test fun lastChannelSamePosition() {
        val x = ch("1", "Xchan", "/hang/X"); val y = ch("2", "Ychan", "/hang/Y")
        AppGraph.channels = listOf(y, x)
        AppGraph.recent.add(y)
        PlaybackHolder.request = PlayRequest.Live(listOf(x), 0)
        ActivityScenario.launch(PlayerActivity::class.java).use {
            step(1000)
            press(Key.DirectionRight); step(500)
            rule.onNodeWithText("Back to Ychan").performSemanticsAction(SemanticsActions.OnClick); step(1500)
            assertEquals("Y", plays().last())
        }
    }
    @Test fun seasonsOfTheWrongShow() {
        val vm = AppViewModel(); vm.backStack.add(Route.Home)
        fun show(id: String) = VodItem(id, VodKind.SERIES, "Show $id", "", "", "", "", "", "", "", "", "", emptyList(), "1")
        vm.openDetails(show("A")); until(300) { false }; vm.pop()
        vm.openDetails(show("B")); until { vm.seasons.isNotEmpty() }
        until(4000) { false }
        assertEquals("cmd-of-B", vm.seasons.single().cmd)
    }
    @Test fun categoryAfterAHiccup() {
        val vm = AppViewModel(); val l = vm.list(VodKind.MOVIE, "5")
        vm.loadMore(VodKind.MOVIE, "5"); until { l.error != null }
        failVod = false
        vm.retry(VodKind.MOVIE, "5"); until(2000) { l.items.isNotEmpty() }
        assertEquals(1, l.items.size)
    }
    @Test fun searchSameIdInBothSections() {
        val vm = AppViewModel(); vm.search("show"); until { vm.searchSeries.isNotEmpty() && !vm.searching }
        assertEquals(vm.searchSeries.size, vm.searchSeries.distinctBy { "${it.kind}-${it.id}" }.size)
    }

    @Test fun searchCrash() {
        val vm = AppViewModel(); vm.search("show"); until { vm.searchSeries.isNotEmpty() && !vm.searching }
        ActivityScenario.launch(androidx.activity.ComponentActivity::class.java).use { sc ->
            sc.onActivity { a -> a.setSearch(vm) }
            step(500)
        }
    }

    /** One Back closes the live menu, with the player still open. */
    @Test fun backClosesTheLiveMenu() {
        val b = ch("2", "News", "/hang/B"); AppGraph.channels = listOf(b)
        PlaybackHolder.request = PlayRequest.Live(listOf(b), 0)
        ActivityScenario.launch(PlayerActivity::class.java).use {
            step(1000); press(Key.DirectionRight); step(500)
            rule.onNodeWithText("Multi-view").assertExists()
            press(Key.DirectionRight); press(Key.Back); step(500)
            rule.onNodeWithText("Multi-view").assertDoesNotExist()
            it.onActivity { a -> assertFalse(a.isFinishing) }
        }
    }

    /** ◀ opens the list on the channel playing; ◀ again reaches the categories, and picking there zaps within that category. */
    @Test fun categoriesInThePlayersList() {
        val a = ch("1", "Newsone", "/hang/A"); val b = ch("2", "Sportone", "/hang/B").copy(genreId = "2"); val c = ch("3", "Sporttwo", "/hang/C").copy(genreId = "2")
        AppGraph.channels = listOf(a, b, c); AppGraph.genres = listOf(Genre("1", "News"), Genre("2", "Sports"))
        PlaybackHolder.request = PlayRequest.Live(listOf(a, b, c), 0)
        fun on(t: String) = rule.onAllNodes(isFocused() and (hasText(t) or hasAnyDescendant(hasText(t))), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        ActivityScenario.launch(PlayerActivity::class.java).use {
            step(1000); press(Key.DirectionLeft); step(1000)
            assertTrue("opens on the channel playing", on("Newsone"))
            press(Key.DirectionLeft); step(300); assertTrue("then the categories", on("All channels"))
            press(Key.DirectionDown); step(300); assertTrue(on("News"))
            press(Key.DirectionDown); step(300); assertTrue(on("Sports"))
            press(Key.DirectionRight); step(300); assertTrue("its first channel", on("Sportone"))
            press(Key.DirectionDown); step(300); press(Key.DirectionCenter); step(1500)
            assertEquals("C", plays().last())
            press(Key.DirectionUp); step(1500)
            assertEquals("channel up wraps within Sports", "B", plays().last())
        }
    }

    @Test fun failedFilmOffersTryAgain() {
        val url = "http://127.0.0.2:${server.port}/bad/film.mp4"
        PlaybackHolder.request = PlayRequest.Vod("Some film", url, null, direct = true)
        ActivityScenario.launch(PlayerActivity::class.java).use {
            until(6000) { rule.mainClock.advanceTimeBy(20); rule.onAllNodesWithText("Try again").fetchSemanticsNodes().isNotEmpty() }
            step(500)
            val before = plays().size
            press(Key.DirectionCenter); step(1000)
            assertEquals(before + 1, plays().size)
        }
    }

    @Test fun pausedFilmStaysPausedAfterHome() {
        PlaybackHolder.request = PlayRequest.Vod("Some film", "http://127.0.0.2:${server.port}/hang/film.mp4", null, direct = true)
        ActivityScenario.launch(PlayerActivity::class.java).use { sc ->
            step(1000)
            fun player(a: PlayerActivity) = PlayerActivity::class.java.getDeclaredField("player").apply { isAccessible = true }.get(a) as androidx.media3.exoplayer.ExoPlayer
            fun leaveAndReturn() { sc.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); sc.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED) }
            leaveAndReturn(); sc.onActivity { assertTrue("playing goes on", player(it).playWhenReady) }
            sc.onActivity { player(it).pause() }
            leaveAndReturn(); sc.onActivity { assertFalse("paused stays paused", player(it).playWhenReady) }
        }
    }

    @Test fun guideRowsAreAskedForAgain() {
        val h = 3_600_000L; val now = 100 * h
        fun row(end: Long) = listOf(EpgEntry("Show", "", end - h, end))
        assertFalse("still loading", AppViewModel.guideStale(null, now - 5 * h, now))
        assertFalse("plenty left", AppViewModel.guideStale(row(now + 6 * h), now - 5 * h, now))
        assertTrue("running out", AppViewModel.guideStale(row(now + h), now - h, now))
        assertFalse("just asked", AppViewModel.guideStale(row(now + h), now - 60_000, now))
    }

    @Test fun playEpisodeOneOnAnUnstartedShow() {
        val show = VodItem("9", VodKind.SERIES, "Show", "", "", "", "", "", "", "", "", "", emptyList(), "1")
        fun s(n: Int) = Season("s$n", "Season $n", "cmd$n", listOf(1, 2))
        val (r, label) = firstEpisode(emptyList(), show, listOf(s(0), s(1), s(2)))!!
        assertEquals("Play episode 1", label); assertEquals("Season 1 · Episode 1", r.subtitle)
        assertEquals("Play S2 · E1", firstEpisode(emptyList(), show, listOf(s(2), s(3)))!!.second)
        assertNull(firstEpisode(listOf(episodeMark(show, s(1), 1, false)), show, listOf(s(1))))
        val vm = AppViewModel(); vm.seasonsLoading = true
        ActivityScenario.launch(androidx.activity.ComponentActivity::class.java).use { sc ->
            sc.onActivity { a -> a.setContent { NovaTheme { DetailsScreen(vm, show) {} } } }
            step(500); vm.seasons = listOf(s(1)); vm.seasonsLoading = false; step(800)
            rule.onNode(isFocused() and hasAnyDescendant(hasText("Play episode 1")), useUnmergedTree = true).assertExists()
        }
    }
}
private fun androidx.activity.ComponentActivity.setSearch(vm: AppViewModel) { setContent { NovaTheme { SearchScreen(vm) {} } } }
