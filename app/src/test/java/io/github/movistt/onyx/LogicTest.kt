package io.github.movistt.onyx

import androidx.compose.ui.graphics.vector.PathNode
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
        fun s(name: String, q: String) = Term(name).score(q)
        assertEquals(0, s("Kamera", "ka")); assertEquals(1, s("Google Kalender", "ka")); assertEquals(3, s("Einkauf", "ka")); assertNull(s("Uhr", "ka"))
        listOf("ub", "üb", "ueb", "uebersetzer").forEach { assertEquals(it, 0, s("Übersetzer", it)) }
        assertEquals(0, s("WhatsApp", "whats app")); assertEquals(0, s("YouTube", "you tube")); assertEquals(0, s("Straßenbahn", "strass"))
        // Abkürzungen und Wortanfänge in beliebiger Reihenfolge
        assertEquals(2, s("YouTube", "yt")); assertEquals(2, s("Google Maps", "gm")); assertEquals(2, s("Google Maps", "maps goo"))
        assertNull(s("Discord", "+")); assertNull(s("Einkauf", "k"))
    }
    @Test fun sucheMitTippfehlern() {
        for ((q, name) in listOf("spotfy" to "Spotify", "sptoify" to "Spotify", "whtasapp" to "WhatsApp", "instgram" to "Instagram", "yutube" to "YouTube", "discrod" to "Discord", "calender" to "Kalender", "kalendar" to "Google Kalender", "netflx" to "Netflix"))
            assertEquals(q, 5, Term(name).score(q))
        // Kurze oder ganz andere Wörter gelten nicht als Tippfehler
        for ((q, name) in listOf("uhr" to "Uber", "maps" to "Chess", "bank" to "Bahn", "wetter" to "Twitter Lite", "steam" to "Telegram")) assertTrue("$q $name", Term(name).score(q).let { it == null || it == 5 && q == "bank" })
        assertEquals(1, typos("ab", "ba")); assertEquals(0, typos("kam", "kamera")); assertEquals(1, typos("kaamera", "kamera"))
    }
    @Test fun sucheNachBegriffen() {
        fun s(pkg: String, name: String, q: String) = Term(name, tagsOf(pkg, name)).score(q)
        assertEquals(4, s("com.spotify.music", "Spotify", "musik")); assertEquals(4, s("com.google.android.deskclock", "Uhr", "wecker"))
        assertEquals(4, s("com.google.android.gm", "Gmail", "e-mail")); assertEquals(4, s("com.paypal.android.p2pmobile", "PayPal", "ueberweisung"))
        assertNull(s("com.zhiliaoapp.musically", "TikTok", "musik")); assertNull(s("com.discord", "Discord", "wecker"))
    }
    @Test fun einstellungen() {
        for ((q, name) in listOf("wlan" to "WLAN", "hotspot" to "Hotspot", "nicht stören" to "Nicht stören", "stumm" to "Nicht stören", "dunkelmodus" to "Dunkles Design", "akku" to "Akku", "lautstärke" to "Ton und Vibration", "berechtigungen" to "Datenschutz", "update" to "System-Update"))
            assertEquals(q, name, settingsFor(q, false).firstOrNull()?.first)
        assertEquals("Bluetooth", settingsFor("bluetoth", true).first().first); assertTrue(settingsFor("bluetoth", false).isEmpty()); assertTrue(settingsFor("w", true).isEmpty())
        assertEquals("Jede Seite nur einmal", SETTINGS.size, SETTINGS.map { it.second.second }.toSet().size)
    }
    @Test fun motivBleibt() {
        assertEquals(1f, hold(0f), 0f); assertEquals(1f, hold(.6f), 0f); assertEquals(0f, hold(1f), 0f)
        assertTrue(hold(.7f) > hold(.8f))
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
        // Seite 2 (Index 1) ist leer und fällt weg: Die Angabe für Seite 3 rückt mit, die für die leere Seite verschwindet
        assertEquals(setOf(0, 1), setOf(0, 1, 2).compact(listOf(0, 2)))
        assertEquals(setOf(0), setOf(0, 1).compact(listOf(0)))
        assertEquals(setOf(0), setOf(0).compact(emptyList()))
    }
    @Test fun timerText() {
        assertEquals("10:00", restText(600_000)); assertEquals("0:01", restText(1)); assertEquals("0:00", restText(0)); assertEquals("1:00:05", restText(3_605_000)); assertEquals("9:59", restText(598_500))
    }
    @Test fun geraete() {
        assertEquals("earbuds", gearGlyph("CMF Buds Pro 2", 1024, 1028)); assertEquals("headphones", gearGlyph("WH-1000XM5", 1024, 1048)); assertEquals("watch", gearGlyph("CMF Watch Pro", 7936, 7936))
        assertEquals("speaker-high", gearGlyph("JBL Flip", 1024, 1044)); assertEquals("bluetooth", gearGlyph("Drucker", 1536, 1664))
    }
    @Test fun aehnlicheBilder() {
        val w = 64; val h = 142
        fun hill(top: Float, dx: Float, light: Float) = FloatArray(w * h) { val x = it % w - 32f - dx; val y = it / w; light * if (y > top + kotlin.math.abs(x) * 1.3f) .1f else if (y > 100 + 6 * kotlin.math.sin(x / 5)) .2f else .5f }
        fun look(a: FloatArray) = Sight(w, h, a, w, h, a, null)
        // Derselbe Berg woanders: In der Mitte wandert der Gipfel nach rechts unten, der Rückweg führt zurück
        val f = compare(look(hill(40f, 0f, 1f)), look(hill(48f, 8f, .6f)))!!
        val i = (13 * (Flow.COLS + 1) + 10) * 2
        assertTrue("${f.go[i]} ${f.go[i + 1]}", f.go[i] > .06f && f.go[i + 1] > .02f)
        assertTrue(f.back[i + 2] < -.06f)
        val r = java.util.Random(1)
        // Zufällige Kreise haben fast nie etwas gemeinsam
        fun dots() = FloatArray(w * 4 * h * 4).also { a -> repeat(14) { val x = r.nextInt(w * 4); val y = r.nextInt(h * 4); val s = 16 + r.nextInt(48); val v = r.nextFloat(); for (j in a.indices) if ((j % (w * 4) - x) * (j % (w * 4) - x) + (j / (w * 4) - y) * (j / (w * 4) - y) < s * s) a[j] = v } }
        val hits = (0 until 8).count { compare(sight(dots()), sight(dots())) != null }
        assertTrue("Zufallstreffer: $hits", hits <= 1)
    }
    /** Ein Bild mit 256 mal 568 Punkten samt seiner kleinen Fassung. */
    private fun sight(big: FloatArray) = Sight(64, 142, FloatArray(64 * 142) { var s = 0f; for (y in 0..3) for (x in 0..3) s += big[(it / 64 * 4 + y) * 256 + it % 64 * 4 + x]; s / 16 }, 256, 568, big, null)
    private fun sky(): FloatArray { val r = java.util.Random(7); return FloatArray(256 * 568) { .05f + .05f * (it / 256) / 568 }.also { a -> repeat(300) { a[r.nextInt(a.size)] = .5f + r.nextFloat() / 2 } } }
    @Test fun nurDasObjektWandert() {
        // Ein Mond zieht weiter, die Sterne bleiben stehen
        fun moon(cx: Int, cy: Int) = sky().also { a -> for (i in a.indices) { val x = i % 256 - cx; val y = i / 256 - cy; if (x * x + y * y < 625) a[i] = if ((x + 8) * (x + 8) + y * y < 60) .5f else .8f } }
        val f = compare(sight(moon(60, 120)), sight(moon(190, 180)))!!
        val (la, lb) = f.layer!!
        assertTrue(la.shape[120 * 256 + 60] > .9f && la.shape[180 * 256 + 190] < .1f && lb.shape[180 * 256 + 190] > .9f && lb.shape[120 * 256 + 60] < .1f)
        assertTrue("Himmel bleibt: ${la.hole.count { it > .1f }}", la.hole.count { it > .1f } < 256 * 568 * .04f)
        val i = (120 * Flow.ROWS / 568 * (Flow.COLS + 1) + 60 * Flow.COLS / 256) * 2
        assertEquals(130f / 256, f.go[i], .02f); assertEquals(60f / 568, f.go[i + 1], .01f)
        // Ein Berg wird höher, der Himmel daneben bleibt stehen
        fun hill(top: Int) = sky().also { a -> for (i in a.indices) { val y = i / 256; val v = (y - top) / (560f - top); if (v >= 0 && kotlin.math.abs(i % 256 - 128) < 150 * v) a[i] = .3f + .2f * kotlin.math.sin(v * 40) * kotlin.math.cos((i % 256 - 128) / 9f) } }
        val g = compare(sight(hill(300)), sight(hill(200)))!!
        assertNotNull(g.layer)
        assertTrue(g.layer!!.first.hole[100 * 256 + 40] < .1f && g.layer!!.first.shape[450 * 256 + 128] > .9f)
        val k = (320 * Flow.ROWS / 568 * (Flow.COLS + 1) + Flow.COLS / 2) * 2 + 1
        assertTrue("Gipfel wächst: ${g.go[k]}", g.go[k] < -.12f)
    }
    /** Zwei dunkle Gipfel, dazwischen heller Dunst, darüber ein Himmel mit Sternen. up verschiebt Berg und Dunst nach oben, nicht die Sterne. */
    private fun valley(w: Int, h: Int, up: Int): Pair<FloatArray, BooleanArray> {
        val rock = BooleanArray(w * h)
        val r = java.util.Random(3)
        val a = FloatArray(w * h) {
            val x = it % w; val y = it / w + up
            val ridge = h * .55f + minOf(kotlin.math.abs(x - w * .3f), kotlin.math.abs(x - w * .85f)) * .9f + 3 * kotlin.math.sin(x / 4f)
            rock[it] = y >= ridge
            if (rock[it]) .03f + .08f * (kotlin.math.sin(x / 3f) * kotlin.math.cos(y / 4f)).coerceAtLeast(0f) else .2f + .4f * kotlin.math.exp(-((ridge - y) / (h * .05f) + kotlin.math.abs(x - w * .575f) / (w * .16f)))
        }
        repeat(w * h / 400) { val i = r.nextInt(w * h); val v = .5f + r.nextFloat() / 2; if (!rock[i] && i / w < h * .45f) a[i] = v }
        return a to rock
    }
    @Test fun dunstIstKeinBerg() {
        val w = 270; val h = 600
        val (a, rock) = valley(w, h, 0)
        val fg = foreground(IntArray(w * h) { (a[it] * 255).toInt() * 0x10101 }, w, h)!!
        val wrong = fg.indices.count { fg[it] != rock[it] }
        assertTrue("falsch: $wrong", wrong < w * h * .012f)
        val i = ((h * .55f + w * .275f * .9f) * .97f).toInt() * w + (w * .575f).toInt()
        assertFalse("Dunst im Tal", fg[i])
    }
    @Test fun scheinWandertMit() {
        fun pic(up: Int): Sight { val (a, rock) = valley(256, 568, up); return sight(a).let { Sight(it.w, it.h, it.small, it.bw, it.bh, it.big, FloatArray(a.size) { i -> if (rock[i]) 1f else 0f }) } }
        val f = compare(pic(0), pic(45))!!
        assertTrue(f.byFront && !f.mixed)
        val g = f.glow!!
        assertTrue("Tal ${g[340 * 256 + 147]} oben ${g[60 * 256 + 147]}", g[340 * 256 + 147] > .8f && g[60 * 256 + 147] < .1f)
        val i = (28 * (Flow.COLS + 1) + 6) * 2 + 1
        assertEquals(-45f / 568, f.go[i], .012f)
    }
    @Test fun leereSeiten() {
        val a = Item(1, Kind.APP, 0, 0, 0); val b = Item(2, Kind.APP, 2, 0, 0)
        assertEquals(listOf(0, 1, 2), listOf(a, b).used(setOf(1)))
        assertEquals(listOf(a, b), listOf(a, b).compact(listOf(a, b).used(setOf(1))))
        assertEquals(listOf(0, 1), listOf(a, b).compact().map { it.page })
        assertEquals(listOf(0, 2, 3), listOf(0, 1, 2).map { it.after(1) })
    }
    @Test fun groesseZiehen() {
        val w = Item(1, Kind.OWN, 0, 2, 1, 2, 2)
        assertEquals(listOf(2, 3), w.sizes(Side.RIGHT, 2..4, 2..4, 6).map { it.w })
        assertEquals(listOf(1 to 2, 0 to 3), w.sizes(Side.LEFT, 2..4, 2..4, 6).map { it.c to it.w })
        assertEquals(listOf(2 to 2, 1 to 3, 0 to 4), w.sizes(Side.TOP, 2..4, 2..4, 6).map { it.r to it.h })
        assertEquals(listOf(2, 3, 4), w.sizes(Side.BOTTOM, 2..4, 2..6, 6).map { it.h })
        // Eine App im Weg weicht aus, ein Widget nicht, und auf einer vollen Seite geht nichts
        val app = Item(2, Kind.APP, 0, 2, 3)
        val l = listOf(w, app).settle(w.copy(w = 3), emptySet())!!
        assertTrue(l.first { it.id == 2L }.let { it.page == 0 && it.copy(r = 2, c = 3) == app && l.fits(0, it.r, it.c, 1, 1, 2) })
        assertNull(listOf(w, app.copy(h = 2)).settle(w.copy(w = 3), emptySet()))
        val full = (0 until 24).map { Item(10L + it, Kind.APP, 0, it / 4, it % 4) }.filterNot { it.r in 2..3 && it.c in 1..2 }
        assertNull((full + w).settle(w.copy(w = 3), emptySet()))
        assertNull(listOf(w).settle(w.copy(h = 5), emptySet()))
    }
    @Test fun gegenstuecke() {
        val same = { a: Item, b: Item -> a.key == b.key }
        val a = Item(1, Kind.OWN, 0, 0, 0, 2, 2, "CAL"); val b = Item(2, Kind.OWN, 1, 4, 0, 2, 2, "CAL"); val c = Item(3, Kind.OWN, 1, 0, 2, 2, 2, "CAL"); val far = Item(4, Kind.OWN, 3, 0, 0, 2, 2, "CAL")
        assertEquals(mapOf((1L to 1) to c, (3L to -1) to a), listOf(a, b, c, far).twins(same))
        for (m in Morph.entries) { assertEquals(1f to 0f, m.at(0f)); assertEquals(0f to 1f, m.at(1f)) }
        for (n in 0..20) { assertTrue(Morph.COVER.at(n / 20f).let { maxOf(it.first, it.second) } == 1f); assertTrue(Morph.THROUGH.at(n / 20f).let { minOf(it.first, it.second) } == 0f) }
    }
    @Test fun reiheOhneLeiste() {
        val full = (0 until 24).map { Item(it.toLong(), Kind.APP, 0, it / 4, it % 4) }
        assertFalse(emptyList<Item>().fits(0, 6, 0, 1, 1))
        assertTrue(emptyList<Item>().fits(0, 6, 0, 1, 1, bare = setOf(0)))
        assertFalse(emptyList<Item>().fits(0, 7, 0, 1, 1, bare = setOf(0)))
        assertFalse(emptyList<Item>().fits(1, 6, 0, 1, 1, bare = setOf(0)))
        assertEquals(Triple(0, 6, 0), full.free(0, 1, 1, setOf(0)))
        // Leiste kommt zurück: gleiche Spalte zuerst, Großes wird höchstens so hoch wie die Seite, volle Seiten geben weiter
        val a = Item(90, Kind.APP, 0, 6, 2); val b = Item(91, Kind.OWN, 0, 5, 0, 2, 2)
        assertEquals(listOf(a.copy(r = 5), b.copy(r = 4)), listOf(a, b).lift(0, emptySet()).sortedBy { it.id })
        assertEquals(listOf(b.copy(r = 0, h = 6)), listOf(b.copy(r = 0, h = 7)).lift(0, emptySet()))
        assertEquals(a.copy(page = 1, r = 0, c = 0), (full + a).lift(0, emptySet()).last())
        assertEquals(full.toSet(), (full + a).lift(0, emptySet()).filter { it.page == 0 }.toSet())
        assertEquals(full, full.lift(0, emptySet()))
    }
    @Test fun himmelUndMotiv() {
        // blauer Verlauf, darunter ein dunkler Berg mit Gipfel in der Mitte
        val w = 120; val h = 240
        val berg = { x: Int, y: Int -> y > 100 + kotlin.math.abs(x - 60) }
        val px = IntArray(w * h) { val x = it % w; val y = it / w; if (berg(x, y)) 0xFF302820.toInt() else 0xFF000000.toInt() or (60 + y / 4 shl 16) or (110 + y / 4 shl 8) or 200 }
        val fg = foreground(px, w, h)!!
        assertTrue((0 until w * h).count { fg[it] != berg(it % w, it / w) } < w * h / 50)
        assertNull(foreground(IntArray(w * h) { 0xFF808080.toInt() }, w, h))
        assertTrue(clockFits(.2f, 0f)); assertFalse(clockFits(.2f, .3f)); assertFalse(clockFits(0f, 0f))
    }
    @Test fun logoFreistellen() {
        // weißer Ring auf Orange: außen und im Loch verschwindet die Farbe
        val n = 100
        fun d(i: Int) = kotlin.math.hypot(i % n - 50.0, i / n - 50.0)
        val px = IntArray(n * n) { if (d(it) in 15.0..30.0) 0xFFFFFFFF.toInt() else 0xFFFF9900.toInt() }
        assertTrue(cutout(px, n))
        assertEquals(0, px[50 * n + 50] ushr 24)
        assertEquals(0, px[5] ushr 24)
        assertTrue(px[50 * n + 72] ushr 24 > 250 && px[50 * n + 72] and 255 > 220)
    }
    @Test fun logoPfade() {
        // Alle mitgelieferten Formen müssen lesbar sein und in ihrem Feld bleiben (24 bzw. 256 Einheiten)
        for ((file, col, box) in listOf(Triple("brands.txt", 2, 24f), Triple("glyphs.txt", 1, 256f))) java.io.File("src/main/assets/$file").forEachLine { l ->
            val parts = l.split('\t')
            assertEquals(l.take(30), col + 1, parts.size)
            var x = 0f; var y = 0f; var sx = 0f; var sy = 0f
            val nodes = androidx.compose.ui.graphics.vector.PathParser().parsePathString(parts[col]).toNodes()
            assertTrue(parts[0], nodes.size > 2)
            for (n in nodes) {
                when (n) {
                    is PathNode.MoveTo -> { x = n.x; y = n.y; sx = x; sy = y }
                    is PathNode.RelativeMoveTo -> { x += n.dx; y += n.dy; sx = x; sy = y }
                    is PathNode.LineTo -> { x = n.x; y = n.y }
                    is PathNode.RelativeLineTo -> { x += n.dx; y += n.dy }
                    is PathNode.HorizontalTo -> x = n.x
                    is PathNode.RelativeHorizontalTo -> x += n.dx
                    is PathNode.VerticalTo -> y = n.y
                    is PathNode.RelativeVerticalTo -> y += n.dy
                    is PathNode.CurveTo -> { x = n.x3; y = n.y3 }
                    is PathNode.RelativeCurveTo -> { x += n.dx3; y += n.dy3 }
                    is PathNode.ReflectiveCurveTo -> { x = n.x2; y = n.y2 }
                    is PathNode.RelativeReflectiveCurveTo -> { x += n.dx2; y += n.dy2 }
                    is PathNode.QuadTo -> { x = n.x2; y = n.y2 }
                    is PathNode.RelativeQuadTo -> { x += n.dx2; y += n.dy2 }
                    is PathNode.ReflectiveQuadTo -> { x = n.x; y = n.y }
                    is PathNode.RelativeReflectiveQuadTo -> { x += n.dx; y += n.dy }
                    is PathNode.ArcTo -> { x = n.arcStartX; y = n.arcStartY }
                    is PathNode.RelativeArcTo -> { x += n.arcStartDx; y += n.arcStartDy }
                    PathNode.Close -> { x = sx; y = sy }
                }
                assertTrue("${parts[0]} $x $y", x in -box * .02f..box * 1.02f && y in -box * .02f..box * 1.02f)
            }
        }
    }
    @Test fun bereiche() {
        assertEquals(Area.SOCIAL, areaOf("com.discord", -1))
        assertEquals(Area.GAMES, areaOf("foo.bar", 0))
        assertEquals(Area.PHONE, areaOf("com.nothing.camera", -1))
        assertEquals(Area.MONEY, areaOf("de.meinebank.app", -1))
        // Bereiche mit nur einer App landen bei „Weitere“, und keine App geht verloren
        val l = cubes(listOf("com.discord", "com.whatsapp", "com.waze", "foo.bar")) { areaOf(it, -1).name }
        assertEquals(listOf("SOCIAL" to listOf("com.discord", "com.whatsapp"), "MORE" to listOf("com.waze", "foo.bar")), l)
    }
    @Test fun wischrichtung() {
        assertTrue(steep(0f, -50f)); assertTrue(steep(40f, -40f)); assertTrue(steep(-60f, -40f))
        assertFalse(steep(50f, 0f)); assertFalse(steep(-60f, 30f))
    }
    @Test fun selbstBefuellt() {
        val l = cubes(listOf("com.discord", "com.whatsapp", "com.waze"), keep = setOf("TRAVEL")) { areaOf(it, -1).name }
        assertEquals(listOf("SOCIAL" to listOf("com.discord", "com.whatsapp"), "TRAVEL" to listOf("com.waze")), l)
    }
    @Test fun eigeneWuerfel() {
        val at = mapOf("a" to "own1", "b" to "SOCIAL", "c" to "SOCIAL", "d" to "MONEY")
        // Eigene stehen auch leer oder mit einer App da, und die Reihenfolge gilt für alle, auch für „Weitere“
        assertEquals(listOf("MORE" to listOf("d"), "own2" to emptyList(), "SOCIAL" to listOf("b", "c"), "own1" to listOf("a")),
            cubes(at.keys.toList(), listOf("MORE", "own2", "MONEY", "SOCIAL", "own1"), own = listOf("own1", "own2")) { at.getValue(it) })
        // Unsichtbare (hier B und D) behalten beim Umsortieren ihren Platz
        assertEquals(listOf("E", "B", "A", "D", "C"), arrange(listOf("A", "B", "C", "D", "E"), listOf("E", "A", "C")))
    }
    @Test fun symbolNachUpdate() {
        val s = Stock<String>()
        assertEquals("alt", s.get("app", "1") { "alt" to true })
        assertEquals("alt", s.get("app", "1") { error("schon geladen") })
        // Mitten im Update gibt es nur das Ersatzsymbol: das alte bleibt stehen, und gemerkt wird nichts
        assertEquals("alt", s.get("app", "2") { "Android" to false })
        assertFalse(s.fresh("app", "2"))
        assertEquals("neu", s.get("app", "2") { "neu" to true })
        assertTrue(s.fresh("app", "2"))
        assertEquals("neu", s.last("app"))
        // Eine App ganz ohne eigenes Symbol zeigt das von Android
        assertEquals("Android", s.get("ohne", "1") { "Android" to false })
        assertNull(s.last("ohne"))
    }
    @Test fun uhrAnpassen() {
        val l = ClockLook(.8f, 3.2f, .1f)
        assertEquals(l, ClockLook.of(l.toString()))
        assertEquals(ClockLook(), ClockLook.of(""))
        assertEquals(ClockLook(.5f, CLOCK_HIGH, 1f), ClockLook.of("0.1;99;7"))
        // Ohne eigene Höhe füllt die Uhr ihr Feld, mit eigener nie mehr als das Feld
        assertEquals((700f - ClockLook().top(980f)) / ClockLook().digit(980f), ClockLook().fit(980f, 700f), .001f)
        assertEquals(3.2f, l.fit(980f, 900f), .001f)
        assertTrue(l.top(980f) + l.fit(980f, 400f) * l.digit(980f) <= 400.1f)
    }
}
