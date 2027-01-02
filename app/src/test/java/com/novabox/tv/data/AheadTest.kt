package com.novabox.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** 2.16: lookups made together or ahead of Play, without asking the portal for more at once than before. */
class AheadTest {
    private val server = MockWebServer()
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    private val busy = AtomicInteger(); private val peak = AtomicInteger()
    @Volatile private var token = "T0"; private val logins = AtomicInteger()
    @Volatile private var failSeason: String? = null
    @Volatile private var linkFails = false
    private val show = VodItem("50", VodKind.SERIES, "Long Show", "", "", "", "", "", "", "", "", "", emptyList(), "3", source = VodKind.MOVIE)

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest): MockResponse {
                val u = r.requestUrl!!
                fun q(k: String) = u.queryParameter(k).orEmpty()
                if (u.encodedPath != "/portal.php") return MockResponse().setResponseCode(404)
                if (q("action") == "handshake") { token = "T${logins.incrementAndGet()}"; return MockResponse().setBody("""{"js":{"token":"$token"}}""") }
                if (q("action") == "get_profile") return MockResponse().setBody("""{"js":{"id":"1","status":0}}""")
                if (r.getHeader("Authorization") != "Bearer $token") return MockResponse().setBody("Authorization failed.")
                peak.accumulateAndGet(busy.incrementAndGet()) { a, b -> maxOf(a, b) }
                try {
                    Thread.sleep(60)
                    asked += "${q("action")}:${q("season_id")}:${q("episode_id")}:${q("p")}:${q("search")}"
                    if (q("action") == "create_link") return MockResponse().setBody(if (linkFails) """{"js":{"error":"link_fault"}}""" else """{"js":{"cmd":"ffmpeg http://cdn/${q("cmd")}.mp4"}}""")
                    if (q("search").isNotEmpty()) return MockResponse().setBody("""{"js":{"total_items":1,"max_page_items":14,"data":[{"id":"1","name":"Film 4K","cmd":"x"}]}}""")
                    if (q("season_id") == failSeason) return MockResponse().setResponseCode(500)
                    if (q("season_id") == "0") return MockResponse().setBody("""{"js":{"data":[${(1..5).joinToString(",") { """{"id":"s$it","name":"Season $it","season_number":"$it","is_season":"1"}""" }}]}}""")
                    if (q("episode_id") != "0") return MockResponse().setBody("""{"js":{"data":[{"cmd":"low","quality":"480"},{"cmd":"best","quality":"1080"}]}}""")
                    val p = q("p").toInt()
                    val eps = ((p - 1) * 14 + 1)..minOf(p * 14, 24)
                    return MockResponse().setBody("""{"js":{"total_items":24,"data":[${eps.joinToString(",") { """{"id":"e$it","series_number":"$it","name":"Ep $it"}""" }}]}}""")
                } finally { busy.decrementAndGet() }
            }
        }
        server.start()
    }
    @After fun tearDown() = server.shutdown()
    private fun client() = StalkerClient(Profile(portalUrl = server.url("/c/").toString(), mac = "00:1a:79:12:34:56"))

    @Test fun seasonsComeTogetherAndInOrder() = runBlocking {
        val c = client(); c.login()
        val t = System.nanoTime()
        val (seasons, whole) = c.allSeasons(show)
        val ms = (System.nanoTime() - t) / 1_000_000
        println("5 seasons of 24 in $ms ms, ${asked.size} requests, ${peak.get()} at once")
        assertTrue(whole)
        assertEquals((1..5).map { "Season $it" }, seasons.map { it.name })
        seasons.forEach { assertEquals((1..24).toList(), it.episodes) }
        assertEquals(11, asked.size)
        assertTrue("peak ${peak.get()}", peak.get() in 2..StalkerClient.SEASON_REQUESTS)
        peak.set(0); c.allSeasons(show, atOnce = 2)
        assertTrue(peak.get() <= 2)
    }

    @Test fun missingSeasonIsNoticed() = runBlocking {
        val c = client(); c.login(); failSeason = "s3"
        val (seasons, whole) = c.allSeasons(show)
        assertEquals(4, seasons.size); assertFalse(whole)
    }

    @Test fun endedSessionLogsInOnce() = runBlocking {
        val c = client(); c.login(); assertEquals(1, logins.get())
        token = "gone"
        val got = (1..8).map { async(Dispatchers.IO) { c.vodPage(VodKind.MOVIE, "*", 1, "q$it") } }.awaitAll()
        assertTrue(got.all { it.items.size == 1 })
        assertEquals(2, logins.get())
    }

    @Test fun preparedEpisodeNeedsOnlyItsLink() = runBlocking {
        val c = client(); c.login()
        val cmd = StalkerClient.EPISODE_PREFIX + "vod|50|s1|e1|3"
        c.prepare(cmd); c.prepare(cmd)
        assertEquals(1, asked.size)
        assertEquals("http://cdn/best.mp4", c.vodLink(cmd, 1))
        assertEquals(2, asked.size)
        assertEquals("http://cdn/low.mp4", c.vodLink(cmd, 1, filePick = 1))
        // A link that fails drops the lookup, so the next try asks for the files again.
        linkFails = true; runCatching { c.vodLink(cmd, 1) }; linkFails = false; asked.clear()
        c.vodLink(cmd, 1)
        assertEquals(2, asked.size)
    }

    @Test fun filmCopiesAreAskedForOnce() = runBlocking {
        val c = client(); c.login()
        val a = async(Dispatchers.IO) { c.filmsNamed("Film") }; val b = async(Dispatchers.IO) { c.filmsNamed("Film") }
        assertEquals(a.await(), b.await()); c.filmsNamed("Film")
        assertEquals(1, asked.size)
    }
}
