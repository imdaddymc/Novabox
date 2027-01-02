package com.novabox.tv.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import android.util.Log
import com.novabox.tv.ui.ResumeActivity
import java.util.concurrent.Executors

/**
 * Puts Continue watching on the TV's own home screen (2.7), through Android TV's "Watch Next" list.
 * Whether the row shows Lodestar's titles is up to the TV's launcher: some Google TV versions only
 * show the big streaming services there.
 *
 * Only the active profile's films and episodes are listed, one card per show, the newest [MAX].
 */
object HomeRow {
    private const val TAG = "HomeRow"
    const val MAX = 10
    const val EXTRA_PROFILE = "resume_profile"
    const val EXTRA_KEY = "resume_key"
    // One thread, so two refreshes in a row can't both add the same card.
    private val worker = Executors.newSingleThreadExecutor()

    /** One card on the home screen. [id]: profile and watch key, so profiles never mix. */
    internal data class Card(val id: String, val entry: WatchEntry)
    /** A card already there. [visible] is false once the viewer removed it with the launcher's own menu. */
    internal data class Row(val rowId: Long, val id: String, val at: Long, val visible: Boolean)
    internal data class Plan(val delete: List<Long>, val update: List<Pair<Long, Card>>, val insert: List<Card>)

    internal fun cardId(profileId: String, key: String) = "$profileId|$key"

    /** What belongs on the row: the same as Continue watching in Lodestar, newest first, one per film or show. */
    internal fun cards(entries: Collection<WatchEntry>, profileId: String, known: Map<String, NextUp.Follow> = emptyMap()): List<Card> =
        if (profileId.isBlank()) emptyList()
        else NextUp.cards(entries, known).filter { it.item != null && !it.direct }
            .take(MAX)
            .map { Card(cardId(profileId, it.key), it) }

    /**
     * Turns the rows there now into [cards], touching only what changed. A card the viewer removed
     * on the home screen stays away until they watch that title again.
     */
    internal fun plan(rows: List<Row>, cards: List<Card>): Plan {
        val wanted = cards.associateBy { it.id }
        val delete = mutableListOf<Long>(); val update = mutableListOf<Pair<Long, Card>>(); val handled = mutableSetOf<String>()
        for (r in rows) {
            val c = wanted[r.id]
            when {
                c == null || r.id in handled -> delete += r.rowId
                !r.visible && r.at < c.entry.updatedAt -> delete += r.rowId // watched again: added anew below
                else -> { handled += r.id; if (r.visible && r.at != c.entry.updatedAt) update += r.rowId to c }
            }
        }
        return Plan(delete, update, cards.filter { it.id !in handled })
    }

    /** Brings the home screen up to date in the background. Called when a Lodestar screen closes. */
    fun refresh(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val app = context.applicationContext
        val cards = if (AppGraph.settings.homeRow) cards(AppGraph.watch.entries.value.values, AppGraph.watch.profileId, AppGraph.nextUp.known.value) else emptyList()
        // Phones and some boxes have no TV provider: then there's simply no row.
        worker.execute { runCatching { write(app, cards) }.onFailure { Log.w(TAG, "home row not updated: $it") } }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    internal fun write(context: Context, cards: List<Card>) {
        val table = TvContract.WatchNextPrograms.CONTENT_URI
        val cr = context.contentResolver
        val rows = mutableListOf<Row>()
        cr.query(table, arrayOf(
            TvContract.WatchNextPrograms._ID, TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, TvContract.WatchNextPrograms.COLUMN_BROWSABLE,
        ), null, null, null)?.use { c ->
            while (c.moveToNext()) rows += Row(c.getLong(0), c.getString(1).orEmpty(), c.getLong(2), c.getInt(3) != 0)
        }
        val p = plan(rows, cards)
        p.delete.forEach { cr.delete(ContentUris.withAppendedId(table, it), null, null) }
        p.update.forEach { (id, c) -> cr.update(ContentUris.withAppendedId(table, id), values(context, c), null, null) }
        p.insert.forEach { cr.insert(table, values(context, it)) }
        Log.i(TAG, "home row: ${cards.size} cards (+${p.insert.size} ~${p.update.size} -${p.delete.size})")
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    internal fun values(context: Context, c: Card) = ContentValues().apply {
        val e = c.entry
        val item = e.item!!
        val episode = e.key.startsWith("e:")
        put(TvContract.WatchNextPrograms.COLUMN_TYPE,
            if (episode) TvContract.WatchNextPrograms.TYPE_TV_EPISODE else TvContract.WatchNextPrograms.TYPE_MOVIE)
        put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
            if (e.isNext) TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT else TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
        put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, e.updatedAt)
        put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, e.positionMs.toInt())
        put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, e.durationMs.toInt())
        put(TvContract.WatchNextPrograms.COLUMN_TITLE, e.title)
        put(TvContract.WatchNextPrograms.COLUMN_SHORT_DESCRIPTION, item.description.ifBlank { e.subtitle })
        if (episode) {
            put(TvContract.WatchNextPrograms.COLUMN_EPISODE_TITLE, e.subtitle)
            Regex("""^Season (\d+)""").find(e.subtitle)?.let { put(TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, it.groupValues[1]) }
            e.episode?.let { put(TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, it.toString()) }
        }
        if (item.year.matches(Regex("""\d{4}"""))) put(TvContract.WatchNextPrograms.COLUMN_RELEASE_DATE, item.year)
        val poster = e.poster.ifBlank { item.poster }
        if (poster.startsWith("http")) {
            put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, poster)
            put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.WatchNextPrograms.ASPECT_RATIO_2_3)
        }
        put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, c.id)
        put(TvContract.WatchNextPrograms.COLUMN_CONTENT_ID, c.id)
        put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, intent(context, c.id).toUri(Intent.URI_INTENT_SCHEME))
    }

    /** What the launcher opens when the card is picked. */
    internal fun intent(context: Context, id: String): Intent = Intent(Intent.ACTION_VIEW)
        .setClass(context, ResumeActivity::class.java)
        .setData(Uri.Builder().scheme("lodestar").authority("resume")
            .appendQueryParameter("profile", id.substringBefore('|')).appendQueryParameter("key", id.substringAfter('|')).build())

    /** The title a card stands for. */
    data class Pick(val profileId: String, val key: String)

    fun pick(intent: Intent?): Pick? {
        val key = intent?.getStringExtra(EXTRA_KEY)?.takeIf { it.isNotBlank() } ?: return null
        return Pick(intent.getStringExtra(EXTRA_PROFILE).orEmpty(), key)
    }
}
