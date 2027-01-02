package com.novabox.tv.data

/**
 * Where to offer the next episode when a show's credits can't be told by their sound: many shows end
 * every episode on a different song. Near the end by default, or where the viewer went on to the next
 * episode before. All times are how much of the episode is left, in ms.
 */
object CreditsGuess {
    /** Credits this far from the end at most: earlier than that the viewer just had enough of the episode. */
    const val MOST = 300_000L
    private const val LEAST = 5_000L
    /** Pressing soon after the button came up says nothing new about where the credits start. */
    private const val REACTION = 20_000L

    /**
     * The button comes up with this much left; 0 when the episode is too short or of unknown length.
     * [taught]: the last places the viewer went on, oldest first. Of two, the later in the episode
     * counts, so leaving early once doesn't bring the button up over the story from then on.
     */
    fun left(durationMs: Long, taught: List<Long>): Long {
        if (durationMs < 600_000) return 0
        taught.takeLast(2).minOrNull()?.let { return it.coerceIn(LEAST, MOST) }
        return if (durationMs >= 2_100_000) 60_000 else 30_000
    }

    /** [taught] after the viewer went on with [leftMs] to go, or the same list when that teaches nothing. */
    fun teach(durationMs: Long, taught: List<Long>, leftMs: Long): List<Long> {
        val shownAt = left(durationMs, taught)
        if (shownAt == 0L || leftMs !in LEAST..MOST) return taught
        if (leftMs <= shownAt && shownAt - leftMs < REACTION) return taught
        return (taught + leftMs).takeLast(2)
    }
}
