package com.novabox.tv.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import com.novabox.tv.data.LogKind
import com.novabox.tv.data.NetHealth
import com.novabox.tv.data.Ping
import com.novabox.tv.data.PlaybackLog
import com.novabox.tv.data.StallCause
import com.novabox.tv.data.speedText
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** The requests made for a stream: how long its server took to answer each, and with what. Times as in [PlaybackSession]. */
internal class RequestTrace {
    private class Request(val who: Any, val path: String, val what: String, val asked: Long) { var answered = -1L; var code = 0; var ended = -1L; var bytes = 0L }

    private val list = ArrayDeque<Request>()

    @Synchronized fun asked(who: Any, path: String, now: Long) {
        val name = path.substringAfterLast('/').lowercase()
        // An open one from the same source failed without a word.
        list.lastOrNull { it.who === who && it.ended < 0 }?.ended = now
        list.addLast(Request(who, path, when { ".m3u8" in name || ".mpd" in name -> "playlist"; name.endsWith(".key") -> "key"; else -> "video" }, now))
        while (list.size > 40) list.removeFirst()
    }
    @Synchronized fun answered(who: Any, code: Int, now: Long) { open(who)?.let { it.answered = now; it.code = code } }
    @Synchronized fun bytes(who: Any, n: Int) { open(who)?.let { it.bytes += n } }
    @Synchronized fun ended(who: Any, now: Long) { open(who)?.ended = now }
    /** The server refused or dropped the request for [path]. The news comes late: the next try may already be on its way. */
    @Synchronized fun failed(path: String, code: Int, now: Long) { list.firstOrNull { it.path == path && it.answered < 0 && it.code == 0 }?.let { if (it.ended < 0) it.ended = now; if (code > 0) it.code = code } }

    private fun open(who: Any) = list.lastOrNull { it.who === who && it.ended < 0 }

    /** The first few requests, in order: "playlist answered in 0.4 s (HTTP 200)". */
    @Synchronized fun steps(now: Long, max: Int = 6): String = list.take(max).joinToString("; ") { r ->
        val code = if (r.code > 0) " (HTTP ${r.code})" else ""
        when {
            r.answered >= 0 -> "${r.what} answered in ${secs(r.answered - r.asked)}$code" +
                if (r.ended >= 0) ", ${size(r.bytes)} in ${secs(r.ended - r.answered)}" else ", ${size(r.bytes)} so far"
            r.ended >= 0 -> "${r.what} failed after ${secs(r.ended - r.asked)}$code"
            else -> "${r.what} not answered after ${secs(now - r.asked)}"
        }
    }

    /** How long the server has left the latest request unanswered, or null when it has answered. */
    @Synchronized fun waiting(now: Long): Long? = list.lastOrNull()?.takeIf { it.answered < 0 && it.ended < 0 }?.let { now - it.asked }

    private fun size(b: Long) = if (b >= 1_000_000) "%.1f MB".format(Locale.US, b / 1e6) else "${b / 1000} KB"
}

private fun secs(ms: Long) = "%.1f s".format(Locale.US, ms / 1000.0)

/**
 * The sums behind the playback log for one stream: tells a stall from a start, a jump or a pause, and
 * measures how fast the video arrives against how fast it is used up. Times in ms on one steady clock.
 */
internal class PlaybackSession(
    private val title: String,
    private val log: (LogKind, String) -> Unit,
    private val health: () -> NetHealth?,
    /** A stall began, with the speed and the speed needed: look for the cause. */
    private val onStall: (Double?, Double?) -> Unit = { _, _ -> },
    /** How long the provider's portal took to hand out the link; null when it wasn't asked. */
    private val linkMs: Long? = null,
) {
    val requests = RequestTrace()
    private class Tick(val at: Long, val bytes: Long, val loading: Boolean)

    private val ticks = ArrayDeque<Tick>()
    private var openedAt = -1L
    private var started = false
    private var jumping = false
    private var stalledAt = -1L
    private var pausedAt = -1L
    private var readyAt = -1L
    private var pictureAt = -1L
    private var stalls = 0
    private var stalledMs = 0L
    private var playedMs = 0L

    // For what the video needs: bytes fetched against minutes of video they turned into.
    private var baseBytes = -1L
    private var baseMedia = 0L
    private var usedMs = 0L
    private var needs: Double? = null

    private var minutePlayed = 0L
    private var lowest = Long.MAX_VALUE
    private var dropped = 0
    private var soundGaps = 0

    fun open(now: Long, source: String) { openedAt = now; log(LogKind.PLAY, "$title, from $source. ${health() ?: ""}".trim()) }

    /** Once a second. [buffered]: ms of video ready; [loading]: the player is downloading, not full. */
    fun tick(now: Long, bytes: Long, buffered: Long, loading: Boolean, playing: Boolean) {
        val step = ticks.lastOrNull()?.let { (now - it.at).coerceIn(0, 5000) } ?: 0
        ticks.addLast(Tick(now, bytes, loading))
        while (ticks.size > 61) ticks.removeFirst()
        if (!started) return
        if (playing) {
            jumping = false
            playedMs += step; usedMs += step; minutePlayed += step
            lowest = minOf(lowest, buffered)
        }
        val media = usedMs + buffered
        if (baseBytes < 0) { baseBytes = bytes; baseMedia = media } else if (media - baseMedia >= 20_000) needs = (bytes - baseBytes) * 8 / 1000.0 / (media - baseMedia)
        if (minutePlayed >= 60_000) {
            log(LogKind.SAMPLE, listOfNotNull(
                "${buffered / 1000} s of video ready (lowest ${lowest / 1000} s)",
                speed(60)?.let { "arriving at ${speedText(it)}" } ?: "nothing to download",
                needs?.let { "needs about ${speedText(it)}" },
                if (dropped > 0) "$dropped frames dropped" else null,
                if (soundGaps > 0) "$soundGaps sound gaps" else null,
                health()?.toString(),
            ).joinToString(", "))
            minutePlayed = 0; lowest = Long.MAX_VALUE; dropped = 0; soundGaps = 0
        }
    }

    /** Mbps over the last [seconds], counting only the time spent downloading. Null when there was none. */
    fun speed(seconds: Int): Double? {
        val last = ticks.lastOrNull() ?: return null
        var bytes = 0L; var ms = 0L
        for (i in ticks.size - 1 downTo 1) {
            val a = ticks[i - 1]; val b = ticks[i]
            if (last.at - a.at > seconds * 1000L + 500) break
            if (a.loading || b.loading) { bytes += b.bytes - a.bytes; ms += b.at - a.at }
        }
        return if (ms < 900) null else bytes * 8 / 1000.0 / ms
    }

    fun buffering(now: Long, position: Long, live: Boolean) {
        if (!started || jumping || stalledAt >= 0) return
        stalledAt = now; stalls++
        val s = speed(10)
        log(LogKind.STALL, listOfNotNull(
            if (live) title else "$title at ${clock(position)}",
            s?.let { "video arriving at ${speedText(it)}" },
            needs?.let { "needs about ${speedText(it)}" },
            requests.waiting(now)?.takeIf { it > 1000 }?.let { "the server hasn't answered for ${secs(it)}" },
            health()?.toString(),
        ).joinToString(", "))
        // The last moments count too: a live channel can run dry within seconds of a good spell.
        onStall(listOfNotNull(s, speed(3)).minOrNull(), needs)
    }

    fun ready(now: Long) {
        if (!started) {
            started = true
            readyAt = now
            if (openedAt >= 0) log(LogKind.READY, "after ${secs(now - openedAt + (linkMs ?: 0))}: ${steps(now)}")
        } else if (stalledAt >= 0) {
            stalledMs += now - stalledAt
            log(LogKind.RESUME, "after ${secs(now - stalledAt)}")
        }
        stalledAt = -1; jumping = false
    }

    /** The viewer jumped: the wait that follows isn't a stall, and the sums start again. */
    fun jumped() { jumping = true; baseBytes = -1; stalledAt = -1 }

    /** Paused while waiting: no longer a stall anyone sees. */
    private fun paused(now: Long) { if (stalledAt >= 0) { stalledMs += now - stalledAt; log(LogKind.RESUME, "paused after ${secs(now - stalledAt)} of waiting"); stalledAt = -1 } }

    private fun steps(now: Long) = listOfNotNull(
        linkMs?.let { "link from the portal in ${secs(it)}" },
        requests.steps(now).ifBlank { null },
        if (pictureAt >= 0) "first picture at ${secs(pictureAt - openedAt + (linkMs ?: 0))}" else null,
    ).joinToString("; ").ifBlank { "nothing was asked for" }

    fun picture(now: Long) {
        if (pictureAt >= 0) return
        pictureAt = now
        // Usually the picture comes first. When it lags, the TV's decoder is what was slow.
        if (readyAt >= 0 && now - readyAt > 1000) log(LogKind.SAMPLE, "First picture ${secs(now - readyAt)} after the video was ready")
    }

    /** Stopped with the remote (or by scrubbing), which from outside looks like a stall. */
    fun paused(now: Long, position: Long) { if (started && pausedAt < 0) { pausedAt = now; pausedPlace = position }; paused(now) }
    private var pausedPlace = 0L
    fun continued(now: Long) {
        if (pausedAt >= 0 && now - pausedAt >= 2000) log(LogKind.PAUSE, "for ${secs(now - pausedAt)} at ${clock(pausedPlace)}")
        pausedAt = -1
    }

    fun frames(n: Int) { dropped += n }
    fun soundGap() { soundGaps++ }

    fun end(now: Long) {
        if (openedAt < 0) return
        if (stalledAt >= 0) { stalledMs += now - stalledAt; stalledAt = -1 }
        log(LogKind.END, if (!started) "$title never started, left after ${secs(now - openedAt + (linkMs ?: 0))}: ${steps(now)}"
            else "$title, played ${clock(playedMs)}, $stalls stall${if (stalls == 1) "" else "s"}" + if (stalls > 0) ", ${secs(stalledMs)} waiting" else "")
        openedAt = -1
    }

    private fun clock(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(Locale.US, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(Locale.US, s / 60, s % 60) }
}

/** Watches the full player and writes what it sees to [PlaybackLog]. Changes nothing about playback. */
@OptIn(UnstableApi::class)
internal class PlaybackMonitor(context: Context, private val player: ExoPlayer) : AnalyticsListener {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "playback-monitor").apply { isDaemon = true } }
    @Volatile private var health: NetHealth? = null
    private var session: PlaybackSession? = null
    private var ticks = 0
    private var lastLoadError = 0L
    private var lastFormat = ""

    private fun now() = SystemClock.elapsedRealtime()

    private val ticker = object : Runnable {
        override fun run() {
            // Nothing runs while paused; the gap is not counted (see PlaybackSession.tick).
            if (player.playWhenReady) {
                if (ticks++ % 5 == 0) readHealth()
                session?.tick(now(), received.get(), player.totalBufferedDuration, player.isLoading, player.isPlaying)
            }
            main.postDelayed(this, 1000)
        }
    }

    init { player.addAnalyticsListener(this); readHealth(); main.postDelayed(ticker, 1000) }

    private fun readHealth() = background { health = runCatching { NetHealth.read(app) }.getOrNull() }
    private fun background(what: () -> Unit) { if (!worker.isShutdown) runCatching { worker.execute { runCatching(what) } } }

    private var askedAt = -1L

    /** The portal is about to be asked for a link. */
    fun asking() { askedAt = now() }

    /** A new stream is about to be handed to the player. [link] is only used for its server and file type. */
    fun opening(title: String, link: String) {
        begin(title, if (askedAt >= 0) now() - askedAt else null)
        askedAt = -1
        session?.open(now(), PlaybackLog.source(link))
    }

    /** The player was taken over already playing. */
    fun carryOn(title: String) {
        askedAt = -1
        begin(title, null)
        session?.apply { open(now(), "the Live tab"); if (player.playbackState == Player.STATE_READY) ready(now()) }
    }

    private fun begin(title: String, linkMs: Long?) {
        session?.end(now())
        lastFormat = ""
        session = PlaybackSession(title, PlaybackLog::add, { health }, ::lookForCause, linkMs)
        trace = session?.requests
    }

    private fun lookForCause(speed: Double?, needed: Double?) = background {
        val h = NetHealth.read(app).also { health = it }
        val router = NetHealth.router(app)?.let { Ping.run(it) }
        val internet = Ping.run(INTERNET)
        val (cause, why) = StallCause.of(speed, needed, h, router, internet)
        PlaybackLog.add(LogKind.CAUSE, "${cause.label.replaceFirstChar { it.uppercase() }}: $why. " +
            "Router ${router ?: "not checked"}; internet ${internet ?: "not checked"}")
    }

    override fun onPlaybackStateChanged(t: AnalyticsListener.EventTime, state: Int) {
        when (state) {
            Player.STATE_BUFFERING -> if (player.playWhenReady) session?.buffering(now(), player.currentPosition, player.isCurrentMediaItemLive)
            Player.STATE_READY -> session?.ready(now())
            Player.STATE_ENDED -> { session?.end(now()); session = null }
        }
    }

    override fun onPlayWhenReadyChanged(t: AnalyticsListener.EventTime, playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady) { session?.paused(now(), player.currentPosition); return }
        session?.continued(now())
        if (player.playbackState == Player.STATE_BUFFERING) session?.buffering(now(), player.currentPosition, player.isCurrentMediaItemLive)
    }

    override fun onRenderedFirstFrame(t: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) { session?.picture(now()) }

    override fun onPositionDiscontinuity(t: AnalyticsListener.EventTime, old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        // Within the same video only: opening another one isn't a jump.
        if (reason != Player.DISCONTINUITY_REASON_SEEK && reason != Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) return
        session?.jumped()
    }

    override fun onVideoInputFormatChanged(t: AnalyticsListener.EventTime, format: Format, reuse: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
        val f = listOfNotNull(
            format.sampleMimeType?.substringAfter('/'),
            if (format.width > 0) "${format.width}x${format.height}" else null,
            if (format.frameRate > 0) "%.0f fps".format(Locale.US, format.frameRate) else null,
            if (format.bitrate > 0) "about ${speedText(format.bitrate / 1e6)}" else null,
        ).joinToString(" ")
        if (f != lastFormat) { lastFormat = f; PlaybackLog.add(LogKind.SAMPLE, "Video is $f") }
    }

    override fun onDroppedVideoFrames(t: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) { session?.frames(droppedFrames) }
    override fun onAudioUnderrun(t: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) { session?.soundGap() }

    override fun onLoadError(t: AnalyticsListener.EventTime, load: LoadEventInfo, data: MediaLoadData, error: IOException, wasCanceled: Boolean) {
        // The player tries again by itself, often several times a second: one line each 10 s is enough.
        if (wasCanceled) return
        session?.requests?.failed(load.dataSpec.uri.path.orEmpty(), status(error) ?: 0, now())
        if (now() - lastLoadError < 10_000 && lastLoadError > 0) return
        lastLoadError = now()
        PlaybackLog.add(LogKind.ERROR, "Download interrupted: ${reason(error)}")
    }

    override fun onPlayerError(t: AnalyticsListener.EventTime, error: PlaybackException) {
        PlaybackLog.add(LogKind.ERROR, "Playback failed: ${error.errorCodeName.removePrefix("ERROR_CODE_")}, ${reason(error.cause)}")
    }

    private fun status(e: Throwable?): Int? = generateSequence(e) { it.cause }.take(6).firstNotNullOfOrNull { it as? HttpDataSource.InvalidResponseCodeException }?.responseCode

    private fun reason(e: Throwable?): String {
        val chain = generateSequence(e) { it.cause }.take(6).toList()
        status(e)?.let { return "the server refused it (HTTP $it)" }
        val last = chain.lastOrNull() ?: return "no reason given"
        return last.javaClass.simpleName + last.message?.let { ": ${it.take(120)}" }.orEmpty()
    }

    fun stop() {
        main.removeCallbacks(ticker)
        player.removeAnalyticsListener(this)
        session?.let { if (trace === it.requests) trace = null; it.end(now()) }; session = null
        worker.shutdown()
    }

    companion object {
        private const val INTERNET = "1.1.1.1"
        /** Shared, because a live player can outlive the screen that made it. */
        private val received = AtomicLong()
        /** Where the requests of the stream on screen are written down. */
        @Volatile private var trace: RequestTrace? = null

        /** Counts what the full player downloads. */
        val counter = object : TransferListener {
            override fun onTransferInitializing(source: DataSource, spec: DataSpec, isNetwork: Boolean) { trace?.asked(source, spec.uri.path.orEmpty(), SystemClock.elapsedRealtime()) }
            override fun onTransferStart(source: DataSource, spec: DataSpec, isNetwork: Boolean) { trace?.answered(source, (source as? HttpDataSource)?.responseCode ?: 0, SystemClock.elapsedRealtime()) }
            override fun onBytesTransferred(source: DataSource, spec: DataSpec, isNetwork: Boolean, n: Int) { if (isNetwork) { received.addAndGet(n.toLong()); trace?.bytes(source, n) } }
            override fun onTransferEnd(source: DataSource, spec: DataSpec, isNetwork: Boolean) { trace?.ended(source, SystemClock.elapsedRealtime()) }
        }
    }
}
