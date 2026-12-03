package com.novabox.tv.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class SyncTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun item(id: String, kind: VodKind = VodKind.MOVIE) =
        VodItem(id, kind, "Title $id", "cmd$id", "", "", "", "", "", "", "", "", emptyList(), "1")
    private fun channel(id: String) = Channel(id, "Channel $id", id.toInt(), "ffrt http://x/$id", "", "1")

    @Before fun setUp() {
        listOf("sync", "favorites", "watchlist", "watch", "settings", "profiles").forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        AppGraph.resetForTests(); AppGraph.init(ctx)
    }

    @Test fun codesAndKeys() {
        assertEquals("K7QM2XRA", SyncFormat.normalizeCode("k7qm-2xra"))
        assertNull(SyncFormat.normalizeCode("K7QM2XR0"))
        assertEquals("K7QM-2XRA", SyncFormat.format("K7QM2XRA"))
        assertEquals(8, SyncFormat.newCode().length)
        val p = Profile(portalUrl = "HTTP://Z1.Example.net/stalker_portal/c/", mac = "001a79abcdef")
        assertEquals("z1.example.net|00:1A:79:AB:CD:EF", SyncFormat.profileKey(p))
        assertEquals("z1.example.net:8080|00:1A:79:AB:CD:EF", SyncFormat.profileKey(p.copy(portalUrl = "z1.example.net:8080/c")))
        assertEquals("z1.example.net|00:1A:79:AB:CD:EF", SyncFormat.profileKey(p.copy(portalUrl = "https://z1.example.net:443/c")))
    }

    @Test fun buildsTheSharedFormatAndKeepsTimesWhenNothingChanged() {
        val p = Profile(name = "Home", portalUrl = "http://portal.test/c/", mac = "00:1A:79:00:00:01")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.favorites.switchProfile(p.id); AppGraph.watchlist.switchProfile(p.id); AppGraph.watch.switchProfile(p.id)
        AppGraph.favorites.toggle(channel("7"))
        AppGraph.watchlist.toggle(item("5", VodKind.SERIES))
        AppGraph.watch.save(WatchEntry("e:5:s1:3", "Title 5", "Season 1 · Episode 3", "", "ep3", 3, false, 600_000, 2_400_000, 0, false, item("5", VodKind.SERIES)))

        val sync = AppGraph.sync
        val doc = sync.buildDoc()
        val k = "portal.test|00:1A:79:00:00:01"
        assertEquals("Home", doc.getJSONObject("profiles").getJSONObject(k).getJSONObject("data").getString("name"))
        val lists = doc.getJSONObject("lists").getJSONObject(k)
        assertEquals("7", lists.getJSONObject("favCh").getJSONArray("items").getJSONObject(0).getString("id"))
        assertTrue(lists.getJSONObject("favCh").getBoolean("join")) // first sync adds to the code's lists
        assertEquals("series", lists.getJSONObject("watchlist").getJSONArray("items").getJSONObject(0).getString("kind"))
        val e = doc.getJSONObject("progress").getJSONObject(k).getJSONObject("e:5:s1:3")
        assertEquals(600.0, e.getDouble("pos"), 0.01)
        assertEquals("s1", e.getJSONObject("season").getString("id"))
        assertEquals(3, e.getJSONObject("ep").getInt("n"))

        // Apply it back as if it came from the server: lists now have a snapshot, and their times stay put.
        sync.applyDoc(JSONObject(doc.toString()).apply { getJSONObject("lists").getJSONObject(k).getJSONObject("favCh").put("at", 123L) })
        val again = sync.buildDoc().getJSONObject("lists").getJSONObject(k).getJSONObject("favCh")
        assertEquals(123L, again.getLong("at"))
        assertTrue(!again.has("join"))
    }

    @Test fun appliesWhatTheWebAppSent() {
        val k = "portal.test|00:1A:79:00:00:02"
        val web = JSONObject("""{
          "profiles": {"$k": {"at": 5, "data": {"name": "From web", "portalUrl": "http://portal.test/c/", "mac": "00:1A:79:00:00:02"}}},
          "lists": {"$k": {
            "favCh": {"at": 5, "items": [{"id": "3", "name": "News", "number": 3, "cmd": "c3", "logo": "", "genreId": "1", "favAt": 1}]},
            "favVod": {"at": 5, "items": [{"id": "9", "kind": "movie", "name": "Film", "cmd": "f9"}]},
            "watchlist": {"at": 5, "items": [{"id": "4", "kind": "series", "name": "Show"}]}}},
          "progress": {"$k": {
            "m:9": {"at": 50, "pos": 61.5, "dur": 5400, "item": {"id": "9", "kind": "movie", "name": "Film", "cmd": "f9"}},
            "e:4:2:7": {"at": 60, "pos": 300, "dur": 1500, "item": {"id": "4", "kind": "series", "name": "Show"}, "season": {"id": "2", "name": "Season 2"}, "ep": {"n": 7}}}},
          "settings": {"tv": {"at": 9, "values": {"skipIntros": false, "buffer": 6}}}
        }""")
        var connected = false
        AppGraph.sync.onProfilesChanged = { connected = true }
        assertTrue(AppGraph.sync.applyDoc(web))
        val p = AppGraph.profiles.profiles.value.single()
        assertEquals("From web", p.name)
        assertEquals(p.id, AppGraph.profiles.activeId)
        AppGraph.favorites.switchProfile(p.id); AppGraph.watchlist.switchProfile(p.id); AppGraph.watch.switchProfile(p.id)
        assertEquals(listOf("3"), AppGraph.favorites.channels.value.map { it.id })
        assertEquals(VodKind.MOVIE, AppGraph.favorites.vod.value.single().kind)
        assertEquals(VodKind.SERIES, AppGraph.watchlist.items.value.single().kind)
        val film = AppGraph.watch.get("m:9")!!
        assertEquals(61_500L, film.positionMs); assertEquals("f9", film.cmd)
        val ep = AppGraph.watch.get("e:4:2:7")!!
        assertEquals(7, ep.episode); assertEquals("Season 2 · Episode 7", ep.subtitle); assertEquals("", ep.cmd)
        assertTrue(ep.inProgress)
        assertEquals(false, AppGraph.settings.skipIntros); assertEquals(6, AppGraph.settings.bufferSeconds)
    }

    @Test fun newerLocalProgressIsKept() {
        val p = Profile(portalUrl = "http://portal.test/c/", mac = "00:1A:79:00:00:03")
        AppGraph.profiles.upsert(p); AppGraph.watch.switchProfile(p.id)
        AppGraph.watch.save(WatchEntry("m:1", "Film", "", "", "c1", null, false, 900_000, 5_400_000, 0, false, item("1")))
        val k = SyncFormat.profileKey(p)
        AppGraph.sync.applyDoc(JSONObject().put("progress", JSONObject().put(k, JSONObject().put("m:1", JSONObject().put("at", 1).put("pos", 5).put("dur", 5400).put("item", SyncFormat.vodOut(item("1")))))))
        AppGraph.watch.reload()
        assertEquals(900_000L, AppGraph.watch.get("m:1")!!.positionMs)
    }

    /** Against a running Lodestar Web: SYNC_TEST_SERVER=http://localhost:8080 SYNC_TEST_CODE=<code made in the browser>. */
    @Test fun joinsACodeOnALiveServer() {
        val server = System.getenv("SYNC_TEST_SERVER"); val code = System.getenv("SYNC_TEST_CODE")
        assumeTrue(server != null && code != null)
        val p = Profile(name = "TV", portalUrl = "http://localhost:8099/c/", mac = "00:1A:79:AB:CD:EF")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.favorites.switchProfile(p.id); AppGraph.watchlist.switchProfile(p.id); AppGraph.watch.switchProfile(p.id)
        AppGraph.favorites.toggle(channel("12"))
        AppGraph.watchlist.toggle(item("777"))
        AppGraph.watch.save(WatchEntry("m:777", "Title 777", "", "", "cmd777", null, false, 1_200_000, 5_400_000, 0, false, item("777")))
        AppGraph.sync.setServer(server!!)
        val r = runBlocking { AppGraph.sync.start(code, mustExist = true) }
        ShadowLooper.idleMainLooper()
        assertTrue(r.exceptionOrNull()?.message ?: "", r.isSuccess)
        val ids = AppGraph.favorites.channels.value.map { it.id }
        println("TV favourites after join: $ids, watchlist: ${AppGraph.watchlist.items.value.map { it.name }}, progress: ${AppGraph.watch.entries.value.keys}")
        assertTrue("12" in ids)
        assertTrue(ids.size > 1) // the web's favourite came too
        assertNotNull(AppGraph.watch.get("m:777"))
    }
}
