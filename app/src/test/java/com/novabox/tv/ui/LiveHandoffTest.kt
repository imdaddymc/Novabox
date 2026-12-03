package com.novabox.tv.ui

import androidx.media3.exoplayer.ExoPlayer
import com.novabox.tv.data.Channel
import com.novabox.tv.data.PlayRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveHandoffTest {
    private class FakePlayer { var released = 0 }

    private fun player(f: FakePlayer): ExoPlayer = java.lang.reflect.Proxy.newProxyInstance(
        ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java),
    ) { proxy, m, args ->
        when (m.name) {
            "release" -> { f.released++; null }
            "equals" -> proxy === args?.get(0)
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "FakePlayer"
            else -> null
        }
    } as ExoPlayer

    private val bbc = Channel("1", "BBC One", 1, "cmd1", "", "g")
    private val itv = Channel("2", "ITV", 2, "cmd2", "", "g")

    @After fun reset() { LiveHandoff.stop(); LiveHandoff.accepting = false }

    @Test fun backOutsideLiveTabIsRefused() {
        val f = FakePlayer()
        assertFalse(LiveHandoff.offer(bbc, player(f)))
        assertNull(LiveHandoff.watching)
    }

    @Test fun keepsPlayingUntilAnotherChannelIsPicked() {
        LiveHandoff.accepting = true
        val f = FakePlayer(); val p = player(f)
        assertTrue(LiveHandoff.offer(bbc, p))
        assertEquals("1", LiveHandoff.watching?.first?.id)
        // Same channel: kept for the full player to take back.
        assertTrue(LiveHandoff.keepsPlayingFor(PlayRequest.Live(listOf(itv, bbc), 1)))
        assertSame(p, LiveHandoff.take("1"))
        assertNull(LiveHandoff.watching)
        assertEquals(0, f.released)
    }

    @Test fun anotherChannelOrLeavingStopsIt() {
        LiveHandoff.accepting = true
        val f = FakePlayer()
        LiveHandoff.offer(bbc, player(f))
        assertFalse(LiveHandoff.keepsPlayingFor(PlayRequest.Live(listOf(itv, bbc), 0)))
        assertFalse(LiveHandoff.keepsPlayingFor(PlayRequest.Vod("Film", "cmd", null)))
        assertNull(LiveHandoff.take("2"))
        assertEquals(1, f.released)
        assertNull(LiveHandoff.watching)
    }
}
