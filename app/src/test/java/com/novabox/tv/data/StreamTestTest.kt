package com.novabox.tv.data

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** The network check's live stream test: HLS channels are measured on their video, not their playlist. */
class StreamTestTest {
    private val server = MockWebServer()
    private val asked = mutableListOf<String>()
    private val replies = mutableMapOf<String, () -> MockResponse>()

    @Before fun up() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(asked) { asked += request.path!! }
                return replies[request.path]?.invoke() ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After fun down() = server.shutdown()

    private fun video(kb: Int) = MockResponse().setBody(Buffer().write(ByteArray(kb * 1024) { 0x47 }))
    private fun run(path: String, seconds: Double = 2.0) =
        StreamTest(OkHttpClient(), mapOf("User-Agent" to "x"), seconds).run(server.url(path).toString())

    private val media = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n" + (1..5).joinToString("") { "#EXTINF:4.0,\nseg$it.ts\n" }

    @Test fun hlsIsMeasuredOnItsVideo() {
        // No .m3u8 in the address, a redirect, a master playlist and relative addresses.
        replies["/play/ch"] = { MockResponse().setResponseCode(302).setHeader("Location", "/cdn/a/master") }
        replies["/cdn/a/master"] = { MockResponse().setBody("#EXTM3U\n#EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=9000000,BANDWIDTH=800000\nlow/i.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=4000000\nhigh/i.m3u8\n") }
        replies["/cdn/a/high/i.m3u8"] = { MockResponse().setBody(media) }
        (3..5).forEach { n -> replies["/cdn/a/high/seg$n.ts"] = { video(1024) } }
        val (state, text) = run("/play/ch")
        assertEquals(text, CheckState.OK, state)
        assertTrue(text, text.startsWith("Started in "))
        assertEquals(listOf("/play/ch", "/cdn/a/master", "/cdn/a/high/i.m3u8", "/cdn/a/high/seg3.ts", "/cdn/a/high/seg4.ts", "/cdn/a/high/seg5.ts"), asked)
    }

    @Test fun slowHlsStillWarns() {
        replies["/i.m3u8"] = { MockResponse().setBody(media) }
        // 4 MB for 4 s of video (8 Mbps) arriving at about 2 Mbps.
        (3..5).forEach { n -> replies["/seg$n.ts"] = { video(4096).throttleBody(25 * 1024, 100, TimeUnit.MILLISECONDS) } }
        val (state, text) = run("/i.m3u8")
        assertEquals(text, CheckState.WARN, state)
        assertTrue(text, text.contains("needs 8.4 Mbps"))
    }

    @Test fun refusedOrEmptyHlsFails() {
        replies["/i.m3u8"] = { MockResponse().setBody(media) }
        assertEquals(CheckState.FAIL to "The video was refused (HTTP 404)", run("/i.m3u8"))
        replies["/i.m3u8"] = { MockResponse().setBody("#EXTM3U\n") }
        assertEquals(CheckState.FAIL to "The channel's playlist has no video in it", run("/i.m3u8"))
    }

    @Test fun oneExpiredSegmentIsNotAProblem() {
        replies["/i.m3u8"] = { MockResponse().setBody(media) }
        (4..5).forEach { n -> replies["/seg$n.ts"] = { video(512) } }
        assertEquals(CheckState.OK, run("/i.m3u8").first)
    }

    @Test fun directStreamsWorkAsBefore() {
        replies["/ts"] = { video(4096).throttleBody(50 * 1024, 100, TimeUnit.MILLISECONDS) }
        assertEquals(CheckState.OK, run("/ts", 1.0).first)
        replies["/ts"] = { video(1024).throttleBody(1024, 100, TimeUnit.MILLISECONDS) }
        val slow = run("/ts", 1.0)
        assertEquals(slow.second, CheckState.WARN, slow.first)
        assertTrue(slow.second, slow.second.contains("receiving only 0.1 Mbps"))
        replies["/ts"] = { MockResponse().setBody("") }
        assertEquals(CheckState.FAIL, run("/ts").first)
        assertEquals(CheckState.FAIL to "Server refused (HTTP 404)", run("/gone"))
    }
}
