package com.analectaday

import android.content.Context
import org.json.JSONArray
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class Author(val zh: String, val en: String, val src: String)

data class Passage(
    val i: Int,
    val book: String,
    val ref: String,
    val zh: String,
    val en: String,
    val note: String,
    val author: Author?,
    val id: String,
    val url: String,
    val label: String,
    val short: String,
) {
    val sealZh: String get() = author?.zh ?: Books.zh(book)
    val heading: String get() = author?.en ?: label

    /** Text for copying / sharing, same shape as the web app's Copy. */
    fun asText(withZh: Boolean): String =
        (if (withZh) "$zh\n\n" else "") + en + "\n— " + label
}

object Books {
    val all = listOf(
        "lunyu" to ("論語" to "Analects"),
        "mengzi" to ("孟子" to "Mencius"),
        "daxue" to ("大學" to "Great Learning"),
        "zhongyong" to ("中庸" to "Doctrine of the Mean"),
        "neo" to ("宋明" to "Neo-Confucians"),
    )
    fun zh(b: String) = all.firstOrNull { it.first == b }?.second?.first ?: ""
    fun en(b: String) = all.firstOrNull { it.first == b }?.second?.second ?: b
}

private val LY = listOf(
    "xue-er", "wei-zheng", "ba-yi", "li-ren", "gong-ye-chang", "yong-ye", "shu-er", "tai-bo",
    "zi-han", "xiang-dang", "xian-jin", "yan-yuan", "zi-lu", "xian-wen", "wei-ling-gong",
    "ji-shi", "yang-huo", "wei-zi", "zi-zhang", "yao-yue",
)
private val MZ = listOf("liang-hui-wang", "gong-sun-chou", "teng-wen-gong", "li-lou", "wan-zhang", "gaozi", "jin-xin")
private val NON_ALNUM = Regex("[^a-z0-9]+")
private val MENGZI_REF = Regex("(\\d)([AB])")

/** The whole library plus the fixed daily cycle. Mirrors index.html's build()/forDay(). */
class Library(val passages: List<Passage>) {
    val order: IntArray = shuffledOrder(passages.size)

    fun forDay(date: LocalDate): Passage {
        val n = passages.size
        return passages[order[Math.floorMod(dayNumber(date), n.toLong()).toInt()]]
    }

    fun byId(id: String): Passage? = passages.firstOrNull { it.id == id }

    companion object {
        /** 2026-01-01 local date is day 0, as in the web app. */
        val BASE: LocalDate = LocalDate.of(2026, 1, 1)
        fun dayNumber(date: LocalDate): Long = ChronoUnit.DAYS.between(BASE, date)

        @Volatile private var cached: Library? = null

        fun get(context: Context): Library =
            cached ?: synchronized(this) {
                cached ?: context.applicationContext.assets.open("passages.json")
                    .bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
                    .also { cached = it }
            }

        fun parse(json: String): Library {
            val arr = JSONArray(json)
            val rows = (0 until arr.length()).map { i ->
                val row = arr.getJSONArray(i)
                (0 until 6).map { k -> if (k < row.length() && !row.isNull(k)) row.get(k).toString() else null }
            }
            return Library(build(rows))
        }

        fun build(rows: List<List<String?>>): List<Passage> {
            val seen = HashMap<String, Int>()
            return rows.mapIndexed { i, row ->
                val b = row[0] ?: ""
                val r = row[1] ?: ""
                val key = "$b|$r"
                val count = (seen[key] ?: 0) + 1
                seen[key] = count
                val id = NON_ALNUM.replace("$b-$r".lowercase(), "-") + (if (count > 1) "-$count" else "")
                val a = row.getOrNull(5)
                val au = if (!a.isNullOrEmpty()) {
                    val parts = a.split("|")
                    Author(parts.getOrElse(0) { "" }, parts.getOrElse(1) { "" }, parts.getOrElse(2) { "" })
                } else null
                var url = ""
                val label: String
                val short: String
                when (b) {
                    "lunyu" -> {
                        url = "https://ctext.org/analects/" + LY[r.substringBefore('.').toInt() - 1]
                        label = "Analects $r"; short = r
                    }
                    "mengzi" -> {
                        val m = MENGZI_REF.find(r)!!
                        url = "https://ctext.org/mengzi/" + MZ[m.groupValues[1].toInt() - 1] + "-" +
                            (if (m.groupValues[2] == "A") "i" else "ii")
                        label = "Mencius $r"; short = "Mencius $r"
                    }
                    "daxue" -> {
                        url = "https://ctext.org/liji/da-xue"
                        label = "Great Learning, " + (if (r == "Classic") "classic text" else r.replaceFirst("Comm.", "commentary ch."))
                        short = "Great Learning"
                    }
                    "zhongyong" -> {
                        url = "https://ctext.org/liji/zhong-yong"
                        label = "Doctrine of the Mean, ch. $r"; short = "Mean $r"
                    }
                    else -> {
                        label = (au?.en ?: "") + ", " + (au?.src ?: "")
                        short = au?.en ?: ""
                    }
                }
                Passage(i, b, r, row[2] ?: "", row[3] ?: "", row[4] ?: "", au, id, url, label, short)
            }
        }

        /**
         * Seeded Fisher–Yates shuffle, bit-for-bit the same as the web app
         * (mulberry32-style generator, seed 20260101), so the app and the
         * website show the same passage on the same date.
         */
        fun shuffledOrder(n: Int): IntArray {
            var s = 20260101
            fun rnd(): Double {
                s += 0x6D2B79F5
                var t = (s xor (s ushr 15)) * (1 or s)
                t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
                return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
            }
            val order = IntArray(n) { it }
            for (i in n - 1 downTo 1) {
                val j = Math.floor(rnd() * (i + 1)).toInt()
                val tmp = order[i]; order[i] = order[j]; order[j] = tmp
            }
            return order
        }
    }
}
