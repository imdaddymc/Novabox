package com.novabox.tv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A programme in the TV guide the viewer wants to be told about when it starts. */
data class Reminder(
    val profileId: String,
    val channel: Channel,
    val title: String,
    val start: Long,
    val end: Long,
) {
    val key get() = "$profileId|${channel.id}|$start"

    fun toJson() = JSONObject().apply {
        put("profileId", profileId); put("channel", channel.toJson()); put("title", title); put("start", start); put("end", end)
    }

    companion object {
        fun fromJson(o: JSONObject) = Reminder(
            o.optString("profileId"), Channel.fromJson(o.optJSONObject("channel") ?: JSONObject()),
            o.optString("title"), o.optLong("start"), o.optLong("end"),
        )
    }
}

/**
 * Reminders set from the guide, kept on the device so they survive restarts. A reminder pops up
 * once, when its programme starts (or as soon as the app is opened while it is still on), and is
 * then forgotten.
 */
class ReminderStore(context: Context) {
    private val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    private val _all = MutableStateFlow(load())
    /** Every reminder still waiting, all profiles, soonest first. */
    val all: StateFlow<List<Reminder>> = _all

    private fun load(): List<Reminder> = runCatching {
        val a = JSONArray(prefs.getString("list", "[]"))
        (0 until a.length()).map { Reminder.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList()).sortedBy { it.start }

    private fun save(list: List<Reminder>) {
        _all.value = list.sortedBy { it.start }
        prefs.edit().putString("list", JSONArray(_all.value.map { it.toJson() }).toString()).apply()
    }

    fun has(profileId: String, channelId: String, start: Long) = _all.value.any { it.key == "$profileId|$channelId|$start" }

    fun add(r: Reminder) { if (!has(r.profileId, r.channel.id, r.start)) save(_all.value + r) }

    fun remove(r: Reminder) = save(_all.value.filterNot { it.key == r.key })

    /** Adds or removes; returns true when it was added. */
    fun toggle(r: Reminder): Boolean {
        val had = has(r.profileId, r.channel.id, r.start)
        if (had) remove(r) else add(r)
        return !had
    }

    /**
     * The reminders for [profileId] whose programme has started by [now] (or starts within
     * [early] ms), taken off the list. Ones whose programme already ended are dropped quietly.
     */
    fun takeDue(profileId: String, now: Long, early: Long = 30_000): List<Reminder> {
        val list = _all.value
        val due = list.filter { it.profileId == profileId && it.start <= now + early && now < it.end }
        val stale = list.filter { now >= it.end }
        if (due.isNotEmpty() || stale.isNotEmpty()) save(list - due.toSet() - stale.toSet())
        return due
    }
}
