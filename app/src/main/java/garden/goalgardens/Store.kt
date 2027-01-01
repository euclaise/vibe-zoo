package garden.goalgardens

import android.app.Application
import android.net.Uri
import android.util.AtomicFile
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** One JSON file, written atomically. An unreadable file is set aside, never overwritten. */
class Store(private val dir: File) {
    private val file = AtomicFile(File(dir, "garden.json"))

    fun load(): AppData {
        if (!file.baseFile.exists() && !File(dir, "garden.json.bak").exists()) return AppData()
        val text = file.readFully().decodeToString()
        return runCatching { json.decodeFromString<AppData>(text) }.getOrElse {
            File(dir, "garden-unreadable-${System.currentTimeMillis()}.json").writeText(text)
            AppData()
        }
    }

    fun save(data: AppData) {
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(AppData.serializer(), data).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}

class GardenModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app.filesDir)
    private val _data = MutableStateFlow(store.load())
    val data: StateFlow<AppData> = _data

    // Saves run one at a time, newest state only, and outlive the screen.
    private val dirty = Channel<Unit>(Channel.CONFLATED)
    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (x in dirty) store.save(_data.value)
        }
    }

    fun edit(change: (AppData) -> AppData) {
        _data.update(change)
        dirty.trySend(Unit)
    }

    /** Applies [change] to the log and reports what it did to the goal's week. */
    fun log(goal: Goal, day: Long, change: (List<Entry>) -> List<Entry>): Outcome {
        val start = weekStart(day, _data.value.settings.sundayStart)
        val before = Ledger(_data.value).week(goal, start)
        edit { it.copy(entries = change(it.entries)) }
        return Outcome(before, Ledger(_data.value).week(goal, start), day)
    }

    fun settings(change: (Settings) -> Settings) = edit { it.copy(settings = change(it.settings)) }

    fun saveGoal(goal: Goal) = edit { d ->
        d.copy(goals = if (d.goals.any { it.id == goal.id }) d.goals.map { if (it.id == goal.id) goal else it } else d.goals + goal)
    }

    fun deleteGoal(id: String) = edit { d ->
        d.copy(goals = d.goals.filter { it.id != id }, entries = d.entries.filter { it.goalId != id })
    }

    fun saveGarden(g: Garden) = edit { d ->
        d.copy(gardens = if (d.gardens.any { it.id == g.id }) d.gardens.map { if (it.id == g.id) g else it } else d.gardens + g)
    }

    fun deleteGarden(id: String) = edit { d ->
        val gone = d.goals.filter { it.gardenId == id }.map { it.id }.toSet()
        d.copy(
            gardens = d.gardens.filter { it.id != id },
            goals = d.goals.filter { it.id !in gone },
            entries = d.entries.filter { it.goalId !in gone },
        )
    }

    suspend fun export(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use {
                it.write(json.encodeToString(AppData.serializer(), _data.value).encodeToByteArray())
            }
        }.isSuccess
    }

    /** Reads a backup without applying it; null when the file is not a Goal Gardens backup. */
    suspend fun read(uri: Uri): AppData? = withContext(Dispatchers.IO) {
        runCatching {
            val text = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            json.decodeFromString<AppData>(text).takeIf { d ->
                "\"gardens\"" in text && d.goals.all { g -> g.targets.isNotEmpty() && d.gardens.any { it.id == g.gardenId } }
            }
        }.getOrNull()
    }
}

/** A few months of believable history, for trying the app out and for screenshots. */
fun sampleGarden(biome: Biome, today: LocalDate, months: Long = 5, name: String = "Sample garden"): AppData {
    val rnd = kotlin.random.Random(biome.ordinal + 7)
    val start = today.minusMonths(months).withDayOfMonth(1).toEpochDay()
    val now = today.toEpochDay()
    val garden = Garden(name = name, biome = biome, created = start)
    fun t(day: Long, week: Long) = listOf(Target(start, day, week))
    val income = Goal(gardenId = garden.id, name = "Income", kind = GoalKind.Amount, unit = "$", unitBefore = true,
        targets = t(25_000, 150_000), quick = suggestQuick(25_000), vessel = Vessel.entries[biome.ordinal], tint = 0, created = start)
    val read = Goal(gardenId = garden.id, name = "Reading", kind = GoalKind.Amount, unit = "pages",
        targets = t(2_000, 10_000), quick = listOf(100, 500, 1_000), vessel = Vessel.Jar, tint = 3, created = start)
    val items = listOf("Dishes", "Tidy desk", "Reply to messages").map { Item(name = it, from = start) }
    val chores = Goal(gardenId = garden.id, name = "Little jobs", kind = GoalKind.Checklist, targets = t(0, 5), items = items, tint = 1, created = start)
    val walk = Goal(gardenId = garden.id, name = "Go for a walk", kind = GoalKind.Habit, targets = t(1, 5), tint = 2, created = start)
    val call = Goal(gardenId = garden.id, name = "Call family", kind = GoalKind.Weekly, targets = t(1, 1), tint = 4, created = start)
    val e = mutableListOf<Entry>()
    for (d in start..now) {
        val last = d == now
        if (last) e += Entry(goalId = income.id, day = d, amount = 14_500)
        else if (rnd.nextFloat() < .88f) e += Entry(goalId = income.id, day = d, amount = rnd.nextLong(150, 330) * 100)
        if (rnd.nextFloat() < .75f) e += Entry(goalId = read.id, day = d, amount = rnd.nextLong(8, 34) * 100)
        items.forEachIndexed { i, it -> if (rnd.nextFloat() < .9f && !(last && i == 2)) e += Entry(goalId = chores.id, day = d, itemId = it.id) }
        if (!last && rnd.nextFloat() < .8f) e += Entry(goalId = walk.id, day = d)
        if (d.date().dayOfWeek.value == 6 && rnd.nextFloat() < .8f) e += Entry(goalId = call.id, day = d)
    }
    return AppData(listOf(garden), listOf(income, read, chores, walk, call), e)
}
