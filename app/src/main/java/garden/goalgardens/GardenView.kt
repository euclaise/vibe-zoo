package garden.goalgardens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** One place in a plot: a goal's plant for a week, or its tree for the month. */
data class Spot(val goal: Goal, val week: Long, val at: Offset, val pose: Pose, val planted: Boolean) {
    val key get() = goal.id to week
}
class Plot(val month: Int, val center: Offset, val rx: Float, val ry: Float, val spots: List<Spot>) {
    val bounds get() = Rect(center.x - rx * 1.1f, center.y - ry * 1.1f - 210f, center.x + rx * 1.1f, center.y + ry * 1.1f + 80f)
}

fun poseOf(ledger: Ledger, w: WeekState, today: Long, month: Int): Pose = when (w.goal.kind) {
    GoalKind.Weekly -> {
        val weeks = weeksOfMonth(month, ledger.data.settings.sundayStart).map { ledger.week(w.goal, it) }
        val parts = weeks.map { if (it.hit) 1f else 0f }
        Pose(parts.sum() / parts.size, if (w.hit || parts.all { it == 1f }) 1f else 0f, parts)
    }
    else -> Pose(w.growth(today), if (w.hit) 1f else 0f, w.days.map { it.fraction.coerceAtMost(1f) }, (w.fraction - 1f).coerceIn(0f, 1f))
}

/** Hexagon cells, nearest first, so every new month joins on to the garden's edge. */
private val cells: List<Offset> = (-12..12).flatMap { r -> (-12..12).map { q -> Offset(q + (r.mod(2)) * .5f, r.toFloat()) } }
    .sortedWith(compareBy({ (hypot(it.x * 1.25f, it.y * .9f) * 100).toInt() }, { (kotlin.math.atan2(it.y, it.x) + 7f) % 6.283f }))

fun plotsOf(ledger: Ledger, garden: Garden, today: Long): List<Plot> {
    val months = ledger.months(garden, today)
    val sun = ledger.data.settings.sundayStart
    val thisWeek = weekStart(today, sun)
    val goals = months.associateWith { ledger.goalsIn(garden, it) }
    fun rows(gs: List<Goal>) = gs.count { it.kind != GoalKind.Weekly } + if (gs.any { it.kind == GoalKind.Weekly }) 1 else 0
    val most = goals.values.maxOf { rows(it) }.coerceAtLeast(1)
    val rx = 470f
    val ry = 120f + 62f * most
    return months.mapIndexed { i, m ->
        val cell = cells[i % cells.size]
        val c = Offset(cell.x * rx * 2.3f, cell.y * (ry * 1.72f + 130f))
        val weeks = weeksOfMonth(m, sun)
        val spots = ArrayList<Spot>()
        val (trees, others) = goals.getValue(m).partition { it.kind == GoalKind.Weekly }
        val count = rows(goals.getValue(m)).coerceAtLeast(1)
        // Rows run back to front; each is as wide as the island is there.
        fun rowY(row: Int) = if (count == 1) 14f else ry * (-.60f + 1.26f * row / (count - 1))
        fun half(y: Float) = rx * .77f * sqrt((1 - (y / ry) * (y / ry)).coerceAtLeast(.2f))
        val r = Random(m * 31)
        trees.forEachIndexed { t, g ->
            val y = rowY(0); val h = half(y)
            val x = if (trees.size == 1) -h * .12f else -h + 2 * h * t / (trees.size - 1)
            val week = weeks.lastOrNull { it <= thisWeek } ?: weeks.first()
            spots += Spot(g, week, c + Offset(x, y), poseOf(ledger, ledger.week(g, week), today, m), true)
        }
        others.forEachIndexed { k, g ->
            val y = rowY(k + if (trees.isEmpty()) 0 else 1); val h = half(y)
            weeks.forEachIndexed { n, w ->
                val x = -h + 2 * h * n / (weeks.size - 1) + (r.nextFloat() - .5f) * 22f
                val state = ledger.week(g, w)
                spots += Spot(g, w, c + Offset(x, y + (r.nextFloat() - .5f) * 14f), poseOf(ledger, state, today, m), state.started || w == thisWeek)
            }
        }
        Plot(m, c, rx, ry, spots.sortedBy { it.at.y })
    }
}

/** Where next month's plot will appear. */
fun nextCenter(plots: List<Plot>): Offset {
    val p = plots.last(); val cell = cells[plots.size % cells.size]
    return Offset(cell.x * p.rx * 2.3f, cell.y * (p.ry * 1.72f + 130f))
}

class Camera {
    var at by mutableStateOf(Offset.Zero)
    var zoom by mutableStateOf(1f)
    var size by mutableStateOf(Size(1f, 1f))
    private val t = Animatable(1f)

    fun toScreen(p: Offset) = (p - at) * zoom + Offset(size.width / 2, size.height / 2)
    fun toWorld(p: Offset) = (p - Offset(size.width / 2, size.height / 2)) / zoom + at

    fun jump(to: Offset, z: Float) { at = to; zoom = z }
    /** Zoom moves evenly in log space, and the centre follows it, so the flight feels like one move. */
    suspend fun fly(to: Offset, z: Float, spec: AnimationSpec<Float> = tween(850, easing = FastOutSlowInEasing)) {
        val a0 = at; val z0 = zoom
        t.snapTo(0f)
        t.animateTo(1f, spec) {
            val k = value
            zoom = exp(ln(z0) + (ln(z) - ln(z0)) * k)
            val m = if (kotlin.math.abs(z - z0) < z0 * .02f) k else (1 / z0 - 1 / zoom) / (1 / z0 - 1 / z)
            at = a0 + (to - a0) * m
        }
    }
    suspend fun stop() = t.stop()
}

fun blob(cx: Float, cy: Float, rx: Float, ry: Float, seed: Int, wobble: Float = .055f): Path {
    val r = Random(seed)
    val a = r.nextFloat() * 6f; val b = r.nextFloat() * 6f
    val n = 14
    fun pt(i: Int): Offset {
        val t = (2 * PI * i / n).toFloat()
        val k = 1 + wobble * sin(2 * t + a) + wobble * .8f * sin(3 * t + b)
        return Offset(cx + cos(t) * rx * k, cy + sin(t) * ry * k)
    }
    return Path().apply {
        val s = (pt(0) + pt(n - 1)) / 2f; moveTo(s.x, s.y)
        for (i in 0 until n) { val p = pt(i); val q = (p + pt((i + 1) % n)) / 2f; quadraticTo(p.x, p.y, q.x, q.y) }
        close()
    }
}

private fun DrawScope.cloud(at: Offset, s: Float, c: Color) {
    drawOval(c, at + Offset(-60f, -14f) * s, Size(120f, 34f) * s)
    drawCircle(c, 26f * s, at + Offset(-20f, -16f) * s); drawCircle(c, 33f * s, at + Offset(14f, -22f) * s); drawCircle(c, 19f * s, at + Offset(42f, -8f) * s)
}

private fun DrawScope.island(p: Plot, biome: Biome) {
    val w = biome.world; val v = variation(p.month)
    val c = p.center
    drawOval(Color(0x18102040), Offset(c.x - p.rx * .8f, c.y + p.ry * .72f + 80f), Size(p.rx * 1.6f, p.ry * .5f))
    val under = blob(c.x, c.y + 58f, p.rx * .93f, p.ry * .95f, p.month)
    drawPath(under, w.soilDeep)
    drawPath(blob(c.x, c.y + 32f, p.rx * .985f, p.ry * .99f, p.month), w.soil)
    val top = v.ground(w.ground)
    if (biome == Biome.Pond) {
        drawPath(blob(c.x, c.y + 8f, p.rx, p.ry, p.month), v.ground(Color(0xFF6DB36B)))
        drawPath(blob(c.x, c.y, p.rx, p.ry, p.month), v.ground(Color(0xFF9BDB86)))
        drawPath(blob(c.x, c.y + 2f, p.rx * .92f, p.ry * .9f, p.month), v.ground(w.groundDeep))
        drawPath(blob(c.x, c.y + 7f, p.rx * .915f, p.ry * .885f, p.month), v.ground(w.ground))
    } else {
        drawPath(blob(c.x, c.y + 10f, p.rx, p.ry, p.month), v.ground(w.groundDeep))
        drawPath(blob(c.x, c.y, p.rx, p.ry, p.month), top)
        drawPath(blob(c.x - p.rx * .1f, c.y - p.ry * .12f, p.rx * .76f, p.ry * .7f, p.month + 5), lerp(top, Color.White, .13f))
    }
    // Ground scatter that changes with the season.
    val r = Random(p.month * 97 + biome.ordinal)
    repeat(34) {
        val a = r.nextFloat() * 6.283f; val d = sqrt(r.nextFloat()) * .84f
        val o = c + Offset(cos(a) * p.rx * d, sin(a) * p.ry * d)
        val pick = r.nextInt(3)
        val tuft = lerp(top, w.leafDeep, .45f)
        when {
            biome == Biome.Pond -> drawLine(Color.White.copy(alpha = .45f), o, o + Offset(18f + r.nextFloat() * 26f, 0f), 3f, StrokeCap.Round)
            biome == Biome.Desert && pick == 0 -> { drawOval(w.soil.copy(alpha = .5f), o, Size(20f, 11f)); drawOval(lerp(top, Color.White, .4f), o + Offset(3f, 1f), Size(9f, 4f)) }
            v.season == 0 && pick < 2 -> drawOval(Color.White.copy(alpha = .75f), o, Size(34f + r.nextFloat() * 40f, 11f + r.nextFloat() * 7f))
            v.season == 1 && pick < 2 -> flowerlet(o, 4.2f, listOf(Color.White, Color(0xFFFFB9D0), Color(0xFFD9C6FF))[r.nextInt(3)])
            v.season == 3 && pick < 2 -> drawOval(listOf(Color(0xFFE9803F), Color(0xFFD9573F), Color(0xFFF3BC4A))[r.nextInt(3)], o, Size(13f, 7f))
            biome == Biome.Glow && pick == 2 -> { drawCircle(Color(0x3391F5E0), 11f, o); drawCircle(Color(0xFFB9FFF0), 3.4f, o) }
            else -> for (k in -1..1) drawLine(tuft, o, o + Offset(k * 6f, -13f + kotlin.math.abs(k) * 3f), 3.4f, StrokeCap.Round)
        }
    }
}

private fun DrawScope.flowerlet(o: Offset, r: Float, c: Color) {
    for (i in 0 until 5) { val a = 6.283f * i / 5; drawCircle(c, r, o + Offset(cos(a) * r * 1.2f, sin(a) * r * .9f)) }
    drawCircle(Color(0xFFFFD45E), r * .8f, o)
}

private fun DrawScope.spot(s: Spot, biome: Biome, month: Int, pose: Pose) {
    val world = biome.world
    translate(s.at.x, s.at.y) {
        if (biome == Biome.Pond && (s.goal.kind != GoalKind.Amount || !s.planted)) {
            if (s.planted) { drawOval(Color(0xFF7DBB73), Offset(-62f, -14f), Size(124f, 36f)); drawOval(Color(0xFFA5DD90), Offset(-62f, -18f), Size(124f, 34f)) }
            else drawOval(Color.White.copy(alpha = .35f), Offset(-20f, -6f), Size(40f, 12f), style = Stroke(2.5f))
        } else if (!(s.planted && s.goal.kind in listOf(GoalKind.Checklist, GoalKind.Weekly)) && biome != Biome.Pond) {
            // A dug patch, waiting or planted.
            drawOval(lerp(world.soil, variation(month).ground(world.ground), .25f), Offset(-25f, -8f), Size(50f, 16f))
            drawOval(lerp(world.soil, Color.White, .14f), Offset(-19f, -7f), Size(38f, 9f))
        }
        if (s.planted) plant(biome, s.goal.kind, s.goal.tint(), variation(month), pose)
    }
}

/**
 * The whole garden. Only the plot being looked at moves; other plots are recorded once and replayed.
 *
 * @param pose replaces the focused plant's own pose, so it can be animated
 * @param rise 0..1, the newest plot floating up into place
 */
@Composable
fun GardenView(
    plots: List<Plot>, biome: Biome, camera: Camera, time: State<Float>,
    focus: Pair<String, Long>?, pose: () -> Pose, livePlot: Int, rise: () -> Float,
    free: Boolean, onTapSpot: (Spot, Plot) -> Unit, onTapPlot: (Plot) -> Unit, onPinchOut: () -> Unit, onMoved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalGraphicsContext.current
    val layers = remember(context) { HashMap<Int, Pair<Plot, GraphicsLayer>>() }
    DisposableEffect(context) { onDispose { layers.values.forEach { context.releaseGraphicsLayer(it.second) }; layers.clear() } }
    val latest by rememberUpdatedState(plots)
    val isFree by rememberUpdatedState(free)
    val tapSpot by rememberUpdatedState(onTapSpot); val tapPlot by rememberUpdatedState(onTapPlot)
    val pinchOut by rememberUpdatedState(onPinchOut); val moved by rememberUpdatedState(onMoved)
    val world = biome.world

    Canvas(modifier
        .pointerInput(Unit) {
            detectTapGestures { p ->
                if (!isFree) return@detectTapGestures
                val at = camera.toWorld(p)
                val hit = latest.flatMap { pl -> pl.spots.filter { it.planted }.map { it to pl } }
                    .filter { (s, _) -> kotlin.math.abs(at.x - s.at.x) < 62f && at.y - s.at.y in -185f..26f }
                    .maxByOrNull { it.first.at.y }
                val plot = latest.firstOrNull { it.bounds.contains(at) }
                // From far away plants are too small to aim for, so a tap means the whole plot.
                if (hit != null && camera.zoom * 120f > 44.dpPx(density)) tapSpot(hit.first, hit.second) else if (plot != null) tapPlot(plot)
            }
        }
        .pointerInput(Unit) {
            detectTransformGestures { centroid, pan, zoom, _ ->
                if (!isFree) { if (zoom < .97f) pinchOut(); return@detectTransformGestures }
                moved()
                val before = camera.toWorld(centroid)
                val all = latest.map { it.bounds }
                camera.zoom = (camera.zoom * zoom).coerceIn(.04f * density, 1.3f * density)
                val next = camera.at + before - camera.toWorld(centroid) - pan / camera.zoom
                camera.at = Offset(next.x.coerceIn(all.minOf { it.left }, all.maxOf { it.right }), next.y.coerceIn(all.minOf { it.top }, all.maxOf { it.bottom }))
            }
        }
    ) {
        camera.size = size
        drawRect(Brush.verticalGradient(listOf(world.skyTop, world.skyLow)))
        val t = time.value
        // Clouds (or stars) sit far behind and only drift a little with the camera.
        if (biome == Biome.Glow) {
            val r = Random(3)
            repeat(46) { i ->
                val o = Offset(r.nextFloat() * size.width, r.nextFloat() * size.height * .8f)
                drawCircle(Color.White.copy(alpha = .35f + .3f * sin(t * 1.3f + i)), (1f + r.nextFloat() * 1.6f) * density, o)
            }
        }
        val span = size.width + 260 * density
        for (i in 0 until 6) {
            val px = ((i * .37f * span + t * (5 + i) * density - camera.at.x * .02f * density).mod(span)) - 130 * density
            val py = size.height * (.10f + i * .155f) - (camera.at.y * .02f * density)
            cloud(Offset(px, py), density * (.55f + .16f * (i % 3)), world.cloud.copy(alpha = .30f + .12f * (i % 3)))
        }
        val view = Rect(camera.toWorld(Offset.Zero), camera.toWorld(Offset(size.width, size.height)))
        withTransform({
            translate(size.width / 2, size.height / 2)
            scale(camera.zoom, camera.zoom, Offset.Zero)
            translate(-camera.at.x, -camera.at.y)
        }) {
            // A faint outline where next month will be.
            val next = nextCenter(plots); val last = plots.last()
            drawPath(blob(next.x, next.y, last.rx, last.ry, last.month + 1), world.ink.copy(alpha = .22f), style = Stroke(7f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 34f))))
            for (p in plots.sortedBy { it.center.y }) {
                val b = p.bounds
                if (!b.overlaps(view)) continue
                val up = if (p === last) rise() else 1f
                translate(0f, (1 - up) * 900f) {
                    if (p.month == livePlot) {
                        island(p, biome)
                        for ((i, s) in p.spots.withIndex()) {
                            if (s.at.x + 130 < view.left || s.at.x - 130 > view.right) continue
                            val base = if (s.key == focus) pose() else s.pose
                            val phase = t * 1.5f + s.at.x * .013f + i
                            spot(s, biome, p.month, Pose(base.growth, base.bloom, base.parts, base.extra, sin(phase), (phase * .33f + i * .7f) % 3.1f < .05f, camera.zoom * 60f < 9 * density))
                        }
                    } else {
                        var entry = layers[p.month]
                        if (entry == null || entry.first !== p) {
                            val layer = entry?.second ?: context.createGraphicsLayer()
                            layer.record(this@Canvas, layoutDirection, IntSize(b.width.toInt(), b.height.toInt())) {
                                translate(-b.left, -b.top) { island(p, biome); p.spots.forEach { spot(it, biome, p.month, it.pose) } }
                            }
                            entry = p to layer; layers[p.month] = entry
                        }
                        translate(b.left, b.top) { drawLayer(entry.second) }
                    }
                }
            }
        }
    }
}

private fun Int.dpPx(density: Float) = this * density
