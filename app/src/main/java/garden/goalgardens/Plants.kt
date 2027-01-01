package garden.goalgardens

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/*
 * Every plant is drawn with its foot at (0,0), growing up (negative y), about 200 units tall when
 * full grown. Nothing here knows about goals: a [Pose] says what state the plant is in.
 */

enum class Mood { Asleep, Awake, Happy }

class Pose(
    /** 0 = just planted, 1 = full height. */
    val growth: Float,
    /** 0 = bud, 1 = open. Springs past 1 while opening. */
    val bloom: Float,
    /** One value per day of the week (or per week of the month, for trees), 0..1. */
    val parts: List<Float>,
    /** How far past the goal: 0 = just reached, 1 = doubled. */
    val extra: Float = 0f,
    /** -1..1 */
    val sway: Float = 0f,
    val blink: Boolean = false,
    /** Far away: skip small details. */
    val simple: Boolean = false,
) {
    val full get() = parts.count { it >= 1f }
}

private val ink = Color(0xFF3B2A3A)
private const val TAU = (2 * PI).toFloat()

fun DrawScope.face(at: Offset, size: Float, mood: Mood, blink: Boolean = false, color: Color = ink) {
    val eye = size * .30f
    val w = size * .085f
    val line = Stroke(w, cap = StrokeCap.Round)
    for (s in listOf(-1f, 1f)) {
        val c = at + Offset(eye * s, 0f)
        when {
            mood == Mood.Happy -> drawArc(color, 200f, 140f, false, c - Offset(size * .11f, size * .06f), Size(size * .22f, size * .2f), style = line)
            mood == Mood.Asleep || blink -> drawArc(color, 20f, 140f, false, c - Offset(size * .1f, size * .1f), Size(size * .2f, size * .16f), style = line)
            else -> {
                drawOval(color, c - Offset(size * .08f, size * .1f), Size(size * .16f, size * .2f))
                drawCircle(Color.White, size * .03f, c + Offset(size * .02f, -size * .045f))
            }
        }
        drawOval(Color(0x77FF7F9C), at + Offset(s * size * .47f - size * .1f, size * .1f), Size(size * .2f, size * .12f))
    }
    val m = if (mood == Mood.Happy) .17f else .1f
    if (mood == Mood.Asleep) drawCircle(color, size * .04f, at + Offset(0f, size * .16f))
    else drawArc(color, 15f, 150f, false, at + Offset(-size * m, size * (.1f - m * .3f)), Size(size * m * 2, size * m * 1.5f), style = line)
}

private fun petalPath(shape: Petal, len: Float, wide: Float) = Path().apply {
    moveTo(0f, 0f)
    when (shape) {
        Petal.Round -> { cubicTo(-wide, -len * .3f, -wide, -len, 0f, -len); cubicTo(wide, -len, wide, -len * .3f, 0f, 0f) }
        Petal.Pointy -> { cubicTo(-wide * 1.1f, -len * .35f, -wide * .6f, -len * .85f, 0f, -len * 1.08f); cubicTo(wide * .6f, -len * .85f, wide * 1.1f, -len * .35f, 0f, 0f) }
        Petal.Heart -> {
            cubicTo(-wide * .8f, -len * .3f, -wide * 1.5f, -len * 1.05f, -wide * .4f, -len * 1.05f)
            quadraticTo(-wide * .05f, -len * 1.03f, 0f, -len * .86f)
            quadraticTo(wide * .05f, -len * 1.03f, wide * .4f, -len * 1.05f)
            cubicTo(wide * 1.5f, -len * 1.05f, wide * .8f, -len * .3f, 0f, 0f)
        }
        Petal.Ruffled -> {
            cubicTo(-wide * .7f, -len * .3f, -wide * 1.2f, -len * .7f, -wide * .75f, -len * .92f)
            quadraticTo(-wide * .45f, -len * 1.1f, -wide * .2f, -len * .97f)
            quadraticTo(0f, -len * 1.12f, wide * .2f, -len * .97f)
            quadraticTo(wide * .45f, -len * 1.1f, wide * .75f, -len * .92f)
            cubicTo(wide * 1.2f, -len * .7f, wide * .7f, -len * .3f, 0f, 0f)
        }
    }
    close()
}

private fun DrawScope.leaf(at: Offset, angle: Float, len: Float, color: Color, vein: Color?) {
    if (len < 1f) return
    translate(at.x, at.y) {
        rotate(angle, Offset.Zero) {
            drawPath(petalPath(Petal.Pointy, len, len * .42f), color)
            if (vein != null) drawLine(vein, Offset(0f, -len * .12f), Offset(0f, -len * .72f), len * .05f, StrokeCap.Round)
        }
    }
}

/** A stem from the ground, returning a function that finds points along it. */
private fun DrawScope.stem(h: Float, sway: Float, wide: Float, color: Color): (Float) -> Offset {
    val c = Offset(-h * .09f, -h * .5f)
    val top = Offset(sway * h * .07f, -h)
    drawPath(Path().apply { moveTo(0f, 0f); quadraticTo(c.x, c.y, top.x, top.y) }, color, style = Stroke(wide, cap = StrokeCap.Round))
    return { t -> Offset(2 * (1 - t) * t * c.x + t * t * top.x, 2 * (1 - t) * t * c.y + t * t * top.y) }
}

private fun mood(p: Pose) = when {
    p.bloom > .5f -> Mood.Happy
    p.growth > .02f -> Mood.Awake
    else -> Mood.Asleep
}

fun DrawScope.shadow(w: Float) = drawOval(Color(0x22102030), Offset(-w / 2, -w * .11f), Size(w, w * .24f))

/** Draws the week's (or month's) plant for a goal. */
fun DrawScope.plant(biome: Biome, kind: GoalKind, tint: Tint, v: Variation, p: Pose) {
    val w = biome.world
    when (kind) {
        GoalKind.Checklist -> arch(w, tint, v, p)
        GoalKind.Habit -> petalFlower(w, tint, v, p)
        GoalKind.Weekly -> tree(w, tint, v, p)
        GoalKind.Amount -> when (biome) {
            Biome.Meadow -> sunflower(w, tint, v, p)
            Biome.Desert -> cactus(w, tint, v, p)
            Biome.Glow -> mushroom(tint, v, p)
            Biome.Pond -> scale(1.28f, Offset.Zero) { lotus(w, tint, v, p) }
        }
    }
}

private fun DrawScope.flowerHead(at: Offset, r: Float, open: Float, tint: Tint, v: Variation, face: Mood?, blink: Boolean, gold: Float, simple: Boolean) {
    val main = v.petalColor(tint.main)
    translate(at.x, at.y) {
        if (gold > 0f) drawCircle(Brush.radialGradient(listOf(Color(0x99FFF3B0), Color(0x00FFF3B0)), Offset.Zero, r * 2.3f), r * 2.3f, Offset.Zero)
        val n = if (simple) 8 else v.petals
        val len = r * open.coerceAtLeast(.05f)
        fun ring(off: Float, l: Float, c: Color) {
            val path = petalPath(v.petal, l, l * if (simple) .5f else when (v.petal) { Petal.Heart -> .2f; Petal.Ruffled -> .23f; else -> .27f })
            for (i in 0 until n) rotate(360f * (i + off) / n, Offset.Zero) { drawPath(path, c) }
        }
        ring(.5f, len * 1.02f, lerp(tint.deep, main, .1f))
        ring(0f, len, main)
        if ((v.double || gold > .25f) && !simple) ring(.5f, len * .72f, lerp(main, v.tip(tint.light), .6f))
        else if (v.stripes && !simple) for (i in 0 until n) rotate(360f * i / n, Offset.Zero) {
            drawLine(v.tip(tint.deep).copy(alpha = .5f), Offset(0f, -len * .45f), Offset(0f, -len * .72f), len * .035f, StrokeCap.Round)
        }
        val c = r * .46f
        drawCircle(lerp(v.center, Color.Black, .12f), c * 1.06f, Offset(0f, c * .06f))
        drawCircle(lerp(v.center, Color.White, .36f), c, Offset.Zero)
        if (!simple && face != null) {
            for (i in 0 until 14) { val a = TAU * i / 14; drawCircle(v.center, c * .06f, Offset(cos(a), sin(a)) * (c * .86f)) }
            face(Offset(0f, -c * .1f), c * 1.25f, face, blink)
        }
    }
}

private fun DrawScope.sunflower(w: World, tint: Tint, v: Variation, p: Pose) {
    val g = p.growth.coerceIn(0f, 1f)
    val h = 26f + 122f * g
    shadow(40f + 40f * g)
    val at = stem(h, p.sway, 5f + 4f * g, w.leafDeep)
    // First two leaves are always there; each full day adds another big one.
    leaf(at(.08f), -62f + p.sway * 3, 15f + 9f * g, w.leaf, null)
    leaf(at(.08f), 62f + p.sway * 3, 15f + 9f * g, w.leaf, null)
    var k = 0
    p.parts.forEach { f ->
        if (f >= 1f) {
            k++
            val t = .12f + .11f * k
            val side = if (k % 2 == 0) 1 else -1
            leaf(at(t.coerceAtMost(.86f)), side * (58f - k * 2) + p.sway * 4, (20f + 14f * g), if (k % 3 == 0) lerp(w.leaf, Color.White, .15f) else w.leaf, if (p.simple) null else w.leafDeep)
        }
    }
    val top = at(1f)
    if (p.bloom <= .01f) {
        val r = 9f + 13f * g
        // A sleepy bud with a peek of petals.
        if (g > .3f) rotate(p.sway * 4, top) {
            for (a in listOf(-26f, 0f, 26f)) translate(top.x, top.y - r * .5f) { rotate(a, Offset.Zero) { drawPath(petalPath(Petal.Round, r * (1.0f + .5f * g), r * .42f), v.petalColor(tint.main)) } }
        }
        drawCircle(w.leaf, r, top - Offset(0f, r * .4f))
        leaf(top + Offset(-r * .7f, r * .2f), -28f, r * 1.25f, w.leafDeep, null)
        leaf(top + Offset(r * .7f, r * .2f), 28f, r * 1.25f, w.leafDeep, null)
        drawCircle(lerp(w.leaf, Color.White, .12f), r * .86f, top - Offset(0f, r * .35f))
        if (!p.simple) face(top - Offset(0f, r * .35f), r * 1.35f, mood(p), p.blink)
    } else flowerHead(top, 47f + 9f * p.extra, p.bloom, tint, v, mood(p), p.blink, p.extra, p.simple)
}

private fun DrawScope.cactus(w: World, tint: Tint, v: Variation, p: Pose) {
    val g = p.growth.coerceIn(0f, 1f)
    val h = 34f + 96f * g
    val r = 15f + 14f * g
    shadow(r * 3f)
    val body = w.leaf
    rotate(p.sway * 1.5f, Offset.Zero) {
        // Each full day adds a little arm (or a bump, once there are four).
        p.parts.filter { it >= 1f }.take(6).forEachIndexed { i, _ ->
            val s = if (i % 2 == 0) -1f else 1f
            val y = -h * (.34f + .17f * (i / 2))
            val len = r * (1.0f - .16f * (i / 2))
            val x = s * (r + len * .62f)
            val thick = Stroke(r * .62f, cap = StrokeCap.Round)
            drawPath(Path().apply { moveTo(s * r * .6f, y); quadraticTo(x, y, x, y - len) }, if (i % 2 == 0) w.leafDeep else lerp(w.leaf, w.leafDeep, .55f), style = thick)
            if (i < 2 && p.bloom > .01f) flowerDot(Offset(x, y - len - r * .3f), r * .34f * p.bloom, tint)
        }
        drawRoundRect(body, Offset(-r, -h), Size(2 * r, h), CornerRadius(r, r))
        drawRoundRect(w.leafDeep.copy(alpha = .28f), Offset(r * .32f, -h * .95f), Size(r * .68f, h * .93f), CornerRadius(r * .6f, r))
        if (!p.simple) {
            for (sx in listOf(-.55f, 0f, .55f)) for (j in 0..(h / 22f).toInt()) {
                val y = -h + 14f + j * 20f + if (sx == 0f) 9f else 0f
                if (y < -6f && abs(y + h * .56f) > r * .75f) drawLine(Color(0xCCFFFFFF), Offset(sx * r - 1.8f, y - 2f), Offset(sx * r + 1.8f, y + 2f), 1.6f, StrokeCap.Round)
            }
            face(Offset(0f, -h * .58f), r * 1.45f, mood(p), p.blink)
        }
        if (p.bloom > .01f) flowerHead(Offset(0f, -h - 6f), 25f + 9f * p.extra, p.bloom, tint, v, null, false, p.extra, p.simple)
        else if (g > .35f) for (a in listOf(-24f, 0f, 24f)) translate(0f, -h + 4f) { rotate(a, Offset.Zero) { drawPath(petalPath(Petal.Round, 20f * g, 6f * g), v.petalColor(tint.main)) } }
    }
}

private fun DrawScope.flowerDot(at: Offset, r: Float, tint: Tint) {
    for (i in 0 until 5) { val a = TAU * i / 5 - TAU / 4; drawCircle(tint.main, r * .55f, at + Offset(cos(a), sin(a)) * (r * .6f)) }
    drawCircle(tint.light, r * .4f, at)
}

private fun DrawScope.mushroom(tint: Tint, v: Variation, p: Pose) {
    val g = p.growth.coerceIn(0f, 1f)
    val open = p.bloom
    val h = 26f + 80f * g
    val sw = 13f + 11f * g
    val cw = (22f + 30f * g) * (1f + .32f * open)
    val ch = (22f + 24f * g) * (1f + .12f * open)
    shadow(sw * 3.2f)
    if (open > .01f) drawCircle(Brush.radialGradient(listOf(tint.light.copy(alpha = .75f * min(open, 1f)), tint.main.copy(alpha = 0f)), Offset(0f, -h), 120f + 40f * p.extra), 120f + 40f * p.extra, Offset(0f, -h))
    rotate(p.sway * 2f, Offset.Zero) {
        val stalk = Color(0xFFFFF4E6)
        drawPath(Path().apply {
            moveTo(-sw * .72f, -h); cubicTo(-sw * .7f, -h * .5f, -sw * 1.25f, -h * .2f, -sw, 0f)
            quadraticTo(0f, sw * .35f, sw, 0f); cubicTo(sw * 1.25f, -h * .2f, sw * .7f, -h * .5f, sw * .72f, -h); close()
        }, stalk)
        drawOval(v.tip(tint.light), Offset(-cw * .92f, -h - ch * .2f), Size(cw * 1.84f, ch * .42f))
        val cap = Path().apply {
            moveTo(-cw, -h); cubicTo(-cw * 1.05f, -h - ch * 1.45f, cw * 1.05f, -h - ch * 1.45f, cw, -h)
            quadraticTo(cw * .98f, -h + ch * .12f, cw * .8f, -h + ch * .06f); quadraticTo(0f, -h - ch * .16f, -cw * .8f, -h + ch * .06f)
            quadraticTo(-cw * .98f, -h + ch * .12f, -cw, -h); close()
        }
        drawPath(cap, Brush.verticalGradient(listOf(v.petalColor(tint.main), tint.deep), -h - ch * 1.1f, -h + ch * .2f))
        // A glowing spot for every full day.
        val spots = listOf(Offset(-.1f, -.72f), Offset(-.58f, -.36f), Offset(.46f, -.56f), Offset(.08f, -.32f), Offset(.76f, -.2f), Offset(-.36f, -.82f), Offset(-.82f, -.12f))
        spots.take(p.full).forEachIndexed { i, s ->
            val r = cw * (.15f - .012f * i)
            drawOval(Color(0xFFFFFBEA), Offset(s.x * cw - r, -h + s.y * ch - r * .8f), Size(r * 2, r * 1.6f))
        }
        if (!p.simple) face(Offset(0f, -h * .5f), sw * 1.5f, mood(p), p.blink)
    }
    if (g > .5f) translate(sw * 1.5f, 1f) { scale(.32f, Offset.Zero) { miniShroom(tint) } }
    if (p.extra > .1f) translate(-sw * 1.7f, 1f) { scale(.42f, Offset.Zero) { miniShroom(tint) } }
}

private fun DrawScope.miniShroom(tint: Tint) {
    drawRoundRect(Color(0xFFFFF4E6), Offset(-12f, -46f), Size(24f, 48f), CornerRadius(12f))
    drawArc(tint.deep, 180f, 180f, true, Offset(-34f, -78f), Size(68f, 68f))
}

private fun DrawScope.lotus(w: World, tint: Tint, v: Variation, p: Pose) {
    val g = p.growth.coerceIn(0f, 1f)
    val bob = p.sway * 1.5f
    if (!p.simple) for (k in 1..2) drawOval(Color.White.copy(alpha = .4f / k), Offset(-34f * k - 14, -9f * k), Size(68f * k + 28, 19f * k), style = Stroke(1.6f))
    // Lily pads: one to start with, one more for every full day.
    val pads = listOf(Offset(0f, 2f), Offset(-46f, 9f), Offset(45f, 6f), Offset(-28f, -13f), Offset(34f, -13f), Offset(-3f, 20f), Offset(-70f, -5f), Offset(68f, -8f))
    pads.take(1 + p.full).forEachIndexed { i, o ->
        val r = if (i == 0) 25f + 10f * g else 17f + 2f * (i % 3)
        val c = o + Offset(0f, if (i % 2 == 0) bob * .4f else -bob * .4f)
        drawOval(w.leafDeep, c + Offset(-r, -r * .4f + 2.5f), Size(r * 2, r * .84f))
        drawArc(lerp(w.leaf, Color.White, .06f * (i % 3)), 20f + i * 47f, 325f, true, c + Offset(-r, -r * .42f), Size(r * 2, r * .84f))
    }
    val open = p.bloom.coerceAtLeast(0f)
    val r = (24f + 26f * g) * (1f + .2f * p.extra)
    val y = -4f - 16f * g + bob
    translate(0f, y) {
        if (p.extra > .1f) drawCircle(Brush.radialGradient(listOf(Color(0x99FFF3B0), Color(0x00FFF3B0)), Offset(0f, -r * .6f), r * 2.2f), r * 2.2f, Offset(0f, -r * .6f))
        fun layer(n: Int, spread: Float, len: Float, c: Color) {
            val path = petalPath(if (v.petal == Petal.Heart) Petal.Ruffled else v.petal, len, len * .32f)
            // Outer petals first so the middle one ends up in front.
            for (i in (0 until n).sortedByDescending { abs(it - (n - 1) / 2f) }) {
                val a = (i - (n - 1) / 2f) / ((n - 1) / 2f) * spread
                rotate(a, Offset.Zero) { drawPath(path, if (i % 2 == 0) c else lerp(c, Color.White, .12f)) }
            }
        }
        val main = v.petalColor(tint.main)
        layer(7, 16f + 66f * open, r * 1.1f, lerp(tint.deep, main, .4f))
        layer(5, 12f + 40f * open, r * 1.16f, main)
        if (v.double || p.extra > .25f) layer(4, 8f + 30f * open, r * .98f, v.tip(tint.light))
        val belly = r * .52f
        drawCircle(lerp(main, Color.White, .42f), belly, Offset(0f, -belly * .72f))
        if (!p.simple) face(Offset(0f, -belly * .82f), belly * 1.45f, mood(p), p.blink)
    }
}

/** Habit: a flower with one petal for each day of the week. */
private fun DrawScope.petalFlower(w: World, tint: Tint, v: Variation, p: Pose) {
    val done = p.parts.sum() / 7f
    val h = 58f + 62f * done.coerceIn(0f, 1f)
    shadow(60f)
    val at = stem(h, -p.sway, 7f, w.leafDeep)
    leaf(at(.3f), -58f - p.sway * 4, 27f, w.leaf, w.leafDeep)
    leaf(at(.42f), 56f - p.sway * 4, 23f, w.leaf, w.leafDeep)
    val top = at(1f)
    val main = v.petalColor(tint.main)
    val len = 35f
    translate(top.x, top.y) {
        rotate(-p.sway * 4, Offset.Zero) {
            if (p.bloom > .01f) {
                val back = petalPath(Petal.Round, len * 1.28f * p.bloom, 12f)
                for (i in 0 until 14) rotate(360f * (i + .5f) / 14, Offset.Zero) { drawPath(back, tint.light) }
            }
            val ghost = petalPath(Petal.Round, len, 15f)
            p.parts.forEachIndexed { i, f ->
                rotate(360f * i / 7, Offset.Zero) {
                    if (f < 1f) {
                        drawPath(ghost, Color.White.copy(alpha = .30f))
                        if (!p.simple) drawPath(ghost, w.leafDeep.copy(alpha = .35f), style = Stroke(1.4f))
                    }
                    if (f > 0f) drawPath(petalPath(Petal.Round, len * f, 15.5f * f), if (i % 2 == 0) main else lerp(main, tint.deep, .22f))
                }
            }
            drawCircle(lerp(tint.light, Color.White, .4f), 17f, Offset.Zero)
            if (!p.simple) face(Offset(0f, -2f), 22f, if (p.bloom > .5f) Mood.Happy else if (done > 0) Mood.Awake else Mood.Asleep, p.blink)
        }
    }
}

/** Checklist: a vine over a garden arch. Each day has a spot that leafs out and then flowers. */
private fun DrawScope.arch(w: World, tint: Tint, v: Variation, p: Pose) {
    val r = 50f
    val post = 72f
    val wood = Color(0xFFE9C9A2); val woodDeep = Color(0xFFC79F78)
    translate(-r, 0f) { shadow(26f) }; translate(r, 0f) { shadow(26f) }
    fun hoop(rr: Float) = Path().apply { moveTo(-rr, 0f); lineTo(-rr, -post); arcTo(Rect(-rr, -post - rr, rr, -post + rr), 180f, 180f, false); lineTo(rr, 0f) }
    if (!p.simple) {
        for (y in listOf(20f, 44f, 68f)) for (s in listOf(-1f, 1f)) drawLine(woodDeep, Offset(s * (r - 7), -y), Offset(s * (r + 7), -y), 3.5f, StrokeCap.Round)
        for (a in listOf(30f, 60f, 90f, 120f, 150f)) { val t = a / 360 * TAU; drawLine(woodDeep, Offset(-cos(t) * (r - 7), -post - sin(t) * (r - 7)), Offset(-cos(t) * (r + 7), -post - sin(t) * (r + 7)), 3.5f, StrokeCap.Round) }
        drawPath(hoop(r - 7), wood, style = Stroke(4.5f, cap = StrokeCap.Round))
        drawPath(hoop(r + 7), wood, style = Stroke(4.5f, cap = StrokeCap.Round))
    } else drawPath(hoop(r), wood, style = Stroke(14f))
    // Seven spots: two up each side, three over the top.
    val spots = listOf(Offset(-r, -26f), Offset(-r, -64f), Offset(-r * .72f, -post - r * .7f), Offset(0f, -post - r), Offset(r * .72f, -post - r * .7f), Offset(r, -64f), Offset(r, -26f))
    spots.forEachIndexed { i, o ->
        val f = p.parts.getOrElse(i) { 0f }
        if (f <= 0f) return@forEachIndexed
        val s = 11f + 9f * f.coerceAtMost(1f)
        for ((k, a) in listOf(-80f, -28f, 24f, 76f, 130f, 200f).withIndex()) if (k < 2 + (4 * f).toInt())
            leaf(o, a + p.sway * 5, s * 1.25f, if (k % 2 == 0) w.leaf else w.leafDeep, null)
        if (f >= 1f) {
            val petal = petalPath(v.petal, 12.5f, 6f)
            translate(o.x, o.y) {
                for (k in 0 until 6) rotate(k * 60f + i * 13f, Offset.Zero) { drawPath(petal, if (i % 2 == 0) v.petalColor(tint.main) else v.tip(tint.light)) }
                drawCircle(lerp(tint.light, Color.White, .5f), 4.6f, Offset.Zero)
            }
        }
    }
    // Goal reached: a little sun-faced lantern hangs in the arch.
    if (p.bloom > .01f) {
        val y = -post - r + 52f + p.sway * 2
        drawLine(woodDeep, Offset(0f, -post - r + 8), Offset(0f, y - 14f), 2.4f)
        drawCircle(Brush.radialGradient(listOf(Color(0xAAFFE78A), Color(0x00FFE78A)), Offset(0f, y), 52f), 52f * p.bloom, Offset(0f, y))
        drawCircle(Color(0xFFFFD968), 19f * p.bloom, Offset(0f, y))
        drawCircle(Color(0xFFFFEDA8), 15f * p.bloom, Offset(0f, y))
        if (!p.simple) face(Offset(0f, y - 2f), 21f * p.bloom, Mood.Happy)
    }
}

/** Weekly: one tree a month, a size bigger and a fruit richer for every week done. */
private fun DrawScope.tree(w: World, tint: Tint, v: Variation, p: Pose) {
    val g = p.parts.sum() / p.parts.size.coerceAtLeast(1)
    val s = .42f + .58f * g
    shadow(100f * s)
    scale(s, Offset.Zero) {
        drawPath(Path().apply {
            moveTo(-15f, 0f); cubicTo(-7f, -20f, -9f, -50f, -7f, -84f); lineTo(7f, -84f); cubicTo(9f, -50f, 7f, -20f, 15f, 0f); quadraticTo(0f, 5f, -15f, 0f); close()
        }, Color(0xFFA9765A))
        rotate(p.sway * 1.6f, Offset(0f, -60f)) {
            val crown = lerp(w.leaf, when (v.season) { 1 -> Color(0xFFFFC4D8); 3 -> Color(0xFFFFB25E); 0 -> Color(0xFFE2F5F0); else -> w.leaf }, if (v.season == 3) .82f else .5f)
            val dark = lerp(crown, w.leafDeep, .4f)
            for (o in listOf(Offset(-38f, -92f), Offset(38f, -92f), Offset(0f, -86f))) drawCircle(dark, 33f, o)
            for (o in listOf(Offset(-30f, -118f), Offset(30f, -118f), Offset(0f, -140f), Offset(0f, -108f))) drawCircle(crown, 37f, o)
            drawCircle(lerp(crown, Color.White, .22f), 17f, Offset(-16f, -146f))
            val fruit = listOf(Offset(-44f, -98f), Offset(42f, -124f), Offset(-20f, -152f), Offset(36f, -88f), Offset(16f, -158f))
            p.parts.forEachIndexed { i, f ->
                if (f > 0f && i < fruit.size) {
                    val o = fruit[i]
                    leaf(o + Offset(2f, -8f * f), 40f, 10f * f, w.leafDeep, null)
                    drawCircle(tint.deep, 10f * f, o); drawCircle(tint.main, 8.6f * f, o - Offset(1f, 1f)); drawCircle(Color(0x99FFFFFF), 2.4f * f, o - Offset(3.4f, 3.6f))
                }
            }
            if (!p.simple) face(Offset(0f, -112f), 38f, if (p.bloom > .5f) Mood.Happy else if (g > 0) Mood.Awake else Mood.Asleep, p.blink)
        }
    }
}
