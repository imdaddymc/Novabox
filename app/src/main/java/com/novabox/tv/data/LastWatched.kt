package com.novabox.tv.data

import android.content.Context
import org.json.JSONObject

/**
 * What was on screen in the player, so Lodestar can reopen it when it starts again (2.0.2).
 * Saved while the player shows a channel, film or episode; cleared when the viewer leaves the
 * player themselves. Turning the TV off, Home, or the app being closed keep it.
 */
object LastWatched {
    private const val KEY = "last"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("last_watched", Context.MODE_PRIVATE)

    fun saveLive(ctx: Context, profileId: String?, c: Channel, direct: Boolean) {
        val o = JSONObject().put("kind", "live").put("profile", profileId.orEmpty()).put("direct", direct).put("channel", c.toJson())
        prefs(ctx).edit().putString(KEY, o.toString()).apply()
    }

    fun saveVod(ctx: Context, profileId: String?, r: PlayRequest.Vod) {
        val o = JSONObject().put("kind", "vod").put("profile", profileId.orEmpty())
            .put("title", r.title).put("cmd", r.cmd).put("episode", r.episode ?: -1).put("subtitle", r.subtitle)
            .put("direct", r.direct).put("key", r.key).put("poster", r.poster).put("releaseName", r.releaseName)
        r.item?.let { o.put("item", it.toJson()) }
        prefs(ctx).edit().putString(KEY, o.toString()).apply()
    }

    fun clear(ctx: Context) = prefs(ctx).edit().remove(KEY).apply()

    /** What to reopen. [channels]: the portal's channel list, so ▲ ▼ keep working in the player. */
    sealed interface Saved {
        val profileId: String
        data class Live(override val profileId: String, val channel: Channel, val direct: Boolean) : Saved
        data class Vod(override val profileId: String, val request: PlayRequest.Vod) : Saved
    }

    fun load(ctx: Context): Saved? = runCatching {
        val o = JSONObject(prefs(ctx).getString(KEY, null) ?: return null)
        val profile = o.optString("profile")
        when (o.optString("kind")) {
            "live" -> Saved.Live(profile, Channel.fromJson(o.getJSONObject("channel")), o.optBoolean("direct"))
            "vod" -> Saved.Vod(profile, PlayRequest.Vod(
                title = o.optString("title"), cmd = o.optString("cmd"), episode = o.optInt("episode", -1).takeIf { it >= 0 },
                subtitle = o.optString("subtitle"), direct = o.optBoolean("direct"), key = o.optString("key"),
                poster = o.optString("poster"), item = o.optJSONObject("item")?.let { VodItem.fromJson(it) },
                releaseName = o.optString("releaseName"),
            ))
            else -> null
        }
    }.getOrNull()
}
