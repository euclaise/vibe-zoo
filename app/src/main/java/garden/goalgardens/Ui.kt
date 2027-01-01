@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package garden.goalgardens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val Nunito = FontFamily(listOf(600, 700, 800, 900).map {
    Font(R.font.nunito, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})
private fun type(size: Int, weight: Int, line: Int = (size * 1.35f).toInt()) =
    TextStyle(fontFamily = Nunito, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp)

@Composable
fun GoalGardensTheme(biome: Biome, content: @Composable () -> Unit) {
    val w = biome.world
    val paper = lerp(w.skyLow, Color.White, if (biome == Biome.Glow) .90f else .55f)
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = w.panel, onPrimary = Color.White, secondary = w.panelSoft,
            surface = paper, onSurface = w.panel, onSurfaceVariant = lerp(w.panel, paper, .22f),
            surfaceContainerLow = paper, surfaceContainer = paper, surfaceContainerHigh = paper, surfaceContainerHighest = Color.White,
            background = paper, onBackground = w.panel, outline = lerp(w.panel, paper, .5f), outlineVariant = lerp(w.panel, paper, .8f),
        ),
        typography = Typography(
            displaySmall = type(38, 900, 42), headlineMedium = type(27, 900, 32), titleLarge = type(21, 800), titleMedium = type(17, 800),
            bodyLarge = type(16, 700), bodyMedium = type(14, 700), bodySmall = type(13, 700), labelLarge = type(16, 800), labelMedium = type(13, 800), labelSmall = type(12, 800),
        ),
        shapes = Shapes(extraLarge = RoundedCornerShape(32.dp)),
        content = content,
    )
}

@Composable
fun Words(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = MaterialTheme.colorScheme.onSurface, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    Text(text, modifier, color = color, style = style, maxLines = maxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)

/** A squishy button with a thick bottom edge that presses down under the finger. */
@Composable
fun Squish(
    onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, radius: Dp = 22.dp,
    enabled: Boolean = true, label: String? = null, pad: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 11.dp), content: @Composable RowScope.() -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val down by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) tween(50) else spring(.38f, 700f), label = "press")
    val lip = lerp(color, Color(0xFF2B1030), .26f)
    Box(
        modifier.graphicsLayer { scaleX = 1 + .035f * down; scaleY = 1 - .035f * down; alpha = if (enabled) 1f else .45f }
            .clickable(touch, null, enabled, label, Role.Button, onClick)
            .semantics { if (label != null) contentDescription = label }
            .drawBehind {
                val d = 4.dp.toPx(); val r = CornerRadius(radius.toPx())
                drawRoundRect(lip, Offset(0f, d), Size(size.width, size.height - d), r)
                drawRoundRect(color, Offset(0f, d * down.coerceAtLeast(0f)), Size(size.width, size.height - d), r)
            }.defaultMinSize(48.dp, 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.graphicsLayer { translationY = (down * 4 - 2).dp.toPx() }.padding(pad), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

enum class Glyph { Plus, Close, Left, Right, Undo, Islands, Down, Check, Pencil, Gear, Back }

@Composable
fun Icon(g: Glyph, color: Color, size: Dp = 20.dp) = Canvas(Modifier.size(size)) {
    val s = this.size.width
    val st = Stroke(s * .14f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun line(vararg p: Float) = drawPath(Path().apply { moveTo(p[0] * s, p[1] * s); for (i in 2 until p.size step 2) lineTo(p[i] * s, p[i + 1] * s) }, color, style = st)
    when (g) {
        Glyph.Plus -> { line(.5f, .16f, .5f, .84f); line(.16f, .5f, .84f, .5f) }
        Glyph.Close -> { line(.22f, .22f, .78f, .78f); line(.78f, .22f, .22f, .78f) }
        Glyph.Left -> line(.62f, .2f, .32f, .5f, .62f, .8f)
        Glyph.Right -> line(.38f, .2f, .68f, .5f, .38f, .8f)
        Glyph.Down -> line(.22f, .38f, .5f, .66f, .78f, .38f)
        Glyph.Back -> { line(.34f, .22f, .9f, .22f, .9f, .78f, .34f, .78f, .08f, .5f, .34f, .22f); line(.5f, .4f, .7f, .6f); line(.7f, .4f, .5f, .6f) }
        Glyph.Check -> line(.18f, .52f, .42f, .76f, .84f, .26f)
        Glyph.Pencil -> { line(.2f, .8f, .26f, .58f, .68f, .16f, .84f, .32f, .42f, .74f, .2f, .8f) }
        Glyph.Undo -> { drawPath(Path().apply { moveTo(.2f * s, .38f * s); lineTo(.62f * s, .38f * s); arcTo(Rect(.42f * s, .38f * s, .84f * s, .8f * s), -90f, 180f, false); lineTo(.36f * s, .8f * s) }, color, style = st); line(.38f, .18f, .18f, .38f, .38f, .58f) }
        Glyph.Islands -> for ((x, y, r) in listOf(Triple(.27f, .24f, .26f), Triple(.71f, .5f, .29f), Triple(.27f, .78f, .25f))) drawOval(color, Offset((x - r) * s, (y - r * .62f) * s), Size(2 * r * s, 1.24f * r * s))
        Glyph.Gear -> {
            drawCircle(color, s * .22f, style = st)
            for (i in 0 until 8) { val a = (PI * i / 4).toFloat(); drawLine(color, center + Offset(cos(a), sin(a)) * (s * .34f), center + Offset(cos(a), sin(a)) * (s * .42f), s * .14f, StrokeCap.Round) }
        }
    }
}

@Composable
fun RoundButton(g: Glyph, label: String, onClick: () -> Unit, color: Color = Color.White.copy(alpha = .85f), ink: Color = MaterialTheme.colorScheme.primary, modifier: Modifier = Modifier) =
    Squish(onClick, modifier.size(48.dp), color, 24.dp, label = label, pad = PaddingValues(0.dp)) { Icon(g, ink) }

/** Press and hold until it fills. Screen readers get an ordinary button. */
@Composable
fun HoldButton(text: String, tint: Tint, onProgress: (Float) -> Unit, onDone: (Rect) -> Unit, modifier: Modifier = Modifier) {
    val fill = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onDone); val progress by rememberUpdatedState(onProgress)
    val at = remember { arrayOf(Rect.Zero) }
    Box(
        modifier.onGloballyPositioned { at[0] = it.boundsInRoot() }
            .graphicsLayer { val k = 1 - .04f * fill.value; scaleX = k + .06f * fill.value; scaleY = k }
            .semantics(mergeDescendants = true) { role = Role.Button; onClick(text) { done(at[0]); true } }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    var finished = false
                    val job = scope.launch {
                        fill.animateTo(1f, tween((750 * (1 - fill.value)).toInt().coerceAtLeast(1))) { progress(value) }
                        finished = true; done(at[0])
                    }
                    waitForUpOrCancellation()
                    job.cancel()
                    scope.launch { fill.animateTo(0f, if (finished) tween(500) else spring(stiffness = Spring.StiffnessMediumLow)) }
                }
            }
            .drawBehind {
                val r = CornerRadius(size.height / 2); val d = 5.dp.toPx()
                drawRoundRect(lerp(tint.deep, Color(0xFF2B1030), .3f), Offset(0f, d), Size(size.width, size.height - d), r)
                drawRoundRect(tint.light, Offset.Zero, Size(size.width, size.height - d), r)
                val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(0f, 0f, size.width, size.height - d), r)) }
                drawContext.canvas.save(); drawContext.canvas.clipPath(clip)
                drawRect(tint.main, Offset.Zero, Size(size.width * fill.value, size.height)); drawContext.canvas.restore()
            }.defaultMinSize(minHeight = 66.dp),
        contentAlignment = Alignment.Center,
    ) { Words(text, MaterialTheme.typography.titleLarge, Color(0xFF3B2A3A), Modifier.padding(horizontal = 24.dp)) }
}

/** A choice chip. */
@Composable
fun Pick(text: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) = Squish(
    onClick, modifier, if (on) MaterialTheme.colorScheme.primary else Color.White, 18.dp, pad = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
) { Words(text, MaterialTheme.typography.labelLarge, if (on) Color.White else MaterialTheme.colorScheme.primary, maxLines = 1) }

@Composable
fun Dot(color: Color, size: Dp = 10.dp, content: @Composable BoxScope.() -> Unit = {}) = Box(Modifier.size(size).background(color, CircleShape), Alignment.Center, content = content)
