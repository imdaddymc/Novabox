package com.novabox.tv.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NoticesTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun show(id: String, kind: VodKind = VodKind.SERIES) =
        VodItem(id, kind, "Show $id", "cmd", "", "", "", "", "", "", "", "", emptyList(), "1")

    @Test fun firstLookOnlyRecordsThenReportsEarliestNewEpisode() {
        val t = EpisodeTracker(ctx)
        val s1 = Season("s1", "Season 1", "c", listOf(1, 2, 3))
        assertNull(t.update("p", show("a"), listOf(s1)))
        assertNull(t.update("p", show("a"), listOf(s1)))
        val s2 = Season("s2", "Season 2", "c", listOf(1, 2))
        val n = t.update("p", show("a"), listOf(s1.copy(episodes = listOf(1, 2, 3, 4)), s2))!!
        assertEquals(3, n.count)
        assertEquals("s1", n.season.id); assertEquals(4, n.first)
        assertNull(t.update("p", show("a"), listOf(s1.copy(episodes = listOf(1, 2, 3, 4)), s2)))
        // Another profile starts its own record.
        assertNull(t.update("q", show("a"), listOf(s2)))
    }

    @Test fun finishingAWatchlistFilmTakesItOffAndOffersFavourite() {
        AppGraph.init(ctx)
        AppGraph.watchlist.switchProfile("fin"); AppGraph.favorites.switchProfile("fin"); AppGraph.watch.switchProfile("fin")
        Notices.clear()
        val film = show("f1", VodKind.MOVIE)
        AppGraph.watchlist.toggle(film)
        fun entry(pos: Long) = WatchEntry(WatchEntry.filmKey(film), film.name, "", "", "cmd", null, false, pos, 100_000, 0, false, film)
        AppGraph.watch.save(entry(50_000))
        assertTrue(AppGraph.watchlist.contains(film))
        AppGraph.watch.save(entry(95_000))
        assertFalse(AppGraph.watchlist.contains(film))
        assertEquals(listOf<Notice>(Notice.FilmFinished(film)), Notices.queue.value)
        // Only once.
        AppGraph.watch.save(entry(99_000))
        assertEquals(1, Notices.queue.value.size)
        // A film not on the watchlist gives no card.
        Notices.clear()
        val other = show("f2", VodKind.MOVIE)
        AppGraph.watch.save(WatchEntry(WatchEntry.filmKey(other), other.name, "", "", "cmd", null, false, 99_000, 100_000, 0, false, other))
        assertTrue(Notices.queue.value.isEmpty())
    }
}
