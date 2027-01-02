package com.novabox.tv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CreditsGuessTest {
    private val hour = 3_600_000L

    @Test fun nearTheEndUntilTaught() {
        assertEquals(60_000, CreditsGuess.left(hour, emptyList()))
        assertEquals(30_000, CreditsGuess.left(1_400_000, emptyList()))
        assertEquals("a clip", 0, CreditsGuess.left(300_000, emptyList()))
        assertEquals("length unknown", 0, CreditsGuess.left(0, emptyList()))
    }

    @Test fun followsTheViewer() {
        val once = CreditsGuess.teach(hour, emptyList(), 110_000)
        assertEquals(110_000, CreditsGuess.left(hour, once))
        // Pressing the button a few seconds after it came up doesn't creep later and later.
        assertEquals(once, CreditsGuess.teach(hour, once, 104_000))
        // Leaving early once doesn't bring it up over the story.
        assertEquals(110_000, CreditsGuess.left(hour, CreditsGuess.teach(hour, once, 280_000)))
        // Skipped a whole part of the episode: says nothing about credits.
        assertEquals(once, CreditsGuess.teach(hour, once, 1_500_000))
    }
}
