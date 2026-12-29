package com.novabox.tv.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.tv.material3.Text
import com.novabox.tv.ui.FocusSurface
import com.novabox.tv.ui.Palette

/**
 * Sound out of step with the picture (2.11). [ms] is how much later (above 0) or earlier (below 0) the
 * sound playing now is heard. What the viewer sets is remembered per channel, show or film, over a
 * general value for a TV or soundbar that is always off. It stays on this TV: it isn't synced.
 */
object AudioDelay {
    const val STEP_MS = 50
    const val MAX_MS = 3000
    private const val ALL = "all"

    /** Read by the player's own thread. One for the whole app: only one full player has sound at a time. */
    @Volatile var ms = 0

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("audio_delay", Context.MODE_PRIVATE)
    fun general(ctx: Context) = prefs(ctx).getInt(ALL, 0)
    fun get(ctx: Context, key: String?) = if (key == null) general(ctx) else prefs(ctx).getInt("k:$key", general(ctx))

    /** Remembers [ms] for [key]; the same as the general value needs no entry of its own. */
    fun set(ctx: Context, key: String?, ms: Int) {
        if (key == null) return
        prefs(ctx).edit().apply { if (ms == general(ctx)) remove("k:$key") else putInt("k:$key", ms) }.apply()
    }

    /** Makes [ms] the value for everything that has none of its own; [key] follows it from now on. */
    fun setGeneral(ctx: Context, key: String?, ms: Int) =
        prefs(ctx).edit().putInt(ALL, ms).apply { if (key != null) remove("k:$key") }.apply()
}

/**
 * Moves the picture against the sound. The picture follows the sound's clock, so a clock that reads
 * ahead of what is heard has the picture ahead too: the sound is late by that much. No sound is cut or
 * padded, so it also works for Dolby sent undecoded, and a change takes effect at once: the picture
 * skips a little, or holds until the sound catches up.
 */
@OptIn(UnstableApi::class)
internal class DelayedAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val us = super.getCurrentPositionUs(sourceEnded)
        return if (us == AudioSink.CURRENT_POSITION_NOT_SET) us else us + AudioDelay.ms * 1000L
    }
}

/** "Sound timing" in the Audio panel: ◀ ▶ move the sound, holding goes on moving it, OK is done. */
@Composable
internal fun SoundTiming(ms: Int, focus: FocusRequester, onChange: (Int) -> Unit, onDone: () -> Unit) {
    FocusSurface(
        onClick = onDone, focusedScale = 1.02f,
        modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
            val dir = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> return@onPreviewKeyEvent false }
            if (e.type == KeyEventType.KeyDown) {
                val step = AudioDelay.STEP_MS * if (e.nativeKeyEvent.repeatCount > 10) 2 else 1
                onChange((ms + dir * step).coerceIn(-AudioDelay.MAX_MS, AudioDelay.MAX_MS))
            }
            true
        },
    ) { focused ->
        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("◀", fontSize = 16.sp)
                Text(if (ms == 0) "In step" else "Sound ${shiftLabel(ms.toLong())}", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text("▶", fontSize = 16.sp)
            }
            Row(Modifier.padding(top = 3.dp)) {
                val c = if (focused) Palette.onFocusMuted else Palette.muted
                Text("Earlier", Modifier.weight(1f), fontSize = 12.sp, color = c)
                Text("Later", fontSize = 12.sp, color = c)
            }
        }
    }
}
