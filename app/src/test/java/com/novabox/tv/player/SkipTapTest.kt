package com.novabox.tv.player

import androidx.media3.common.C
import com.novabox.tv.data.SkipPrints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The sound must be written down at the time it has in the video, whatever restarts it. */
class SkipTapTest {
    private val rate = 16000
    private fun SkipTap.hear(seconds: Int) {
        val r = java.util.Random(seconds.toLong())
        repeat(seconds * 10) {
            val b = ByteBuffer.allocateDirect(rate / 10 * 2).order(ByteOrder.LITTLE_ENDIAN)
            repeat(rate / 10) { b.putShort((r.nextGaussian() * 4000).toInt().toShort()) }
            b.flip(); handleBuffer(b)
        }
    }
    private fun SkipTap.restart() = flush(rate, 1, C.ENCODING_PCM_16BIT)
    private fun SkipTap.heardAt(s: Int) = intro[SkipPrints.frameOf(s * 1000L)] != SkipPrints.UNHEARD

    @Test fun jumpsAndRestartsKeepTheRightTime() {
        val t = SkipTap().apply { begin(true) }
        t.restart(); t.hear(10)
        // The sound's format changes midway: it goes on from 10 s, not from 0.
        t.restart(); t.hear(5)
        assertTrue(t.heardAt(5)); assertTrue(t.heardAt(13)); assertTrue(!t.heardAt(16))
        t.jumpTo(100_000); t.restart(); t.restart(); t.hear(5)
        assertTrue(!t.heardAt(98)); assertTrue(t.heardAt(102)); assertTrue(!t.heardAt(106))
    }

    @Test fun anOpeningAfterALongFirstSceneIsHeard() {
        val t = SkipTap().apply { begin(true) }
        t.jumpTo(400_000); t.restart(); t.hear(5)
        assertTrue(t.heardAt(402))
    }

    @Test fun theSecondHalfOfAShortEpisodeIsNotItsIntro() {
        val t = SkipTap().apply { begin(true) }
        t.restart(); t.hear(100)
        t.jumpTo(420_000); t.restart(); t.hear(5)
        t.durationMs = 600_000
        val c = t.heard("e", false, false).intro!!
        assertTrue(c[SkipPrints.frameOf(50_000)] != SkipPrints.UNHEARD)
        assertEquals(SkipPrints.UNHEARD, c[SkipPrints.frameOf(422_000)])
    }
}
