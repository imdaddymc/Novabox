package com.novabox.tv.data

import com.novabox.tv.data.CreditsLook.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CreditsLookTest {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private fun kindOf(b: Bitmap): Kind {
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return CreditsLook.kindOf(px, b.width, b.height)
    }
    /** Drawn at 1080p and made small, as the TV does. */
    private fun look(bg: Int = Color.BLACK, colour: Int = Color.WHITE, draw: Canvas.() -> Unit): Kind {
        val big = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        ink.color = colour
        Canvas(big).apply { drawColor(bg); draw() }
        return kindOf(Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(big, 640, 360, true), 320, 180, true))
    }
    private fun Canvas.line(t: String, y: Int, size: Int = 40) { ink.textSize = size.toFloat(); drawText(t, 960f, y.toFloat(), ink) }
    private fun Canvas.oval(x: Int, y: Int, w: Int, h: Int) = drawOval(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), ink)
    private fun Canvas.box(x: Int, y: Int, w: Int, h: Int) = drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), ink)

    @Test fun creditsAreSeen() {
        assertEquals("a card", Kind.CREDITS, look { line("Directed by", 480); line("Alexandra Montgomery", 560, 56) })
        assertEquals("a roll", Kind.CREDITS, look { for (i in 0 until 14) line("Camera Operator    Jonathan Whitfield", 60 + i * 72, 34) })
        assertEquals("in yellow", Kind.CREDITS, look(colour = Color.rgb(230, 200, 40)) { for (i in 0 until 8) line("Costume Designer    Maria Lopez", 200 + i * 80) })
        assertEquals("on dark blue", Kind.CREDITS, look(Color.rgb(8, 10, 30)) { for (i in 0 until 8) line("Sound Mixer    Peter Hall", 200 + i * 80) })
    }

    @Test fun darkScenesAreNot() {
        assertFalse("black", look { } == Kind.CREDITS)
        assertFalse("subtitles in the dark", look { line("I told you not to come here", 940, 54); line("after midnight.", 1010, 54) } == Kind.CREDITS)
        assertFalse("one title line", look { line("THREE YEARS LATER", 560, 64) } == Kind.CREDITS)
        assertFalse("a lit face", look(colour = Color.rgb(150, 110, 90)) { oval(800, 250, 320, 460) } == Kind.CREDITS)
        assertFalse("street lamps", look { val r = java.util.Random(3); repeat(60) { oval(r.nextInt(1900), r.nextInt(900), 14, 14) } } == Kind.CREDITS)
        assertFalse("lit windows", look { val r = java.util.Random(4); repeat(220) { box(r.nextInt(1900), 250 + r.nextInt(700), 16, 24) } } == Kind.CREDITS)
        assertEquals("daylight", Kind.SCENE, look(Color.rgb(120, 140, 160)) { line("SHOP", 500, 90) })
    }

    @Test fun tenSecondsToBeSure() {
        val c = CreditsLook.Watch()
        repeat(5) { assertFalse(c.add(Kind.CREDITS)) }
        assertFalse("a gap between cards", c.add(Kind.UNSURE))
        assertTrue(c.add(Kind.CREDITS))
        assertTrue("a gap or a logo doesn't end them", c.add(Kind.UNSURE)); assertTrue(c.add(Kind.SCENE))
        assertFalse("the story is back", c.add(Kind.SCENE))
        assertFalse("starts over", c.add(Kind.CREDITS))
    }

    @Test fun onlyNearTheEnd() {
        assertEquals(3_300_000, CreditsLook.lookFrom(3_600_000))
        assertEquals(1_000_000, CreditsLook.lookFrom(1_200_000))
        assertEquals(Long.MAX_VALUE, CreditsLook.lookFrom(300_000))
    }

    /** Frames of real films, when CREDITS_FRAMES names a folder of them (one folder per film, files named by time). */
    @Test fun realFilms() {
        val dir = System.getenv("CREDITS_FRAMES")?.let(::File); assumeTrue(dir != null)
        for (film in dir!!.listFiles()!!.filter { it.isDirectory }.sorted()) {
            val out = film.listFiles()!!.filter { it.extension == "png" }.sorted().map { f ->
                f.nameWithoutExtension to kindOf(BitmapFactory.decodeFile(f.path))
            }
            println("FILM ${film.name}: ${out.size} frames, credits at " + out.filter { it.second == Kind.CREDITS }.joinToString(" ") { it.first })
        }
    }
}
