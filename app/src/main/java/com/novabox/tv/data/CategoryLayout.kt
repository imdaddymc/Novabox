package com.novabox.tv.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** The lists whose categories can be hidden and reordered (2.10). */
enum class CategorySection(val key: String, val label: String) {
    LIVE("live", "Live TV"), MOVIES("movie", "Movies"), SERIES("series", "Series");

    companion object {
        fun of(kind: VodKind) = if (kind == VodKind.MOVIE) MOVIES else SERIES
    }
}

/** The viewer's own order for one section's categories, and the ones they don't want to see. */
data class CategoryLayout(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet()) {
    val isDefault get() = order.isEmpty() && hidden.isEmpty()

    /** Every category in the viewer's order. Ones the provider added since come last. */
    fun sort(all: List<Genre>): List<Genre> {
        if (order.isEmpty()) return all
        val place = order.withIndex().associate { it.value to it.index }
        return all.sortedBy { place[it.id] ?: Int.MAX_VALUE } // stable: new ones keep the provider's order
    }

    /** The categories to show, in the viewer's order. */
    fun visible(all: List<Genre>): List<Genre> = if (isDefault) all else sort(all).filter { it.id !in hidden }

    /** [channels] without those in hidden categories; all of them when that would leave nothing. */
    fun channels(channels: List<Channel>): List<Channel> =
        if (hidden.isEmpty()) channels else channels.filter { it.genreId !in hidden }.ifEmpty { channels }
}

/**
 * Hidden and reordered categories, per portal and section. Kept among the settings under the portal's
 * host and MAC (not this TV's profile id), so a sync code carries them to other TVs.
 */
class CategoryStore(context: Context, private val currentProfile: () -> Profile?) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _layouts = MutableStateFlow(read())
    /** Changes whenever any layout does, from the editor or a sync. */
    val layouts: StateFlow<Map<String, CategoryLayout>> = _layouts

    // Held here because Android only keeps a weak reference to it; @Keep, or the release build drops the field.
    @androidx.annotation.Keep private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == KEY) _layouts.value = read() }
    init { prefs.registerOnSharedPreferenceChangeListener(listener) }

    private fun keyOf(section: CategorySection): String? = currentProfile()?.let { SyncFormat.profileKey(it) + "|" + section.key }

    fun get(section: CategorySection): CategoryLayout = keyOf(section)?.let { _layouts.value[it] } ?: CategoryLayout()

    fun set(section: CategorySection, layout: CategoryLayout) {
        val k = keyOf(section) ?: return
        val all = _layouts.value.toMutableMap()
        if (layout.isDefault) all.remove(k) else all[k] = layout
        _layouts.value = all
        val o = JSONObject()
        all.toSortedMap().forEach { (key, l) -> o.put(key, JSONObject().put("order", JSONArray(l.order)).put("hidden", JSONArray(l.hidden.sorted()))) }
        prefs.edit().putString(KEY, o.toString()).apply()
    }

    private fun read(): Map<String, CategoryLayout> = runCatching {
        val o = JSONObject(prefs.getString(KEY, null) ?: return emptyMap())
        fun strings(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
        o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { CategoryLayout(strings(it.optJSONArray("order")), strings(it.optJSONArray("hidden")).toSet()) } }
    }.getOrDefault(emptyMap())

    companion object { const val KEY = "categoryLayout" }
}
