@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package garden.goalgardens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Every sheet the app can show. One is open at a time. */
@Composable
fun Sheets(sheet: Sheet?, show: (Sheet?) -> Unit, model: GardenModel, data: AppData, garden: Garden, goal: Goal?, ledger: Ledger, day: Long, today: Long, feel: Feel,
           onAmount: (Long, Offset) -> Unit, onRemove: (String) -> Unit, onGoal: (Goal) -> Unit) {
    if (sheet == null) return
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    /** Slides the sheet away first, so whatever follows can be seen. */
    fun close(then: () -> Unit = {}) { scope.launch { state.hide() }.invokeOnCompletion { show(null); then() } }
    ModalBottomSheet({ show(null) }, sheetState = state, containerColor = MaterialTheme.colorScheme.surface) {
        // imePadding goes outside the scroll, so the space above the keyboard is what scrolls.
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 26.dp)) {
            when (sheet) {
                is Sheet.EditGoal -> GoalEditor(sheet.goal, garden, day, today, ledger,
                    onSave = { g -> close { model.saveGoal(g); if (sheet.goal == null) { feel.sprinkle(); onGoal(g) } } },
                    onRetire = { g -> close { model.saveGoal(g.copy(retired = today)) } }, onDelete = { g -> close { model.deleteGoal(g.id) } })
                is Sheet.EditGarden -> GardenEditor(sheet.garden, today, canDelete = sheet.garden != null, onDelete = { g -> close { model.deleteGarden(g.id) } }) { g ->
                    close { model.saveGarden(g); if (sheet.garden == null) feel.sprinkle(); model.settings { it.copy(lastGarden = g.id) } }
                }
                Sheet.Gardens -> GardenList(model, data, garden, today, { g -> close { model.settings { it.copy(lastGarden = g.id, lastGoal = null) } } }, { show(Sheet.EditGarden(it)) }) { g -> model.saveGoal(g.copy(retired = null)) }
                is Sheet.Amount -> if (goal != null) AmountEntry(goal, feel) { a -> close { onAmount(a, sheet.from) } }
                Sheet.DayLog -> if (goal != null) DayLog(goal, ledger, day, onRemove)
                Sheet.NewItem -> if (goal != null) NewItem { name, always ->
                    close { model.edit { d -> d.copy(goals = d.goals.map { if (it.id == goal.id) it.copy(items = it.items + Item(name = name, from = day, until = if (always) null else day)) else it }) } }
                }
            }
        }
    }
}

@Composable private fun Title(t: String) = Words(t, MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 14.dp))
@Composable private fun Label(t: String) = Words(t, MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, number: Boolean = false, label: String? = null, focus: FocusRequester? = null, error: Boolean = false, ime: ImeAction = ImeAction.Done, prefix: String? = null, suffix: String? = null, onDone: (() -> Unit)? = null) =
    OutlinedTextField(value, onChange, modifier.then(if (focus != null) Modifier.focusRequester(focus) else Modifier), singleLine = true, shape = RoundedCornerShape(18.dp), isError = error,
        label = label?.let { { Words(it, MaterialTheme.typography.bodySmall) } }, placeholder = { Words(hint, MaterialTheme.typography.bodyLarge, MaterialTheme.colorScheme.outline) },
        prefix = prefix?.let { { Words(it, MaterialTheme.typography.titleMedium) } }, suffix = suffix?.let { { Words(it, MaterialTheme.typography.titleMedium, MaterialTheme.colorScheme.onSurfaceVariant) } },
        textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text, capitalization = KeyboardCapitalization.Sentences, imeAction = ime),
        keyboardActions = if (onDone != null) KeyboardActions { onDone() } else KeyboardActions.Default)

@Composable
private fun Confirm(title: String, body: String, action: String, onYes: () -> Unit, onNo: () -> Unit) = AlertDialog(onNo,
    confirmButton = { TextButton({ onNo(); onYes() }) { Words(action, MaterialTheme.typography.labelLarge, Color(0xFFB3304D)) } },
    dismissButton = { TextButton(onNo) { Words("Keep", MaterialTheme.typography.labelLarge) } },
    title = { Words(title, MaterialTheme.typography.titleLarge) }, text = { Words(body, MaterialTheme.typography.bodyLarge) }, containerColor = MaterialTheme.colorScheme.surface)

/** A little picture of a plant in full bloom. */
@Composable
private fun PlantPicture(biome: Biome, kind: GoalKind, tint: Tint, month: Int, modifier: Modifier = Modifier) = Canvas(modifier) {
    val n = if (kind == GoalKind.Weekly) 4 else 7
    val short = biome == Biome.Pond && kind == GoalKind.Amount
    translate(size.width / 2, size.height * if (short) .74f else .95f) { scale(size.height / if (short) 145f else 218f, Offset.Zero) { plant(biome, kind, tint, variation(month), Pose(1f, 1f, List(n) { 1f })) } }
}

@Composable
private fun GoalEditor(old: Goal?, garden: Garden, day: Long, today: Long, ledger: Ledger, onSave: (Goal) -> Unit, onRetire: (Goal) -> Unit, onDelete: (Goal) -> Unit) {
    val now = old?.target(today)
    var kind by remember { mutableStateOf(old?.kind ?: GoalKind.Amount) }
    var name by remember { mutableStateOf(old?.name ?: "") }
    var unit by remember { mutableStateOf(old?.unit ?: "$") }
    var before by remember { mutableStateOf(old?.unitBefore ?: true) }
    val units = listOf("$" to true, "€" to true, "£" to true, "min" to false, "pages" to false, "km" to false)
    var ownUnit by remember { mutableStateOf(old != null && old.kind == GoalKind.Amount && (old.unit to old.unitBefore) !in units) }
    fun raw(v: Long) = plain(v).replace(",", "")
    var dayText by remember { mutableStateOf(if (now != null && kind == GoalKind.Amount) raw(now.day) else "250") }
    var weekText by remember { mutableStateOf(if (now != null && kind == GoalKind.Amount) raw(now.week) else "1500") }
    var quickText by remember { mutableStateOf(old?.quick?.map(::raw) ?: suggestQuick(25_000).map(::raw)) }
    var quickTouched by remember { mutableStateOf(old != null) }
    var days by remember { mutableIntStateOf(if (now != null && kind != GoalKind.Amount) now.week.toInt() else 5) }
    var vessel by remember { mutableStateOf(old?.vessel ?: Vessel.entries[garden.biome.ordinal]) }
    var tint by remember { mutableIntStateOf(old?.tint ?: (ledger.data.goals.count { it.gardenId == garden.id } % tints.size)) }
    val lines = remember { mutableStateListOf(ItemLine()) }
    var asking by remember { mutableStateOf(false) }

    Title(if (old == null) "Plant a goal" else "Edit goal")
    if (old == null) {
        GoalKind.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                pair.forEach { k ->
                    val on = k == kind
                    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(Color.White).border(3.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(24.dp))
                        .clickable(role = Role.RadioButton) { kind = k }.semantics { selected = on }.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        PlantPicture(garden.biome, k, tints[tint], today.date().monthIndex(), Modifier.size(96.dp))
                        Words(k.label, MaterialTheme.typography.titleMedium)
                        Words(k.blurb, MaterialTheme.typography.bodySmall.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    Label("Name")
    Field(name, { name = it.take(40) }, when (kind) { GoalKind.Amount -> "Income"; GoalKind.Checklist -> "Little jobs"; GoalKind.Habit -> "Go for a walk"; GoalKind.Weekly -> "Call family" }, Modifier.fillMaxWidth())

    val dayV = parseAmount(dayText); val weekV = parseAmount(weekText)
    val g = Goal(gardenId = garden.id, name = name, kind = kind, unit = unit, unitBefore = before, targets = listOf(Target(0, 1, 1)), created = 0)
    if (kind == GoalKind.Amount) {
        Label("What are you counting?")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((u, b) in units) Pick(u, !ownUnit && unit == u, { ownUnit = false; unit = u; before = b })
            Pick("Something else", ownUnit, { if (!ownUnit) { ownUnit = true; unit = ""; before = false } })
        }
        // Symbols such as ¥ go in front of the number, words go after it.
        if (ownUnit) Field(unit, { unit = it.take(12); before = it.isNotBlank() && it.none(Char::isLetterOrDigit) }, "glasses, songs, ¥", Modifier.fillMaxWidth().padding(top = 10.dp), label = "Name of the unit")
        val word = unit.trim()
        val front = word.takeIf { before && it.isNotEmpty() }
        fun after(span: String) = if (before || word.isEmpty()) span else "$word $span"
        Label("How much are you aiming for?")
        Field(dayText, { dayText = it; if (!quickTouched) parseAmount(it)?.let { v -> quickText = suggestQuick(v).map(::raw) } }, "250", Modifier.fillMaxWidth().semantics { contentDescription = "Daily target" }, true, error = dayV == null, prefix = front, suffix = after("a day"))
        Spacer(Modifier.height(8.dp))
        Field(weekText, { weekText = it }, "1500", Modifier.fillMaxWidth().semantics { contentDescription = "Weekly target" }, true, error = weekV == null, prefix = front, suffix = after("a week"))
        if (dayV != null && weekV != null) {
            val n = (weekV + dayV - 1) / dayV
            Words(if (weekV > dayV * 7) "That's more than 7 full days, so some will need to go over ${g.format(dayV)}." else "That's ${if (weekV % dayV == 0L) "" else "about "}$n full ${if (n == 1L) "day" else "days"} a week.",
                MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(top = 6.dp))
        }
        Label("Buttons for adding quickly")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 0 until 4) Field(quickText.getOrElse(i) { "" }, { v -> quickTouched = true; quickText = List(4) { j -> if (j == i) v else quickText.getOrElse(j) { "" } } }, "", Modifier.weight(1f).semantics { contentDescription = "Quick button ${i + 1}" }, true, prefix = "+${front.orEmpty()}")
        }
        Label("Fill a")
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Vessel.entries.forEach { v ->
                val on = v == vessel
                Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(Color.White).border(3.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(20.dp)).clickable(role = Role.RadioButton) { vessel = v }.semantics { selected = on }.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(50.dp, 60.dp)) { vessel(v, tints[tint], .6f, 0f, 0f, 0f, on) }
                    Words(v.label, MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
    if (kind == GoalKind.Checklist && old == null) {
        Label("Things to do every day")
        ItemLines(lines)
        Words("You can add things for a single day later.", MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(top = 6.dp))
    }
    if (kind == GoalKind.Checklist || kind == GoalKind.Habit) {
        Label(if (kind == GoalKind.Habit) "Days a week" else "Full days a week")
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            for (n in 1..7) Squish({ days = n }, Modifier.weight(1f), if (n == days) MaterialTheme.colorScheme.primary else Color.White, 18.dp, label = "$n days", pad = PaddingValues(0.dp, 10.dp)) { Words("$n", MaterialTheme.typography.titleMedium, if (n == days) Color.White else MaterialTheme.colorScheme.primary) }
        }
    }
    Label("Colour")
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        tints.forEachIndexed { i, t ->
            Box(Modifier.size(48.dp).clip(CircleShape).background(t.main).border(if (i == tint) 4.dp else 0.dp, if (i == tint) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape).clickable(role = Role.RadioButton) { tint = i }.semantics { contentDescription = t.name; selected = i == tint })
        }
    }
    Spacer(Modifier.height(24.dp))
    val items = lines.map { it.text.trim() }.filter { it.isNotEmpty() }
    val ok = name.isNotBlank() && (kind != GoalKind.Amount || (dayV != null && weekV != null))
    Squish({
        val t = when (kind) { GoalKind.Amount -> Target(today, dayV!!, weekV!!); GoalKind.Weekly -> Target(today, 1, 1); else -> Target(today, 1, days.toLong()) }
        val quick = quickText.mapNotNull(::parseAmount).distinct()
        onSave(
            if (old == null) Goal(gardenId = garden.id, name = name.trim(), kind = kind, unit = unit.trim(), unitBefore = before, targets = listOf(t), quick = quick, vessel = vessel, tint = tint, items = items.map { Item(name = it, from = today) }, created = today)
            else old.copy(name = name.trim(), unit = unit.trim(), unitBefore = before, quick = quick, vessel = vessel, tint = tint,
                targets = if (now!!.day == t.day && now.week == t.week) old.targets else old.targets.filter { it.from < today } + t)
        )
    }, Modifier.fillMaxWidth(), enabled = ok) { Words(if (old == null) "Plant it" else "Save changes", MaterialTheme.typography.titleMedium, Color.White) }
    if (!ok) Words(if (name.isBlank()) "Give it a name first." else "The daily and weekly amounts need to be above zero.", MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(top = 8.dp))
    if (old != null) {
        Words("New targets count from this week on. Plants you've already grown stay as they are.", MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.padding(top = 10.dp))
        Row(Modifier.padding(top = 8.dp)) {
            TextButton({ onRetire(old) }) { Words("Retire goal, keep plants", MaterialTheme.typography.labelLarge) }
            TextButton({ asking = true }) { Words("Delete", MaterialTheme.typography.labelLarge, Color(0xFFB3304D)) }
        }
        if (asking) Confirm("Delete ${old.name}?", "Everything logged for it and all its plants go too. This can't be undone.", "Delete goal", { onDelete(old) }) { asking = false }
    }
}

/** One line of a list being written. */
private class ItemLine { var text by mutableStateOf(""); val focus = FocusRequester() }

/** One field for each item. Once the last one is filled in, the keyboard's next key or the button below adds another. */
@Composable
private fun ItemLines(lines: MutableList<ItemLine>) {
    var fresh by remember { mutableStateOf<ItemLine?>(null) }
    LaunchedEffect(fresh) { fresh?.let { runCatching { it.focus.requestFocus() } } }
    fun next(after: ItemLine) {
        if (after.text.isBlank()) return
        val i = lines.indexOf(after)
        if (i < lines.lastIndex) lines[i + 1].focus.requestFocus() else ItemLine().let { lines += it; fresh = it }
    }
    val hints = listOf("Dishes", "Tidy desk", "Reply to messages")
    lines.forEachIndexed { i, line ->
        key(line) {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(line.text, { line.text = it.take(80) }, hints.getOrElse(i) { "Something else" }, Modifier.weight(1f).semantics { contentDescription = "Item ${i + 1}" }, focus = line.focus, ime = ImeAction.Next) { next(line) }
                if (lines.size > 1) Box(Modifier.size(48.dp).clip(CircleShape).clickable { lines.remove(line) }.semantics { contentDescription = "Remove item ${i + 1}" }, Alignment.Center) { Icon(Glyph.Close, MaterialTheme.colorScheme.onSurfaceVariant, 15.dp) }
            }
        }
    }
    if (lines.last().text.isNotBlank()) Squish({ next(lines.last()) }, color = Color.White) {
        Icon(Glyph.Plus, MaterialTheme.colorScheme.primary, 16.dp); Spacer(Modifier.width(10.dp)); Words("Add another", MaterialTheme.typography.labelLarge)
    }
}

/** What the number pad holds after [key] is pressed: digits, one point, two decimals, and no leading zeros. */
internal fun pressKey(text: String, key: Char): String = when {
    key == '<' -> text.dropLast(1)
    key == '.' -> if ('.' in text) text else text.ifEmpty { "0" } + "."
    '.' in text -> if (text.substringAfter('.').length < 2) text + key else text
    text == "0" -> key.toString()
    text.length < 8 -> text + key
    else -> text
}

/** The app's own number pad, so nothing slides up over the sheet. Presets add to whatever is there. */
@Composable
private fun AmountEntry(goal: Goal, feel: Feel, onAdd: (Long) -> Unit) {
    var text by remember { mutableStateOf("") }
    val v = parseAmount(text)
    val style = MaterialTheme.typography.displaySmall
    val dark = Color(0xFF3B2A3A)
    fun press(key: Char) { feel.tick(); text = pressKey(text, key) }

    val number = if (text.isEmpty()) "0" else plain((text.substringBefore('.').toLongOrNull() ?: 0) * 100) + if ('.' in text) "." + text.substringAfter('.') else ""
    val shown = when { goal.unit.isBlank() -> number; goal.unitBefore -> goal.unit + number; else -> "$number ${goal.unit}" }
    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.Center) {
        Words(shown, style, if (text.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
    if (goal.quick.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.spacedBy(8.dp)) {
        goal.quick.take(4).forEach { a ->
            Squish({ feel.tick(); val sum = (v ?: 0) + a; if (sum < 10_000_000_000) text = plain(sum).replace(",", "") }, Modifier.weight(1f), goal.tint().main, 20.dp, label = "Add ${goal.format(a)} to the amount", pad = PaddingValues(2.dp, 11.dp)) {
                Words(if (goal.unitBefore) "+${goal.format(a)}" else "+${plain(a)}", MaterialTheme.typography.titleMedium, dark, maxLines = 1)
            }
        }
    }
    for (row in listOf("123", "456", "789", ".0<")) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
        row.forEach { k ->
            Squish({ press(k) }, Modifier.weight(1f).height(58.dp), Color.White, 22.dp, label = when (k) { '<' -> "Delete last digit"; '.' -> "Decimal point"; else -> "$k" }, pad = PaddingValues(0.dp)) {
                if (k == '<') Icon(Glyph.Back, MaterialTheme.colorScheme.primary, 26.dp) else Words("$k", MaterialTheme.typography.headlineMedium)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Squish({ v?.let(onAdd) }, Modifier.fillMaxWidth(), enabled = v != null, pad = PaddingValues(18.dp, 15.dp)) { Words(if (v != null) "Pour in ${goal.format(v)}" else "Pour in", MaterialTheme.typography.titleLarge, Color.White, maxLines = 1) }
}

@Composable
private fun NewItem(onAdd: (String, Boolean) -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }
    Title("Add to the list")
    Field(text, { text = it.take(80) }, "Post the parcel", Modifier.fillMaxWidth(), focus = focus)
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Squish({ onAdd(text.trim(), false) }, Modifier.weight(1f), enabled = text.isNotBlank()) { Words("Just this day", MaterialTheme.typography.titleMedium, Color.White) }
        Squish({ onAdd(text.trim(), true) }, Modifier.weight(1f), Color.White, enabled = text.isNotBlank()) { Words("Every day", MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun DayLog(goal: Goal, ledger: Ledger, day: Long, onRemove: (String) -> Unit) {
    Title(day.date().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)))
    val list = ledger.entries(goal.id, day).sortedByDescending { it.at }
    if (list.isEmpty()) Words("Nothing added on this day yet.")
    list.forEach { e ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Color.White, RoundedCornerShape(18.dp)).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(goal.format(e.amount), MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (e.at > 0) Words(Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)), MaterialTheme.typography.bodyMedium, MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.size(50.dp).clip(CircleShape).clickable { onRemove(e.id) }.semantics { contentDescription = "Remove ${goal.format(e.amount)}" }, Alignment.Center) { Icon(Glyph.Close, MaterialTheme.colorScheme.onSurfaceVariant, 16.dp) }
        }
    }
}

@Composable
fun BiomeCard(b: Biome, on: Boolean, month: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val w = b.world
    Column(modifier.clip(RoundedCornerShape(26.dp)).background(Brush.verticalGradient(listOf(w.skyTop, w.skyLow))).border(4.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(26.dp))
        .clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PlantPicture(b, GoalKind.Amount, tints[listOf(0, 1, 2, 1)[b.ordinal]], month, Modifier.height(112.dp).fillMaxWidth())
        Words(b.label, MaterialTheme.typography.titleMedium, w.ink)
        Words(b.blurb, MaterialTheme.typography.bodySmall.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), w.ink)
    }
}

@Composable
private fun GardenEditor(old: Garden?, today: Long, canDelete: Boolean, onDelete: (Garden) -> Unit, onSave: (Garden) -> Unit) {
    var name by remember { mutableStateOf(old?.name ?: "") }
    var biome by remember { mutableStateOf(old?.biome ?: Biome.Desert) }
    var asking by remember { mutableStateOf(false) }
    Title(if (old == null) "New garden" else "Edit garden")
    Field(name, { name = it.take(30) }, biome.label, Modifier.fillMaxWidth(), label = "Name")
    Spacer(Modifier.height(14.dp))
    Biome.entries.chunked(2).forEach { pair -> Row(Modifier.padding(bottom = 10.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { pair.forEach { b -> BiomeCard(b, b == biome, today.date().monthIndex(), Modifier.weight(1f).fillMaxHeight()) { biome = b } } } }
    Spacer(Modifier.height(10.dp))
    Squish({ onSave((old ?: Garden(name = "", biome = biome, created = today)).copy(name = name.trim().ifEmpty { biome.label }, biome = biome)) }, Modifier.fillMaxWidth()) { Words(if (old == null) "Open garden" else "Save changes", MaterialTheme.typography.titleMedium, Color.White) }
    if (old != null && canDelete) {
        TextButton({ asking = true }) { Words("Delete garden", MaterialTheme.typography.labelLarge, Color(0xFFB3304D)) }
        if (asking) Confirm("Delete ${old.name}?", "Its goals, plants and everything logged go too. This can't be undone.", "Delete garden", { onDelete(old) }) { asking = false }
    }
}

@Composable
private fun GardenList(model: GardenModel, data: AppData, current: Garden, today: Long, onOpen: (Garden) -> Unit, onEdit: (Garden?) -> Unit, onRestore: (Goal) -> Unit) {
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    var incoming by remember { mutableStateOf<AppData?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) scope.launch { note = if (model.export(uri)) "Backup saved." else "The backup couldn't be written there. Try another folder." } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch { val d = model.read(uri); if (d == null) note = "That file isn't a Goal Gardens backup." else incoming = d } }

    Title("Your gardens")
    data.gardens.forEach { g ->
        val w = g.biome.world; val on = g.id == current.id
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(26.dp)).background(Brush.horizontalGradient(listOf(w.skyTop, w.skyLow))).border(4.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(26.dp)).clickable { onOpen(g) }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            PlantPicture(g.biome, GoalKind.Amount, tints[listOf(0, 1, 2, 1)[g.biome.ordinal]], today.date().monthIndex(), Modifier.size(70.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Words(g.name, MaterialTheme.typography.titleLarge, w.ink, maxLines = 1)
                val n = data.goals.count { it.gardenId == g.id && it.retired == null }
                Words(if (n == 0) "Nothing planted yet" else "$n ${if (n == 1) "goal" else "goals"} growing", MaterialTheme.typography.bodyMedium, w.ink)
            }
            RoundButton(Glyph.Pencil, "Edit ${g.name}", { onEdit(g) })
        }
    }
    Squish({ onEdit(null) }, Modifier.fillMaxWidth()) { Icon(Glyph.Plus, Color.White, 16.dp); Spacer(Modifier.width(10.dp)); Words("New garden", MaterialTheme.typography.titleMedium, Color.White) }

    val retired = data.goals.filter { it.gardenId == current.id && it.retired != null }
    if (retired.isNotEmpty()) {
        Label("Retired goals")
        retired.forEach { g -> Row(verticalAlignment = Alignment.CenterVertically) { Words(g.name, modifier = Modifier.weight(1f)); TextButton({ onRestore(g) }) { Words("Bring back", MaterialTheme.typography.labelLarge) } } }
    }

    Label("Settings")
    @Composable fun toggle(text: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Switch) { set(!on) }, verticalAlignment = Alignment.CenterVertically) { Words(text, modifier = Modifier.weight(1f)); Switch(on, set) }
    toggle("Sounds", data.settings.sound) { v -> model.settings { it.copy(sound = v) } }
    toggle("Vibration", data.settings.haptics) { v -> model.settings { it.copy(haptics = v) } }
    toggle("Weeks start on Sunday", data.settings.sundayStart) { v -> model.settings { it.copy(sundayStart = v) } }
    Row {
        TextButton({ save.launch("goal-gardens-${LocalDate.now()}.json") }) { Words("Save a backup", MaterialTheme.typography.labelLarge) }
        TextButton({ open.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) { Words("Restore", MaterialTheme.typography.labelLarge) }
    }
    if (data.gardens.none { it.name == "Sample garden" }) TextButton({
        val s = sampleGarden(Biome.entries[(current.biome.ordinal + 1) % 4], today.date())
        model.edit { d -> d.copy(gardens = d.gardens + s.gardens, goals = d.goals + s.goals, entries = d.entries + s.entries) }
        onOpen(s.gardens[0])
    }) { Words("Visit a sample garden", MaterialTheme.typography.labelLarge) }
    note?.let { Words(it, MaterialTheme.typography.bodyMedium) }
    incoming?.let { d -> Confirm("Replace everything?", "The backup has ${d.gardens.size} gardens and ${d.goals.size} goals. It takes the place of what's in the app now.", "Replace", { model.edit { d }; onOpen(d.gardens.firstOrNull() ?: current) }) { incoming = null } }
}

@Composable
fun Welcome(today: Long, time: State<Float>, onStart: (Garden) -> Unit) {
    var biome by remember { mutableStateOf(Biome.Meadow) }
    val w = biome.world
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(w.skyTop, w.skyLow))).verticalScroll(rememberScrollState()).safeDrawingPadding().padding(22.dp), Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(84.dp, 101.dp)) { vessel(Vessel.entries[biome.ordinal], tints[3], .62f, .12f, time.value, 0f, false, time.value % 4f > 3.85f) }
            Column(Modifier.padding(start = 16.dp)) {
                Words("Goal Gardens", MaterialTheme.typography.displaySmall, w.ink)
                Words("Fill the day, and watch the week grow.", MaterialTheme.typography.titleMedium, w.ink)
            }
        }
        Words("Where shall we plant?", MaterialTheme.typography.titleLarge, w.ink, Modifier.padding(top = 26.dp, bottom = 12.dp))
        Biome.entries.chunked(2).forEach { pair -> Row(Modifier.padding(bottom = 10.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { pair.forEach { b -> BiomeCard(b, b == biome, today.date().monthIndex(), Modifier.weight(1f).fillMaxHeight()) { biome = b } } } }
        Spacer(Modifier.height(16.dp))
        Squish({ onStart(Garden(name = biome.label, biome = biome, created = today)) }, Modifier.fillMaxWidth()) { Words("Open my garden", MaterialTheme.typography.titleLarge, Color.White) }
    }
}
