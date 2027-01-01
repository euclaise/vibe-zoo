package garden.goalgardens

import java.time.YearMonth
import java.util.Locale
import java.time.format.TextStyle

/** Pure rules that turn the log into plants. No Android, no clock: "today" is always passed in. */

fun weekStart(day: Long, sundayStart: Boolean): Long {
    val dow = day.date().dayOfWeek.value // Mon=1..Sun=7
    return day - if (sundayStart) dow % 7 else dow - 1
}

/** A week belongs to the month that holds most of it, i.e. the month of its fourth day. */
fun weekMonth(start: Long): Int = (start + 3).date().monthIndex()

fun weeksOfMonth(month: Int, sundayStart: Boolean): List<Long> {
    val first = YearMonth.of(month / 12, month % 12 + 1).atDay(1).toEpochDay()
    var w = weekStart(first, sundayStart)
    if (weekMonth(w) < month) w += 7
    return generateSequence(w) { it + 7 }.takeWhile { weekMonth(it) == month }.toList()
}

fun monthName(month: Int): String =
    java.time.Month.of(month % 12 + 1).getDisplayName(TextStyle.FULL, Locale.getDefault())

data class DayState(
    val day: Long,
    /** Hundredths for Amount; number of things done otherwise. */
    val done: Long,
    val target: Long,
) {
    val fraction: Float get() = if (target <= 0) 0f else (done.toDouble() / target).toFloat()
    val hit: Boolean get() = target > 0 && done >= target
}

data class WeekState(
    val goal: Goal,
    val start: Long,
    val days: List<DayState>,
    val done: Long,
    val target: Long,
) {
    val fraction: Float get() = if (target <= 0) 0f else (done.toDouble() / target).toFloat()
    val hit: Boolean get() = target > 0 && done >= target
    val fullDays: Int get() = days.count { it.hit }
    val started: Boolean get() = done > 0 || days.any { it.done > 0 }

    /**
     * How tall the plant stands. Today's amount stays in the bottle until the day is full (or the
     * week is), then it is poured on. Anything from earlier days has already soaked in.
     */
    fun growth(today: Long): Float {
        if (hit) return fraction
        if (goal.kind != GoalKind.Amount) {
            // Checklist leaves appear as items are ticked, so part-done days count for a bit.
            if (goal.kind != GoalKind.Checklist) return fraction
            val part = days.filter { !it.hit }.sumOf { it.fraction.toDouble() }.toFloat() * .4f
            return ((fullDays + part) / target.coerceAtLeast(1)).coerceAtMost(.97f)
        }
        val held = days.firstOrNull { it.day == today && !it.hit }?.done ?: 0
        return if (target <= 0) 0f else ((done - held).toDouble() / target).toFloat()
    }
}

/** An index over the log, so a garden with years of entries is only scanned once per change. */
class Ledger(val data: AppData) {
    private val byGoalDay: Map<String, Map<Long, List<Entry>>> =
        data.entries.groupBy { it.goalId }.mapValues { (_, v) -> v.groupBy { it.day } }
    private val cache = HashMap<Pair<String, Long>, WeekState>()

    fun entries(goalId: String, day: Long): List<Entry> = byGoalDay[goalId]?.get(day).orEmpty()
    fun firstDay(goalId: String): Long? = byGoalDay[goalId]?.keys?.minOrNull()
    fun ticked(goalId: String, day: Long): Set<String> = entries(goalId, day).mapNotNull { it.itemId }.toSet()

    fun day(goal: Goal, day: Long): DayState = when (goal.kind) {
        GoalKind.Amount -> DayState(day, entries(goal.id, day).sumOf { it.amount }, goal.target(day).day)
        GoalKind.Checklist -> {
            val items = goal.items.filter { it.on(day) }
            val t = ticked(goal.id, day)
            DayState(day, items.count { it.id in t }.toLong(), items.size.toLong())
        }
        GoalKind.Habit, GoalKind.Weekly -> DayState(day, if (entries(goal.id, day).isEmpty()) 0 else 1, 1)
    }

    fun week(goal: Goal, start: Long): WeekState = cache.getOrPut(goal.id to start) {
        val days = (0L..6L).map { day(goal, start + it) }
        // The target in force at the end of the week counts, so a change applies to the current week.
        val t = goal.target(start + 6).week
        val (done, target) = when (goal.kind) {
            GoalKind.Amount -> days.sumOf { it.done } to t
            GoalKind.Checklist, GoalKind.Habit -> days.count { it.hit }.toLong() to t
            GoalKind.Weekly -> (if (days.any { it.done > 0 }) 1L else 0L) to 1L
        }
        WeekState(goal, start, days, done, target)
    }

    /** Weeks of [month] in which a Weekly goal was done, out of all of them. */
    fun month(goal: Goal, month: Int): Pair<Int, Int> {
        val weeks = weeksOfMonth(month, data.settings.sundayStart)
        return weeks.count { week(goal, it).hit } to weeks.size
    }

    /** Months the garden covers, oldest first, up to and including the current one. */
    fun months(garden: Garden, today: Long): IntRange {
        val sun = data.settings.sundayStart
        val first = data.goals.filter { it.gardenId == garden.id }.mapNotNull { firstDay(it.id) }
            .plus(garden.created).min()
        val now = weekMonth(weekStart(today, sun))
        return weekMonth(weekStart(first, sun)).coerceAtMost(now)..now
    }

    /** Goals that have a place in the plot of [month]. */
    fun goalsIn(garden: Garden, month: Int): List<Goal> {
        val weeks = weeksOfMonth(month, data.settings.sundayStart)
        val end = weeks.last() + 6
        return data.goals.filter { g ->
            g.gardenId == garden.id &&
                ((g.created <= end && (g.retired == null || g.retired >= weeks.first())) ||
                    weeks.any { week(g, it).started })
        }
    }

    fun blooms(garden: Garden, month: Int): Int =
        goalsIn(garden, month).sumOf { g -> weeksOfMonth(month, data.settings.sundayStart).count { week(g, it).hit } }
}

/** What one action changed, so the screen knows what to celebrate. */
data class Outcome(
    val before: WeekState,
    val after: WeekState,
    val day: Long,
) {
    private fun dayOf(w: WeekState) = w.days.first { it.day == day }
    val dayHit get() = !dayOf(before).hit && dayOf(after).hit
    val weekHit get() = !before.hit && after.hit
    val dayBefore get() = dayOf(before)
    val dayAfter get() = dayOf(after)
}
