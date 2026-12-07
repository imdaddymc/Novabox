package com.novabox.tv.player

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Undo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.novabox.tv.ui.NovaButton
import com.novabox.tv.ui.Palette
import com.novabox.tv.ui.RowGap

/**
 * Live channels whose picture isn't the TV's shape (4:3, or squeezed) can be stretched to fill the
 * screen (2.0.2). The choice is remembered per channel.
 */
object FitScreen {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("fit_screen", Context.MODE_PRIVATE)
    fun isOn(ctx: Context, channelId: String) = prefs(ctx).getBoolean(channelId, false)
    fun set(ctx: Context, channelId: String, on: Boolean) = prefs(ctx).edit().apply { if (on) putBoolean(channelId, true) else remove(channelId) }.apply()

    /** True when a [w]×[h] picture (with [pixelRatio]) is visibly another shape than a [screenW]×[screenH] screen. */
    fun mismatch(w: Int, h: Int, pixelRatio: Float, screenW: Float, screenH: Float): Boolean {
        if (w <= 0 || h <= 0 || screenW <= 0f || screenH <= 0f) return false
        val video = w * (if (pixelRatio > 0f) pixelRatio else 1f) / h
        val screen = screenW / screenH
        return kotlin.math.abs(video - screen) / screen > 0.06f
    }
}

/** The corner hint: "OK: fit to screen" (or, when already fitted, "OK: original shape"). */
@Composable
internal fun FitOffer(fitted: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.background(Color(0xE6111641), RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.AspectRatio, null, Modifier.padding(end = 10.dp), tint = Palette.gold)
        Text(
            if (fitted) "Stretched to fill your screen  ·  OK: original shape" else "This channel doesn't fill your screen  ·  OK: fit to screen",
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
        )
    }
}

/** Asked for 5 seconds after the shape changes: keep it, or go back. Keeps it if nothing is pressed. */
@Composable
internal fun FitConfirm(onKeep: () -> Unit, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    var left by remember { mutableIntStateOf(5) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60); runCatching { fr.requestFocus() }
        while (left > 0) { kotlinx.coroutines.delay(1000); left-- }
        onKeep()
    }
    Column(modifier.width(460.dp).background(Color(0xF0111641), RoundedCornerShape(22.dp)).padding(24.dp)) {
        Text("Keep this picture shape?", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Text("Keeping it in $left s", fontSize = 14.sp, color = Palette.muted)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = RowGap) {
            NovaButton("Keep", onKeep, Modifier.focusRequester(fr), icon = Icons.Filled.Check, primary = true)
            NovaButton("Go back", onUndo, icon = Icons.Filled.Undo)
        }
    }
}
