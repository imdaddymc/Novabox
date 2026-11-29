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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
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

private val Navy = Color(0xFF101A38)
private val Dial = Color(0xFF8FA0D8)
private val GoldLight = Color(0xFFFFE3A0)
private val GoldDeep = Color(0xFFFFB547)

/**
 * The Lodestar splash ("Compass Dial"): the gold compass star inside a dial marked N, E, S and W, with a gold arc
 * sweeping round while the app starts. Kept well inside the screen edges because some TVs (Hussain's TCL) overscan.
 * [status] is a small line under the wordmark, shown only while connecting takes a while.
 */
@Composable
fun SplashScreen(status: String? = null) {
    val intro = remember { Animatable(0f) }
    LaunchedEffect(Unit) { intro.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    val spin = rememberInfiniteTransition(label = "dial")
    val sweep by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    val glow by spin.animateFloat(0.75f, 1f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glow")
    val measurer = rememberTextMeasurer()

    Box(
        Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF16214A), Color(0xFF070B1C)), radius = 1400f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Canvas(Modifier.size(330.dp)) {
                drawDial(intro.value, sweep, glow, measurer)
            }
            Spacer(Modifier.height(22.dp))
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.White)) { append("LODE") }
                    withStyle(SpanStyle(color = Palette.gold)) { append("STAR") }
                },
                fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 13.sp,
                modifier = Modifier.alpha(((intro.value - 0.3f) / 0.7f).coerceIn(0f, 1f)),
            )
            Spacer(Modifier.height(10.dp))
            // Always takes its line, so the logo doesn't jump when the status appears.
            Text(status ?: " ", color = Palette.muted, fontSize = 15.sp, maxLines = 1)
        }
    }
}

private fun DrawScope.drawDial(intro: Float, sweep: Float, glow: Float, measurer: TextMeasurer) {
    val c = center
    val u = size.minDimension / 330f // 1 unit = 1dp at full size
    val ring = 130f * u

    // Warm glow behind the star.
    drawCircle(
        Brush.radialGradient(listOf(Palette.gold.copy(alpha = 0.22f * glow * intro), Color.Transparent), c, 115f * u),
        radius = 115f * u, center = c,
    )
    // Dial: a faint ring and 120 ticks, gold at the four points.
    drawCircle(Dial.copy(alpha = 0.18f * intro), ring + 6f * u, c, style = Stroke(1f * u))
    for (i in 0 until 120) {
        val a = Math.toRadians(-90.0 + i * 3).toFloat()
        val big = i % 30 == 0
        val mid = i % 10 == 0
        val len = (if (big) 15f else if (mid) 9f else 4.5f) * u
        val dir = Offset(cos(a), sin(a))
        drawLine(
            if (big) Palette.gold.copy(alpha = intro) else Dial.copy(alpha = 0.45f * intro),
            c + dir * ring, c + dir * (ring - len),
            strokeWidth = (if (big) 2f else 1f) * u, cap = StrokeCap.Round,
        )
    }
    // N E S W
    val labels = listOf("N" to -90.0, "E" to 0.0, "S" to 90.0, "W" to 180.0)
    for ((l, deg) in labels) {
        val a = Math.toRadians(deg).toFloat()
        val layout = measurer.measure(l, TextStyle(color = if (l == "N") Palette.gold else Dial, fontSize = (17f * u / density).sp, fontWeight = FontWeight.Bold))
        val p = c + Offset(cos(a), sin(a)) * (ring + 22f * u)
        drawText(layout, topLeft = p - Offset(layout.size.width / 2f, layout.size.height / 2f), alpha = intro)
    }
    // The loading arc, a gold tail that fades in towards its head.
    val arcR = ring + 11f * u
    rotate(sweep - 90f, c) {
        drawArc(
            Brush.sweepGradient(0f to Color.Transparent, (100f / 360f) to Palette.gold.copy(alpha = 0.95f * intro), 1f to Color.Transparent, center = c),
            startAngle = 0f, sweepAngle = 100f, useCenter = false,
            topLeft = c - Offset(arcR, arcR), size = Size(arcR * 2, arcR * 2),
            style = Stroke(3f * u, cap = StrokeCap.Butt),
        )
    }
    // The star scales up into place.
    scale(0.82f + 0.18f * intro, c) { drawStar(c, 85f * u, intro) }
}

/** The Lodestar mark: eight-point star (long points N/E/S/W), navy hub and a white play button. Same geometry as logo/src/names.py ls1. */
private fun DrawScope.drawStar(c: Offset, r: Float, alpha: Float) {
    val k = r / 38f
    val path = Path()
    for (i in 0 until 16) {
        val a = Math.toRadians(-90.0 + i * 22.5).toFloat()
        val rr = r * (if (i % 4 == 0) 1f else if (i % 2 == 0) 22f / 38f else 9f / 38f)
        val p = c + Offset(cos(a), sin(a)) * rr
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    path.close()
    val gold = Brush.verticalGradient(listOf(GoldLight, GoldDeep), c.y - r, c.y + r)
    drawPath(path, gold, alpha = alpha)
    drawPath(path, gold, alpha = alpha, style = Stroke(2f * k, join = StrokeJoin.Round))
    drawCircle(Navy.copy(alpha = alpha), 11f * k, c)
    val play = Path().apply {
        moveTo(c.x - 3.5f * k, c.y - 6f * k); lineTo(c.x - 3.5f * k, c.y + 6f * k); lineTo(c.x + 6f * k, c.y); close()
    }
    drawPath(play, Color.White, alpha = alpha)
    drawPath(play, Color.White, alpha = alpha, style = Stroke(2f * k, join = StrokeJoin.Round))
}
