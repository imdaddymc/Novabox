package com.novabox.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Lodestar splash ("Compass Dial"): the gold compass star inside a dial marked N, E, S and W, with a gold arc
 * sweeping round while the app starts. Flat since 2.15, in the colours of the scheme in use. Kept well inside the screen edges because some TVs (Hussain's TCL) overscan.
 * [status] is a small line under the wordmark, shown only while connecting takes a while.
 */
@Composable
fun SplashScreen(status: String? = null) {
    val intro = remember { Animatable(0f) }
    LaunchedEffect(Unit) { intro.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    val spin = rememberInfiniteTransition(label = "dial")
    val sweep by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    val scheme = Palette.scheme
    val measurer = rememberTextMeasurer()

    Box(
        Modifier.fillMaxSize().background(scheme.bg),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Canvas(Modifier.size(330.dp)) {
                drawDial(scheme, intro.value, sweep, measurer)
            }
            Spacer(Modifier.height(22.dp))
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = Palette.text)) { append("Lode") }
                    withStyle(SpanStyle(color = Palette.accent)) { append("star") }
                },
                fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp,
                modifier = Modifier.alpha(((intro.value - 0.3f) / 0.7f).coerceIn(0f, 1f)),
            )
            Spacer(Modifier.height(10.dp))
            // Always takes its line, so the logo doesn't jump when the status appears.
            Text(status ?: " ", color = Palette.muted, fontSize = 15.sp, maxLines = 1)
        }
    }
}

private fun DrawScope.drawDial(s: Scheme, intro: Float, sweep: Float, measurer: TextMeasurer) {
    val c = center
    val u = size.minDimension / 330f // 1 unit = 1dp at full size
    val ring = 130f * u

    // Dial: a faint ring and 120 ticks, gold at the four points.
    drawCircle(s.muted.copy(alpha = 0.18f * intro), ring + 6f * u, c, style = Stroke(1f * u))
    for (i in 0 until 120) {
        val a = Math.toRadians(-90.0 + i * 3).toFloat()
        val big = i % 30 == 0
        val mid = i % 10 == 0
        val len = (if (big) 15f else if (mid) 9f else 4.5f) * u
        val dir = Offset(cos(a), sin(a))
        drawLine(
            if (big) s.accent.copy(alpha = intro) else s.muted.copy(alpha = 0.45f * intro),
            c + dir * ring, c + dir * (ring - len),
            strokeWidth = (if (big) 2f else 1f) * u, cap = StrokeCap.Round,
        )
    }
    // N E S W
    val labels = listOf("N" to -90.0, "E" to 0.0, "S" to 90.0, "W" to 180.0)
    for ((l, deg) in labels) {
        val a = Math.toRadians(deg).toFloat()
        val layout = measurer.measure(l, TextStyle(color = if (l == "N") s.accent else s.muted, fontSize = (17f * u / density).sp, fontWeight = FontWeight.Bold))
        val p = c + Offset(cos(a), sin(a)) * (ring + 22f * u)
        drawText(layout, topLeft = p - Offset(layout.size.width / 2f, layout.size.height / 2f), alpha = intro)
    }
    // The loading arc.
    val arcR = ring + 11f * u
    rotate(sweep - 90f, c) {
        drawArc(
            s.accent.copy(alpha = intro),
            startAngle = 0f, sweepAngle = 70f, useCenter = false,
            topLeft = c - Offset(arcR, arcR), size = Size(arcR * 2, arcR * 2),
            style = Stroke(3f * u, cap = StrokeCap.Round),
        )
    }
    // The star scales up into place.
    scale(0.82f + 0.18f * intro, c) { drawStar(c, 85f * u, s.mark, s.bg, intro) }
}

/**
 * The Lodestar mark (2.15): a flat eight-point star in one colour, long points N/E/S/W, with a play shape cut out.
 * [r] is the length of the long points. Same shape as res/drawable/ic_launcher_foreground.xml.
 */
private fun DrawScope.drawStar(c: Offset, r: Float, colour: Color, cutOut: Color, alpha: Float = 1f) {
    val k = r / 48f
    fun star(long: Float, short: Float, turn: Double) = Path().apply {
        for (i in 0 until 8) {
            val a = Math.toRadians(-90.0 + turn + i * 45).toFloat()
            val p = c + Offset(cos(a), sin(a)) * ((if (i % 2 == 0) long else short) * k)
            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        }
        close()
    }
    // The inner corners are 9 (8) units in on both axes, so 9 * sqrt(2) from the middle.
    drawPath(star(48f, 12.73f, 0.0), colour, alpha = alpha)
    drawPath(star(31f, 11.31f, 45.0), colour, alpha = alpha)
    drawCircle(colour, 19f * k, c, alpha = alpha)
    drawPath(Path().apply { moveTo(c.x - 7f * k, c.y - 11f * k); lineTo(c.x - 7f * k, c.y + 11f * k); lineTo(c.x + 12f * k, c.y); close() }, cutOut, alpha = alpha)
}

/** The mark in the scheme's colour; [cutOut] is the colour it sits on. */
@Composable
fun LodestarMark(size: androidx.compose.ui.unit.Dp, cutOut: Color) {
    val colour = Palette.scheme.mark
    Canvas(Modifier.size(size).semantics { contentDescription = "Lodestar" }) { drawStar(center, this.size.minDimension / 2f, colour, cutOut) }
}
