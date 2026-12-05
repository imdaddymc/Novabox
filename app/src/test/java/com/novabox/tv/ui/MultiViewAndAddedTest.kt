package com.novabox.tv.ui

import androidx.compose.ui.input.key.Key
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import com.novabox.tv.player.audioAfterRemove
import com.novabox.tv.player.multiGrid
import com.novabox.tv.player.multiMove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MultiViewAndAddedTest {
    @Test fun gridAndArrows() {
        assertEquals(2 to 1, multiGrid(2))
        assertEquals(2 to 2, multiGrid(3))
        assertEquals(2 to 2, multiGrid(4))
        // Two side by side.
        assertEquals(1, multiMove(0, Key.DirectionRight, 2))
        assertNull(multiMove(1, Key.DirectionRight, 2))
        assertNull(multiMove(0, Key.DirectionDown, 2))
        // 2 × 2.
        assertEquals(2, multiMove(0, Key.DirectionDown, 4))
        assertEquals(3, multiMove(2, Key.DirectionRight, 4))
        assertEquals(1, multiMove(3, Key.DirectionUp, 4))
        assertNull(multiMove(2, Key.DirectionLeft, 4))
        // Three spots: ▼ from the top right goes to the one below on the left.
        assertEquals(2, multiMove(1, Key.DirectionDown, 3))
        assertNull(multiMove(2, Key.DirectionRight, 3))
    }

    @Test fun soundMovesSensiblyWhenAPictureIsRemoved() {
        assertEquals(1, audioAfterRemove(2, 0))
        assertEquals(0, audioAfterRemove(2, 2))
        assertEquals(1, audioAfterRemove(1, 3))
    }

    private fun item(id: String, added: String = "") =
        VodItem(id, VodKind.MOVIE, "Film $id", "", "", "", "", "", "", "", "", "", emptyList(), "1", added = added)

    @Test fun recentlyAddedMergesNewestFirst() {
        val a = listOf(item("1", "2026-12-04 10:00:00"), item("2", "2026-11-01 10:00:00"))
        val b = listOf(item("3", "2026-12-05 09:00:00"), item("1", "2026-12-04 10:00:00"))
        assertEquals(listOf("3", "1", "2"), newestFirst(listOf(a, b), 10).map { it.id })
        // Without dates: one from each list in turn.
        assertEquals(listOf("a", "c", "b"), newestFirst(listOf(listOf(item("a"), item("b")), listOf(item("c"))), 10).map { it.id })
        assertEquals(2, newestFirst(listOf(a, b), 2).size)
    }

    @Test fun addedLabels() {
        val now = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).parse("2026-12-05 12:00")!!.time
        assertEquals("Added today", addedLabel("2026-12-05 08:00:00", now))
        assertEquals("Added yesterday", addedLabel("2026-12-04 23:00:00", now))
        assertNull(addedLabel("", now))
    }
}
