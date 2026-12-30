package com.novabox.tv.data

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 2.10: finding, reading and keeping online subtitles. */
@RunWith(RobolectricTestRunner::class)
class SubtitlesTest {
    private val ctx: android.content.Context = ApplicationProvider.getApplicationContext()
    private lateinit var server: MockWebServer
    private lateinit var st: SettingsStore
    private lateinit var api: OpenSubtitles

    @Before fun up() {
        server = MockWebServer().apply { start() }
        ctx.getSharedPreferences("settings", 0).edit().clear().commit()
        SettingsStore.builtInSubsKey = "" // whatever LODESTAR_SUBS_KEY says
        st = SettingsStore(ctx).apply { openSubsKey = " KEY 123\n" }
        OpenSubtitles.forget()
        api = OpenSubtitles(st, server.url("/").toString().trimEnd('/'))
    }
    @After fun down() { server.shutdown(); OpenSubtitles.forget() }

    private fun row(id: Int, title: String, dl: Int, ai: Boolean = false, files: Int = 1) =
        """{"attributes":{"language":"en","download_count":$dl,"hearing_impaired":false,"ai_translated":$ai,"release":"$title.1080p","feature_details":{"title":"$title","year":2021},"files":[${(0 until files).joinToString(",") { """{"file_id":${id + it},"file_name":"x.srt"}""" }}]}}"""

    @Test fun readsSrtAndVtt() {
        val l = SubParser.parse("\uFEFF1\r\n00:00:01,500 --> 00:00:03,000\r\n<i>Hello</i>\r\n{\\an8}there\r\n\r\n2\r\n01:00:00,000 --> 01:00:02,000\r\nTom &amp; Ann\r\n")
        assertEquals(listOf(SubLine(1500, 3000, "Hello\nthere"), SubLine(3_600_000, 3_602_000, "Tom & Ann")), l)
        assertEquals(listOf(SubLine(1000, 2000, "Hi")), SubParser.parse("WEBVTT\n\n00:01.000 --> 00:02.000 align:middle\nHi"))
        // No blank line between the two: the "2" isn't part of the first.
        assertEquals(listOf("One", "Two"), SubParser.parse("1\n00:00:01,000 --> 00:00:02,000\nOne\n2\n00:00:03,000 --> 00:00:04,000\nTwo").map { it.text })
        assertTrue(SubParser.parse("<html>Not subtitles</html>").isEmpty())
        assertEquals(listOf("Hello\nthere"), SubParser.at(l, 1500).map { it.text })
        assertTrue(SubParser.at(l, 3000).isEmpty()); assertTrue(SubParser.at(l, 0).isEmpty()); assertTrue(SubParser.at(emptyList(), 5).isEmpty())
    }

    private fun item(name: String, kind: VodKind, year: String = "") = VodItem("1", kind, name, "", "", "", year, "", "", "", "", "", emptyList(), "")

    @Test fun knowsWhatToLookFor() {
        assertEquals(SubQuery("Dune", 2021), SubQuery.of(PlayRequest.Vod("x", "c", null, item = item("EN - Dune (2021) - 4K", VodKind.MOVIE))))
        assertEquals(SubQuery("1923", 1923).title, SubQuery.of(PlayRequest.Vod("x", "c", null, item = item("1923", VodKind.MOVIE))).title)
        assertEquals(SubQuery("The Office", null, 2, 5), SubQuery.of(PlayRequest.Vod("x", "c", 5, "Season 2 · Episode 5", item = item("The Office (US)", VodKind.SERIES, "2005"))))
        assertEquals(SubQuery("The Office", null, 3, 4), SubQuery.of(PlayRequest.Vod("The Office", "c", null, "Real-Debrid", releaseName = "The.Office.S03E04.1080p.WEB.mkv")))
        assertEquals(SubQuery("Heat", 1995), SubQuery.of(PlayRequest.Vod("Heat", "c", null, "Real-Debrid", releaseName = "Heat.1995.1080p.BluRay.mkv")))
    }

    @Test fun searchSendsTheKeyAndRanksTheRightFilmFirst() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[${row(1, "Dune World", 900)},${row(2, "Dune", 50, ai = true)},${row(3, "Dune", 400)},${row(4, "Dune", 9, files = 2)}]}"""))
        val r = api.search(SubQuery("Dune", 2021), "en")
        assertEquals(listOf(3L, 1L, 2L), r.map { it.fileId })
        assertEquals("Dune (2021)", r[0].title)
        val q = server.takeRequest()
        assertEquals("KEY123", q.getHeader("Api-Key"))
        assertTrue(q.getHeader("User-Agent")!!.startsWith("Lodestar v"))
        assertEquals("/api/v1/subtitles?languages=en&order_by=download_count&query=dune&type=movie&year=2021", q.path)
    }

    @Test fun episodeSearch() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[]}"""))
        assertTrue(api.search(SubQuery("The Office", null, 2, 5), "pt-BR").isEmpty())
        assertEquals("/api/v1/subtitles?episode_number=5&languages=pt-br&order_by=download_count&query=the%20office&season_number=2&type=episode", server.takeRequest().path)
    }

    @Test fun downloadsWithoutAnAccount() = runBlocking {
        server.enqueue(MockResponse().setBody(JSONObject().put("link", server.url("/file.srt").toString()).toString()))
        server.enqueue(MockResponse().setBody("1\n00:00:01,000 --> 00:00:02,000\nHi"))
        assertTrue("Hi" in api.download(7))
        val d = server.takeRequest()
        assertEquals("POST", d.method); assertNull(d.getHeader("Authorization")); assertEquals(7, JSONObject(d.body.readUtf8()).getInt("file_id"))
        assertNull("The key isn't sent to the file's own link", server.takeRequest().getHeader("Api-Key"))
    }

    @Test fun signsInAgainOnceWhenTheSignInRanOut() = runBlocking {
        st.openSubsUser = "me"; st.openSubsPassword = "pw"
        fun login(t: String) = server.enqueue(MockResponse().setBody("""{"token":"$t","base_url":"evil.example.com"}"""))
        login("OLD"); server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        login("NEW"); server.enqueue(MockResponse().setBody(JSONObject().put("link", server.url("/f").toString()).toString()))
        server.enqueue(MockResponse().setBody("ok"))
        assertEquals("ok", api.download(1))
        assertEquals(listOf("/api/v1/login", "/api/v1/download", "/api/v1/login", "/api/v1/download", "/f"), (1..5).map { server.takeRequest().path })
    }

    private fun failure(block: suspend () -> Unit): SubtitleProblem = try { runBlocking { block() }; throw AssertionError("should fail") } catch (e: SubtitleProblem) { e }

    @Test fun saysWhatWentWrong() {
        server.enqueue(MockResponse().setResponseCode(406).setBody("""{"message":"You have downloaded your allowed 5 subtitles for 24h."}"""))
        failure { api.download(1) }.let { assertTrue("allowed 5" in it.message!!); assertFalse(it.needsKey) }
        server.enqueue(MockResponse().setResponseCode(403).setBody("no"))
        assertTrue(failure { api.search(SubQuery("a"), "en") }.needsKey)
        server.enqueue(MockResponse().setBody("<html>"))
        assertTrue("couldn't read" in failure { api.search(SubQuery("a"), "en") }.message!!)
        st.openSubsKey = ""
        assertTrue(failure { api.search(SubQuery("a"), "en") }.needsKey)
        st.openSubsKey = "K"; server.shutdown()
        assertTrue("Couldn't reach" in failure { api.search(SubQuery("a"), "en") }.message!!)
    }

    /** 2.11.1: a private build brings its own key; a typed one wins, and it outlives an update without one. */
    @Test fun builtInKey() {
        val was = SettingsStore.builtInSubsKey
        val prefs = ctx.getSharedPreferences("settings", 0)
        try {
            SettingsStore.builtInSubsKey = "BUILT"
            st.keepBuiltInSubsKey(); assertEquals("A typed key is left alone", "KEY123", st.openSubsKey)
            st.openSubsKey = ""
            assertEquals("BUILT", st.openSubsKey)
            server.enqueue(MockResponse().setBody("""{"data":[]}"""))
            runBlocking { api.search(SubQuery("a"), "en") }
            assertEquals("BUILT", server.takeRequest().getHeader("Api-Key"))

            // Synced: not saved until a sync has run. Not synced: saved at the first start.
            ctx.getSharedPreferences("sync", 0).edit().putString("code", "K7QM2XRA").putString("server", "http://x").commit()
            AppGraph.resetForTests(); AppGraph.init(ctx)
            assertEquals("", prefs.getString("openSubsKey", "")); assertEquals("BUILT", AppGraph.settings.openSubsKey)
            ctx.getSharedPreferences("sync", 0).edit().clear().commit()
            AppGraph.resetForTests(); AppGraph.init(ctx)
            SettingsStore.builtInSubsKey = ""
            assertEquals("BUILT", st.openSubsKey)
        } finally { SettingsStore.builtInSubsKey = was; ctx.getSharedPreferences("sync", 0).edit().clear().commit() }
    }

    @Test fun keptForNextTime() {
        val f = FoundSubtitles(ctx)
        f.save("m:1", "English", "1\n00:00:01,000 --> 00:00:02,000\nHi")
        f.update("m:1", -500, false)
        val back = FoundSubtitles(ctx).load("m:1")!!
        assertEquals("English", back.label); assertEquals(-500, back.shiftMs); assertFalse(back.on); assertEquals("Hi", back.lines.single().text)
        assertNull(f.load("m:2")); assertNull(f.load(""))
    }
}
