package io.github.movistt.onyx

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// Reine Bildrechnung ohne Android, damit sie sich am PC testen lässt.

private fun r(c: Int) = c shr 16 and 255
private fun g(c: Int) = c shr 8 and 255
private fun b(c: Int) = c and 255
private fun a(c: Int) = c ushr 24
private fun lum(c: Int) = (.21f * r(c) + .72f * g(c) + .07f * b(c)) / 255

/** Quadrat des Abstands jedes Bildpunkts zum nächsten Punkt, für den on gilt (Felzenszwalb). */
fun distance(w: Int, h: Int, on: (Int) -> Boolean): FloatArray {
    val far = 1e12f
    val f = FloatArray(w * h) { if (on(it)) 0f else far }
    val most = max(w, h)
    val v = IntArray(most)
    val z = FloatArray(most + 1)
    val row = FloatArray(most)
    fun pass(start: Int, step: Int, n: Int) {
        for (i in 0 until n) row[i] = f[start + i * step]
        var k = 0
        v[0] = 0; z[0] = -far; z[1] = far
        for (q in 1 until n) {
            fun cut(p: Int) = ((row[q] + q * q) - (row[p] + p * p)) / (2f * (q - p))
            var x = cut(v[k])
            while (k > 0 && x <= z[k]) { k--; x = cut(v[k]) }
            k++
            v[k] = q; z[k] = x; z[k + 1] = far
        }
        k = 0
        for (q in 0 until n) { while (z[k + 1] < q) k++; val d = q - v[k]; f[start + q * step] = d * d + row[v[k]] }
    }
    for (x in 0 until w) pass(x, w, h)
    for (y in 0 until h) pass(y * w, 1, w)
    return f
}

/** Empfindlichkeiten: größter Schritt zum Nachbarn, größter Abstand zur Himmelsfarbe, Anpassung an Verläufe. */
private val TRIES = arrayOf(floatArrayOf(11f, 46f, .015f), floatArrayOf(8f, 36f, .012f), floatArrayOf(6f, 30f, .01f), floatArrayOf(5f, 24f, .008f), floatArrayOf(4f, 18f, .008f), floatArrayOf(8f, 26f, .004f))

/**
 * Trennt Himmel und Motiv eines Fotos. Der Himmel wächst vom oberen Rand nach unten, solange sich die Farbe nur
 * langsam ändert. Von mehreren Empfindlichkeiten gewinnt die mit der klarsten Kante. true = Motiv, null = keine klare Trennung.
 */
fun foreground(px: IntArray, w: Int, h: Int): BooleanArray? {
    val n = w * h
    val d = Array(3) { FloatArray(n) }
    for (y in 0 until h) for (x in 0 until w) {
        var sr = 0; var sg = 0; var sb = 0; var k = 0
        for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) { val c = px[yy * w + xx]; sr += r(c); sg += g(c); sb += b(c); k++ }
        val i = y * w + x
        d[0][i] = sr / k.toFloat(); d[1][i] = sg / k.toFloat(); d[2][i] = sb / k.toFloat()
    }
    val queue = IntArray(n)
    val ref = Array(3) { FloatArray(n) }
    var best: BooleanArray? = null
    var top = 0f
    for ((step, far, adapt) in TRIES) {
        val sky = BooleanArray(n)
        var tail = 0
        for (x in 0 until w) { queue[tail++] = x; sky[x] = true; for (c in 0..2) ref[c][x] = d[c][x] }
        var head = 0
        while (head < tail) {
            val i = queue[head++]
            val x = i % w
            for (q in 0..3) {
                val j = when (q) { 0 -> i + w; 1 -> if (x < w - 1) i + 1 else -1; 2 -> if (x > 0) i - 1 else -1; else -> i - w }
                if (j < 0 || j >= n || sky[j]) continue
                var s = 0f; var f = 0f; var dl = 0f
                for (c in 0..2) { val v = d[c][j]; s = max(s, abs(v - d[c][i])); val e = v - ref[c][i]; f = max(f, abs(e)); dl += e / 3 }
                if (s > step || f > far || dl < -far * .65f) continue
                sky[j] = true
                for (c in 0..2) ref[c][j] = ref[c][i] * (1 - adapt) + d[c][j] * adapt
                queue[tail++] = j
            }
        }
        // Kräftig farbiger Himmel zwischen Blättern oder Ästen gehört auch dazu, selbst wenn er eingeschlossen ist
        val tone = FloatArray(3)
        for (y in 0 until h * 6 / 10) {
            var k = 0
            val sum = FloatArray(3)
            for (x in 0 until w) { val i = y * w + x; if (sky[i]) { k++; for (c in 0..2) sum[c] += d[c][i] } }
            if (k > w / 20) for (c in 0..2) tone[c] = sum[c] / k
            if (max(tone[0], max(tone[1], tone[2])) - min(tone[0], min(tone[1], tone[2])) < 80) continue
            for (x in 0 until w) { val i = y * w + x; if (!sky[i] && max(abs(d[0][i] - tone[0]), max(abs(d[1][i] - tone[1]), abs(d[2][i] - tone[2]))) < 40) sky[i] = true }
        }
        // Das Motiv muss am unteren Rand stehen, Wolken und Vögel zählen nicht
        val fg = BooleanArray(n)
        head = 0; tail = 0
        for (x in 0 until w) { val i = (h - 1) * w + x; if (!sky[i]) { fg[i] = true; queue[tail++] = i } }
        while (head < tail) {
            val i = queue[head++]
            val x = i % w
            for (q in 0..3) {
                val j = when (q) { 0 -> i + w; 1 -> if (x < w - 1) i + 1 else -1; 2 -> if (x > 0) i - 1 else -1; else -> i - w }
                if (j < 0 || j >= n || sky[j] || fg[j]) continue
                fg[j] = true; queue[tail++] = j
            }
        }
        if (tail < n * .08f || tail > n * .92f) continue
        var edge = 0f
        var count = 0
        for (y in 8 until h - 8) for (x in 0 until w) {
            val i = y * w + x
            if (fg[i] && !fg[i - w]) { var s = 0f; for (c in 0..2) s = max(s, abs(d[c][i + 7 * w] - d[c][i - 7 * w])); edge += s; count++ }
        }
        if (count == 0) continue
        edge /= count
        val score = edge / (1 + .25f * max(0f, count / w.toFloat() - 1.5f))
        if (edge > 22 && score > top * 1.12f) { top = score; best = fg }
    }
    best?.let { fg -> val l = FloatArray(n) { (d[0][it] + d[1][it] + d[2][it]) / 3 }; darkRock(fg, l, w, h); repeat(2) { clearGlow(fg, l, w, h) }; grounded(fg, w, h) }
    return best
}

/** Lose Teile, die nicht mehr bis zum unteren Rand reichen, gehören nicht zum Motiv. */
private fun grounded(fg: BooleanArray, w: Int, h: Int) {
    val keep = BooleanArray(fg.size)
    val queue = IntArray(fg.size)
    var tail = 0; var head = 0
    for (i in (h - 1) * w until h * w) if (fg[i]) { keep[i] = true; queue[tail++] = i }
    while (head < tail) { val i = queue[head++]; for (j in intArrayOf(if (i % w > 0) i - 1 else i, if (i % w < w - 1) i + 1 else i, i - w, i + w)) if (j in fg.indices && fg[j] && !keep[j]) { keep[j] = true; queue[tail++] = j } }
    keep.copyInto(fg)
}

/** Dunkler Fels, in den sich der Himmel hineingefressen hat, gehört zum Motiv zurück: deutlich dunkler als der Himmel darüber und mitten im Motiv. */
private fun darkRock(fg: BooleanArray, l: FloatArray, w: Int, h: Int) {
    val n = w * h
    val dark = BooleanArray(n)
    for (x in 0 until w) {
        var sky = l[x]
        var from = -1
        for (y in 0 until h) {
            val i = y * w + x
            if (fg[i]) { if (from >= 0) for (k in from until y) dark[k * w + x] = true; break }
            // Ab der ersten dunklen Stelle zählt alles bis zum Motiv, auch helle Streifen im Fels
            if (from >= 0) { if (y - from > h / 12) from = -1 }
            else if (sky > 20 && y < h - 4 && (0..3).all { l[i + it * w] < sky * .7f }) from = y
            else sky += (min(l[i], sky + 20) - sky) * .12f
        }
    }
    val seen = BooleanArray(n)
    val queue = IntArray(n)
    var back = false
    for (s in 0 until n) {
        if (!dark[s] || seen[s]) continue
        var tail = 0; var head = 0; var rim = 0; var touch = 0
        queue[tail++] = s; seen[s] = true
        while (head < tail) { val i = queue[head++]; for (j in intArrayOf(i - 1, i + 1, i - w, i + w)) if (j in 0 until n) { if (dark[j]) { if (!seen[j]) { seen[j] = true; queue[tail++] = j } } else { rim++; if (fg[j]) touch++ } } }
        // Schmale Säume und Wolken sind kein Fels
        if (tail in (n / 5000)..(n / 20) && touch > rim * .3f && tail > rim) { for (k in 0 until tail) fg[queue[k]] = true; back = true }
    }
    if (!back) return
    // Kleine Löcher, die dabei im Fels übrig bleiben
    seen.fill(false)
    for (s in 0 until n) {
        if (fg[s] || seen[s]) continue
        var tail = 0; var head = 0
        queue[tail++] = s; seen[s] = true
        while (head < tail) { val i = queue[head++]; for (j in intArrayOf(i - 1, i + 1, i - w, i + w)) if (j in 0 until n && !fg[j] && !seen[j]) { seen[j] = true; queue[tail++] = j } }
        if (tail < n / 2000) for (k in 0 until tail) fg[queue[k]] = true
    }
}

/**
 * Heller Dunst am Horizont zwischen zwei Gipfeln wird schnell so hell, dass er nicht mehr zum Himmel zu gehören scheint, und die Uhr
 * würde an ihm abgeschnitten statt am Berg. Solche Stellen sind glatt, liegen direkt unter dem Himmel, sind mindestens so hell wie er,
 * und erst darunter kommt die kräftige Kante.
 */
private fun clearGlow(fg: BooleanArray, l: FloatArray, w: Int, h: Int) {
    val n = w * h
    val reach = max(8, w / 22)
    val total = fg.count { it }
    val smooth = BooleanArray(n)
    for (y in 2 until h - 2) for (x in 2 until w - 2) {
        val i = y * w + x
        if (!fg[i]) continue
        var lo = 255f; var hi = 0f
        for (j in -2..2 step 2) for (k in -2..2 step 2) { val v = l[i + j * w + k]; lo = min(lo, v); hi = max(hi, v) }
        smooth[i] = hi - lo < 11
    }
    val seen = BooleanArray(n)
    val queue = IntArray(n)
    for (s in 0 until n) {
        if (!smooth[s] || seen[s]) continue
        var tail = 0; var head = 0
        queue[tail++] = s; seen[s] = true
        while (head < tail) { val i = queue[head++]; for (j in intArrayOf(i - 1, i + 1, i - w, i + w)) if (j in 0 until n && smooth[j] && !seen[j] && abs(l[j] - l[i]) < 6) { seen[j] = true; queue[tail++] = j } }
        if (tail < n * .0004f || tail > total * .15f) continue
        val top = IntArray(w) { h }
        val low = IntArray(w) { -1 }
        for (k in 0 until tail) { val x = queue[k] % w; val y = queue[k] / w; top[x] = min(top[x], y); low[x] = max(low[x], y) }
        var cols = 0; var open = 0; var up = 0f; var down = 0f; var bright = 0f
        val from = IntArray(w)
        for (x in 0 until w) if (low[x] >= 0) {
            cols++
            var y = top[x]
            while (y > 0 && top[x] - y <= reach && fg[y * w + x]) y--
            if (fg[y * w + x] || y < 8) continue
            open++; from[x] = y
            val sky = l[(y - 6) * w + x]
            val here = l[min(low[x], top[x] + 4) * w + x]
            bright += here - sky; up += abs(here - sky)
            down += abs(l[min(h - 1, low[x] + 9) * w + x] - l[low[x] * w + x])
        }
        if (cols < w / 60 || open < cols * .6f || bright / open < -5 || down / open < 20 || down < up * 1.15f) continue
        for (k in 0 until tail) fg[queue[k]] = false
        for (x in 0 until w) if (from[x] > 0) for (y in from[x]..top[x]) fg[y * w + x] = false
        // Darüber kann nichts vom Motiv schweben
        for (x in 0 until w) {
            val c = (max(0, x - reach / 2)..min(w - 1, x + reach / 2)).filter { low[it] >= 0 }.minByOrNull { abs(it - x) } ?: continue
            for (y in max(6, top[c] - reach)..top[c]) if (l[y * w + x] > l[(y - 6) * w + x] * .7f) fg[y * w + x] = false
        }
        // Bis an die Kante heran, die glatte Fläche endet kurz davor
        var ring = tail
        head = 0
        repeat(5) { val end = ring; while (head < end) { val i = queue[head++]; for (j in intArrayOf(i - 1, i + 1, i - w, i + w)) if (j in 0 until n && fg[j] && !seen[j] && abs(l[j] - l[i]) < 16) { seen[j] = true; fg[j] = false; if (ring < n) queue[ring++] = j } } }
    }
}

/** Passt die Uhr hinter das Motiv? Etwas muss verdeckt sein, aber die Ziffern bleiben oben frei und lesbar. own = mitgelieferte Bilder. */
fun clockFits(covered: Float, coveredTop: Float, own: Boolean = false) = covered in (if (own) .004f else .025f)..0.45f && coveredTop < (if (own) .2f else .08f)

/**
 * Stellt das Logo eines App-Icons frei und macht es zu ruhigen Graustufen: Die Hintergrundfarbe verschwindet auch in
 * eingeschlossenen Flächen, der Hauptton wird hell. px ist n x n groß und wird verändert. false = es bleibt kein Logo übrig.
 */
fun cutout(px: IntArray, n: Int): Boolean {
    val all = n * n
    var x0 = n; var y0 = n; var x1 = -1; var y1 = -1; var solid = 0
    for (i in 0 until all) if (a(px[i]) > 128) { solid++; x0 = min(x0, i % n); x1 = max(x1, i % n); y0 = min(y0, i / n); y1 = max(y1, i / n) }
    if (solid == 0) return false
    val queue = IntArray(all)
    if (solid > .72f * (x1 - x0 + 1) * (y1 - y0 + 1) && min(x1 - x0, y1 - y0) > n * .6f) {
        // Abstand zum Rand der Fläche, in Schritten
        val ring = IntArray(all) { -1 }
        var tail = 0
        for (i in 0 until all) { val x = i % n; val y = i / n; if (a(px[i]) < 200 || x == 0 || y == 0 || x == n - 1 || y == n - 1) { ring[i] = 0; queue[tail++] = i } }
        var head = 0
        while (head < tail) { val i = queue[head++]; val x = i % n; if (ring[i] < 10) for (q in 0..3) { val j = when (q) { 0 -> i + n; 1 -> if (x < n - 1) i + 1 else -1; 2 -> if (x > 0) i - 1 else -1; else -> i - n }; if (j in 0 until all && ring[j] < 0) { ring[j] = ring[i] + 1; queue[tail++] = j } } }
        val bins = HashMap<Int, IntArray>()
        var sum = 0
        for (i in 0 until all) if (ring[i] in 3..9) { val c = px[i]; sum++; bins.getOrPut((r(c) shr 3 shl 10) or (g(c) shr 3 shl 5) or (b(c) shr 3)) { IntArray(4) }.let { it[0]++; it[1] += r(c); it[2] += g(c); it[3] += b(c) } }
        val main = bins.values.maxByOrNull { it[0] }
        val was = px.copyOf()
        if (main != null && main[0] > sum * .5f) {
            val br = main[1] / main[0].toFloat(); val bg = main[2] / main[0].toFloat(); val bb = main[3] / main[0].toFloat()
            for (i in 0 until all) {
                val c = px[i]
                val k = ((max(abs(r(c) - br), max(abs(g(c) - bg), abs(b(c) - bb))) - 14) / 50).coerceIn(0f, 1f)
                fun un(v: Int, o: Float) = if (k > .02f) (o + (v - o) / k).toInt().coerceIn(0, 255) else v
                px[i] = ((a(c) * k).toInt() shl 24) or (un(r(c), br) shl 16) or (un(g(c), bg) shl 8) or un(b(c), bb)
            }
        } else {
            val gone = BooleanArray(all)
            head = 0; tail = 0
            for (i in 0 until all) if (ring[i] in 0..5) { gone[i] = true; if (ring[i] == 5) queue[tail++] = i }
            while (head < tail) {
                val i = queue[head++]
                val x = i % n
                for (q in 0..3) {
                    val j = when (q) { 0 -> i + n; 1 -> if (x < n - 1) i + 1 else -1; 2 -> if (x > 0) i - 1 else -1; else -> i - n }
                    if (j !in 0 until all || gone[j]) continue
                    if (max(abs(r(px[j]) - r(px[i])), max(abs(g(px[j]) - g(px[i])), abs(b(px[j]) - b(px[i])))) < 12) { gone[j] = true; queue[tail++] = j }
                }
            }
            for (i in 0 until all) if (gone[i]) px[i] = 0
        }
        if (px.count { a(it) > 128 } < all * .012f) was.copyInto(px)
    }
    // Krümel entfernen
    val seen = BooleanArray(all)
    val parts = ArrayList<IntArray>()
    var total = 0
    for (s in 0 until all) if (!seen[s] && a(px[s]) > 60) {
        var head = 0
        var tail = 1
        queue[0] = s; seen[s] = true
        while (head < tail) { val i = queue[head++]; val x = i % n; for (q in 0..3) { val j = when (q) { 0 -> i + n; 1 -> if (x < n - 1) i + 1 else -1; 2 -> if (x > 0) i - 1 else -1; else -> i - n }; if (j in 0 until all && !seen[j] && a(px[j]) > 60) { seen[j] = true; queue[tail++] = j } } }
        parts += queue.copyOf(tail)
        total += tail
    }
    for (p in parts) if (p.size < total * .006f) for (i in p) px[i] = 0
    val tones = px.filter { a(it) > 128 }.map { lum(it) }.sorted()
    if (tones.isEmpty()) return false
    val lo = tones[tones.size / 20]
    val hi = tones[tones.size * 19 / 20]
    val span = hi - lo
    val mid = if (span > 0) (tones[tones.size / 2] - lo) / span else 1f
    val flip = mid < .35f
    val gamma = (ln(.85f) / ln((if (flip) 1 - mid else mid).coerceIn(.02f, .98f))).coerceIn(.3f, 1f)
    for (i in 0 until all) {
        val c = px[i]
        if (a(c) == 0) continue
        val v = if (span < .12f) .93f else {
            val t = ((lum(c) - lo) / span).coerceIn(0f, 1f)
            val low = .95f - min(.45f, span * .8f)
            low + (.95f - low) * (if (flip) 1 - t else t).pow(gamma)
        }
        val k = (v * 255).toInt()
        px[i] = (a(c) shl 24) or (k shl 16) or (k shl 8) or k
    }
    return true
}
