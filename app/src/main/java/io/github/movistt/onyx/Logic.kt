package io.github.movistt.onyx

import java.text.Normalizer
import java.text.NumberFormat
import java.util.Locale

/** Kleinbuchstaben ohne Akzente, damit „cafe“ auch „Café“ findet. */
fun norm(s: String): String =
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

/** 0 = beginnt damit, 1 = ein Wort beginnt damit, 2 = kommt vor, null = kein Treffer. */
fun rank(label: String, query: String): Int? {
    val l = norm(label)
    val q = norm(query)
    return when {
        l.startsWith(q) -> 0
        l.split(' ', '-', '.').any { it.startsWith(q) } -> 1
        q in l -> 2
        else -> null
    }
}

/** Ist Version a neuer als b? „1.10.0“ ist neuer als „1.9“. */
fun newer(a: String, b: String): Boolean {
    fun parts(v: String) = v.split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0); if (d != 0) return d > 0 }
    return false
}

/** Rechnet einfache Ausdrücke wie „12*8+1,5“. Gibt null zurück, wenn es keine Rechnung ist. */
fun calc(input: String): String? {
    val t = input.filterNot { it.isWhitespace() }.replace(',', '.').replace('x', '*').replace('×', '*').replace('÷', '/').replace(':', '/')
    if (!Regex("[\\d.+\\-*/()]+").matches(t) || !Regex("[\\d)][+\\-*/]").containsMatchIn(t)) return null
    var i = 0
    fun sum(): Double {
        fun atom(): Double {
            if (i < t.length && t[i] == '-') { i++; return -atom() }
            if (i < t.length && t[i] == '(') {
                i++
                val v = sum()
                require(i < t.length && t[i] == ')')
                i++
                return v
            }
            val m = requireNotNull(Regex("\\d*\\.?\\d+").matchAt(t, i))
            i += m.value.length
            return m.value.toDouble()
        }
        fun product(): Double {
            var v = atom()
            while (i < t.length && t[i] in "*/") v = if (t[i++] == '*') v * atom() else v / atom()
            return v
        }
        var v = product()
        while (i < t.length && t[i] in "+-") v = if (t[i++] == '+') v + product() else v - product()
        return v
    }
    val v = try { sum() } catch (_: IllegalArgumentException) { return null }
    if (i != t.length || v.isNaN() || v.isInfinite()) return null
    return NumberFormat.getNumberInstance(Locale.GERMANY).apply { maximumFractionDigits = 8 }.format(v)
}

private val HOURS = listOf("zwölf", "eins", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn", "elf")

/** Uhrzeit in Worten, auf fünf Minuten gerundet. */
fun timeWords(hour: Int, minute: Int): List<String> {
    val five = (minute + 2) / 5
    val h = hour + if (five == 12) 1 else 0
    val a = HOURS[h % 12]
    val b = HOURS[(h + 1) % 12]
    return when (five % 12) {
        0 -> listOf("Punkt", a)
        1 -> listOf("Fünf", "nach", a)
        2 -> listOf("Zehn", "nach", a)
        3 -> listOf("Viertel", "nach", a)
        4 -> listOf("Zwanzig", "nach", a)
        5 -> listOf("Fünf vor", "halb", b)
        6 -> listOf("Halb", b)
        7 -> listOf("Fünf nach", "halb", b)
        8 -> listOf("Zwanzig", "vor", b)
        9 -> listOf("Viertel", "vor", b)
        10 -> listOf("Zehn", "vor", b)
        else -> listOf("Fünf", "vor", b)
    }
}

enum class Kind { APP, FOLDER, OWN, EXT }

/** Ein Feld auf dem Start. page = -1 ist das Dock, Reihen und Spalten zählen ab 0. */
data class Item(
    val id: Long, val kind: Kind, val page: Int, val r: Int, val c: Int, val w: Int = 1, val h: Int = 1,
    val key: String = "", val kids: List<String> = emptyList(), val name: String = "", val glyph: String = "", val wid: Int = 0,
)

const val ROWS = 6
const val COLS = 4

fun List<Item>.fits(page: Int, r: Int, c: Int, w: Int, h: Int, except: Long = -1): Boolean {
    if (r < 0 || c < 0 || c + w > COLS || r + h > (if (page < 0) 1 else ROWS) || (page < 0 && h * w > 1)) return false
    return none { it.id != except && it.page == page && it.r < r + h && r < it.r + it.h && it.c < c + w && c < it.c + it.w }
}

/** Erstes freies Feld ab einer Seite. Hinter der letzten Seite beginnt eine neue. */
fun List<Item>.free(from: Int, w: Int, h: Int): Triple<Int, Int, Int> {
    var p = maxOf(0, from)
    while (true) {
        for (r in 0..ROWS - h) for (c in 0..COLS - w) if (fits(p, r, c, w, h)) return Triple(p, r, c)
        p++
    }
}

/** Entfernt leere Seiten und rückt die übrigen auf. */
fun List<Item>.compact(): List<Item> {
    val used = filter { it.page >= 0 }.map { it.page }.distinct().sorted()
    return map { if (it.page < 0) it else it.copy(page = used.indexOf(it.page)) }
}
