package com.novabox.tv.ui

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Genre
import com.novabox.tv.data.HomeRow
import com.novabox.tv.data.NextUp
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.Profile
import com.novabox.tv.data.Season
import com.novabox.tv.data.StalkerClient
import com.novabox.tv.data.SyncFormat
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import com.novabox.tv.data.WatchEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.17: a show stays in Continue watching after an episode is finished, on a card for the next one. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class NextUpTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    /** As in SeriesScrollTest: in a long test run nothing else announces state changes made while a screen opens. */
    private val main = android.os.Handler(Looper.getMainLooper())
    private val announcer = androidx.compose.runtime.snapshots.Snapshot.registerGlobalWriteObserver {
        if (!main.hasMessages(1)) main.sendMessage(android.os.Message.obtain(main) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }.apply { what = 1 })
    }
    private val server = MockWebServer()
    private val scope = CoroutineScope(Dispatchers.Main)
    @Volatile private var asked = 0
    @Volatile private var works = true
    @Volatile private var lastSeason = 3

    private val show = VodItem("88", VodKind.SERIES, "Kitchen Nights", "", "", "Chefs compete.", "2025", "", "", "", "", "", emptyList(), "1")
    private val s1 = Season("88:1", "Season 1", "c1", listOf(1, 2, 3))
    private val s2 = Season("88:2", "Season 2", "c2", listOf(1, 2, 3))
    private val seasons = listOf(s1, s2)
    private val p = Profile(id = "t", name = "t", portalUrl = "http://127.0.0.1:1/c/", mac = "00:1a:79:12:34:56")
    private val watch get() = AppGraph.watch

    private fun ep(s: Season, n: Int, at: Long = 0, watched: Boolean = true, pos: Long = if (watched) 2_400_000 else 600_000, of: VodItem = show) =
        WatchEntry(WatchEntry.episodeKey(of, s, n), of.name, "${s.name} · Episode $n", "", s.cmd, n, false, pos, 2_400_000, at, watched, of)
    private fun known(vararg f: WatchEntry) = f.associate { it.key to NextUp.after(it, show, seasons, 1)!! }
    private fun labels(l: List<WatchEntry>) = l.map { (if (it.isNext) "next " else "") + it.key.removePrefix("e:88:") }

    @Before fun up() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest): MockResponse {
                val u = r.requestUrl!!
                fun js(s: String) = MockResponse().setBody("""{"js":$s}""")
                return when (u.queryParameter("action")) {
                    "handshake" -> js("""{"token":"T"}""")
                    "get_profile" -> js("""{"id":"1","status":0}""")
                    "get_ordered_list" -> {
                        asked++
                        if (!works) MockResponse().setResponseCode(500)
                        else js("""{"data":[{"id":"88:1","name":"Season 1","season_number":"1","cmd":"c1","series":[1,2,3]},
                            {"id":"88:2","name":"Season 2","season_number":"2","cmd":"c2","series":[${(1..lastSeason).joinToString()}]}]}""")
                    }
                    else -> js("[]")
                }
            }
        }
        server.start()
        AppGraph.resetForTests(); AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = "t"
        AppGraph.favorites.switchProfile("t"); AppGraph.watchlist.switchProfile("t")
        watch.switchProfile("t"); AppGraph.nextUp.switchProfile("t")
    }
    @After fun down() { announcer.dispose(); scope.cancel(); runCatching { server.shutdown() } }

    private fun client() = StalkerClient(p.copy(portalUrl = server.url("/c/").toString()))
    private fun until(ms: Long = 8000, c: () -> Boolean): Boolean {
        val e = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < e && !c()) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); Thread.sleep(10) }
        return c()
    }
    private fun list() = continueFor(watch.entries.value.values, VodKind.SERIES, AppGraph.nextUp.known.value)
    private fun save(e: WatchEntry) { watch.save(e); Thread.sleep(3) }

    @Test fun whichEpisodeComesNext() {
        fun next(e: WatchEntry) = NextUp.after(e, show, seasons, 1)
        assertEquals("e:88:88:1:3", next(ep(s1, 2))!!.next!!.key)
        assertEquals("the next season's first", "e:88:88:2:1", next(ep(s1, 3))!!.next!!.key)
        assertEquals("c2", next(ep(s1, 3))!!.next!!.cmd)
        assertEquals("the show is over", null, next(ep(s2, 3))!!.next)
        assertEquals("not listed: can't tell", null, next(ep(s2, 9)))
    }

    @Test fun whatTheListHolds() {
        val e2 = ep(s1, 2, 20); val last = ep(s2, 3, 30)
        fun cards(vararg e: WatchEntry) = labels(NextUp.cards(e.toList(), known(e2, last)))
        assertEquals(listOf("next 88:1:3"), cards(ep(s1, 1, 10), e2))
        assertEquals("part-way as ever", listOf("88:1:3"), cards(e2, ep(s1, 3, 30, watched = false)))
        assertEquals("the next one started before goes on from there", listOf("88:1:3"), cards(e2, ep(s1, 3, 10, watched = false)))
        assertEquals("a few seconds into the next one", listOf("next 88:1:3"), cards(e2, ep(s1, 3, 30, watched = false, pos = 9_000)))
        assertEquals("an older one left half-way", listOf("next 88:1:3"), cards(ep(s1, 1, 10, watched = false), e2))
        assertEquals("after the last episode", emptyList<String>(), cards(ep(s1, 1, 10, watched = false), last))
        assertEquals("not looked up yet", listOf("88:1:1"), labels(NextUp.cards(listOf(ep(s1, 1, 10, watched = false), e2), emptyMap())))
        // Newest first among films, and on the home screen's row as the next episode.
        val film = ep(s1, 1, 25, watched = false).copy(key = "m:5", item = show.copy(id = "5", kind = VodKind.MOVIE))
        val all = HomeRow.cards(listOf(e2, film), "t", known(e2))
        assertEquals(listOf("t|m:5", "t|e:88:88:1:3"), all.map { it.id })
        assertEquals(android.media.tv.TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT,
            HomeRow.values(ApplicationProvider.getApplicationContext(), all[1]).getAsInteger("watch_next_type"))
    }

    /** From the player's save to the card, over a season's end, to the end of the show, and across a restart. */
    @Test fun followsTheShow() {
        val c = client()
        save(ep(s1, 2, watched = false, pos = 2_300_000))      // left at 96 %: finished
        scope.launch { AppGraph.nextUp.follow(c, "t", watch) {} }
        assertTrue("found", until { labels(list()) == listOf("next 88:1:3") })
        val once = asked
        save(ep(s1, 3))                                         // the season's last
        assertTrue("next season", until { labels(list()) == listOf("next 88:2:1") })
        assertEquals("its episodes were saved: not asked again", once, asked)
        // As it is after a restart, before the portal has answered.
        AppGraph.nextUp.switchProfile("t")
        assertEquals(listOf("next 88:2:1"), labels(list()))
        assertEquals("Kitchen Nights", list()[0].item?.name)
        save(ep(s2, 3))
        assertTrue("over", until { AppGraph.nextUp.known.value["e:88:88:2:3"]?.next == null && "e:88:88:2:3" in AppGraph.nextUp.known.value })
        assertTrue(list().isEmpty())
    }

    @Test fun aNewEpisodeBringsAFinishedShowBack() {
        val c = client()
        save(ep(s2, 3))
        val first = scope.launch { AppGraph.nextUp.follow(c, "t", watch) {} }
        assertTrue(until { "e:88:88:2:3" in AppGraph.nextUp.known.value })
        first.cancel()
        // Its page, or the new-episode check, saved a longer list since.
        com.novabox.tv.data.Saved.saveSeasons(c, show, listOf(s1, s2.copy(episodes = listOf(1, 2, 3, 4))))
        scope.launch { AppGraph.nextUp.follow(c, "t", watch) {} }
        assertTrue(until { labels(list()) == listOf("next 88:2:4") })
    }

    @Test fun noAnswerIsTriedAgain() {
        works = false
        save(ep(s1, 1))
        scope.launch { AppGraph.nextUp.follow(client(), "t", watch) {} }
        assertTrue(until { asked > 0 })
        until(500) { false }
        assertTrue("nothing made up", AppGraph.nextUp.known.value.isEmpty())
        works = true
        assertTrue(until(20_000) { labels(list()) == listOf("next 88:1:2") })
    }

    @Test fun removingAndMarkingByHand() {
        fun know() = AppGraph.nextUp.put("t", NextUp.finished(watch.entries.value.values), NextUp.finished(watch.entries.value.values).associate { it.key to NextUp.after(it, show, seasons, 1)!! })
        save(ep(s1, 1, watched = false)); save(ep(s1, 2)); know()
        assertEquals(listOf("next 88:1:3"), labels(list()))
        // A removal goes along with a sync, and the show's page still offers the next episode.
        watch.dismiss(list()[0].dismissKey); know()
        assertTrue("gone, older half-watched one too", list().isEmpty())
        assertTrue(watch.get("e:88:88:1:2")!!.watched)
        val synced = watch.entries.value.values.map { SyncFormat.progressIn(it.key, SyncFormat.progressOut(it)) }
        assertTrue(NextUp.finished(synced).isEmpty())
        assertEquals(3, nextEpisode(watch.entries.value.values, show, seasons)!!.first.episode)
        // Finishing another brings it back; so does marking one watched, which moves on past it.
        Thread.sleep(3); save(ep(s1, 3)); know()
        assertEquals(listOf("next 88:2:1"), labels(list()))
        Thread.sleep(5); watch.mark(listOf(ep(s2, 1, pos = 0).copy(durationMs = 0)), watched = true); know()
        assertEquals(listOf("next 88:2:2"), labels(list()))
        assertEquals(1, NextUp.finished(watch.entries.value.values.map { SyncFormat.progressIn(it.key, SyncFormat.progressOut(it)) }).size)
        // Marked in bulk, without the show in each.
        Thread.sleep(5); watch.mark(listOf(ep(s2, 2, pos = 0).copy(item = null)), watched = true); know()
        assertEquals(listOf("next 88:2:3"), labels(list()))
    }

    private fun press(k: Key) { rule.onNode(isFocused()).performKeyInput { pressKey(k) }; rule.waitForIdle() }
    private fun shown(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun shot(name: String) {
        if (System.getenv("SHOTS") != "1") return
        rule.mainClock.autoAdvance = false; repeat(10) { rule.mainClock.advanceTimeBy(100) }
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d -> File(d, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        rule.mainClock.autoAdvance = true
    }

    /** With the remote: the card plays the next episode; the show's page takes it off the list. */
    @Test fun theCardAndTheShowsPage() {
        val other = show.copy(id = "90", name = "Harbour Lights")
        val o1 = Season("90:1", "Season 4", "c", listOf(1, 2))
        save(ep(o1, 2, watched = false, of = other)); save(ep(s1, 3))
        AppGraph.nextUp.put("t", NextUp.finished(watch.entries.value.values), known(ep(s1, 3)))
        var played: PlayRequest? = null
        AppGraph.client = client()
        val vm = AppViewModel().apply { backStack.add(Route.Home); tab = HomeTab.SERIES }
        vm.categories[VodKind.SERIES] = listOf(Genre("1", "Drama"))
        vm.selectedCategory[VodKind.SERIES] = "__continue"
        var page by androidx.compose.runtime.mutableStateOf(false)
        rule.setContent { NovaTheme { ScreenBackground { if (page) DetailsScreen(vm, show) {} else HomeScreen(vm, { played = it }, {}) } } }
        rule.waitForIdle()
        press(Key.DirectionRight); press(Key.DirectionRight); press(Key.DirectionDown)   // tabs → Continue watching → its Remove button → the first card
        assertTrue(shown("Next: S2 · E1")); assertTrue(shown("Next: Season 2 · Episode 1")); assertTrue(shown("30 min left"))
        shot("next-up-card")
        press(Key.DirectionCenter)
        assertEquals("e:88:88:2:1", (played as PlayRequest.Vod).key)
        assertEquals("c2", (played as PlayRequest.Vod).cmd)
        assertTrue("autoplay goes on", (played as PlayRequest.Vod).next != null)
        vm.seasons = seasons
        rule.runOnUiThread { page = true }; rule.waitForIdle()
        rule.waitUntil(3000) { shown("Remove from Continue watching") }
        rule.runOnUiThread { watch.dismiss(list().first { it.item?.id == "88" }.dismissKey) }; rule.waitForIdle()
        rule.waitUntil(3000) { !shown("Remove from Continue watching") }
        assertEquals(listOf("90"), list().map { it.item?.id })
    }
}
