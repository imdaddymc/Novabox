package com.novabox.tv.player

import android.graphics.Bitmap
import androidx.media3.common.Player
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy

// 2.12: the picture above the timeline comes from the player itself, which must always end up where the viewer chose.
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ScrubPreviewTest {
    private var at = 600_000L
    private var on = true
    private var state = Player.STATE_READY
    private val seeks = mutableListOf<Long>()
    private var copies = true

    private val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, m, _ ->
        when (m.name) {
            "getCurrentPosition" -> at
            "getDuration" -> 3_600_000L
            "getPlayWhenReady" -> on
            "getPlaybackState" -> state
            "play" -> { on = true; null }
            "pause" -> { on = false; null }
            else -> error(m.name)
        }
    } as Player

    private fun TestScope.scrub() = ScrubPreview(player, backgroundScope, { seeks += it; at = it }) { w ->
        if (copies) Bitmap.createBitmap(w, w * 9 / 16, Bitmap.Config.ARGB_8888) else null
    }

    private fun TestScope.wait(ms: Long) { advanceTimeBy(ms); testScheduler.runCurrent() }

    @Test fun showsThePictureOfTheSpotAndStartsThereWithoutAnotherJump() = runTest {
        val s = scrub()
        s.moveTo(610_000); wait(50)
        s.moveTo(620_000); wait(300)
        assertEquals("one jump, once the viewer stops", listOf(620_000L), seeks)
        assertFalse(on)
        assertNotNull(s.frozen)
        assertEquals(600_000L, s.from)
        assertEquals(-1L, s.pictureAt)
        s.onRenderedFirstFrame(); wait(150)
        assertEquals(620_000L, s.pictureAt)
        s.commit(620_000)
        assertEquals(listOf(620_000L), seeks)
        assertTrue(on); assertNull(s.frozen); assertNull(s.from)
    }

    @Test fun backReturnsToWherePlaybackWas() = runTest {
        val s = scrub()
        s.moveTo(900_000); wait(300); s.onRenderedFirstFrame(); wait(500)
        s.cancel(); wait(10)
        assertEquals(listOf(900_000L, 600_000L), seeks)
        assertTrue(on)
        assertNotNull("the still stays until the old spot is back", s.frozen)
        s.onRenderedFirstFrame(); wait(100)
        assertNull(s.frozen)
    }

    @Test fun okBeforeThePictureOfTheLastStepGoesToTheLastStep() = runTest {
        val s = scrub()
        s.moveTo(610_000); wait(300); s.onRenderedFirstFrame(); wait(500)
        s.moveTo(700_000); wait(20)
        s.commit(700_000); wait(10)
        assertEquals(listOf(610_000L, 700_000L), seeks)
        assertTrue(on)
    }

    @Test fun aPausedFilmStaysPaused() = runTest {
        on = false
        val s = scrub()
        s.moveTo(610_000); wait(300); s.onRenderedFirstFrame(); wait(500)
        s.commit(610_000)
        assertFalse(on)
    }

    @Test fun lookingAtTheVeryEndDoesNotEndTheFilm() = runTest {
        val s = scrub()
        s.moveTo(3_600_000); wait(300)
        assertEquals(listOf(3_598_000L), seeks)
        s.commit(3_600_000); wait(10)
        assertEquals(3_600_000L, seeks.last())
    }

    @Test fun leavingTheScreenKeepsTheOldSpotAndDoesNotPlay() = runTest {
        val s = scrub()
        s.moveTo(900_000); wait(300)
        s.stop()
        assertEquals(600_000L, at)
        assertFalse(on); assertNull(s.frozen); assertNull(s.from)
    }

    @Test fun aTvThatCannotCopyThePictureJustScrubs() = runTest {
        copies = false
        val s = scrub()
        s.moveTo(900_000); wait(300)
        assertTrue(s.unavailable); assertTrue(on)
        assertEquals(emptyList<Long>(), seeks)
        s.commit(900_000)
        assertEquals(listOf(900_000L), seeks)
    }
}
