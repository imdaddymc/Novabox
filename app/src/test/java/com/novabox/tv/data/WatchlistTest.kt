package com.novabox.tv.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WatchlistTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun item(id: String, kind: VodKind = VodKind.MOVIE) =
        VodItem(id, kind, "Title $id", "cmd", "", "", "", "", "", "", "", "", emptyList(), "1")

    @Test fun addsNewestFirstAndToggles() {
        val s = WatchlistStore(ctx); s.switchProfile("p1")
        assertTrue(s.toggle(item("1")))
        assertTrue(s.toggle(item("2", VodKind.SERIES)))
        assertEquals(listOf("2", "1"), s.items.value.map { it.id })
        // Same id, other kind is a different title.
        assertFalse(s.contains(item("2")))
        assertFalse(s.toggle(item("1")))
        assertEquals(listOf("2"), s.items.value.map { it.id })
    }

    @Test fun keptPerProfileAndAcrossRestarts() {
        WatchlistStore(ctx).apply { switchProfile("a"); toggle(item("9")) }
        val again = WatchlistStore(ctx)
        again.switchProfile("a"); assertEquals(listOf("9"), again.items.value.map { it.id })
        again.switchProfile("b"); assertTrue(again.items.value.isEmpty())
    }

    @Test fun oldFilmFavouritesMoveToWatchlistOnce() {
        val old = ctx.getSharedPreferences("favorites", Context.MODE_PRIVATE)
        old.edit().putString("vod_m", JSONArray(listOf(item("1").toJson(), item("5", VodKind.SERIES).toJson())).toString()).commit()
        val s = WatchlistStore(ctx); s.switchProfile("m")
        assertEquals(listOf("5", "1"), s.items.value.map { it.id })
        s.toggle(item("5", VodKind.SERIES))
        // Taking one off must stick: the old favourites aren't copied in again.
        val again = WatchlistStore(ctx); again.switchProfile("m")
        assertEquals(listOf("1"), again.items.value.map { it.id })
    }

    @Test fun favouritesAndWatchlistAreIndependent() {
        val w = WatchlistStore(ctx); w.switchProfile("ind")
        val f = FavoritesStore(ctx); f.switchProfile("ind")
        val film = item("7")
        assertTrue(w.toggle(film))
        assertFalse(f.isFavorite(film))
        assertTrue(f.toggle(film))
        assertTrue(w.contains(film) && f.isFavorite(film))
        w.toggle(film)
        assertTrue(f.isFavorite(film))
        val again = FavoritesStore(ctx); again.switchProfile("ind")
        assertTrue(again.isFavorite(film))
    }
}
