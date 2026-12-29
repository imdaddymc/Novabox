package com.novabox.tv.data

import com.novabox.tv.ui.episodeTextFor
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeInfoTest {
    private val show = VodItem("7", VodKind.SERIES, "EN - Breaking Bad (2008) [4K]", "cmd", "", "A teacher turns to crime.", "2008", "", "", "", "", "", emptyList(), "1")

    @Test fun cleansProviderNames() {
        assertEquals("Breaking Bad", EpisodeInfo.cleanName(show.name))
        assertEquals("The Office", EpisodeInfo.cleanName("EN | The Office (US) HD 2005"))
        assertEquals("Dark", EpisodeInfo.cleanName("Dark"))
        assertEquals("1923", EpisodeInfo.cleanName("1923"))
    }

    @Test fun picksSameNameAndYear() {
        val r = JSONArray("""[
            {"show":{"id":1,"name":"The Office","premiered":"2001-07-09"}},
            {"show":{"id":2,"name":"The Office","premiered":"2005-03-24"}},
            {"show":{"id":3,"name":"Office Space","premiered":"2005-01-01"}}]""")
        assertEquals(2, EpisodeInfo.pickShow(r, "The Office", "2005"))
        assertEquals(1, EpisodeInfo.pickShow(r, "The Office", ""))
        assertEquals(3, EpisodeInfo.pickShow(r, "Office Space", "2005"))
        assertNull(EpisodeInfo.pickShow(JSONArray(), "X", ""))
        // A fuzzy hit with another name is not used.
        assertNull(EpisodeInfo.pickShow(r, "The Offices of Doom", ""))
        assertEquals(2, EpisodeInfo.pickShow(JSONArray("""[{"show":{"id":2,"name":"Law & Order: SVU"}}]"""), "Law and Order SVU", ""))
    }

    @Test fun parsesEpisodesAndStripsHtml() {
        val m = EpisodeInfo.parseEpisodes(JSONArray("""[
            {"season":1,"number":1,"name":"Pilot","summary":"<p>Walt &amp; Jesse &quot;cook&quot;.</p>"},
            {"season":1,"number":2,"name":"Cat's in the Bag","summary":null},
            {"season":1,"number":null,"name":"Special"}]"""))
        assertEquals(EpisodeText("Pilot", "Walt & Jesse \"cook\"."), m["1:1"])
        assertEquals(EpisodeText("Cat's in the Bag", ""), m["1:2"])
        assertEquals(2, m.size)
    }

    @Test fun seasonNumbers() {
        fun s(n: String) = Season("x", n, "", listOf(1))
        assertEquals(2, EpisodeInfo.seasonNumber(s("Season 2"), 3))
        assertEquals(3, EpisodeInfo.seasonNumber(s("S03"), 3))
        assertEquals(4, EpisodeInfo.seasonNumber(s("Saison 4"), 5))
        assertEquals(1, EpisodeInfo.seasonNumber(s("Episodes"), 1))
        assertNull(EpisodeInfo.seasonNumber(s("Extras"), 2))
    }

    @Test fun portalEpisodeText() {
        val c = StalkerClient(Profile(portalUrl = "http://x/c/", mac = "00:1a:79:00:00:01"))
        assertEquals(EpisodeText("Pilot", "Walt starts cooking."), c.episodeText(JSONObject("""{"name":"Pilot","description":"Walt starts cooking."}"""), show))
        // The show's own blurb repeated on every episode and "Episode 3" names say nothing.
        assertNull(c.episodeText(JSONObject("""{"name":"Episode 3","description":"A teacher turns to crime."}"""), show))
        assertNull(c.episodeText(JSONObject("""{"name":"5","descr":"null"}"""), show))
        assertNull(c.episodeText(JSONObject("""{"name":"Breaking Bad S01E02"}"""), show))
        assertEquals(EpisodeText("", "Plot."), c.episodeText(JSONObject("""{"name":"E04","plot":"Plot."}"""), show))
    }

    @Test fun portalTextWinsAndGapsAreFilled() {
        val season = Season("s2", "Season 2", "", listOf(1, 2, 3), episodeText = mapOf(1 to EpisodeText("Own", "Own plot"), 2 to EpisodeText("Own two", "")))
        val online = mapOf("2:1" to EpisodeText("Web", "Web plot"), "2:2" to EpisodeText("Web two", "Web plot two"), "2:3" to EpisodeText("Web three", "Three"))
        assertEquals(EpisodeText("Own", "Own plot"), episodeTextFor(season, 1, 3, online))
        assertEquals(EpisodeText("Own two", "Web plot two"), episodeTextFor(season, 2, 3, online))
        assertEquals(EpisodeText("Web three", "Three"), episodeTextFor(season, 3, 3, online))
        assertNull(episodeTextFor(season, 4, 3, online))
    }

    @Test fun onlinePictures() {
        val m = EpisodeInfo.parseEpisodes(JSONArray("""[
            {"season":1,"number":1,"name":"Pilot","image":{"medium":"http://static.tvmaze.com/m/1.jpg","original":"https://static.tvmaze.com/o/1.jpg"}},
            {"season":1,"number":2,"name":"Two","image":null}]"""))
        assertEquals("https://static.tvmaze.com/m/1.jpg", m["1:1"]!!.image)
        assertEquals("", m["1:2"]!!.image)
        // Kept with the saved lookup.
        assertEquals(m, EpisodeInfo.parseCache(JSONObject(EpisodeInfo.toCache(m).toString())))
    }

    @Test fun portalPictures() {
        val c = StalkerClient(Profile(name = "t", portalUrl = "http://p.example/c/", mac = "00:1A:79:00:00:01"))
        val s = show.copy(poster = "http://p.example/show.jpg")
        assertEquals("http://p.example/e1.jpg", c.episodeText(JSONObject("""{"name":"Episode 1","screenshot_uri":"http://p.example/e1.jpg"}"""), s)!!.image)
        // The show's poster again, or no real address: not a picture of the episode.
        assertNull(c.episodeText(JSONObject("""{"name":"Episode 1","screenshot_uri":"http://p.example/show.jpg","pic":"null"}"""), s))
        assertNull(c.episodeText(JSONObject("""{"name":"Episode 1","pic":"123"}"""), s))
        // The season's cover sent on every episode is dropped; the text stays.
        val t = mutableMapOf(1 to EpisodeText("A", "", "x"), 2 to EpisodeText("", "", "x"), 3 to EpisodeText("", "", "y"))
        c.dropRepeatedPictures(t)
        assertEquals(mapOf(1 to EpisodeText("A", ""), 3 to EpisodeText("", "", "y")), t.toMap())
    }

    @Test fun pictureOrder() {
        val season = Season("s2", "Season 2", "", listOf(1, 2, 3), episodeText = mapOf(1 to EpisodeText("", "", "own")))
        val online = mapOf("2:1" to EpisodeText("", "", "web1"), "2:2" to EpisodeText("", "", "web2"))
        assertEquals(listOf("own", "web1"), com.novabox.tv.ui.episodePictures(season, 1, 3, online))
        assertEquals(listOf("web2"), com.novabox.tv.ui.episodePictures(season, 2, 3, online))
        assertEquals(emptyList<String>(), com.novabox.tv.ui.episodePictures(season, 3, 3, online))
    }
}
