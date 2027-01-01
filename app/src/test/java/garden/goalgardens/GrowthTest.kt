package garden.goalgardens

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class GrowthTest {
    private val mon = LocalDate.of(2026, 12, 28).toEpochDay()
    private val income = Goal(
        id = "g", gardenId = "x", name = "Income", kind = GoalKind.Amount, unit = "$", unitBefore = true,
        targets = listOf(Target(mon, 25_000, 150_000)), created = mon,
    )
    private fun ledger(g: Goal, vararg e: Pair<Long, Long>) =
        Ledger(AppData(goals = listOf(g), entries = e.map { Entry(goalId = g.id, day = it.first, amount = it.second) }))

    @Test fun weekGoalCountsMoneyNotFullDays() {
        // Three big days beat the week target with only three full days.
        val w = ledger(income, mon to 50_000, mon + 1 to 50_000, mon + 2 to 50_000).week(income, mon)
        assertTrue(w.hit); assertEquals(3, w.fullDays)
        // Six days just under target never fill a bottle, but money still adds up.
        val v = ledger(income, *(0L..5L).map { mon + it to 24_900L }.toTypedArray()).week(income, mon)
        assertFalse(v.hit); assertEquals(0, v.fullDays); assertEquals(149_400, v.done)
    }

    @Test fun todayStaysInTheBottleUntilTheDayIsFull() {
        val part = ledger(income, mon to 25_000, mon + 1 to 10_000).week(income, mon)
        assertEquals(1 / 6f, part.growth(today = mon + 1), .001f)
        assertEquals(35 / 150f, part.growth(today = mon + 2), .001f) // soaked in overnight
        val full = ledger(income, mon to 25_000, mon + 1 to 25_000).week(income, mon)
        assertEquals(2 / 6f, full.growth(today = mon + 1), .001f)
    }

    @Test fun weekHitWithoutDayHitStillBlooms() {
        val w = ledger(income, mon to 149_000, mon + 1 to 1_000).week(income, mon)
        assertFalse(w.days[1].hit); assertTrue(w.hit); assertTrue(w.growth(mon + 1) >= 1f)
    }

    @Test fun newTargetsLeavePastWeeksAlone() {
        val g = income.copy(targets = income.targets + Target(mon + 7, 50_000, 300_000))
        val l = ledger(g, mon to 150_000, mon + 7 to 150_000)
        assertTrue(l.week(g, mon).hit)
        assertFalse(l.week(g, mon + 7).hit)
    }

    @Test fun everyWeekBelongsToExactlyOneMonth() {
        for (sunday in listOf(true, false)) {
            val from = LocalDate.of(2024, 1, 1).monthIndex()
            val all = (from..from + 48).flatMap { weeksOfMonth(it, sunday) }
            assertEquals(all.distinct(), all)
            all.zipWithNext { a, b -> assertEquals(7, b - a) }
            assertTrue((from..from + 48).all { weeksOfMonth(it, sunday).size in 4..5 })
        }
    }

    @Test fun checklistNeedsEveryItemOfThatDay() {
        val a = Item("a", "Dishes", mon); val b = Item("b", "Post office", mon + 1, mon + 1)
        val g = income.copy(kind = GoalKind.Checklist, items = listOf(a, b), targets = listOf(Target(mon, 0, 5)))
        val l = Ledger(AppData(goals = listOf(g), entries = listOf(
            Entry(goalId = "g", day = mon, itemId = "a"), Entry(goalId = "g", day = mon + 1, itemId = "a"))))
        assertTrue(l.day(g, mon).hit)
        assertFalse(l.day(g, mon + 1).hit)
        assertFalse(l.day(g, mon + 2).hit)
        assertEquals(1, l.week(g, mon).done)
        // A day with nothing on the list is not a finished day.
        assertFalse(l.day(g.copy(items = listOf(b)), mon).hit)
    }

    @Test fun chimesAreAudibleAndDontClip() {
        val pcm = render(listOf(Note(392.0, 0.0, .35, .3), Note(587.0, .1, .5, .3)))
        assertEquals((.6 * RATE).toInt(), pcm.size)
        assertTrue(pcm.maxOf { it.toInt() } in 6_000..31_000)
    }

    @Test fun numberPad() {
        fun type(keys: String) = keys.fold("", ::pressKey)
        assertEquals("125.50", type("125.50")); assertEquals("1.25", type("1.257")); assertEquals("1.2", type("1..2"))
        assertEquals("0.5", type(".5")); assertEquals("7", type("007")); assertEquals("12", type("123<")); assertEquals("", type("1<<"))
        assertEquals(8, type("123456789123").length)
    }

    @Test fun amounts() {
        assertEquals(125_050L, parseAmount("1,250.50"))
        assertEquals(1_250L, parseAmount("12,5"))
        assertEquals(10L, parseAmount(".1"))
        assertNull(parseAmount("0")); assertNull(parseAmount("")); assertNull(parseAmount("-5")); assertNull(parseAmount("."))
        assertEquals("$1,250.50", income.format(125_050))
        assertEquals("2.5 km", income.copy(unit = "km", unitBefore = false).format(250))
        assertEquals(listOf(1_000L, 2_500L, 5_000L, 10_000L), suggestQuick(25_000))
    }
}
