package com.novabox.tv.ui

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.HomeRow
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.PlaybackHolder
import com.novabox.tv.data.Profile
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import com.novabox.tv.data.WatchEntry
import com.novabox.tv.player.PlayerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Stands in for the TV's own list of home-screen cards. */
class FakeTvProvider : ContentProvider() {
    val rows = sortedMapOf<Long, ContentValues>()
    private var next = 1L
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor =
        MatrixCursor(p!!).apply { rows.forEach { (id, v) -> addRow(p.map { c -> if (c == "_id") id else v.get(c) ?: if (c == "browsable") 1 else null }) } }
    override fun insert(u: Uri, v: ContentValues?): Uri { val id = next++; rows[id] = ContentValues(v); return ContentUris.withAppendedId(u, id) }
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int { rows[ContentUris.parseId(u)]!!.putAll(v); return 1 }
    override fun delete(u: Uri, s: String?, a: Array<String>?): Int { rows.remove(ContentUris.parseId(u)); return 1 }
    override fun getType(u: Uri): String? = null
}

/** 2.7: from what was watched, to the card on the home screen, to the player. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class HomePickTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createEmptyComposeRule()
    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val item = VodItem("5", VodKind.MOVIE, "Glass City", "cmd5", "https://p/5.jpg", "Plot", "2024", "", "", "", "", "", emptyList(), "1")
    private val film = WatchEntry("m:5", "Glass City", "", "", "cmd5", null, false, 600_000, 6_000_000, 1000, false, item)
    private val p1 = Profile(id = "one", name = "One", portalUrl = "http://127.0.0.1:1/c/")
    private val p2 = Profile(id = "two", name = "Two", portalUrl = "http://127.0.0.1:1/c/")

    @Before fun setUp() {
        AppGraph.resetForTests(); AppGraph.init(ctx)
        PlaybackHolder.request = null
        for (p in listOf(p1, p2)) {
            AppGraph.profiles.upsert(p)
            // Saved lists, so the app opens on its home screen without a portal.
            com.novabox.tv.data.ListCache.save(p.id, com.novabox.tv.data.ListCache.Lists(
                listOf(com.novabox.tv.data.Genre("1", "News")), listOf(com.novabox.tv.data.Channel("1", "Demo", 1, "c", "", "1")), owner = com.novabox.tv.data.ListCache.ownerOf(p)))
        }
        AppGraph.profiles.activeId = "one"
        AppGraph.watch.switchProfile("one"); AppGraph.watch.save(film)
    }

    private fun pickIntent(profile: String, key: String) = Intent(ctx, MainActivity::class.java).putExtra(HomeRow.EXTRA_PROFILE, profile).putExtra(HomeRow.EXTRA_KEY, key)
    private fun settle(ms: Long = 4_000) {
        rule.mainClock.autoAdvance = false
        repeat((ms / 100).toInt()) { rule.mainClock.advanceTimeBy(100); shadowOf(android.os.Looper.getMainLooper()).idleFor(100, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }
    private fun played() = PlaybackHolder.request as? PlayRequest.Vod

    @Test fun rowIsWrittenAndClearedWhenTurnedOff() {
        val tv = Robolectric.setupContentProvider(FakeTvProvider::class.java, "android.media.tv")
        val cards = HomeRow.cards(AppGraph.watch.entries.value.values, "one")
        HomeRow.write(ctx, cards); HomeRow.write(ctx, cards)
        assertEquals(1, tv.rows.size)
        val uri = tv.rows.values.first().getAsString("intent_uri")
        assertEquals("one", Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).data!!.getQueryParameter("profile"))
        HomeRow.write(ctx, emptyList())
        assertTrue(tv.rows.isEmpty())
    }

    @Test fun coldStartPlaysThePick() {
        // What was playing last must not win over the pick.
        com.novabox.tv.data.LastWatched.saveVod(ctx, "one", PlayRequest.Vod("Other", "other", null, key = "m:99"))
        val a = Robolectric.buildActivity(MainActivity::class.java, pickIntent("one", "m:5")).setup()
        settle()
        assertEquals("m:5", played()?.key)
        assertEquals(PlayerActivity::class.java.name, shadowOf(a.get()).nextStartedActivity.component!!.className)
        assertNull(shadowOf(a.get()).nextStartedActivity)
        a.pause().stop().destroy()
    }

    @Test fun pickWhileOpenPlaysTooAndTwice() {
        val a = Robolectric.buildActivity(MainActivity::class.java, Intent(ctx, MainActivity::class.java)).setup()
        settle(); assertNull(played())
        for (i in 1..2) {
            PlaybackHolder.request = null
            a.newIntent(pickIntent("one", "m:5"))
            // Compose's own watcher for such writes stays tied to the first test's main thread in a test run.
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            repeat(10) { if (played() == null) settle(500) }
            assertEquals("pick $i", "m:5", played()?.key)
        }
        a.pause().stop().destroy()
    }

    @Test fun pickFromAnotherProfileSwitchesToIt() {
        AppGraph.watch.switchProfile("two"); AppGraph.watch.save(film.copy(title = "On two"))
        val a = Robolectric.buildActivity(MainActivity::class.java, pickIntent("two", "m:5")).setup()
        settle()
        assertEquals("two", AppGraph.profiles.activeId)
        assertEquals("On two", played()?.title)
        a.pause().stop().destroy()
    }

    @Test fun unknownTitleOpensLodestarOnly() {
        val a = Robolectric.buildActivity(MainActivity::class.java, pickIntent("one", "m:404")).setup()
        settle()
        assertNull(played())
        a.pause().stop().destroy()
    }
}
