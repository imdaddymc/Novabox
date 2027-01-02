package com.novabox.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Lodestar's movement (2.16): short, and only ever drawn. Nothing here lays a page out again while it moves,
 * and the remote works all the way through, so a slow TV stays quick.
 */
internal object Motion {
    /** A new page or tab appearing. */
    const val PAGE_MS = 180
    /** A menu folding in or out, with the page moving over. */
    const val SLIDE_MS = 200
    /** The highlight arriving on a button, and leaving it. */
    const val FOCUS_IN_MS = 90
    const val FOCUS_OUT_MS = 140
}

/**
 * Fades the content in, rising [rise], each time [key] changes. The fade is the page's own background drawn
 * over it thinner and thinner, which costs a TV far less than a see-through page.
 */
@Composable
internal fun Modifier.appear(key: Any?, rise: Dp = 10.dp): Modifier {
    val shown = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { shown.animateTo(1f, tween(Motion.PAGE_MS, easing = FastOutSlowInEasing)) }
    val cover = Palette.bg
    return this
        .drawWithContent { drawContent(); if (shown.value < 1f) drawRect(cover, alpha = 1f - shown.value) }
        .graphicsLayer { translationY = (1f - shown.value) * rise.toPx() }
}

/** Where something that now belongs at [x] is drawn while it gets there. */
@Composable
internal fun sliding(x: Dp): State<Dp> = animateDpAsState(x, tween(Motion.SLIDE_MS, easing = FastOutSlowInEasing), label = "slide")

/** A menu at the left, drawn only as far as [edge] while it folds in or out. */
internal fun Modifier.revealTo(edge: State<Dp>): Modifier = drawWithContent { clipRect(right = edge.value.toPx()) { this@drawWithContent.drawContent() } }

/** For a page whose left edge has jumped to [x]: draws it sliding over from where it was ([at], from [sliding]). */
internal fun Modifier.slideTo(x: Dp, at: State<Dp>): Modifier = graphicsLayer { translationX = (at.value - x).toPx() }
