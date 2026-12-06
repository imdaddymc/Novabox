package com.novabox.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VariantsTest {
    private fun ch(id: String, name: String) = Channel(id, name, id.toIntOrNull() ?: 0, "cmd$id", "", "g")
    private fun film(id: String, name: String, year: String = "") =
        VodItem(id, VodKind.MOVIE, name, "film$id", "", "", year, "", "", "", "", "", emptyList(), "c")

    @Test fun ranksNames() {
        assertEquals(50, Variants.rank("CP24 4K"))
        assertEquals(50, Variants.rank("Sky Sports UHD"))
        assertEquals(40, Variants.rank("TSN 1 FHD"))
        assertEquals(40, Variants.rank("ESPN (1080p)"))
        assertEquals(30, Variants.rank("CTV TORONTO HD"))
        assertEquals(30, Variants.rank("MTV HD USA"))
        assertEquals(30, Variants.rank("BBC One ᴴᴰ"))
        assertEquals(20, Variants.rank("Smithsonian"))
        assertEquals(10, Variants.rank("Geo News SD"))
        // "HD" inside a word isn't a quality word.
        assertEquals(20, Variants.rank("Hdtv Shop"))
        assertEquals(20, Variants.rank("Shdtv"))
    }

    @Test fun baseNames() {
        assertEquals("cp24", Variants.baseName("CP24 4K"))
        assertEquals("cp24", Variants.baseName("CP24 (HD)"))
        assertEquals("mtv usa", Variants.baseName("MTV HD USA"))
        assertEquals("insidious out of the further", Variants.baseName("Insidious: Out of the Further - 4K"))
        assertEquals("sky sports 1", Variants.baseName("Sky Sports 1 FHD HEVC"))
        // +1 channels are an hour behind: a different channel, not a copy.
        assertTrue(Variants.baseName("CTV +1") != Variants.baseName("CTV HD"))
    }

    @Test fun picksBestChannelFirst() {
        val all = listOf(ch("1", "CP24"), ch("2", "CP24 HD"), ch("3", "CP24 4K"), ch("4", "CP24 SD"), ch("5", "CTV HD"))
        val got = Variants.forChannel(all[1], all)
        assertEquals(listOf("3", "2", "1", "4"), got.map { it.id })
    }

    @Test fun pickedChannelComesFirstAmongEquals() {
        val all = listOf(ch("1", "BOOMERANG"), ch("2", "Boomerang"), ch("3", "CNN"))
        assertEquals(listOf("2", "1"), Variants.forChannel(all[1], all).map { it.id })
    }

    @Test fun noCopiesMeansJustTheChannel() {
        val all = listOf(ch("1", "Smithsonian"), ch("2", "CNN HD"))
        assertEquals(listOf("1"), Variants.forChannel(all[0], all).map { it.id })
    }

    @Test fun limitLeavesOut4k() {
        val all = listOf(ch("1", "CP24 HD"), ch("3", "CP24 4K"), ch("2", "CP24 FHD"))
        assertEquals(listOf("2", "1"), Variants.forChannel(all[0], all, Variants.maxRankFor(1080, can4k = true)).map { it.id })
        assertEquals(listOf("2", "1"), Variants.forChannel(all[0], all, Variants.maxRankFor(null, can4k = false)).map { it.id })
        assertEquals(listOf("3", "2", "1"), Variants.forChannel(all[0], all, Variants.maxRankFor(null, can4k = true)).map { it.id })
    }

    @Test fun betterFilmsMatchNameAndYear() {
        val mine = film("1", "Insidious: Out of the Further", "2026")
        val found = listOf(
            film("2", "Insidious: Out of the Further - 4K", "2026"),
            film("3", "Insidious: The Red Door 4K", "2023"),
            film("4", "Insidious: Out of the Further (HD)", ""),
            film("5", "Insidious: Out of the Further 4K", "1999"),
            film("1", "Insidious: Out of the Further", "2026"),
        )
        assertEquals(listOf("2", "4"), Variants.betterFilms(mine, found).map { it.id })
        // Already the best copy: nothing better.
        assertEquals(emptyList<String>(), Variants.betterFilms(found[0], found + mine).map { it.id })
    }

    @Test fun searchKeys() {
        assertEquals("Insidious", Variants.searchKey("Insidious: Out of the Further - 4K"))
        assertEquals("Mitti De Baway", Variants.searchKey("Mitti De Baway 4K"))
        assertEquals("Street Fighter", Variants.searchKey("[4K] Street Fighter"))
    }
}
