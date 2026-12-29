package com.novabox.tv.data

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CategoryLayoutTest {
    private val all = listOf("a", "b", "c", "d").map { Genre(it, it.uppercase()) }
    private fun ids(l: List<Genre>) = l.joinToString("") { it.id }

    @Test fun ordersHidesAndPutsNewOnesLast() {
        val l = CategoryLayout(listOf("c", "gone", "a"), setOf("a"))
        assertEquals("cabd", ids(l.sort(all)))
        assertEquals("cbd", ids(l.visible(all)))
        assertSame(all, CategoryLayout().visible(all))
        val ch = listOf("a", "b").map { Channel(it, it, 1, "", "", it) }
        assertEquals(listOf("b"), l.channels(ch).map { it.id })
        assertEquals("Never an empty guide", ch, CategoryLayout(hidden = setOf("a", "b")).channels(ch))
    }

    @Test fun keptPerPortalAndCarriedBySync() {
        val ctx: android.content.Context = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("settings", 0).edit().clear().commit()
        var p = Profile(name = "x", portalUrl = "http://one.example/c/", mac = "00:1A:79:00:00:01")
        val s = CategoryStore(ctx) { p }
        s.set(CategorySection.LIVE, CategoryLayout(listOf("b", "a"), setOf("c")))
        assertTrue(s.get(CategorySection.MOVIES).isDefault)
        // Another TV: a different profile id, the same account.
        p = p.copy(id = "other")
        assertEquals(CategoryLayout(listOf("b", "a"), setOf("c")), CategoryStore(ctx) { p }.get(CategorySection.LIVE))
        val mine = p; p = p.copy(portalUrl = "http://two.example/c/")
        assertTrue(s.get(CategorySection.LIVE).isDefault)
        // A sync writing the setting shows at once; broken text is ignored.
        p = mine
        assertTrue(CategoryStore.KEY in SyncFormat.SETTINGS)
        ctx.getSharedPreferences("settings", 0).edit().putString(CategoryStore.KEY, "{oops").commit()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(s.get(CategorySection.LIVE).isDefault)
        assertFalse("openSubsPassword" in SyncFormat.SETTINGS)
    }
}
