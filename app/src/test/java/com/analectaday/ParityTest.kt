package com.analectaday

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * expected.json was produced by running the original web app's JavaScript
 * (build() + forDay() from index.html) in node. These tests pin the Android
 * port to the exact same daily cycle, ids, labels and links.
 */
class ParityTest {
    private val expected = JSONObject(javaClass.getResource("/expected.json")!!.readText())
    private val library = Library.parse(File("src/main/assets/passages.json").readText())

    @Test fun shuffleOrderMatchesWebApp() {
        val arr = expected.getJSONArray("order")
        val want = IntArray(arr.length()) { arr.getInt(it) }
        assertEquals(700, want.size)
        assertArrayEquals(want, library.order)
    }

    @Test fun idsLabelsAndLinksMatchWebApp() {
        val arr = expected.getJSONArray("passages")
        assertEquals(arr.length(), library.passages.size)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val p = library.passages[i]
            assertEquals("id #$i", o.getString("id"), p.id)
            assertEquals("label #$i", o.getString("label"), p.label)
            assertEquals("short #$i", o.getString("short"), p.short)
            assertEquals("url #$i", o.getString("url"), p.url)
        }
        assertEquals("ids unique", library.passages.size, library.passages.map { it.id }.toSet().size)
    }

    @Test fun passageForDateMatchesWebApp() {
        val days = expected.getJSONArray("days")
        for (k in 0 until days.length()) {
            val (date, id) = days.getString(k).split(" ")
            assertEquals(date, id, library.forDay(LocalDate.parse(date)).id)
        }
    }

    @Test fun nextTriggerIsStrictlyInTheFuture() {
        fun at(d: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, d, h, m)
        // before the time today -> today
        assertEquals(at(11, 8, 0), DailyNotifier.nextTrigger(8, 0, at(11, 7, 59)))
        // exactly at the time (the alarm itself firing) -> tomorrow
        assertEquals(at(12, 8, 0), DailyNotifier.nextTrigger(8, 0, at(11, 8, 0)))
        // after the time -> tomorrow
        assertEquals(at(12, 8, 0), DailyNotifier.nextTrigger(8, 0, at(11, 21, 30)))
        // month rollover
        assertEquals(LocalDateTime.of(2027, 1, 1, 6, 30), DailyNotifier.nextTrigger(6, 30, at(31, 23, 0)))
    }
}
