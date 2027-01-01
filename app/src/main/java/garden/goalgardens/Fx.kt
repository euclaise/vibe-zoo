package garden.goalgardens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlinx.coroutines.channels.Channel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Drops, petals and sparkles that fly over the whole screen. Sizes and speeds are in dp. */
class Fx(private val density: Float, private val calm: Boolean) {
    private enum class Kind { Drop, Petal, Spark, Heart }
    private class P(
        val kind: Kind, var pos: Offset, var vel: Offset, val size: Float, val color: Color,
        val life: Float, val gravity: Float, val drag: Float, var turn: Float, val spin: Float,
        val to: Offset? = null, var age: Float = 0f,
    ) { val from = pos }

    private val all = ArrayList<P>()
    private var frame by mutableIntStateOf(0)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val r = Random(4)

    private fun add(p: P) { if (all.size < 260) all += p; wake.trySend(Unit) }

    /** Steps the particles; sleeps whenever there are none. */
    suspend fun run() {
        for (x in wake) {
            var last = withFrameNanos { it }
            while (all.isNotEmpty()) {
                val now = withFrameNanos { it }
                val dt = ((now - last) / 1e9f).coerceIn(0f, .04f); last = now
                all.forEach { p ->
                    p.age += dt
                    if (p.to == null) {
                        p.vel = Offset(p.vel.x * (1 - p.drag * dt), p.vel.y * (1 - p.drag * dt) + p.gravity * density * dt)
                        p.pos += p.vel * dt
                        p.turn += p.spin * dt
                    } else {
                        val t = (p.age / p.life).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
                        p.pos = p.from + (p.to - p.from) * t - Offset(0f, sin(t * PI.toFloat()) * 70 * density)
                    }
                }
                all.removeAll { it.age >= it.life }
                frame++
            }
            frame++
        }
    }

    /** Drops hop from a button into the vessel. */
    fun toss(from: Offset, to: Offset, color: Color, count: Int) {
        if (calm) return
        repeat(count) { i ->
            val jitter = Offset(r.nextFloat() - .5f, r.nextFloat() - .5f) * (34 * density)
            add(P(Kind.Drop, from + jitter, Offset.Zero, 5f + r.nextFloat() * 5f, color, .34f + i * .035f, 0f, 0f, 0f, 0f, to))
        }
    }

    fun pour(from: Offset, color: Color, side: Float) {
        repeat(3) {
            add(P(Kind.Drop, from + Offset(r.nextFloat() - .5f, 0f) * (8 * density), Offset(side * (20 + r.nextFloat() * 45), 40 + r.nextFloat() * 60) * density,
                3f + r.nextFloat() * 4f, color, .55f + r.nextFloat() * .15f, 900f, 0f, 0f, 0f))
        }
    }

    fun rain(over: Offset, width: Float, color: Color) {
        repeat(3) { add(P(Kind.Drop, over + Offset((r.nextFloat() - .5f) * width, 0f), Offset(0f, 60f) * density, 3f + r.nextFloat() * 4f, color, .5f, 800f, 0f, 0f, 0f)) }
    }

    fun splash(at: Offset, color: Color, count: Int = 7) = repeat(if (calm) 0 else count) {
        add(P(Kind.Drop, at, Offset((r.nextFloat() - .5f) * 170, -90 - r.nextFloat() * 130) * density, 2.5f + r.nextFloat() * 3f, color, .55f, 620f, 0f, 0f, 0f))
    }

    fun sparkle(at: Offset, spread: Float, count: Int) = repeat(if (calm) 0 else count) {
        val a = r.nextFloat() * 6.283f
        val d = Offset(cos(a), sin(a))
        add(P(Kind.Spark, at + d * (spread * density * r.nextFloat()), d * (30 + r.nextFloat() * 70) * density, 5f + r.nextFloat() * 8f,
            if (r.nextBoolean()) Color(0xFFFFF3B0) else Color.White, .6f + r.nextFloat() * .6f, -20f, 1.5f, r.nextFloat() * 90, 90f))
    }

    fun petals(at: Offset, colors: List<Color>, count: Int = 80) = repeat(if (calm) 0 else count) { i ->
        val a = -PI.toFloat() * (.08f + .84f * r.nextFloat())
        val v = (190 + r.nextFloat() * 420) * density
        add(P(if (i % 9 == 0) Kind.Heart else Kind.Petal, at, Offset(cos(a) * v, sin(a) * v), 7f + r.nextFloat() * 8f, colors[i % colors.size],
            2.1f + r.nextFloat() * 1.4f, 300f, 1.7f, r.nextFloat() * 360, (r.nextFloat() - .5f) * 420))
    }

    private val drop = Path().apply { moveTo(0f, -1.25f); cubicTo(.35f, -.6f, .85f, -.15f, .85f, .35f); cubicTo(.85f, 1.35f, -.85f, 1.35f, -.85f, .35f); cubicTo(-.85f, -.15f, -.35f, -.6f, 0f, -1.25f); close() }
    private val spark = Path().apply { moveTo(0f, -1f); quadraticTo(.14f, -.14f, 1f, 0f); quadraticTo(.14f, .14f, 0f, 1f); quadraticTo(-.14f, .14f, -1f, 0f); quadraticTo(-.14f, -.14f, 0f, -1f); close() }
    private val heart = Path().apply { moveTo(0f, .9f); cubicTo(-1.5f, -.2f, -.8f, -1.2f, 0f, -.45f); cubicTo(.8f, -1.2f, 1.5f, -.2f, 0f, .9f); close() }

    fun draw(scope: DrawScope) = with(scope) {
        frame // redraw on every step
        for (p in all) {
            val left = 1 - p.age / p.life
            val a = (left * 3f).coerceIn(0f, 1f)
            val s = p.size * density * if (p.kind == Kind.Spark) sin(left.coerceIn(0f, 1f) * PI.toFloat()) else 1f
            translate(p.pos.x, p.pos.y) {
                rotate(p.turn, Offset.Zero) {
                    when (p.kind) {
                        Kind.Petal -> drawOval(p.color.copy(alpha = a), Offset(-s * .5f, -s), Size(s * (.35f + .65f * kotlin.math.abs(cos(p.age * 4 + p.size))), s * 2))
                        else -> withTransform({ scale(s, s, Offset.Zero) }) {
                            drawPath(when (p.kind) { Kind.Spark -> spark; Kind.Heart -> heart; else -> drop }, p.color.copy(alpha = if (p.kind == Kind.Drop) a * .95f else a))
                        }
                    }
                }
            }
        }
    }
}
