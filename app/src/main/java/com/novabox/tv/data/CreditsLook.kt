package com.novabox.tv.data

/**
 * Tells end credits by how they look, for shows that end every episode on different music: lines of
 * light lettering on a dark, otherwise empty picture. Looks at small copies of what is already on
 * screen. Credits that run over moving pictures are not recognised; the timed button is there for those.
 */
object CreditsLook {
    enum class Kind { CREDITS, SCENE, UNSURE }

    /** Copies are this wide: enough for lettering to keep its shape, little to copy and look through. */
    const val WIDTH = 320
    private const val DARK = 40
    private const val LIGHT = 70
    /** A letter's stroke is at most this wide; lamps, faces and logos are wider. */
    private const val STROKE = 8

    /** [pixels]: ARGB, row by row. */
    fun kindOf(pixels: IntArray, w: Int, h: Int): Kind {
        if (w < 64 || h < 36 || pixels.size < w * h) return Kind.UNSURE
        var dark = 0; var light = 0; var strokes = 0
        val runs = IntArray(h); val ink = IntArray(h)
        for (y in 0 until h) {
            var run = 0
            for (x in 0..w) {
                val p = if (x < w) pixels[y * w + x] else 0
                // The strongest colour, so yellow or red lettering counts like white.
                val v = maxOf(p shr 16 and 255, p shr 8 and 255, p and 255)
                if (x < w && v < DARK) dark++
                if (v >= LIGHT) run++
                else if (run > 0) { runs[y]++; ink[y] += run; if (run <= STROKE) strokes += run; run = 0 }
            }
            light += ink[y]
        }
        val all = w * h
        if (dark < all * 0.8) return Kind.SCENE
        if (light < all * 0.0008 || light > all * 0.15 || strokes < light * 0.85) return Kind.UNSURE
        // Lettering comes in thin lines, each of several strokes, with dark between them.
        var lines = 0; var inLines = 0; var y = 0
        while (y < h) {
            if (runs[y] == 0) { y++; continue }
            val top = y; var most = 0; var sum = 0
            while (y < h && runs[y] > 0) { most = maxOf(most, runs[y]); sum += ink[y]; y++ }
            if (y - top in 2..(h * 9 / 100) && most >= 5) {
                inLines += sum
                // The bottom is where subtitles are, which a dark scene can have too.
                if (y < h * 8 / 10) lines++
            }
        }
        return if (lines >= 2 && inLines >= light * 0.7) Kind.CREDITS else Kind.UNSURE
    }

    /** Where to look at all: the last five minutes, and no more than the last sixth of a short episode. */
    fun lookFrom(durationMs: Long): Long = if (durationMs < 600_000) Long.MAX_VALUE else durationMs - minOf(300_000L, durationMs / 6)

    /** Makes sure: one look is a title card or a letter someone reads, ten seconds of them are credits. */
    class Watch {
        private val last = ArrayDeque<Kind>()
        var sure = false; private set
        /** True once the credits are certain, until the story is back on screen (a scene after the first credits). */
        fun add(k: Kind): Boolean {
            last.addLast(k)
            while (last.size > NEEDED + 1) last.removeFirst()
            if (!sure && last.count { it == Kind.CREDITS } >= NEEDED) sure = true
            else if (sure && last.size >= BACK && last.takeLast(BACK).all { it == Kind.SCENE }) reset()
            return sure
        }
        fun reset() { last.clear(); sure = false }
    }
    const val EVERY_MS = 2_000L
    private const val NEEDED = 6
    private const val BACK = 2
}
