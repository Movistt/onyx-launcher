package io.github.movistt.onyx

import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    @Test fun rechnen() {
        assertEquals("97,5", calc("12*8+1,5"))
        assertEquals("14", calc("2+3*4"))
        assertEquals("-20", calc("-(2+3)*4"))
        assertEquals("1", calc("7-3-3"))
        listOf("12", "wlan", "5/0", "3+", "(2+3", "1..2+3", "").forEach { assertNull(it, calc(it)) }
    }
    @Test fun versionen() {
        assertTrue(newer("1.1.0", "1.0.0"))
        assertTrue(newer("1.10.0", "1.9"))
        assertFalse(newer("1.0.0", "1.0.0"))
        assertFalse(newer("1.0", "1.0.0"))
        assertFalse(newer("1.0.9", "1.1.0"))
    }
    @Test fun suche() {
        assertEquals(0, rank("Kamera", "ka"))
        assertEquals(1, rank("Google Kalender", "ka"))
        assertEquals(2, rank("Einkauf", "ka"))
        assertEquals(0, rank("Übersetzer", "ub"))
        assertNull(rank("Uhr", "ka"))
    }
    @Test fun uhrInWorten() {
        assertEquals("Viertel vor vier", timeWords(15, 45).joinToString(" "))
        assertEquals("Punkt zwölf", timeWords(23, 58).joinToString(" "))
        assertEquals("Fünf vor halb eins", timeWords(12, 25).joinToString(" "))
    }
    @Test fun felder() {
        val a = listOf(Item(1, Kind.OWN, 0, 0, 0, 2, 2), Item(2, Kind.APP, 0, 0, 2))
        assertFalse(a.fits(0, 1, 1, 1, 1))
        assertTrue(a.fits(0, 1, 1, 1, 1, except = 1))
        assertEquals(Triple(0, 0, 3), a.free(0, 1, 1))
        assertEquals(Triple(0, 2, 0), a.free(0, 4, 2))
        val full = (0 until 24).map { Item(it.toLong(), Kind.APP, 0, it / 4, it % 4) }
        assertEquals(Triple(1, 0, 0), full.free(0, 1, 1))
        assertEquals(listOf(0, 1, -1), listOf(Item(1, Kind.APP, 0, 0, 0), Item(2, Kind.APP, 3, 0, 0), Item(3, Kind.APP, -1, 0, 0)).compact().map { it.page })
    }
}
