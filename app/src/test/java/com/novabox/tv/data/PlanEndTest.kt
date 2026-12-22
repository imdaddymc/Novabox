package com.novabox.tv.data

import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.text.SimpleDateFormat
import java.util.Locale

/** 2.7: the plan's end date is read from whatever the portal sends, and warned about a week ahead. */
@RunWith(RobolectricTestRunner::class)
class PlanEndTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private fun t(s: String) = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse(s)!!.time
    private fun day(ms: Long?) = ms?.let { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(it) }

    @Before fun setUp() { AppGraph.init(ctx); Notices.clear() }

    @Test fun readsTheUsualWaysPortalsWriteIt() {
        for (s in listOf("2027-01-05", "2027-01-05 23:59:59", "05.01.2027", "January 5, 2027, 12:00 am", "Jan 5, 2027", "5 January 2027"))
            assertEquals(s, "2027-01-05", day(PlanEnd.parse(s)))
        assertEquals("2027-01-25", day(PlanEnd.parse("25/01/2027")))
        assertEquals("2027-01-25", day(PlanEnd.parse("01/25/2027")))
        assertEquals("2027-01-05", day(PlanEnd.parse((t("2027-01-05 12:00") / 1000).toString())))
    }

    @Test fun doesNotGuess() {
        for (s in listOf("", "null", "0", "0000-00-00 00:00:00", "03/04/2027", "Premium", "Unlimited", "2099-12-31", "2027-13-40"))
            assertNull(s, PlanEnd.parse(s))
    }

    @Test fun phoneFieldOnlyWhenItIsADate() {
        assertEquals("2027-01-05", day(PlanEnd.find(JSONObject("""{"phone":"January 5, 2027, 12:00 am"}"""))))
        assertNull(PlanEnd.find(JSONObject("""{"phone":"1799150400"}""")))
        assertNull(PlanEnd.find(JSONObject("""{"phone":"416-555-0199","fio":"x"}""")))
        assertEquals("2027-02-01", day(PlanEnd.find(JSONObject("""{"phone":"January 5, 2027","end_date":"2027-02-01"}"""))))
    }

    @Test fun countsCalendarDays() {
        assertEquals(1, PlanEnd.daysLeft(t("2027-01-05 00:00"), t("2027-01-04 23:59")))
        assertEquals(0, PlanEnd.daysLeft(t("2027-01-05 00:00"), t("2027-01-05 20:00")))
        assertEquals(7, PlanEnd.daysLeft(t("2027-03-17 00:00"), t("2027-03-10 12:00"))) // over a clock change
    }

    @Test fun warnsOncePerStep() {
        val end = t("2027-01-10 00:00")
        fun cards(now: String): Boolean {
            Notices.clear(); PlanEnd.check(ctx, "warn", end, t(now))
            val n = Notices.queue.value.firstOrNull() as Notice.PlanEnding? ?: return false
            PlanEnd.shown(ctx, n, t(now)); return true
        }
        assertEquals(false, cards("2027-01-02 12:00"))  // 8 days: too early
        assertTrue(cards("2027-01-03 12:00"))           // 7
        assertEquals(false, cards("2027-01-03 20:00"))
        assertEquals(false, cards("2027-01-05 12:00"))  // 5: same step
        assertTrue(cards("2027-01-07 12:00"))           // 3
        assertTrue(cards("2027-01-09 12:00"))           // 1
        assertTrue(cards("2027-01-10 12:00"))           // last day
        assertEquals(false, cards("2027-01-11 12:00"))  // over
        // Renewed: the new date is far off, then warned about in its turn.
        Notices.clear(); PlanEnd.check(ctx, "warn", t("2027-02-10 00:00"), t("2027-02-04 12:00"))
        assertEquals(1, Notices.queue.value.size)
    }

    @Test fun anUnseenCardComesBack() {
        val end = t("2027-01-10 00:00")
        PlanEnd.check(ctx, "unseen", end, t("2027-01-04 12:00")); Notices.clear()
        PlanEnd.check(ctx, "unseen", end, t("2027-01-04 13:00"))
        assertEquals(1, Notices.queue.value.size)
    }
}
