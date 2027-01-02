package com.novabox.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.novabox.tv.data.EpgEntry

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(Palette.track, RoundedCornerShape(2.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).background(Palette.accent, RoundedCornerShape(2.dp)))
    }
}

fun EpgEntry.isLive(now: Long = System.currentTimeMillis()) = start in 1..now && end > now
fun EpgEntry.progress(now: Long = System.currentTimeMillis()) = if (end > start) (now - start).toFloat() / (end - start) else 0f
fun List<EpgEntry>.currentProgramme() = firstOrNull { it.isLive() } ?: firstOrNull()
