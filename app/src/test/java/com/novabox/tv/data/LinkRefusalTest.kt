package com.novabox.tv.data

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** 2.5.1: a provider that refuses stream links is explained in plain words, and not hammered. */
class LinkRefusalTest {
    private lateinit var server: MockWebServer
    private val requests = mutableListOf<RecordedRequest>()
    /** What create_link answers: an HTTP status, or a JSON body. */
    @Volatile private var linkAnswer: MockResponse = MockResponse().setBody("""{"js":{"cmd":"ffmpeg http://cdn.example/live/5.ts"}}""")
    @Volatile private var expireAll = false

    @Before fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val url = request.requestUrl!!
                if (url.encodedPath != "/portal.php") return MockResponse().setResponseCode(404)
                val action = url.queryParameter("action")
                if (expireAll && action != "handshake" && action != "get_profile") return MockResponse().setBody("Authorization failed.")
                return when (action) {
                    "handshake" -> MockResponse().setBody("""{"js":{"token":"T"}}""")
                    "get_profile" -> MockResponse().setBody("""{"js":{"id":"1","status":0}}""")
                    "create_link" -> linkAnswer
                    else -> MockResponse().setBody("""{"js":[]}""")
                }
            }
        }
        server.start()
    }

    @After fun tearDown() = server.shutdown()

    private fun client() = StalkerClient(Profile(portalUrl = server.url("/c/").toString(), mac = "00:1a:79:12:34:56"))
    private val placeholder = Channel(id = "5", name = "Sport One", number = 1, cmd = "ffrt http://localhost/ch/5", logo = "", genreId = "1", useTmpLink = true)
    private fun linkCalls() = requests.count { it.requestUrl!!.queryParameter("action") == "create_link" }

    private suspend fun refusal(block: suspend () -> Unit): LinkRefused {
        try { block() } catch (e: LinkRefused) { return e }
        fail("expected the link to be refused"); throw AssertionError()
    }

    @Test fun http404IsExplainedAndHeldOff() = runTest {
        linkAnswer = MockResponse().setResponseCode(404)
        val c = client(); c.login()
        val e = refusal { c.liveLink(placeholder) }
        assertTrue(e.reason, "HTTP 404" in e.reason)
        assertTrue(e.waitMs >= 30_000)
        assertEquals(1, linkCalls())
        // Asking again straight away doesn't reach the provider, and gives the same reason.
        val again = refusal { c.liveLink(placeholder.copy(id = "6")) }
        assertEquals(e.reason, again.reason)
        assertEquals(1, linkCalls())
        assertTrue(c.linkWaitSeconds() in 1..30)
    }

    @Test fun portalErrorCodesInPlainWords() = runTest {
        linkAnswer = MockResponse().setBody("""{"js":{"id":"5","cmd":"","error":"limit"}}""")
        val e = refusal { client().also { it.login() }.liveLink(placeholder) }
        assertTrue(e.reason, "as many screens" in e.reason && e.waitMs > 0)
    }

    @Test fun nothingToPlayOnlyAffectsThatChannel() = runTest {
        linkAnswer = MockResponse().setBody("""{"js":{"id":"5","cmd":"","error":"nothing_to_play"}}""")
        val c = client(); c.login()
        val e = refusal { c.liveLink(placeholder) }
        assertEquals(0L, e.waitMs)
        assertEquals(0, c.linkWaitSeconds())
        linkAnswer = MockResponse().setBody("""{"js":{"cmd":"ffmpeg http://cdn.example/live/6.ts"}}""")
        assertEquals("http://cdn.example/live/6.ts", c.liveLink(placeholder.copy(id = "6")))
    }

    @Test fun placeholderLinkIsARefusalButARealAddressStillPlays() = runTest {
        linkAnswer = MockResponse().setBody("""{"js":{"cmd":"ffrt http://localhost/ch/5"}}""")
        val c = client(); c.login()
        refusal { c.liveLink(placeholder) }
        // A channel with a real address of its own falls back to it, as before.
        val real = placeholder.copy(id = "7", cmd = "ffmpeg http://stream.example/7.m3u8")
        assertEquals("http://stream.example/7.m3u8", c.liveLink(real))
    }

    @Test fun serverErrorIsHeldOff() = runTest {
        linkAnswer = MockResponse().setResponseCode(503)
        val c = client(); c.login()
        assertTrue(refusal { c.liveLink(placeholder) }.reason.contains("HTTP 503"))
        assertTrue(c.linkWaitSeconds() > 0)
    }

    @Test fun missingFilmFileIsPerItem() = runTest {
        linkAnswer = MockResponse().setResponseCode(404)
        val c = client(); c.login()
        val e = refusal { c.vodLink("eyJ0eXBlIjoibW92aWUifQ==") }
        assertEquals(0L, e.waitMs)
        assertTrue(e.reason, "file" in e.reason)
    }

    @Test fun expiredSessionDoesNotSweepEveryAddress() = runTest {
        val c = client(); c.login()
        val before = requests.count { it.requestUrl!!.queryParameter("action") == "handshake" }
        expireAll = true
        val e = refusal { c.liveLink(placeholder) }
        assertTrue(e.reason, "Authorization failed" in e.reason)
        // One fresh login at the address that worked, not a sweep of every possible one.
        assertEquals(before + 1, requests.count { it.requestUrl!!.queryParameter("action") == "handshake" })
    }
}
