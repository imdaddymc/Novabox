package com.novabox.tv.data

import android.app.Application
import android.content.Intent
import android.media.tv.TvContract
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.ui.MainActivity
import com.novabox.tv.ui.ResumeActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** 2.7: Continue watching on the TV's home screen. */
@RunWith(RobolectricTestRunner::class)
class HomeRowTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private fun item(id: String, kind: VodKind) = VodItem(id, kind, "Title $id", "", "https://p/$id.jpg", "Plot", "2024", "", "", "", "", "", emptyList(), "1")
    private fun film(id: String, at: Long, pos: Long = 600_000, watched: Boolean = false) =
        WatchEntry("m:$id", "Title $id", "", "https://p/$id.jpg", "cmd$id", null, false, pos, 6_000_000, at, watched, item(id, VodKind.MOVIE))
    private fun episode(id: String, s: Int, ep: Int, at: Long) =
        WatchEntry("e:$id:$id:$s:$ep", "Title $id", "Season $s · Episode $ep", "", "c", ep, false, 600_000, 2_400_000, at, false, item(id, VodKind.SERIES))
    private fun row(rowId: Long, c: HomeRow.Card, at: Long = c.entry.updatedAt, visible: Boolean = true) = HomeRow.Row(rowId, c.id, at, visible)

    @Test fun listsUnfinishedNewestFirstOnePerShow() {
        val rd = film("9", 99).copy(key = "d:x", direct = true, item = null)
        val cards = HomeRow.cards(listOf(film("1", 10), film("2", 30, watched = true), film("3", 20, pos = 5_000), episode("7", 1, 4, 40), episode("7", 1, 5, 50), rd), "p")
        assertEquals(listOf("p|e:7:7:1:5", "p|m:1"), cards.map { it.id })
        assertTrue(HomeRow.cards(listOf(film("1", 10)), "").isEmpty())
        assertEquals(HomeRow.MAX, HomeRow.cards((1..30).map { film("$it", it.toLong()) }, "p").size)
    }

    @Test fun touchesOnlyWhatChanged() {
        val c = HomeRow.cards(listOf(film("1", 10), film("2", 20), film("3", 30)), "p") // 3, 2, 1
        val p = HomeRow.plan(listOf(row(1, c[2]), row(2, c[1], at = 15), HomeRow.Row(5, "p|m:gone", 1, true), row(6, c[2])), c)
        assertEquals(listOf(5L, 6L), p.delete)
        assertEquals(listOf(2L), p.update.map { it.first })
        assertEquals(listOf("p|m:3"), p.insert.map { it.id })
    }

    @Test fun removedOnTheHomeScreenStaysAwayUntilWatchedAgain() {
        val c = HomeRow.cards(listOf(film("1", 10)), "p")
        assertEquals(HomeRow.Plan(emptyList(), emptyList(), emptyList()), HomeRow.plan(listOf(row(1, c[0], visible = false)), c))
        val again = HomeRow.cards(listOf(film("1", 20)), "p")
        val p = HomeRow.plan(listOf(row(1, c[0], visible = false)), again)
        assertEquals(listOf(1L), p.delete); assertEquals(1, p.insert.size)
    }

    @Test fun cardCarriesWhatTheLauncherNeeds() {
        val v = HomeRow.values(ctx, HomeRow.cards(listOf(episode("7", 2, 5, 50)), "p")[0])
        assertEquals(TvContract.WatchNextPrograms.TYPE_TV_EPISODE, v.getAsInteger(TvContract.WatchNextPrograms.COLUMN_TYPE))
        assertEquals("2", v.getAsString(TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER))
        assertEquals("5", v.getAsString(TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER))
        assertEquals("https://p/7.jpg", v.getAsString(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI))
        assertEquals(600_000, v.getAsInteger(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS))
    }

    /** From the card's address, as the launcher gets it, to the title handed to MainActivity. */
    @Test fun pickedCardReachesMainActivity() {
        val id = "p-1|e:9:9:1:3 &?"
        val uri = HomeRow.intent(ctx, id).toUri(Intent.URI_INTENT_SCHEME)
        val a = Robolectric.buildActivity(ResumeActivity::class.java, Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)).create().get()
        val next = shadowOf(a).nextStartedActivity
        assertEquals(MainActivity::class.java.name, next.component!!.className)
        assertEquals(HomeRow.Pick("p-1", "e:9:9:1:3 &?"), HomeRow.pick(next))
        assertTrue(next.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
        assertTrue(a.isFinishing)
        assertNull(HomeRow.pick(Intent()))
    }
}
