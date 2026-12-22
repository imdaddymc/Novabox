package com.novabox.tv.data

import android.content.Context
import org.json.JSONObject
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * When the provider plan runs out (2.7), as far as the portal says. Portals have no fixed place for
 * it: some send a billing date, many resellers put the date in the account's "phone" field.
 */
object PlanEnd {
    /** Fields that hold an end date, most specific first. */
    private val FIELDS = listOf(
        "expire_billing_date", "end_date", "tariff_expired_date", "expire_date", "expiry_date", "expiration_date",
        "exp_date", "expires", "expiry", "expired", "expire", "date_end", "account_expire_date",
    )
    private val FORMATS = listOf(
        "yyyy-MM-dd", "yyyy/MM/dd", "dd.MM.yyyy", "MMMM d, yyyy", "MMMM d yyyy", "d MMMM yyyy", "d MMMM, yyyy", "d-MMMM-yyyy",
    )

    /** The end date in the portal's answer, or null when it sends none that can be read with certainty. */
    fun find(js: JSONObject?): Long? {
        js ?: return null
        for (k in FIELDS) if (js.has(k)) parse(js.optString(k))?.let { return it }
        // Only a written date: a real phone number must not be read as one.
        return js.optString("phone").takeIf { p -> p.any { it.isLetter() } || p.count { it in "-/." } == 2 }?.let { parse(it) }
    }

    fun parse(raw: String): Long? {
        val s = raw.trim()
        if (s.isEmpty() || s.startsWith("0000")) return null
        s.toLongOrNull()?.let { n ->
            return when (s.length) { 10 -> n * 1000; 13 -> n; else -> null }?.takeIf(::plausible)
        }
        // "03/04/2027" could be March or April: read it only when the numbers leave no doubt.
        Regex("""^(\d{1,2})[/-](\d{1,2})[/-](\d{4})""").find(s)?.let { m ->
            val (a, b, y) = m.destructured.toList().map { it.toInt() }
            val (d, mo) = when { a > 12 -> a to b; b > 12 -> b to a; a == b -> a to b; else -> return null }
            return at("yyyy-MM-dd", "%04d-%02d-%02d".format(Locale.US, y, mo, d))
        }
        return FORMATS.firstNotNullOfOrNull { at(it, s) }
    }

    private fun at(format: String, s: String): Long? =
        SimpleDateFormat(format, Locale.US).apply { isLenient = false }.parse(s, ParsePosition(0))?.time?.takeIf(::plausible)

    /** Leaves out "never" dates such as 1970 or 2099. */
    private fun plausible(t: Long): Boolean {
        val y = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.YEAR)
        return y in 2015..2060
    }

    /** Whole calendar days from today to [end]; 0 is today, negative is past. */
    fun daysLeft(end: Long, now: Long = System.currentTimeMillis()): Int {
        fun day(t: Long): Long {
            val c = Calendar.getInstance().apply { timeInMillis = t }
            // The local date as a day number, so a daylight-saving change can't shift the count.
            return Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
                clear(); set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
            }.timeInMillis / 86_400_000L
        }
        return (day(end) - day(now)).toInt()
    }

    fun inWords(days: Int): String = when {
        days < 0 -> "ended"
        days == 0 -> "today"
        days == 1 -> "tomorrow"
        else -> "in $days days"
    }

    /** The card comes up a week before, then at 3 days, 1 day and on the last day: once each. */
    internal fun step(days: Int): Int? = when { days < 0 || days > 7 -> null; days == 0 -> 0; days == 1 -> 1; days <= 3 -> 3; else -> 7 }

    private fun prefs(c: Context) = c.getSharedPreferences("plan_end", Context.MODE_PRIVATE)
    private fun mark(end: Long, days: Int) = "$end/${step(days)}"

    /** Posts the card if one is due for this profile. */
    fun check(c: Context, profileId: String, end: Long, now: Long = System.currentTimeMillis()) {
        val days = daysLeft(end, now)
        if (step(days) == null || prefs(c).getString(profileId, null) == mark(end, days)) return
        Notices.post(Notice.PlanEnding(profileId, end))
    }

    /** The card was on screen: not again until the next step. */
    fun shown(c: Context, n: Notice.PlanEnding, now: Long = System.currentTimeMillis()) =
        prefs(c).edit().putString(n.profileId, mark(n.end, daysLeft(n.end, now))).apply()
}
