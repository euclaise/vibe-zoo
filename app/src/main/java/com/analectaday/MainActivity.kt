package com.analectaday

import android.Manifest
import android.app.AlarmManager
import android.app.TimePickerDialog
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        DailyNotifier.createChannel(this)
        state = ViewModelProvider(this)[AppState::class.java]
        if (savedInstanceState == null) handleIntent(intent)
        setContent { AnalectTheme { AppScreen(state) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        state.refresh()
    }

    private fun handleIntent(intent: Intent?) {
        val day = intent?.getLongExtra(DailyNotifier.EXTRA_DAY, Long.MIN_VALUE) ?: Long.MIN_VALUE
        if (day != Long.MIN_VALUE) {
            state.today = java.time.LocalDate.now()
            state.openEpochDay(day)
        }
    }
}

// ---------- theme ----------

data class Palette(val bg: Color, val ink: Color, val soft: Color, val line: Color, val seal: Color, val chip: Color)

private val Light = Palette(Color(0xFFFFFFFF), Color(0xFF1B1A17), Color(0xFF6B655C), Color(0xFFEBE7E0), Color(0xFFC8321E), Color(0xFFF5F3EF))
private val Dark = Palette(Color(0xFF121110), Color(0xFFEBE5DA), Color(0xFF9C958A), Color(0xFF2A2723), Color(0xFFE0573F), Color(0xFF1D1B18))
val LocalPalette = staticCompositionLocalOf { Light }

private val Serif = FontFamily.Serif
private val ZhLocale = LocaleList(Locale("zh-Hant"))

@Composable
fun AnalectTheme(content: @Composable () -> Unit) {
    val pal = if (isSystemInDarkTheme()) Dark else Light
    val scheme = (if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()).copy(
        primary = pal.seal, onPrimary = Color.White, background = pal.bg, surface = pal.bg,
        onBackground = pal.ink, onSurface = pal.ink, outline = pal.line,
    )
    CompositionLocalProvider(LocalPalette provides pal) {
        MaterialTheme(
            colorScheme = scheme,
            typography = Typography(bodyLarge = TextStyle(fontFamily = Serif, fontSize = 17.sp, lineHeight = 1.6.em)),
        ) {
            ProvideTextStyle(TextStyle(fontFamily = Serif, color = pal.ink, fontSize = 17.sp), content)
        }
    }
}

// ---------- screen ----------

private val FILTERS = listOf(
    "all" to "All", "saved" to "Saved", "lunyu" to "Analects", "mengzi" to "Mencius",
    "daxue" to "Great Learning", "zhongyong" to "Mean", "neo" to "Neo-Confucians",
)

@Composable
fun AppScreen(s: AppState) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var openBrowse by rememberSaveable { mutableStateOf(false) }
    var openNotify by rememberSaveable { mutableStateOf(false) }
    var openAbout by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("all") }
    var query by rememberSaveable { mutableStateOf("") }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        s.canPost = granted
        if (granted) {
            s.setNotify(true)
            s.say("A passage will arrive each day at ${formatTime(ctx, s.notifyHour, s.notifyMinute)}.")
        } else {
            s.setNotify(false)
            s.say("Notifications are off. You can turn them on under Daily notification.")
            openNotify = true
        }
    }
    val enableNotify: () -> Unit = {
        if (Build.VERSION.SDK_INT >= 33 && !DailyNotifier.hasPostPermission(ctx)) {
            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            s.canPost = true
            s.setNotify(true)
            s.say("A passage will arrive each day at ${formatTime(ctx, s.notifyHour, s.notifyMinute)}.")
        }
    }

    // First launch: offer the daily notification straight away; it's the point of the app.
    LaunchedEffect(Unit) {
        if (!s.prefs.askedOnce) {
            s.prefs.askedOnce = true
            enableNotify()
        }
    }

    BackHandler(enabled = s.mode != Mode.Day(0)) { s.goToday() }

    val goTop: () -> Unit = { scope.launch { listState.animateScrollToItem(0) } }
    LaunchedEffect(s.scrollToTop) { if (s.scrollToTop > 0) listState.scrollToItem(0) }

    Surface(color = pal.bg, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val viewport = maxHeight
            LazyColumn(
                state = listState,
                contentPadding = WindowInsets.systemBars.add(WindowInsets(left = 20.dp, right = 20.dp)).asPaddingValues(),
                modifier = Modifier.fillMaxSize().imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "read") {
                    Reading(s, Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(min = viewport * 0.86f))
                }
                item(key = "rule") {
                    HorizontalDivider(Modifier.widthIn(max = 640.dp).padding(top = 24.dp), color = pal.line)
                }
                section("browse", "Browse all passages", openBrowse, { openBrowse = !openBrowse }) {
                    browse(s, filter, { filter = it }, query, { query = it }) { p ->
                        s.open(p, "From the library"); goTop()
                    }
                }
                section("notify", "Daily notification", openNotify, { openNotify = !openNotify }) {
                    item(key = "notify-pane") { NotifyPane(s, enableNotify) }
                }
                section("about", "About the texts", openAbout, { openAbout = !openAbout }) {
                    item(key = "about-pane") { AboutPane(s) }
                }
                item(key = "end") { Spacer(Modifier.height(48.dp)) }
            }
            Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(pal.bg))
        }
    }
}

private fun LazyListScope.section(
    key: String, title: String, open: Boolean, toggle: () -> Unit, body: LazyListScope.() -> Unit,
) {
    item(key = "$key-head") {
        val pal = LocalPalette.current
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = toggle),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, fontSize = 16.sp, color = if (open) pal.ink else pal.soft, modifier = Modifier.weight(1f))
                Text(if (open) "−" else "+", fontSize = 20.sp, color = pal.soft)
            }
            if (!open) HorizontalDivider(color = pal.line)
        }
    }
    if (open) {
        body()
        item(key = "$key-end") {
            HorizontalDivider(Modifier.widthIn(max = 640.dp).padding(top = 20.dp), color = LocalPalette.current.line)
        }
    }
}

// ---------- reading view ----------

@Composable
private fun Reading(s: AppState, modifier: Modifier) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val p = s.current
    val swipePx = with(LocalDensity.current) { 72.dp.toPx() }

    val dateLabel = when (val m = s.mode) {
        is Mode.Day -> if (m.offset == 0) "Today"
            else s.today.plusDays(m.offset.toLong()).format(DateTimeFormatter.ofPattern("EEE, MMM d"))
        is Mode.Single -> m.label
    }

    Column(
        modifier
            .pointerInput(Unit) {
                var dx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onDragEnd = { if (dx > swipePx) s.step(-1) else if (dx < -swipePx) s.step(1) },
                ) { _, d -> dx += d }
            }
            .padding(top = 56.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 28.dp)) {
                Seal(p.sealZh)
                Spacer(Modifier.width(12.dp))
                Text(p.heading, color = pal.seal, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(dateLabel, color = pal.soft, fontSize = 15.sp)
            }
            // Long-press to select and copy any part of the passage.
            SelectionContainer {
                Column {
                    if (s.showZh) {
                        Text(
                            p.zh, fontSize = 24.sp, lineHeight = 1.8.em,
                            style = TextStyle(localeList = ZhLocale, fontFamily = Serif),
                            modifier = Modifier.padding(bottom = 22.dp),
                        )
                    }
                    Text(p.en, fontSize = 19.sp, lineHeight = 1.65.em)
                }
            }
            if (p.note.isNotEmpty()) {
                Text(p.note, fontSize = 15.sp, fontStyle = FontStyle.Italic, color = pal.soft, modifier = Modifier.padding(top = 18.dp))
            }
            if (p.url.isNotEmpty()) {
                Text(
                    "Full chapter on ctext.org ↗", fontSize = 14.sp, color = pal.soft,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.padding(top = 14.dp).clickable { uri.openUri(p.url) },
                )
            } else if (p.author != null) {
                Text(p.author.src, fontSize = 14.sp, color = pal.soft, modifier = Modifier.padding(top = 14.dp))
            }
        }

        Column(Modifier.padding(top = 40.dp)) {
            val saved = p.id in s.favourites
            FlowRow(verticalArrangement = Arrangement.Center) {
                Ctl("‹", "Previous day") { s.step(-1) }
                Ctl("Today", pressed = s.mode == Mode.Day(0)) { s.goToday() }
                Ctl("›", "Next day") { s.step(1) }
                Spacer(Modifier.weight(1f))
                Ctl("Random") { s.random() }
                Ctl(if (saved) "Saved" else "Save", pressed = saved) { s.toggleFavourite(p) }
                // The system share sheet includes Copy, so one button covers both.
                Ctl("Share") {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, p.asText(s.showZh))
                    ctx.startActivity(Intent.createChooser(send, null))
                }
                Ctl("中", if (s.showZh) "Hide Chinese" else "Show Chinese", pressed = s.showZh, zh = true) { s.toggleZh() }
            }
            Message(s)
        }
    }
}

@Composable
private fun Seal(text: String) {
    val pal = LocalPalette.current
    Column(
        Modifier.clip(RoundedCornerShape(3.dp)).background(pal.seal).padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (ch in text) {
            Text(
                ch.toString(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, lineHeight = 15.sp,
                style = LocalTextStyle.current.copy(localeList = ZhLocale),
            )
        }
    }
}

@Composable
private fun Ctl(
    label: String, desc: String? = null, pressed: Boolean = false, zh: Boolean = false, onClick: () -> Unit,
) {
    val pal = LocalPalette.current
    Box(
        Modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (desc != null) Modifier.semantics { contentDescription = desc } else Modifier)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, fontSize = if (label.length == 1 && !zh) 22.sp else 15.5.sp,
            color = if (pressed) pal.seal else pal.soft,
            style = if (zh) LocalTextStyle.current.copy(localeList = ZhLocale) else LocalTextStyle.current,
        )
    }
}

@Composable
private fun Message(s: AppState) {
    val pal = LocalPalette.current
    var visible by remember { mutableStateOf("") }
    LaunchedEffect(s.messageSeq) {
        visible = s.message
        if (visible.isNotEmpty()) { delay(3500); visible = "" }
    }
    Text(visible, fontSize = 14.sp, color = pal.soft, modifier = Modifier.padding(horizontal = 10.dp).heightIn(min = 22.dp))
}

// ---------- browse ----------

private fun cut(s: String, n: Int) = if (s.length > n) s.take(n - 2) + "…" else s

private fun LazyListScope.browse(
    s: AppState, filter: String, setFilter: (String) -> Unit, query: String, setQuery: (String) -> Unit,
    onPick: (Passage) -> Unit,
) {
    val q = query.trim().lowercase()
    val list = s.library.passages.filter { p ->
        (filter == "all" || (if (filter == "saved") p.id in s.favourites else p.book == filter)) &&
            (q.isEmpty() || (p.en + " " + p.zh + " " + p.label + " " + p.ref + " " + (p.author?.zh ?: "") + " " + p.note)
                .lowercase().contains(q))
    }
    item(key = "browse-controls") {
        val pal = LocalPalette.current
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(top = 4.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((k, l) in FILTERS) {
                    val on = k == filter
                    Box(
                        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50))
                            .border(1.dp, if (on) pal.seal else pal.line, RoundedCornerShape(50))
                            .clickable(role = Role.Tab) { setFilter(k) }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(l, fontSize = 15.sp, color = if (on) pal.seal else pal.soft) }
                }
            }
            Spacer(Modifier.height(10.dp))
            BasicTextField(
                value = query, onValueChange = setQuery, singleLine = true,
                textStyle = TextStyle(fontFamily = Serif, fontSize = 16.sp, color = pal.ink),
                cursorBrush = SolidColor(pal.seal),
                decorationBox = { inner ->
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp)
                            .border(1.dp, pal.line, RoundedCornerShape(6.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) Text("Search English, Chinese or a reference like 12.1", fontSize = 16.sp, color = pal.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        inner()
                    }
                },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search passages" },
            )
            Text(
                if (filter == "saved" && list.isEmpty() && q.isEmpty()) "Nothing saved yet."
                else "${list.size} passage" + (if (list.size == 1) "" else "s"),
                fontSize = 14.sp, color = pal.soft, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            )
        }
    }
    items(list, key = { "p-" + it.id }) { p ->
        val pal = LocalPalette.current
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
            HorizontalDivider(color = pal.line)
            Column(Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 12.dp, horizontal = 2.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        (if (p.id in s.favourites) "★ " else "") + p.short, color = pal.seal, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp),
                    )
                    Text(cut(p.zh, 40), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = LocalTextStyle.current.copy(localeList = ZhLocale))
                }
                Text(cut(p.en, 140), color = pal.soft, fontSize = 15.sp, lineHeight = 1.5.em, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

// ---------- notification settings ----------

private fun formatTime(ctx: android.content.Context, h: Int, m: Int): String =
    LocalTime.of(h, m).format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a"))

@Composable
private fun NotifyPane(s: AppState, enableNotify: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) {
        Text("Get the day's passage as a notification, in Chinese and English, at the time you choose.", modifier = Modifier.padding(bottom = 12.dp))
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Notify me each day", modifier = Modifier.weight(1f))
            Switch(
                checked = s.notifyEnabled && s.canPost,
                onCheckedChange = { on -> if (on) enableNotify() else s.setNotify(false) },
                colors = SwitchDefaults.colors(checkedTrackColor = pal.seal, checkedThumbColor = Color.White),
            )
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) {
                TimePickerDialog(ctx, { _, h, m ->
                    s.setTime(h, m)
                    if (s.notifyEnabled) s.say("Daily passage set for ${formatTime(ctx, h, m)}.")
                }, s.notifyHour, s.notifyMinute, DateFormat.is24HourFormat(ctx)).show()
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Time", modifier = Modifier.weight(1f))
            Text(formatTime(ctx, s.notifyHour, s.notifyMinute), color = pal.seal, fontWeight = FontWeight.SemiBold)
        }

        if (s.notifyEnabled && !s.canPost) {
            Note("Notifications are blocked for this app.", "Open settings") {
                ctx.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName),
                )
            }
        }
        if (s.notifyEnabled && s.canPost && !s.canExact && Build.VERSION.SDK_INT >= 31) {
            Note("Without exact timing, Android may deliver it late.", "Allow exact timing") {
                ctx.startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, ("package:" + ctx.packageName).toUri()),
                )
            }
        }
        if (s.canPost) {
            Box(
                Modifier.padding(top = 12.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(50))
                    .border(1.dp, pal.line, RoundedCornerShape(50))
                    .clickable(role = Role.Button) { DailyNotifier.postToday(ctx, force = true) }
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Show today's now", fontSize = 15.5.sp) }
        }
        Text(
            "Some phones stop apps' alarms to save battery. If a day goes missing, set Analect a Day's battery use to Unrestricted in system settings.",
            fontSize = 14.5.sp, color = pal.soft, modifier = Modifier.padding(top = 16.dp),
        )
    }
}

@Composable
private fun Note(text: String, action: String, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 15.sp, color = pal.soft, modifier = Modifier.weight(1f))
        Text(
            action, fontSize = 15.sp, color = pal.seal, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(role = Role.Button, onClick = onClick).padding(8.dp),
        )
    }
}

// ---------- about ----------

@Composable
private fun AboutPane(s: AppState) {
    val pal = LocalPalette.current
    val counts = Books.all.map { (k, v) -> v.second to s.library.passages.count { it.book == k } }
    val max = counts.maxOf { it.second }.coerceAtLeast(1)
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) {
        Column(Modifier.padding(top = 6.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((label, n) in counts) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, fontSize = 15.sp, modifier = Modifier.width(170.dp))
                    Box(Modifier.weight(1f)) {
                        Box(Modifier.fillMaxWidth(n / max.toFloat()).height(6.dp).clip(RoundedCornerShape(3.dp)).background(pal.seal))
                    }
                    Text("$n", fontSize = 15.sp, color = pal.soft, modifier = Modifier.width(44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
        }
        val para = Modifier.padding(bottom = 12.dp)
        Text("Every passage comes from the received text, with the Chinese original and a precise reference. Four Books passages link to their chapter on the Chinese Text Project. Nothing comes from quote sites.", modifier = para)
        Text("The Analects is complete, all 512 sections. Long passages in Mencius and a few in the Analects are trimmed with “……” and given a line of context.", modifier = para)
        Text("The English is a fresh, fairly literal translation, worth comparing with Legge, Lau or Slingerland. Analects numbering follows Yang Bojun (as in Lau and Slingerland) and may differ by one elsewhere, especially in Book 10. Mencius follows Lau (e.g. 2A6); the Great Learning and the Mean follow Zhu Xi's chapters.", modifier = para)
        Text("The daily passage follows a fixed shuffled cycle, the same one as the Analect a Day website, so everyone sees the same passage on the same date. Swipe the passage left or right to move between days. Saved passages stay on this phone.", fontSize = 14.5.sp, color = pal.soft)
    }
}
