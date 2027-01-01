package garden.goalgardens

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** Everything the app stores. Plants are never stored: they are worked out from [entries]. */
@Serializable
data class AppData(
    val gardens: List<Garden> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val entries: List<Entry> = emptyList(),
    val settings: Settings = Settings(),
)

@Serializable
data class Settings(
    val sundayStart: Boolean = false,
    val sound: Boolean = true,
    val haptics: Boolean = true,
    val lastGarden: String? = null,
    val lastGoal: String? = null,
    /** Last month (year*12+month) the app was opened in, so a new plot can be revealed once. */
    val lastMonth: Int? = null,
)

@Serializable
enum class Biome(val label: String, val blurb: String) {
    Meadow("Sunny meadow", "Sunflowers on floating grass"),
    Desert("Cactus corner", "Chubby cacti with flower hats"),
    Glow("Glow grotto", "Mushrooms that light up at night"),
    Pond("Lily pond", "Lotuses resting on the water"),
}

@Serializable
data class Garden(
    val id: String = newId(),
    val name: String,
    val biome: Biome,
    /** Epoch day. The first plot belongs to this month, or to the first entry if that is earlier. */
    val created: Long,
)

@Serializable
enum class GoalKind(val label: String, val blurb: String) {
    Amount("Fill up", "Money, minutes, pages: anything you count"),
    Checklist("To-do list", "A few things to tick off each day"),
    Habit("Once a day", "One small thing, day after day"),
    Weekly("Once a week", "One thing to do each week"),
}

@Serializable
enum class Vessel(val label: String) { Bottle("Bottle"), Can("Watering can"), Jar("Jam jar"), Flask("Potion") }

/**
 * Targets in force from [from] (epoch day) onwards. Changing a target adds a new one, so plants
 * that were already grown keep the target they were grown with.
 *
 * Amount: [day] and [week] in hundredths. Checklist and Habit: [week] is a number of days.
 */
@Serializable
data class Target(val from: Long, val day: Long, val week: Long)

@Serializable
data class Goal(
    val id: String = newId(),
    val gardenId: String,
    val name: String,
    val kind: GoalKind,
    val unit: String = "",
    val unitBefore: Boolean = false,
    val targets: List<Target>,
    /** Quick-add buttons, in hundredths. */
    val quick: List<Long> = emptyList(),
    val vessel: Vessel = Vessel.Bottle,
    val tint: Int = 0,
    val items: List<Item> = emptyList(),
    val created: Long,
    /** Set when the goal is retired; its plants stay in the garden. */
    val retired: Long? = null,
)

/** A checklist item: on every day between [from] and [until], or on one day when they are equal. */
@Serializable
data class Item(val id: String = newId(), val name: String, val from: Long, val until: Long? = null) {
    fun on(day: Long) = day >= from && (until == null || day <= until)
}

/** One thing the person did. [amount] is in hundredths (100 for a tick). */
@Serializable
data class Entry(
    val id: String = newId(),
    val goalId: String,
    val day: Long,
    val amount: Long = 100,
    val itemId: String? = null,
    val at: Long = 0,
)

fun newId(): String = UUID.randomUUID().toString()

fun Goal.target(day: Long): Target =
    targets.lastOrNull { it.from <= day } ?: targets.first()

/** Parses "1,250.5" into hundredths, or null when it is not a positive number. */
fun parseAmount(text: String): Long? {
    val t = text.trim().replace(" ", "")
    // A single comma followed by one or two digits is a decimal comma; other commas group thousands.
    val norm = if ('.' !in t && Regex("^\\d*,\\d{1,2}$").matches(t)) t.replace(',', '.') else t.replace(",", "")
    if (!Regex("^\\d*\\.?\\d*$").matches(norm) || norm.none { it.isDigit() } || norm.length > 13) return null
    return BigDecimal(norm).movePointRight(2).setScale(0, RoundingMode.HALF_UP).toLong().takeIf { it > 0 }
}

fun plain(hundredths: Long): String {
    val pattern = if (hundredths % 100 == 0L) "#,##0" else "#,##0.00"
    return DecimalFormat(pattern, DecimalFormatSymbols(Locale.US)).format(BigDecimal.valueOf(hundredths, 2))
}

fun Goal.format(hundredths: Long): String {
    val n = if (unitBefore) plain(hundredths) else plain(hundredths).let { if ('.' in it) it.trimEnd('0') else it }
    return when {
        unit.isBlank() -> n
        unitBefore -> "$unit$n"
        else -> "$n $unit"
    }
}

/** Friendly round quick-add amounts for a day target: about 4%, 10%, 20% and 40% of it. */
fun suggestQuick(dayTarget: Long): List<Long> {
    val whole = dayTarget >= 1000
    fun nice(v: Double): Long {
        var step = if (whole) 100.0 else 10.0
        while (true) {
            for (m in listOf(1.0, 2.0, 2.5, 5.0)) {
                val c = step * m
                if (whole && c % 100 != 0.0) continue
                if (c >= v * 0.85) return c.toLong()
            }
            step *= 10
        }
    }
    return listOf(.04, .1, .2, .4).map { nice(dayTarget * it) }.distinct()
}

fun Long.date(): LocalDate = LocalDate.ofEpochDay(this)
fun LocalDate.monthIndex() = year * 12 + monthValue - 1
