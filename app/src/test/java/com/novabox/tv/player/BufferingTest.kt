package com.novabox.tv.player

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Films stay topped up (2.13.3), by running the player's own load control through a download that drops out. */
@RunWith(RobolectricTestRunner::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class BufferingTest {
    private fun params(bufferedMs: Long, rebuffering: Boolean = false) = LoadControl.Parameters(
        PlayerId.UNSET, Timeline.EMPTY, MediaPeriodId(Any()), 0L, bufferedMs * 1000, 1f, true, rebuffering, C.TIME_UNSET,
    )

    /**
     * Seconds stalled when a download 3x as fast as the film stops for [outage] s, starting at [at] s.
     * One step is a second; [control] decides when to download and when to play.
     */
    private fun stalled(control: LoadControl, at: Int, outage: Int): Int {
        control.onPrepared(PlayerId.UNSET)
        var ready = 0L
        var playing = false
        var started = false
        var stall = 0
        for (t in 0 until at + outage + 60) {
            val up = t !in at until at + outage
            if (control.shouldContinueLoading(params(ready)) && up) ready += 3000
            if (!playing && control.shouldStartPlayback(params(ready, rebuffering = started))) { playing = true; started = true }
            if (playing && ready < 1000) playing = false
            if (playing) ready -= 1000 else if (started) stall++
        }
        return stall
    }

    private fun worst(make: () -> LoadControl, outage: Int) = (40..160).maxOf { stalled(make(), it, outage) }

    @Test fun `a 40 second dropout at any moment doesn't stop a film, as it did before`() {
        // live() still holds the settings films had before.
        assertTrue(worst({ Buffering.live(3) }, 40) > 20)
        assertEquals(0, worst({ Buffering.film(3) }, 40))
    }

    @Test fun `after a stall a film waits for more than at the start`() {
        val c = Buffering.film(3).apply { onPrepared(PlayerId.UNSET) }
        assertTrue(c.shouldStartPlayback(params(3_000)))
        assertTrue(!c.shouldStartPlayback(params(5_000, rebuffering = true)))
        assertTrue(c.shouldStartPlayback(params(6_000, rebuffering = true)))
    }

    @Test fun `every buffer setting is accepted and memory stays bounded`() {
        for (s in 0..30) { Buffering.film(s); Buffering.live(minOf(s, 12)) }
        val mb = 1024L * 1024
        assertEquals((96 * mb).toInt(), Buffering.filmBytes(192 * mb))
        assertEquals((144 * mb).toInt(), Buffering.filmBytes(512 * mb))
    }
}
