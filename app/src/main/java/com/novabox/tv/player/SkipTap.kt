package com.novabox.tv.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.novabox.tv.data.SkipPrints
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Listens to the decoded sound of an episode, only during its first eight and last five minutes, and
 * keeps their fingerprints (see [SkipPrints]). Runs on the player's own thread: about 31 small
 * FFTs per second of audio while listening, nothing at all in between. Sound sent to the TV
 * undecoded (Dolby passthrough) can't be heard here, so those videos just don't get the feature.
 */
@UnstableApi
class SkipTap : TeeAudioProcessor.AudioBufferSink {
    /** Off for films, live TV and when the setting is off. */
    @Volatile var enabled = false
    /** Set by [jumpTo], used by the next [flush]; -1 when the sound just carries on. */
    @Volatile private var jump = 0L

    /**
     * The sound is about to restart at [ms]. Call before the player is told, never after: the
     * player's thread can restart the sound first, and everything would be heard at the wrong time.
     */
    fun jumpTo(ms: Long) { jump = ms }
    /** The video's length once known; the credits region needs it. */
    @Volatile var durationMs = 0L

    @Volatile var intro = IntArray(SkipPrints.INTRO_FRAMES); private set
    @Volatile var outro = IntArray(SkipPrints.REGION_FRAMES); private set
    private var introHeard = BooleanArray(SkipPrints.INTRO_FRAMES)
    private var outroHeard = BooleanArray(SkipPrints.REGION_FRAMES)
    @Volatile var introCount = 0; private set
    @Volatile var outroCount = 0; private set

    /** First frame of the credits region (the last five minutes), or -1 while the length isn't known. */
    fun outroStartFrame(): Int {
        val d = durationMs
        return if (d >= 2 * SkipPrints.REGION_MS) SkipPrints.frameOf(d - SkipPrints.REGION_MS + SkipPrints.FRAME_MS - 1) else -1
    }

    private fun wanted(frame: Int): Boolean {
        if (frame < SkipPrints.INTRO_FRAMES) return true
        val o = outroStartFrame()
        return o >= 0 && frame >= o && frame - o < SkipPrints.REGION_FRAMES
    }

    private val fp = SkipPrints.Fingerprinter(::wanted) { frame, code ->
        if (frame in 0 until SkipPrints.INTRO_FRAMES) {
            intro[frame] = code
            if (!introHeard[frame]) { introHeard[frame] = true; introCount++ }
        }
        val o = outroStartFrame()
        val i = frame - o
        if (o >= 0 && i in 0 until SkipPrints.REGION_FRAMES) {
            outro[i] = code
            if (!outroHeard[i]) { outroHeard[i] = true; outroCount++ }
        }
    }
    private val down = SkipPrints.Downsampler(fp::push)

    private var rate = 0
    private var channels = 0
    private var encoding = C.ENCODING_INVALID
    private var framesSinceFlush = 0L
    private var flushAnchor = 0L
    private var listening = false

    /** A new episode: forget what was heard. Call from the main thread before it plays. */
    fun begin(on: Boolean) {
        enabled = on
        jump = 0; durationMs = 0
        intro = IntArray(SkipPrints.INTRO_FRAMES); outro = IntArray(SkipPrints.REGION_FRAMES)
        introHeard = BooleanArray(SkipPrints.INTRO_FRAMES); outroHeard = BooleanArray(SkipPrints.REGION_FRAMES)
        introCount = 0; outroCount = 0
        listening = false
    }

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        val j = jump
        // Without a jump (the sound's format changed midway, say) it goes on from where it was.
        flushAnchor = if (j >= 0) j else flushAnchor + if (rate > 0) framesSinceFlush * 1000 / rate else 0
        jump = -1
        rate = sampleRateHz; channels = channelCount; this.encoding = encoding
        framesSinceFlush = 0
        listening = false
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (!enabled || rate <= 0 || channels <= 0) return
        val bytesPer = when (encoding) { C.ENCODING_PCM_16BIT -> 2; C.ENCODING_PCM_FLOAT -> 4; else -> return }
        val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val frames = b.remaining() / (bytesPer * channels)
        val startMs = flushAnchor + framesSinceFlush * 1000 / rate
        framesSinceFlush += frames
        val endMs = startMs + frames * 1000L / rate
        // Outside both regions: nothing to do. Listening starts again cleanly where it's needed.
        if (!wanted(SkipPrints.frameOf(startMs)) && !wanted(SkipPrints.frameOf(endMs) + 32)) { listening = false; return }
        if (!listening) {
            fp.reset(startMs); down.reset(rate); listening = true
        }
        val pos = b.position()
        for (f in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                val at = pos + (f * channels + c) * bytesPer
                sum += if (bytesPer == 2) b.getShort(at) / 32768f else b.getFloat(at)
            }
            down.push(sum / channels)
        }
    }

    /** The intro region, without the second half of a short episode (its credits aren't an intro). */
    private fun introCodes(): IntArray {
        val c = intro.copyOf()
        val half = SkipPrints.frameOf(durationMs / 2)
        if (half in 1 until c.size) c.fill(SkipPrints.UNHEARD, half)
        return c
    }

    /** What was heard of this episode, for learning. Too little of a region heard counts as nothing. */
    fun heard(episode: String, introFound: Boolean, outroFound: Boolean) = SkipPrints.Heard(
        episode,
        if (introCount >= SkipPrints.frameOf(90_000)) introCodes() else null,
        outro.takeIf { outroCount >= SkipPrints.frameOf(60_000) }?.copyOf(),
        introFound, outroFound,
        introFull = introCount >= SkipPrints.frameOf(270_000), outroFull = outroCount >= SkipPrints.frameOf(270_000),
    )
}
