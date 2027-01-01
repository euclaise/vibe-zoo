package garden.goalgardens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import kotlin.math.sin

/** Vessels are drawn in a 100 x 120 box, standing on y = 116. */
private class Shape(val body: Path, val top: Float, val mouth: Offset, val face: Offset, val faceSize: Float)

private val shapes: Map<Vessel, Shape> by lazy {
    mapOf(
        Vessel.Bottle to Shape(Path().apply {
            moveTo(38f, 14f); lineTo(38f, 27f); cubicTo(38f, 39f, 14f, 39f, 14f, 60f); lineTo(14f, 96f)
            quadraticTo(14f, 116f, 34f, 116f); lineTo(66f, 116f); quadraticTo(86f, 116f, 86f, 96f); lineTo(86f, 60f)
            cubicTo(86f, 39f, 62f, 39f, 62f, 27f); lineTo(62f, 14f); close()
        }, 30f, Offset(50f, 12f), Offset(50f, 78f), 40f),
        Vessel.Can to Shape(Path().apply {
            addRoundRect(RoundRect(Rect(16f, 36f, 74f, 116f), CornerRadius(17f)))
        }, 42f, Offset(97f, 34f), Offset(45f, 80f), 36f),
        Vessel.Jar to Shape(Path().apply {
            addRoundRect(RoundRect(Rect(13f, 26f, 87f, 116f), CornerRadius(22f)))
        }, 34f, Offset(50f, 18f), Offset(50f, 76f), 42f),
        Vessel.Flask to Shape(Path().apply {
            moveTo(39f, 14f); lineTo(39f, 42f); cubicTo(2f, 54f, 4f, 116f, 50f, 116f); cubicTo(96f, 116f, 98f, 54f, 61f, 42f); lineTo(61f, 14f); close()
        }, 40f, Offset(50f, 12f), Offset(50f, 82f), 40f),
    )
}

/** Where the drink goes in and out, as a fraction of the vessel's box. */
fun Vessel.mouth() = shapes.getValue(this).mouth.let { Offset(it.x / 100f, it.y / 120f) }

/**
 * @param tilt how far the vessel is currently turned, so the drink inside can stay level
 * @param slosh wave height, 0..1
 */
fun DrawScope.vessel(kind: Vessel, tint: Tint, fill: Float, slosh: Float, time: Float, tilt: Float, done: Boolean, blink: Boolean = false, small: Boolean = false) {
    val s = shapes.getValue(kind)
    val k = size.height / 120f
    scale(k, Offset.Zero) {
        val rim = Color(0xFFF7FCFF)
        if (kind == Vessel.Can) {
            drawPath(Path().apply { moveTo(20f, 98f); cubicTo(-12f, 90f, -8f, 38f, 24f, 46f) }, lerp(tint.light, rim, .45f), style = Stroke(7f, cap = StrokeCap.Round))
            drawPath(Path().apply { moveTo(70f, 92f); quadraticTo(84f, 84f, 91f, 42f) }, lerp(tint.light, rim, .45f), style = Stroke(9f, cap = StrokeCap.Round))
            rotate(18f, Offset(93f, 38f)) { drawRoundRect(lerp(tint.main, rim, .35f), Offset(82f, 32f), Size(22f, 8f), CornerRadius(4f)) }
        }
        drawPath(s.body, Color(0xFFE9F7FF).copy(alpha = if (small) .9f else .82f))
        clipPath(s.body) {
            if (fill > .003f) rotate(-tilt, Offset(50f, 72f)) {
                val f = fill.coerceIn(0f, 1f)
                val y = 116f - (116f - s.top) * f
                val wave = Path().apply {
                    moveTo(-90f, y)
                    var x = -90f
                    while (x <= 190f) { lineTo(x, y + sin(x * .075f + time * 3.2f) * (1.1f + 6f * slosh) + sin(x * .13f - time * 5f) * 2.4f * slosh); x += 5f }
                    lineTo(190f, 230f); lineTo(-90f, 230f); close()
                }
                drawPath(wave, Brush.verticalGradient(listOf(tint.main, lerp(tint.main, tint.deep, .75f)), y, 118f))
                if (!small) {
                    drawPath(wave, tint.light, style = Stroke(2.4f))
                    for (i in 0 until 5) {
                        val t = (time * (.10f + .03f * i) + i * .37f) % 1f
                        val by = 114f - (114f - y - 5f) * t
                        if (by > y + 3f) drawCircle(Color.White.copy(alpha = .42f * (1 - t)), 1.5f + i % 3, Offset(24f + i * 13f + sin(time + i) * 2.5f, by))
                    }
                }
            }
            // A soft shine down the left side of the glass.
            if (!small) drawLine(Color.White.copy(alpha = .6f), Offset(24f, 66f), Offset(24f, 92f), 5f, StrokeCap.Round)
        }
        drawPath(s.body, rim, style = Stroke(if (small) 6f else 3.6f, join = StrokeJoin.Round))
        when (kind) {
            Vessel.Jar -> drawRoundRect(tint.deep, Offset(17f, 13f), Size(66f, 15f), CornerRadius(6f))
            Vessel.Can -> drawRoundRect(rim, Offset(14f, 32f), Size(62f, 9f), CornerRadius(4.5f))
            else -> drawRoundRect(rim, Offset(34f, 9f), Size(32f, 9f), CornerRadius(4.5f))
        }
        if (!small) {
            face(s.face, s.faceSize, if (done) Mood.Happy else if (fill > .02f) Mood.Awake else Mood.Asleep, blink)
            if (done && tilt == 0f) {
                // A finished day wears a sprout.
                val base = if (kind == Vessel.Can) Offset(45f, 33f) else Offset(50f, if (kind == Vessel.Jar) 14f else 10f)
                val sw = sin(time * 2f) * 4f
                drawLine(Color(0xFF4FAE62), base, base - Offset(0f, 9f), 3f, StrokeCap.Round)
                for (side in listOf(-1f, 1f)) rotate(side * 56f + sw, base - Offset(0f, 8f)) {
                    drawOval(if (side < 0) Color(0xFF6CC777) else Color(0xFF5DB765), base - Offset(4.5f, 24f), Size(9f, 17f))
                }
            }
        }
    }
}
