package com.novabox.tv.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemindersTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val ch = Channel("7", "Sports One", 7, "ffmpeg http://x", "", "1")

    @Test fun remindersSurviveARestartAndFireOnce() {
        val now = 1_000_000_000L
        val store = ReminderStore(ctx)
        assertTrue(store.toggle(Reminder("p", ch, "The Match", now + 60_000, now + 3_600_000)))
        store.add(Reminder("p", ch, "Later", now + 7_200_000, now + 9_000_000))
        store.add(Reminder("q", ch, "Other profile", now + 60_000, now + 3_600_000))
        // A new store reads what was saved, as after the app is closed and opened again.
        val again = ReminderStore(ctx)
        assertEquals(3, again.all.value.size)
        assertTrue(again.has("p", "7", now + 60_000))
        // Not yet.
        assertTrue(again.takeDue("p", now).isEmpty())
        // Started: it pops once, for this profile only.
        val due = again.takeDue("p", now + 61_000)
        assertEquals(listOf("The Match"), due.map { it.title })
        assertTrue(again.takeDue("p", now + 62_000).isEmpty())
        assertEquals(2, ReminderStore(ctx).all.value.size)
        // One whose programme is already over is dropped without a popup.
        assertTrue(again.takeDue("p", now + 9_500_000).isEmpty())
        assertFalse(again.has("p", "7", now + 7_200_000))
    }

    @Test fun toggleCancels() {
        val store = ReminderStore(ctx)
        val r = Reminder("t", ch, "News", 5_000, 6_000)
        assertTrue(store.toggle(r))
        assertFalse(store.toggle(r))
        assertFalse(store.has("t", "7", 5_000))
    }
}
