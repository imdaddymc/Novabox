package com.novabox.tv.ui

import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.LastWatched
import com.novabox.tv.data.PlayRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// 2.0.2: starting the app again reopens what was playing when it closed.
@RunWith(RobolectricTestRunner::class)
class ResumeAtStartTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val chans = listOf(Channel("1", "CBC", 101, "c1", "", "g"), Channel("2", "CTV", 102, "c2", "", "g"), Channel("3", "TSN", 103, "c3", "", "g"))

    @Test fun liveChannelComesBackInItsList() {
        AppGraph.init(ctx)
        LastWatched.saveLive(ctx, "p1", chans[1], direct = false)
        val req = AppViewModel().resumeRequest(LastWatched.load(ctx)!!, "p1", chans) as PlayRequest.Live
        assertEquals(1, req.index); assertEquals(3, req.channels.size)
    }

    @Test fun filmComesBackWithItsKey() {
        AppGraph.init(ctx)
        LastWatched.saveVod(ctx, "p1", PlayRequest.Vod("Northern Lights", "cmd", null, key = "m:9"))
        val req = AppViewModel().resumeRequest(LastWatched.load(ctx)!!, "p1", chans) as PlayRequest.Vod
        assertEquals("m:9", req.key); assertNull(req.startAtMs)
    }

    @Test fun otherProfileOrClearedGivesNothing() {
        AppGraph.init(ctx)
        LastWatched.saveLive(ctx, "p1", chans[0], direct = false)
        assertNull(AppViewModel().resumeRequest(LastWatched.load(ctx)!!, "p2", chans))
        LastWatched.clear(ctx)
        assertNull(LastWatched.load(ctx))
    }

    @Test fun freeTvChannelStaysDirect() {
        AppGraph.init(ctx)
        LastWatched.saveLive(ctx, null, Channel("ft", "Free", 1, "http://x/s.m3u8", "", "g"), direct = true)
        val req = AppViewModel().resumeRequest(LastWatched.load(ctx)!!, "p1", chans) as PlayRequest.Live
        assertTrue(req.direct)
    }
}
