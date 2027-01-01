package com.novabox.tv.data

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.Locale

internal fun speedText(mbps: Double): String =
    if (mbps >= 10) "%.0f Mbps".format(Locale.US, mbps) else "%.1f Mbps".format(Locale.US, mbps)

/**
 * Opens a channel the way the player does and measures how fast its video arrives.
 *
 * Many channel links are HLS: the link itself returns only a small text playlist, and the video is in
 * the segments it lists. Those are followed, so the speed is the video's and not the playlist's.
 */
internal class StreamTest(private val http: OkHttpClient, private val headers: Map<String, String>, private val seconds: Double = 6.0) {

    private class Segment(val uri: String, val duration: Double?)

    private val start = System.nanoTime()

    private fun since(t: Long) = (System.nanoTime() - t) / 1e9

    private fun open(url: String): Response =
        http.newCall(Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()).execute()

    /** Throws on connection errors; the caller words those. */
    fun run(url: String): Pair<CheckState, String> = probe(url, null, 0)

    private fun probe(url: String, bandwidth: Double?, depth: Int): Pair<CheckState, String> {
        open(url).use { resp ->
            if (!resp.isSuccessful) return CheckState.FAIL to "Server refused (HTTP ${resp.code})"
            val src = resp.body!!.source()
            src.request(16)
            val isPlaylist = src.buffer.snapshot(minOf(src.buffer.size, 16L).toInt()).utf8().trimStart('\uFEFF', ' ', '\r', '\n').startsWith("#EXTM3U")
            if (!isPlaylist) return direct(resp)

            src.request(MAX_PLAYLIST)
            val lines = src.buffer.readUtf8(minOf(src.buffer.size, MAX_PLAYLIST)).lines().map { it.trim() }
            val base = resp.request.url
            val variant = bestVariant(lines)
            if (variant != null) {
                if (depth >= 2) return CheckState.FAIL to "The channel's playlist can't be followed"
                val next = base.resolve(variant.first) ?: return CheckState.FAIL to "The channel's playlist has a bad address"
                return probe(next.toString(), variant.second, depth + 1)
            }
            val live = lines.none { it.startsWith("#EXT-X-ENDLIST") }
            val all = segments(lines)
            // A live player starts about three segments from the end; older ones may be gone already.
            val picked = (if (live) all.takeLast(3) else all).mapNotNull { s -> base.resolve(s.uri)?.let { Segment(it.toString(), s.duration) } }
            return segmentSpeed(picked, bandwidth)
        }
    }

    /** One endless video response (MPEG-TS over HTTP). A live one arrives at the channel's own bitrate. */
    private fun direct(resp: Response): Pair<CheckState, String> {
        val firstByteMs = (since(start) * 1000).toLong()
        val t0 = System.nanoTime()
        val (total, ended) = drain(resp, t0)
        val mbps = total * 8 / since(t0).coerceAtLeast(0.2) / 1e6
        return when {
            total == 0L -> CheckState.FAIL to "No video data received"
            ended && total < 256 * 1024 -> CheckState.WARN to "The stream stopped after ${(total / 1024).coerceAtLeast(1)} KB"
            mbps < 0.5 -> CheckState.WARN to "Started in $firstByteMs ms but receiving only ${speedText(mbps)}. Expect buffering"
            else -> CheckState.OK to "Started in $firstByteMs ms · receiving ${speedText(mbps)}"
        }
    }

    private fun segmentSpeed(segments: List<Segment>, bandwidth: Double?): Pair<CheckState, String> {
        if (segments.isEmpty()) return CheckState.FAIL to "The channel's playlist has no video in it"
        var firstByteMs = -1L
        var bytes = 0L
        var busy = 0.0
        // Only segments whose playing time is known count towards the speed the channel needs.
        var timedBytes = 0.0
        var playSeconds = 0.0
        var refused: Int? = null
        val t0 = System.nanoTime()
        for (s in segments) {
            if (since(t0) >= seconds) break
            val asked = System.nanoTime()
            open(s.uri).use { resp ->
                if (!resp.isSuccessful) {
                    refused = resp.code
                    return@use
                }
                if (resp.body!!.source().request(1) && firstByteMs < 0) firstByteMs = (since(start) * 1000).toLong()
                val (n, ended) = drain(resp, t0)
                busy += since(asked)
                bytes += n
                val size = resp.body!!.contentLength()
                val share = if (ended) 1.0 else if (size > 0) n.toDouble() / size else null
                if (s.duration != null && share != null) {
                    timedBytes += n
                    playSeconds += s.duration * share
                }
            }
        }
        if (bytes == 0L) return CheckState.FAIL to (refused?.let { "The video was refused (HTTP $it)" } ?: "No video data received")
        val mbps = bytes * 8 / busy.coerceAtLeast(0.001) / 1e6
        val needs = if (playSeconds > 0) timedBytes * 8 / playSeconds / 1e6 else bandwidth?.div(1e6) ?: 0.5
        return if (mbps < needs) {
            CheckState.WARN to "Receiving ${speedText(mbps)}, but this channel needs ${speedText(needs)}. Expect buffering"
        } else {
            CheckState.OK to "Started in $firstByteMs ms · receiving ${speedText(mbps)}"
        }
    }

    /** Reads until the end or until [seconds] after [t0]. Returns the bytes read and whether the end was reached. */
    private fun drain(resp: Response, t0: Long): Pair<Long, Boolean> {
        val src = resp.body!!.byteStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (since(t0) < seconds) {
            val n = src.read(buf)
            if (n < 0) return total to true
            total += n
        }
        return total to false
    }

    /** The highest-quality stream of a master playlist with its bits per second, or null for a plain playlist. */
    private fun bestVariant(lines: List<String>): Pair<String, Double?>? =
        lines.mapIndexedNotNull { i, l ->
            if (!l.startsWith("#EXT-X-STREAM-INF")) return@mapIndexedNotNull null
            val uri = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return@mapIndexedNotNull null
            uri to Regex("[:,]BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toDoubleOrNull()
        }.maxByOrNull { it.second ?: 0.0 }

    private fun segments(lines: List<String>): List<Segment> {
        // With byte ranges one file holds many segments, so its size says nothing about one segment's length.
        val ranges = lines.any { it.startsWith("#EXT-X-BYTERANGE") }
        val out = mutableListOf<Segment>()
        var duration: Double? = null
        for (l in lines) {
            if (l.startsWith("#EXTINF:")) {
                duration = l.removePrefix("#EXTINF:").substringBefore(',').trim().toDoubleOrNull()?.takeIf { it > 0 && !ranges }
            } else if (l.isNotEmpty() && !l.startsWith("#")) {
                out += Segment(l, duration)
                duration = null
            }
        }
        return out
    }

    private companion object {
        const val MAX_PLAYLIST = 1024 * 1024L
    }
}
