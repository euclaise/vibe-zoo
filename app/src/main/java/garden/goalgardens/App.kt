package garden.goalgardens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Level(val label: String) { Close("This week"), Plot("Month"), All("Garden") }

/** The focused plant, easing from how it looked to how it should look. */
@Stable
class Stage(start: Pose, startFill: Float) {
    private class Span(val from: Pose, val to: Pose, val t: Animatable<Float, *> = Animatable(0f))
    private var span by mutableStateOf(Span(start, start))
    private val bloom = Animatable(start.bloom)
    val fill = Animatable(startFill)
    val slosh = Animatable(0f)
    val shift = Animatable(Offset.Zero, Offset.VectorConverter)
    val tilt = Animatable(0f)
    var pouring by mutableStateOf(false)
    var busy by mutableIntStateOf(0)

    fun pose(): Pose {
        val a = span.from; val b = span.to; val t = span.t.value
        fun mix(x: Float, y: Float) = x + (y - x) * t
        return Pose(mix(a.growth, b.growth).coerceAtLeast(0f), bloom.value.coerceAtLeast(0f),
            b.parts.mapIndexed { i, y -> if (t >= 1f) y else mix(a.parts.getOrElse(i) { 0f }, y).coerceAtLeast(0f) }, mix(a.extra, b.extra).coerceAtLeast(0f))
    }
    suspend fun grow(to: Pose, spec: AnimationSpec<Float> = spring(.5f, 90f)) {
        val s = Span(pose(), to); span = s; s.t.animateTo(1f, spec); s.t.snapTo(1f)
    }
    suspend fun open(to: Float, spec: AnimationSpec<Float> = spring(.42f, 110f)) { bloom.animateTo(to, spec) }
    suspend fun ripple() { slosh.snapTo(1f); slosh.animateTo(0f, tween(1100)) }
}

@Composable
private fun clock(calm: Boolean): State<Float> {
    val t = remember { mutableFloatStateOf(0f) }
    if (!calm) LaunchedEffect(Unit) {
        val start = withFrameNanos { it }; var last = 0L
        // Idle swaying looks fine at about 30 frames a second and costs half as much battery.
        while (true) withFrameNanos { if (it - last > 30_000_000L) { last = it; t.floatValue = (it - start) / 1e9f } }
    }
    return t
}

/** A number that rolls to its new value. */
@Composable
private fun rolling(value: Long, key: Any): Long {
    val shown = remember(key) { mutableLongStateOf(value) }
    LaunchedEffect(value, key) {
        val from = shown.longValue
        if (from != value) Animatable(0f).animateTo(1f, tween(520, easing = FastOutSlowInEasing)) {
            // Whole units while it rolls, exact at the end.
            shown.longValue = if (this.value >= 1f) value else ((from + (value - from) * this.value.toDouble()) / 100).toLong() * 100
        }
        shown.longValue = value
    }
    return shown.longValue
}

private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
fun weekLabel(start: Long) = "${start.date().format(dayMonth)} to ${(start + 6).date().format(dayMonth)}"

sealed interface Sheet {
    data class EditGoal(val goal: Goal?) : Sheet
    data class EditGarden(val garden: Garden?) : Sheet
    data object Gardens : Sheet
    data class Amount(val from: Offset) : Sheet
    data object DayLog : Sheet
    data object NewItem : Sheet
}

@Composable
fun GoalGardensApp(model: GardenModel, today: Long, calm: Boolean, feel: Feel) {
    val data by model.data.collectAsState()
    SideEffect { feel.sound = data.settings.sound; feel.haptics = data.settings.haptics }
    val garden = data.gardens.find { it.id == data.settings.lastGarden } ?: data.gardens.firstOrNull()
    GoalGardensTheme(garden?.biome ?: Biome.Meadow) {
        if (garden == null) Welcome(today, clock(calm)) { g -> model.saveGarden(g); model.settings { it.copy(lastGarden = g.id) } }
        else key(garden.id) { GardenScreen(model, data, garden, today, calm, feel) }
    }
}

@Composable
private fun GardenScreen(model: GardenModel, data: AppData, garden: Garden, today: Long, calm: Boolean, feel: Feel) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val world = garden.biome.world
    val time = clock(calm)
    val ledger = remember(data) { Ledger(data) }
    val sun = data.settings.sundayStart
    val plots = remember(ledger, garden, today) { plotsOf(ledger, garden, today) }
    val goals = data.goals.filter { it.gardenId == garden.id && it.retired == null }

    var goalId by remember { mutableStateOf(data.settings.lastGoal) }
    val goal = goals.find { it.id == goalId } ?: goals.firstOrNull()
    /** A day chosen on purpose; null follows today, also past midnight. */
    var picked by remember { mutableStateOf<Long?>(null) }
    val day = (picked ?: today).coerceAtMost(today)
    val week = weekStart(day, sun)
    var level by remember { mutableStateOf(Level.Close) }
    var month by remember { mutableIntStateOf(plots.last().month) }
    var chosen by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var bubble by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<String?>(null) }

    val camera = remember { Camera() }
    val fx = remember { Fx(density.density, calm) }
    LaunchedEffect(fx) { fx.run() }
    val rise = remember { Animatable(1f) }

    fun choose(g: Goal, d: Long?) {
        goalId = g.id; picked = d.takeIf { it != today }; undo = null
        if (data.settings.lastGoal != g.id) model.settings { it.copy(lastGoal = g.id, lastGarden = garden.id) }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(world.skyLow)) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        var headH by remember { mutableFloatStateOf(0f) }
        var panelH by remember { mutableFloatStateOf(0f) }
        var barH by remember { mutableFloatStateOf(0f) }

        val plot = plots.find { it.month == weekMonth(week) } ?: plots.last()
        val focus = goal?.let { g -> plot.spots.find { it.goal.id == g.id && (it.week == week || g.kind == GoalKind.Weekly) } }
        val state = goal?.let { ledger.week(it, week) }
        val target = if (state != null) poseOf(ledger, state, today, plot.month) else Pose(0f, 0f, emptyList())
        val dayState = goal?.let { ledger.day(it, day) }
        val stage = remember(goal?.id, week, day) { Stage(target, dayState?.fraction?.coerceAtMost(1f) ?: 0f) }
        val jobs = remember { ArrayList<Job>() }
        fun stopPlaying() { jobs.forEach { it.cancel() }; jobs.clear(); bubble = null }
        DisposableEffect(stage) { onDispose { stopPlaying() } }

        // Undo, edits and new targets: ease quietly to wherever things now stand.
        LaunchedEffect(stage, target.growth, target.bloom, target.parts, target.extra, dayState?.fraction, stage.busy == 0) {
            if (stage.busy == 0) coroutineScope {
                launch { stage.grow(target, spring(.8f, 200f)) }
                launch { stage.open(target.bloom, spring(1f, 300f)) }
                launch { stage.fill.animateTo(dayState?.fraction?.coerceAtMost(1f) ?: 0f, spring(.7f, 180f)) }
            }
        }

        // ---- camera ----
        fun closeView(): Pair<Offset, Float> {
            val at = focus?.at ?: plot.center
            val room = (h - panelH - headH).coerceAtLeast(h * .2f)
            val z = (room / 256f).coerceAtMost(w / 190f)
            val foot = h - panelH - 34 * density.density
            return Offset(at.x, at.y - (foot - h / 2) / z) to z
        }
        fun plotView(p: Plot): Pair<Offset, Float> {
            val b = p.bounds
            val room = h - headH - barH
            val z = min(w / (p.rx * 2.12f), room / b.height)
            return Offset(p.center.x, b.center.y + (h / 2 - (headH + room / 2)) / z) to z
        }
        fun allView(): Pair<Offset, Float> {
            val next = nextCenter(plots); val p = plots.last()
            val bs = plots.map { it.bounds } + Rect(next.x - p.rx, next.y - p.ry, next.x + p.rx, next.y + p.ry)
            val b = Rect(bs.minOf { it.left }, bs.minOf { it.top }, bs.maxOf { it.right }, bs.maxOf { it.bottom })
            val room = h - headH - barH
            val z = min(w * .96f / b.width, room / b.height).coerceAtMost(w / (p.rx * 2.4f))
            return Offset(b.center.x, b.center.y + (h / 2 - (headH + room / 2)) / z) to z
        }
        fun view() = when (level) { Level.Close -> closeView(); Level.Plot -> plotView(plots.find { it.month == month } ?: plot); Level.All -> allView() }

        var placed by remember { mutableStateOf(false) }
        val spotAt = focus?.at
        LaunchedEffect(level, month, spotAt, panelH, headH, barH, w, h, plots.size) {
            if (headH == 0f || panelH == 0f) return@LaunchedEffect
            if (placed) {
                val (at, z) = view()
                if (calm) camera.jump(at, z) else camera.fly(at, z, tween(if (level == Level.Close && camera.zoom > z * .6f) 520 else 900, easing = FastOutSlowInEasing))
                return@LaunchedEffect
            }
            placed = true
            val seen = data.settings.lastMonth
            val now = plots.last().month
            if (seen != now) model.settings { it.copy(lastMonth = now) }
            if (seen != null && seen < now && plots.size > 1 && !calm) {
                // First visit this month: look at the whole garden and watch the new plot float up.
                val (at, z) = allView(); camera.jump(at, z); rise.snapTo(0f)
                delay(500); feel.sprinkle(); bubble = "A new plot for ${monthName(now)}!"
                rise.animateTo(1f, spring(.62f, 45f))
                fx.sparkle(camera.toScreen(plots.last().center), 90f, 30)
                delay(900); bubble = null
                val c = closeView(); camera.fly(c.first, c.second, tween(1200, easing = FastOutSlowInEasing))
            } else { val (at, z) = view(); camera.jump(at, z) }
        }

        // ---- what happens when something is logged ----
        var vesselAt by remember { mutableStateOf(Rect.Zero) }
        fun plantTop(p: Pose = stage.pose()): Offset = camera.toScreen((focus?.at ?: plot.center) - Offset(0f, when (goal?.kind) {
            GoalKind.Checklist -> 150f; GoalKind.Weekly -> 90f + 90f * p.growth; GoalKind.Habit -> 150f
            else -> if (garden.biome == Biome.Pond) 60f + 30f * p.growth else 45f + 130f * p.growth.coerceAtMost(1f) }))

        /** Returns as soon as the plant has drunk; the vessel finds its own way home in [home]. */
        suspend fun pour(g: Goal, to: Pose, refill: Float, home: kotlinx.coroutines.CoroutineScope) = coroutineScope {
            stage.pouring = true
            val tint = g.tint()
            val angle = if (g.vessel == Vessel.Can) 46f else 118f
            val m = g.vessel.mouth()
            val arm = Offset((m.x - .5f) * vesselAt.width, (m.y - .5f) * vesselAt.height)
            fun turned(deg: Float): Offset { val a = deg * PI.toFloat() / 180; return Offset(arm.x * cos(a) - arm.y * sin(a), arm.x * sin(a) + arm.y * cos(a)) }
            val lip = plantTop(to) - Offset(12 * density.density, 34 * density.density)
            val centre = lip - turned(angle)
            launch { stage.shift.animateTo(centre - vesselAt.center, spring(.8f, 210f)) }
            delay(220)
            launch { stage.tilt.animateTo(angle, spring(.75f, 240f)) }
            delay(260)
            feel.dayDone()
            val drops = launch { while (isActive) { fx.pour(vesselAt.center + stage.shift.value + turned(stage.tilt.value), tint.main, .6f); delay(34) } }
            launch { delay(260); stage.grow(to) }
            stage.fill.animateTo(0f, tween(850))
            drops.cancel()
            fx.sparkle(plantTop(to), 34f, 18)
            home.launch {
                launch { stage.tilt.animateTo(0f, spring(.6f, 160f)) }
                stage.shift.animateTo(Offset.Zero, spring(.8f, 210f))
                stage.pouring = false
                launch { stage.ripple() }
                stage.fill.animateTo(refill, spring(.6f, 120f))
            }
        }

        suspend fun celebrateWeek(g: Goal, after: WeekState) {
            val tint = g.tint()
            feel.weekDone()
            coroutineScope {
                launch { stage.open(1f) }
                val at = plantTop()
                fx.petals(at, listOf(tint.main, tint.light, tint.deep, Color.White, Color(0xFFFFB3C7)))
                fx.sparkle(at, 60f, 40)
                bubble = when (g.kind) {
                    GoalKind.Amount -> "${g.format(after.target)} this week. I bloomed!"
                    GoalKind.Checklist -> "${after.target} full days. Lantern's lit!"
                    GoalKind.Habit -> "${after.target} days this week. I bloomed!"
                    GoalKind.Weekly -> "Done for the week. Have a fruit!"
                }
                launch { delay(420); fx.petals(at, listOf(tint.main, tint.light, Color.White), 40) }
                delay(2300)
            }
            bubble = null
            month = weekMonth(after.start); chosen = g.id to after.start; level = Level.Plot
        }

        fun play(g: Goal, out: Outcome, from: Offset?) {
            val to = poseOf(Ledger(model.data.value), out.after, today, weekMonth(out.after.start))
            val tint = g.tint()
            val s = stage
            // Extra taps during a celebration join in without restarting it.
            val celebrating = s.pouring || bubble != null
            jobs.removeAll { !it.isActive }
            if (calm) {
                if (out.weekHit) { feel.weekDone(); bubble = "Week goal reached!" } else if (out.dayHit) { feel.dayDone(); bubble = "Day goal reached!" } else feel.drop(out.dayAfter.fraction)
                if (out.weekHit || out.dayHit) scope.launch { delay(2500); bubble = null }
                return
            }
            jobs += scope.launch {
                s.busy++
                try {
                    when (g.kind) {
                        GoalKind.Amount -> {
                            val m = g.vessel.mouth()
                            val mouth = vesselAt.topLeft + Offset(vesselAt.width * m.x, vesselAt.height * m.y)
                            if (from != null) {
                                fx.toss(from, if (g.vessel == Vessel.Can) vesselAt.topLeft + Offset(vesselAt.width * .45f, vesselAt.height * .3f) else mouth, tint.main, 3 + (4 * out.dayAfter.fraction.coerceAtMost(1f)).toInt())
                                delay(330)
                            }
                            launch { s.ripple() }
                            feel.drop(out.dayAfter.fraction)
                            if (!celebrating) launch { s.fill.animateTo(out.dayAfter.fraction.coerceAtMost(1f), spring(.55f, 170f)) }
                            if (out.dayBefore.hit) fx.splash(mouth, tint.main)
                            if (out.dayHit || (out.weekHit && !out.dayBefore.hit)) {
                                bubble = null; delay(300)
                                pour(g, to, out.dayAfter.fraction.coerceAtMost(1f), this)
                                if (!out.weekHit) {
                                    bubble = if (day == today) "Full bottle! I grew a new leaf.".replace("bottle", g.vessel.label.lowercase()) else "That day is full now. I grew a leaf."
                                    delay(2200); bubble = null
                                }
                            } else if (out.weekHit) { bubble = null; launch { s.grow(to) }; delay(250) }
                            else if (!celebrating) launch { s.grow(to) }
                        }
                        GoalKind.Checklist -> {
                            feel.drop(out.dayAfter.fraction)
                            launch { s.grow(to) }
                            fx.sparkle(plantTop(), 50f, 8)
                            if (out.dayHit) { delay(260); feel.dayDone(); fx.petals(plantTop(), listOf(tint.main, tint.light, Color.White), 26)
                                if (!out.weekHit) { bubble = "All ticked! That's a flower."; delay(2000); bubble = null } }
                        }
                        GoalKind.Habit, GoalKind.Weekly -> {
                            val top = plantTop() - Offset(0f, 60 * density.density)
                            launch { repeat(14) { fx.rain(top, 90 * density.density, Color(0xFF7CC8F5)); delay(36) } }
                            delay(420); launch { s.grow(to) }
                            if (!out.weekHit) { feel.dayDone(); fx.sparkle(plantTop(), 50f, 16); bubble = "Mmm, lovely. New petal!"; delay(1900); bubble = null }
                        }
                    }
                    if (out.weekHit) { if (g.kind != GoalKind.Amount) delay(350); celebrateWeek(g, out.after) }
                } finally { s.busy--; s.pouring = false }
            }
        }

        fun add(g: Goal, amount: Long, from: Offset?, item: String? = null) {
            val e = Entry(goalId = g.id, day = day, amount = amount, itemId = item, at = System.currentTimeMillis())
            val out = model.log(g, day) { it + e }
            undo = e.id
            play(g, out, from)
        }
        fun remove(id: String) {
            stopPlaying()
            scope.launch { stage.shift.animateTo(Offset.Zero); }; scope.launch { stage.tilt.animateTo(0f) }
            model.edit { d -> d.copy(entries = d.entries.filter { it.id != id }) }
            if (undo == id) undo = null
            feel.undo()
        }

        BackHandler(level != Level.Close) { chosen = null; level = Level.Close }

        GardenView(
            plots, garden.biome, camera, time, focus?.key, stage::pose,
            livePlot = if (level == Level.Close) plot.month else month, rise = { rise.value }, free = level != Level.Close,
            onTapSpot = { s, p -> feel.tick(); month = p.month; chosen = s.key; level = Level.Plot },
            onTapPlot = { p -> feel.tick(); if (level == Level.Plot && p.month == month) chosen = null else { month = p.month; chosen = null; level = Level.Plot } },
            onPinchOut = { if (plots.isNotEmpty()) { month = plot.month; level = Level.Plot } },
            onMoved = { scope.launch { camera.stop() } },
            modifier = Modifier.fillMaxSize().semantics { contentDescription = "${garden.name}, ${plots.size} plots" },
        )

        // ---- header ----
        // Mist, so the words stay readable whatever is growing behind them.
        val mist by androidx.compose.animation.core.animateFloatAsState(if (level == Level.Close) 1f else 0f, label = "mist")
        Canvas(Modifier.fillMaxSize()) {
            val end = headH + 46.dp.toPx()
            drawRect(Brush.verticalGradient(0f to world.skyTop, .72f to world.skyTop.copy(alpha = .86f), 1f to world.skyTop.copy(alpha = 0f), endY = end), size = Size(size.width, end), alpha = mist)
        }
        Column(Modifier.fillMaxWidth().onSizeChanged { headH = it.height.toFloat() }.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Squish({ sheet = Sheet.Gardens }, color = Color.White.copy(alpha = .85f), label = "Gardens and settings", pad = PaddingValues(horizontal = 16.dp, vertical = 9.dp)) {
                    Words(garden.name, MaterialTheme.typography.titleMedium, MaterialTheme.colorScheme.primary, Modifier.widthIn(max = 200.dp), maxLines = 1); Spacer(Modifier.width(7.dp)); Icon(Glyph.Down, MaterialTheme.colorScheme.primary, 15.dp)
                }
                Spacer(Modifier.weight(1f))
                if (level == Level.Close) RoundButton(Glyph.Islands, "See the whole month", { feel.tick(); month = plot.month; chosen = null; level = Level.Plot })
                else RoundButton(Glyph.Close, "Back to this week", { feel.tick(); chosen = null; level = Level.Close })
            }
            if (level == Level.Close && goal != null && state != null) {
                Spacer(Modifier.height(10.dp))
                val shown = rolling(state.done, goal.id to week)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Edit goal") { sheet = Sheet.EditGoal(goal) }.padding(horizontal = 6.dp)) {
                    Words(goal.name, MaterialTheme.typography.headlineMedium, world.ink, Modifier.weight(1f, false), maxLines = 1)
                    Spacer(Modifier.width(9.dp)); Icon(Glyph.Pencil, world.ink.copy(alpha = .6f), 17.dp)
                }
                Words(weekLine(ledger, goal, state, shown, week, today, plot.month, sun), MaterialTheme.typography.titleMedium, world.ink, Modifier.padding(horizontal = 6.dp))
                paceLine(goal, state, today)?.let { Words(it, MaterialTheme.typography.bodyMedium, world.ink.copy(alpha = .82f), Modifier.padding(horizontal = 6.dp)) }
            }
        }

        // ---- soil panel ----
        val hide by androidx.compose.animation.core.animateFloatAsState(if (level == Level.Close) 0f else 1f, tween(if (calm) 0 else 420, easing = FastOutSlowInEasing), label = "panel")
        if (hide < 1f || level == Level.Close) Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { translationY = hide * (size.height + 40.dp.toPx()) }
                .onSizeChanged { panelH = it.height.toFloat() }.drawBehind { soil(world) }
                .pointerInput(goals, goal?.id) {
                    var sum = 0f
                    detectHorizontalDragGestures(onDragStart = { sum = 0f }, onDragEnd = {
                        val i = goals.indexOfFirst { it.id == goal?.id }
                        val n = if (sum < -50.dp.toPx()) i + 1 else if (sum > 50.dp.toPx()) i - 1 else i
                        if (n != i && n in goals.indices) { feel.tick(); choose(goals[n], picked) }
                    }) { _, d -> sum += d }
                },
        ) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 30.dp, bottom = 8.dp)) {
                if (goal == null || state == null || dayState == null) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Words("There's room for something to grow", MaterialTheme.typography.titleLarge, Color.White)
                        Spacer(Modifier.height(16.dp))
                        Squish({ sheet = Sheet.EditGoal(null) }, color = tints[0].main) { Words("Plant a goal", MaterialTheme.typography.titleMedium, Color(0xFF3B2A3A)) }
                    }
                } else {
                    WeekStrip(goal, state, ledger, day, today) { d -> feel.tick(); choose(goal, d) }
                    Spacer(Modifier.height(10.dp))
                    when (goal.kind) {
                        GoalKind.Amount -> AmountPanel(goal, dayState, stage, time, day, today, undo, { vesselAt = it }, { a, from -> add(goal, a, from) }, { sheet = Sheet.Amount(it) }, { sheet = Sheet.DayLog }, ::remove)
                        GoalKind.Checklist -> ListPanel(goal, ledger, day, today, { item, on -> if (on) add(goal, 100, null, item.id) else ledger.entries(goal.id, day).filter { it.itemId == item.id }.forEach { remove(it.id) } },
                            { item -> model.edit { d -> d.copy(goals = d.goals.map { g -> if (g.id != goal.id) g else g.copy(items = g.items.mapNotNull { i -> if (i.id != item.id) i else if (i.from >= day) null else i.copy(until = day - 1) }) }) } }) { sheet = Sheet.NewItem }
                        else -> HoldPanel(goal, ledger, state, day, today, plot.month, sun, feel, { r -> add(goal, 100, r) }, ::remove)
                    }
                    Spacer(Modifier.height(12.dp))
                    GoalTabs(goals, goal, ledger, day, week, { feel.tick(); choose(it, picked) }) { sheet = Sheet.EditGoal(null) }
                }
            }
        }

        // ---- card and level switch while zoomed out ----
        AnimatedVisibility(level != Level.Close, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Column(Modifier.fillMaxWidth().onSizeChanged { barH = it.height.toFloat() }.navigationBarsPadding().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val p = plots.find { it.month == month } ?: plots.last()
                val spot = chosen?.let { c -> p.spots.find { it.key == c } }
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(28.dp)).padding(16.dp)) {
                    if (level == Level.All) {
                        val total = plots.sumOf { ledger.blooms(garden, it.month) }
                        Words("$total ${if (total == 1) "goal" else "goals"} grown in ${plots.size} ${if (plots.size == 1) "month" else "months"}", MaterialTheme.typography.titleLarge)
                        Words("Tap a plot to visit it. The next one opens in ${monthName(plots.last().month + 1)}.", MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (spot != null) SpotCard(spot, ledger, today) { choose(spot.goal, if (spot.week == weekStart(today, sun)) null else spot.week + 6); chosen = null; level = Level.Close }
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        val i = plots.indexOf(p)
                        StepButton(Glyph.Left, "Earlier month", i > 0) { month = plots[i - 1].month }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Words("${monthName(p.month)} ${p.month / 12}", MaterialTheme.typography.titleLarge)
                            val n = ledger.blooms(garden, p.month)
                            Words(if (n == 0) "No weekly goals reached yet" else "$n weekly ${if (n == 1) "goal" else "goals"} reached", MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StepButton(Glyph.Right, "Later month", i < plots.lastIndex) { month = plots[i + 1].month }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.background(world.panel, RoundedCornerShape(26.dp)).padding(5.dp)) {
                    Level.entries.forEach { l ->
                        val on = l == level
                        Box(Modifier.clip(RoundedCornerShape(21.dp)).background(if (on) Color.White else Color.Transparent).clickable { feel.tick(); chosen = null; level = l }.heightIn(min = 48.dp).padding(horizontal = 18.dp), Alignment.Center) {
                            Words(l.label, MaterialTheme.typography.labelLarge, if (on) world.panel else Color.White)
                        }
                    }
                }
            }
        }

        Canvas(Modifier.fillMaxSize()) { fx.draw(this) }

        // ---- speech bubble ----
        AnimatedVisibility(bubble != null, Modifier.align(Alignment.TopCenter).offset { IntOffset(0, (headH + 4 * density.density).roundToInt()) }, enter = scaleIn(spring(.5f, 400f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
            var last by remember { mutableStateOf("") }
            bubble?.let { last = it }
            Box(Modifier.padding(horizontal = 24.dp).drawBehind {
                val tail = Path().apply { moveTo(size.width / 2 - 10.dp.toPx(), size.height - 2); lineTo(size.width / 2 + 2.dp.toPx(), size.height + 12.dp.toPx()); lineTo(size.width / 2 + 12.dp.toPx(), size.height - 2); close() }
                drawPath(tail, Color.White)
            }.background(Color.White, RoundedCornerShape(24.dp)).padding(horizontal = 20.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                Words(last, MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center), MaterialTheme.colorScheme.primary)
            }
        }

        Sheets(sheet, { sheet = it }, model, data, garden, goal, ledger, day, today, feel,
            onAmount = { a, from -> goal?.let { add(it, a, from) } }, onRemove = ::remove, onGoal = { choose(it, null); level = Level.Close })
    }
}

@Composable
private fun StepButton(g: Glyph, label: String, on: Boolean, go: () -> Unit) = Squish(go, Modifier.size(48.dp), Color.White, 24.dp, on, label, PaddingValues(0.dp)) { Icon(g, MaterialTheme.colorScheme.primary) }

private fun weekLine(ledger: Ledger, g: Goal, s: WeekState, shown: Long, week: Long, today: Long, month: Int, sun: Boolean): String {
    val span = if (week == weekStart(today, sun)) "this week" else weekLabel(week)
    return when (g.kind) {
        GoalKind.Amount -> "${g.format(shown)} of ${g.format(s.target)} $span"
        GoalKind.Checklist -> "${s.done} of ${s.target} full days $span"
        GoalKind.Habit -> "${s.done} of ${s.target} days $span"
        GoalKind.Weekly -> ledger.month(g, month).let { (d, n) -> "$d of $n weeks in ${monthName(month)}" }
    }
}

/** What is still needed each remaining day, for goals that count something. */
private fun paceLine(g: Goal, s: WeekState, today: Long): String? {
    if (g.kind != GoalKind.Amount || today !in s.start..s.start + 6) return null
    if (s.hit) return if (s.done > s.target) "${g.format(s.done - s.target)} past the goal" else "Goal reached"
    val left = s.start + 7 - today
    val doneToday = s.days.first { it.day == today }.done
    // Share what's left over today and the days after it, unless today has already done its bit.
    val even = (s.target - s.done + doneToday + left - 1) / left
    val each = if (doneToday >= even && left > 1) (s.target - s.done + left - 2) / (left - 1) else even
    // Round up to something sayable.
    val nice = if (each >= 1000) (each + 99) / 100 * 100 else each
    return if (left == 1L) "${g.format(s.target - s.done)} to go, last day" else "${g.format(nice)} a day gets you there"
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.soil(world: World) {
    val top = 16.dp.toPx(); val n = 7
    fun edge(dy: Float) = Path().apply {
        moveTo(0f, top + dy)
        for (i in 0 until n) { val x0 = size.width * i / n; val x1 = size.width * (i + 1) / n; val up = if (i % 2 == 0) -9.dp.toPx() else 7.dp.toPx(); quadraticTo((x0 + x1) / 2, top + dy + up, x1, top + dy) }
        lineTo(size.width, size.height + 60.dp.toPx()); lineTo(0f, size.height + 60.dp.toPx()); close()
    }
    drawPath(edge(-7.dp.toPx()), world.panelSoft)
    drawPath(edge(0f), world.panel)
    // A few pebbles and roots so it reads as earth.
    val r = kotlin.random.Random(11)
    repeat(16) { drawOval(world.panelSoft.copy(alpha = .38f), Offset(r.nextFloat() * size.width, size.height * (.14f + .82f * r.nextFloat())), Size((8 + r.nextInt(12)).dp.toPx(), (5 + r.nextInt(5)).dp.toPx())) }
}

@Composable
private fun WeekStrip(goal: Goal, s: WeekState, ledger: Ledger, day: Long, today: Long, onDay: (Long) -> Unit) {
    val tint = goal.tint(); val world = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        s.days.forEach { d ->
            val date = d.day.date(); val later = d.day > today; val on = d.day == day
            val name = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (on) world.secondary else Color.Transparent).clickable(!later) { onDay(d.day) }
                    .padding(vertical = 6.dp).clearAndSetSemantics { contentDescription = "$name, ${if (goal.kind == GoalKind.Amount) goal.format(d.done) else "${d.done} of ${d.target}"}${if (d.hit) ", done" else ""}" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Words(if (d.day == today) "Today" else date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), MaterialTheme.typography.labelSmall, Color.White.copy(alpha = if (later) .45f else 1f), maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Canvas(Modifier.size(28.dp, 32.dp)) {
                    if (goal.kind == GoalKind.Amount) vessel(goal.vessel, tint, d.fraction, 0f, 0f, 0f, d.hit, small = true)
                    else {
                        val c = Offset(size.width / 2, size.height / 2); val r = size.width * .45f
                        drawCircle(Color.White.copy(alpha = if (later) .15f else .28f), r, c)
                        if (d.fraction > 0) drawArc(tint.main, -90f, 360f * d.fraction.coerceAtMost(1f), true, c - Offset(r, r), Size(2 * r, 2 * r))
                    }
                    if (d.hit) {
                        val st = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
                        val y = if (goal.kind == GoalKind.Amount) size.height * .66f else size.height * .5f; val x = size.width * if (goal.vessel == Vessel.Can && goal.kind == GoalKind.Amount) .43f else .5f; val u = size.width * .15f
                        drawPath(Path().apply { moveTo(x - u, y); lineTo(x - u * .2f, y + u * .8f); lineTo(x + u * 1.1f, y - u * .8f) }, Color(0xFF3B2A3A), style = st)
                    }
                }
            }
        }
    }
}

private fun dayWords(day: Long, today: Long) = when (day) { today -> "today"; today - 1 -> "yesterday"; else -> day.date().dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()) }

@Composable
private fun AmountPanel(goal: Goal, d: DayState, stage: Stage, time: State<Float>, day: Long, today: Long, undo: String?, onVessel: (Rect) -> Unit,
                        onAdd: (Long, Offset) -> Unit, onOther: (Offset) -> Unit, onLog: () -> Unit, onUndo: (String) -> Unit) {
    val tint = goal.tint()
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(118.dp, 141.6.dp).onGloballyPositioned { onVessel(it.boundsInRoot()) }) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { translationX = stage.shift.value.x; translationY = stage.shift.value.y; rotationZ = stage.tilt.value
                val k = 1f + .035f * stage.slosh.value * sin(stage.slosh.value * 18f); scaleY = k; scaleX = 2f - k }) {
                val t = time.value
                vessel(goal.vessel, tint, stage.fill.value, stage.slosh.value, t, stage.tilt.value, d.hit && !stage.pouring && stage.fill.value > .9f, t % 4.3f > 4.16f)
            }
        }
        Column(Modifier.weight(1f).padding(start = 18.dp)) {
            Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "See what was added", onClick = onLog).padding(4.dp)) {
                Words(goal.format(rolling(d.done, goal.id to day)), MaterialTheme.typography.displaySmall, Color.White, maxLines = 1)
                Words(if (d.hit) (if (d.done > d.target) "${goal.format(d.done - d.target)} over ${dayWords(day, today)}'s goal" else "Goal reached ${dayWords(day, today)}") else "of ${goal.format(d.target)} ${dayWords(day, today)}", MaterialTheme.typography.titleMedium, tint.light)
            }
            if (undo != null) Row(Modifier.padding(top = 4.dp).clip(RoundedCornerShape(16.dp)).clickable { onUndo(undo) }.heightIn(min = 44.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Undo, Color.White, 16.dp); Spacer(Modifier.width(7.dp)); Words("Undo", MaterialTheme.typography.labelLarge, Color.White)
            } else Spacer(Modifier.height(48.dp))
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp)) {
        val short = goal.unitBefore
        goal.quick.take(4).forEach { a ->
            var at by remember { mutableStateOf(Offset.Zero) }
            Squish({ onAdd(a, at) }, Modifier.weight(1f).onGloballyPositioned { at = it.boundsInRoot().center }, tint.main, 20.dp, label = "Add ${goal.format(a)}", pad = PaddingValues(2.dp, 13.dp)) {
                Words(if (short) "+${goal.format(a)}" else "+${plain(a)}", MaterialTheme.typography.titleMedium, Color(0xFF3B2A3A), maxLines = 1)
            }
        }
        var at by remember { mutableStateOf(Offset.Zero) }
        Squish({ onOther(at) }, Modifier.weight(1f).onGloballyPositioned { at = it.boundsInRoot().center }, Color.White, 20.dp, label = "Add another amount", pad = PaddingValues(2.dp, 13.dp)) { Words("Other", MaterialTheme.typography.titleMedium, Color(0xFF3B2A3A), maxLines = 1) }
    }
}

@Composable
private fun ListPanel(goal: Goal, ledger: Ledger, day: Long, today: Long, onTick: (Item, Boolean) -> Unit, onDrop: (Item) -> Unit, onNew: () -> Unit) {
    val tint = goal.tint(); val done = ledger.ticked(goal.id, day)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(max = 236.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        val items = goal.items.filter { it.on(day) }
        if (items.isEmpty()) Words("Nothing on the list ${dayWords(day, today)}.", MaterialTheme.typography.bodyLarge, Color.White, Modifier.padding(8.dp))
        items.forEach { item ->
            val on = item.id in done
            val pop by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, spring(.4f, 350f), label = "tick")
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(lerp(MaterialTheme.colorScheme.secondary, tint.deep, .35f * pop.coerceIn(0f, 1f)))
                .clickable(onClickLabel = if (on) "Untick" else "Tick") { onTick(item, !on) }.semantics { contentDescription = if (on) "Done" else "To do" }.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                // A seed that turns into a flower.
                Canvas(Modifier.size(32.dp)) {
                    val c = center; val r = size.width / 2
                    drawCircle(Color.White.copy(alpha = .22f), r, c)
                    drawOval(Color(0xFFE3C39C), c - Offset(r * .24f, r * .36f), Size(r * .48f, r * .72f), alpha = (1 - pop).coerceIn(0f, 1f))
                    if (pop > .02f) { for (i in 0 until 6) { val a = (PI * i / 3).toFloat(); drawCircle(if (i % 2 == 0) tint.main else tint.light, r * .36f * pop, c + Offset(cos(a), sin(a)) * (r * .52f * pop)) }; drawCircle(Color.White, r * .34f * pop, c) }
                }
                Words(item.name, MaterialTheme.typography.titleMedium, Color.White, Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 14.dp))
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Remove ${item.name}") { onDrop(item) }.semantics { contentDescription = "Remove ${item.name}" }, Alignment.Center) { Icon(Glyph.Close, Color.White.copy(alpha = .55f), 15.dp) }
            }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onNew).heightIn(min = 50.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyph.Plus, tint.light, 20.dp); Spacer(Modifier.width(18.dp)); Words("Add to the list", MaterialTheme.typography.titleMedium, tint.light)
        }
    }
}

@Composable
private fun HoldPanel(goal: Goal, ledger: Ledger, s: WeekState, day: Long, today: Long, month: Int, sun: Boolean, feel: Feel, onDone: (Offset) -> Unit, onUndo: (String) -> Unit) {
    val weekly = goal.kind == GoalKind.Weekly
    val entry = if (weekly) s.days.flatMap { ledger.entries(goal.id, it.day) }.firstOrNull() else ledger.entries(goal.id, day).firstOrNull()
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (weekly) Row(Modifier.padding(bottom = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            weeksOfMonth(month, sun).forEach { w -> val on = ledger.week(goal, w).hit; Dot(if (on) goal.tint().main else Color.White.copy(alpha = .25f), if (w == s.start) 20.dp else 14.dp) }
        }
        if (entry == null) {
            var stepped by remember { mutableIntStateOf(0) }
            HoldButton(if (weekly) "Hold to feed the tree" else "Hold to water", goal.tint(), { p -> val n = (p * 9).toInt(); if (n > stepped) feel.buzz(9, 40 + n * 20); stepped = n }, { onDone(it.center) }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Words(if (weekly) "Done it this week? Hold the button." else "Done it ${dayWords(day, today)}? Hold the button.", MaterialTheme.typography.bodyMedium, Color.White.copy(alpha = .85f))
        } else {
            Words(if (weekly) "Done for this week" else "Done ${dayWords(day, today)}", MaterialTheme.typography.titleLarge, Color.White, Modifier.padding(top = 14.dp))
            Row(Modifier.padding(top = 6.dp).clip(RoundedCornerShape(16.dp)).clickable { onUndo(entry.id) }.heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Undo, goal.tint().light, 16.dp); Spacer(Modifier.width(7.dp)); Words("Undo", MaterialTheme.typography.labelLarge, goal.tint().light)
            }
        }
    }
}

@Composable
private fun GoalTabs(goals: List<Goal>, current: Goal, ledger: Ledger, day: Long, week: Long, onPick: (Goal) -> Unit, onNew: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Row(Modifier.weight(1f, false).horizontalScroll(rememberScrollState()).padding(start = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { goals.forEach { g ->
            val on = g.id == current.id
            val f = if (g.kind == GoalKind.Weekly) ledger.week(g, week).fraction else ledger.day(g, day).fraction
            val seen = remember { BringIntoViewRequester() }
            LaunchedEffect(on) { if (on) seen.bringIntoView() }
            Row(Modifier.bringIntoViewRequester(seen).clip(RoundedCornerShape(24.dp)).background(if (on) Color.White else MaterialTheme.colorScheme.secondary).clickable { onPick(g) }.heightIn(min = 48.dp).padding(start = 10.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(24.dp)) {
                    val t = g.tint(); val st = Stroke(4.dp.toPx(), cap = StrokeCap.Round); val o = Offset(2.dp.toPx(), 2.dp.toPx()); val z = Size(size.width - 2 * o.x, size.height - 2 * o.y)
                    if (f >= 1f) { for (i in 0 until 6) { val a = (PI * i / 3).toFloat(); drawCircle(t.main, size.width * .18f, center + Offset(cos(a), sin(a)) * (size.width * .28f)) }; drawCircle(t.light, size.width * .18f, center) }
                    else { drawArc(t.main.copy(alpha = .35f), 0f, 360f, false, o, z, style = st); if (f > 0) drawArc(t.deep, -90f, 360f * f, false, o, z, style = st) }
                }
                Spacer(Modifier.width(8.dp))
                Words(g.name, MaterialTheme.typography.labelLarge, if (on) MaterialTheme.colorScheme.primary else Color.White, maxLines = 1)
            }
        } }
        Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondary).clickable(onClickLabel = "New goal", onClick = onNew).semantics { contentDescription = "New goal" }, Alignment.Center) { Icon(Glyph.Plus, Color.White, 18.dp) }
    }
}

@Composable
private fun SpotCard(spot: Spot, ledger: Ledger, today: Long, onOpen: () -> Unit) {
    val g = spot.goal; val s = ledger.week(g, spot.week)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Dot(g.tint().main, 14.dp); Spacer(Modifier.width(8.dp)); Words(g.name, MaterialTheme.typography.titleLarge, maxLines = 1) }
            val month = weekMonth(spot.week)
            Words(when (g.kind) {
                GoalKind.Amount -> "${g.format(s.done)} of ${g.format(s.target)}"
                GoalKind.Checklist -> "${s.done} of ${s.target} full days"
                GoalKind.Habit -> "${s.done} of ${s.target} days"
                GoalKind.Weekly -> ledger.month(g, month).let { (d, n) -> "$d of $n weeks in ${monthName(month)}" }
            } + if (s.hit) ", goal reached" else "", MaterialTheme.typography.bodyLarge)
            if (g.kind != GoalKind.Weekly) Words(if (today in spot.week..spot.week + 6) "This week" else weekLabel(spot.week), MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (g.retired == null) Squish(onOpen, color = g.tint().main) { Words("Visit", MaterialTheme.typography.labelLarge, Color(0xFF3B2A3A)) }
    }
}
