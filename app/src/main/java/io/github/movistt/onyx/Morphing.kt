package io.github.movistt.onyx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import android.util.Half
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Wohin jede Stelle eines Hintergrunds wandert, damit sie auf dieselbe Stelle eines ähnlichen fällt. go und back sind Gitter aus
 * [COLS] mal [ROWS] Feldern mit x und y je Ecke, als Anteil von Breite und Höhe. go führt vom linken zum rechten Bild, back zurück.
 * layer enthält je Bild das Objekt, das sich bewegt. Alles andere bleibt dann stehen und blendet nur über. Ohne layer wandert das ganze Bild.
 * byFront heißt: Das Objekt ist das Motiv, hinter dem die Glas-Uhr steht. mixed heißt: Die Hintergründe sind verschieden.
 * glow sagt, wo sich der weiche Schein hinter dem Objekt mit ihm bewegt. Feine Punkte wie Sterne bleiben auch dort stehen.
 */
class Flow(val go: FloatArray, val back: FloatArray, val layer: Pair<Layer, Layer>? = null, val byFront: Boolean = false, val mixed: Boolean = false, val glow: FloatArray? = null) {
    /** Die Schablonen als Bilder und die weichen Hintergründe ohne das Objekt. */
    var stencils: Pair<Bitmap, Bitmap>? = null
    var plates: Pair<Bitmap, Bitmap>? = null
    companion object { const val COLS = 20; const val ROWS = 44 } }

/** Ein Objekt als Schablone. shape ist seine Form, hole etwas größer: So viel wird dahinter mit dem anderen Bild gefüllt, damit kein Rand stehen bleibt. */
class Layer(val w: Int, val h: Int, val shape: FloatArray, val hole: FloatArray)

/** Ab hier gelten zwei Hintergründe als sehr ähnlich. 1 heißt, dass alle Kanten aufeinanderfallen. */
const val ALIKE = .6f

/** Das Ergebnis des Vergleichs: like sagt, wie gut die Bilder nach dem Verschieben aufeinanderpassen, rough dasselbe vor den Feinheiten. x und y sind der Weg jeder Stelle. */
class Match(val like: Float, val rough: Float, val x: FloatArray, val y: FloatArray)

private fun soft(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
    val b = FloatArray(a.size)
    val out = FloatArray(a.size)
    val n = 1f / (2 * r + 1)
    for (y in 0 until h) { val o = y * w; var s = 0f; for (k in -r..r) s += a[o + k.coerceIn(0, w - 1)]
        for (x in 0 until w) { b[o + x] = s * n; s += a[o + min(w - 1, x + r + 1)] - a[o + max(0, x - r)] } }
    for (x in 0 until w) { var s = 0f; for (k in -r..r) s += b[k.coerceIn(0, h - 1) * w + x]
        for (y in 0 until h) { out[y * w + x] = s * n; s += b[min(h - 1, y + r + 1) * w + x] - b[max(0, y - r) * w + x] } }
    return out
}

/** Nur die Formen eines Bildes: Jede Stelle im Vergleich zu ihrer Umgebung. Helligkeit und Farbe des ganzen Bildes zählen so nicht. */
private fun shapes(l: FloatArray, w: Int, h: Int): FloatArray {
    val a = soft(l, w, h, 1)
    val r = w / 7
    val m = soft(a, w, h, r)
    val v = soft(FloatArray(a.size) { (a[it] - m[it]).let { d -> d * d } }, w, h, r)
    return FloatArray(a.size) { (a[it] - m[it]) / sqrt(v[it] + .0002f) }
}

private fun at(a: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
    val fx = x.coerceIn(0f, w - 1.001f)
    val fy = y.coerceIn(0f, h - 1.001f)
    val i = fy.toInt() * w + fx.toInt()
    val u = fx - fx.toInt()
    val v = fy - fy.toInt()
    return (a[i] * (1 - u) + a[i + 1] * u) * (1 - v) + (a[i + w] * (1 - u) + a[i + w + 1] * u) * v
}

private fun half(a: FloatArray, w: Int, h: Int) = FloatArray((w / 2) * (h / 2)) { val x = it % (w / 2) * 2; val y = it / (w / 2) * 2; (a[y * w + x] + a[y * w + x + 1] + a[(y + 1) * w + x] + a[(y + 1) * w + x + 1]) / 4 }

/** Wie gut p auf q passt, wenn jede Stelle um ux und uy wandert. Was über den Rand fällt, zählt nicht mit. */
private fun fit(p: FloatArray, q: FloatArray, w: Int, h: Int, to: (Int, Int, FloatArray) -> Unit): Float {
    var pq = 0f; var pp = 1e-6f; var qq = 1e-6f; var n = 0
    val o = FloatArray(2)
    for (y in 0 until h) for (x in 0 until w) {
        to(x, y, o)
        if (o[0] < 0 || o[1] < 0 || o[0] > w - 1 || o[1] > h - 1) continue
        val s = p[y * w + x]
        val t = at(q, w, h, o[0], o[1])
        pq += s * t; pp += s * s; qq += t * t; n++
    }
    return if (n < w * h * .5f) -1f else pq / sqrt(pp * qq)
}

/** Vergleicht zwei gleich große Helligkeitsbilder: erst der beste Ausschnitt im Ganzen, dann jede Gegend für sich. */
fun match(a: FloatArray, b: FloatArray, w: Int, h: Int): Match {
    val p = shapes(a, w, h)
    val q = shapes(b, w, h)
    // ---------- Im Ganzen: Größe und Verschiebung, grob auf dem halben Bild
    val sw = w / 2
    val sh = h / 2
    val ps = half(p, w, h)
    val qs = half(q, w, h)
    class Pose(val k: Float, val x: Float, val y: Float, val fit: Float)
    fun pose(k: Float, x: Float, y: Float): Pose {
        val f = fit(ps, qs, sw, sh) { i, j, o -> o[0] = sw / 2f + (i - sw / 2f) * k + x; o[1] = sh / 2f + (j - sh / 2f) * k + y }
        // Bei gleich gutem Ergebnis gewinnt der kürzere Weg
        return Pose(k, x, y, f - .12f * (abs(x) / sw + abs(y) / sh + abs(k - 1)))
    }
    var best = pose(1f, 0f, 0f)
    for (k in floatArrayOf(.72f, .85f, 1f, 1.18f, 1.4f)) for (y in -sh / 4..sh / 4 step 2) for (x in -sw / 4..sw / 4 step 2) pose(k, x.toFloat(), y.toFloat()).let { if (it.fit > best.fit) best = it }
    for (step in floatArrayOf(1f, .5f)) { val c = best; for (k in floatArrayOf(-.06f, 0f, .06f)) for (y in -1..1) for (x in -1..1) pose(c.k + k * step, c.x + x * step, c.y + y * step).let { if (it.fit > best.fit) best = it } }
    var ux = FloatArray(w * h) { (it % w - w / 2f) * (best.k - 1) + best.x * 2 }
    var uy = FloatArray(w * h) { (it / w - h / 2f) * (best.k - 1) + best.y * 2 }
    fun now() = fit(p, q, w, h) { i, j, o -> val n = j * w + i; o[0] = i + ux[n]; o[1] = j + uy[n] }
    val rough = now()
    // ---------- Jede Gegend für sich, dabei bleibt die Bewegung weich
    val gx = FloatArray(w * h) { val x = it % w; (q[it - x + min(w - 1, x + 1)] - q[it - x + max(0, x - 1)]) / 2 }
    val gy = FloatArray(w * h) { val y = it / w; (q[min(h - 1, y + 1) * w + it % w] - q[max(0, y - 1) * w + it % w]) / 2 }
    for (n in 0 until 60) {
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val tx = x + ux[i]
            val ty = y + uy[i]
            if (tx < 0 || ty < 0 || tx > w - 1 || ty > h - 1) continue
            val d = p[i] - at(q, w, h, tx, ty)
            val vx = at(gx, w, h, tx, ty)
            val vy = at(gy, w, h, tx, ty)
            val s = d / (vx * vx + vy * vy + d * d * .5f + .02f)
            ux[i] += s * vx
            uy[i] += s * vy
        }
        val r = if (n < 25) 5 else 3
        ux = soft(soft(ux, w, h, r), w, h, r)
        uy = soft(soft(uy, w, h, r), w, h, r)
    }
    val like = now()

    return Match(like, rough, ux, uy)
}

/** Der Rückweg: Welche Stelle landet hier? In kleinen Schritten gesucht, damit es auch dort klappt, wo sich das Bild stark dehnt. */
private fun inverse(ux: FloatArray, uy: FloatArray, w: Int, h: Int): Pair<FloatArray, FloatArray> {
    val bx = FloatArray(w * h)
    val by = FloatArray(w * h)
    for (i in bx.indices) {
        val x = (i % w).toFloat(); val y = (i / w).toFloat()
        var sx = x - ux[i]
        var sy = y - uy[i]
        repeat(40) { val ex = sx + at(ux, w, h, sx, sy) - x; val ey = sy + at(uy, w, h, sx, sy) - y; sx -= ex * .5f; sy -= ey * .5f }
        bx[i] = sx - x; by[i] = sy - y
    }
    return bx to by
}

/** Der Weg jeder Stelle als grobes Gitter. */
private fun net(ux: FloatArray, uy: FloatArray, w: Int, h: Int): FloatArray {
    val g = FloatArray((Flow.COLS + 1) * (Flow.ROWS + 1) * 2)
    for (r in 0..Flow.ROWS) for (c in 0..Flow.COLS) {
        val x = c * (w - 1f) / Flow.COLS
        val y = r * (h - 1f) / Flow.ROWS
        val i = (r * (Flow.COLS + 1) + c) * 2
        g[i] = (at(ux, w, h, x, y) / w).coerceIn(-.9f, .9f)
        g[i + 1] = (at(uy, w, h, x, y) / h).coerceIn(-.9f, .9f)
    }
    return g
}
private fun wholeFlow(ux: FloatArray, uy: FloatArray, w: Int, h: Int, layer: Pair<Layer, Layer>? = null, mixed: Boolean = false, glow: ((FloatArray, FloatArray) -> FloatArray)? = null): Flow {
    val (bx, by) = inverse(ux, uy, w, h)
    val go = net(ux, uy, w, h)
    val back = net(bx, by, w, h)
    return Flow(go, back, layer, layer != null, mixed, glow?.invoke(go, back))
}

// ---------- Einzelne Objekte

/** Ein kleiner Ausschnitt des linken Bildes und wo er im rechten wieder auftaucht, k-mal so groß. */
private class Seen(val x: Int, val y: Int, val tx: Float, val ty: Float, val k: Float, val fit: Float)

/** Halbe Kante eines Ausschnitts und der Abstand, in dem sie liegen. */
private const val PATCH = 4
private const val STEP = 3

/** Wie gut der Ausschnitt um x, y auf die Stelle um u, v passt. */
private fun same(p: FloatArray, w: Int, x: Int, y: Int, pp: Float, q: FloatArray, qw: Int, u: Int, v: Int): Float {
    var pq = 0f; var qq = 1e-6f
    for (j in -PATCH..PATCH) { val a = (y + j) * w + x; val b = (v + j) * qw + u; for (i in -PATCH..PATCH) { val t = q[b + i]; pq += p[a + i] * t; qq += t * t } }
    return pq / sqrt(pp * qq)
}

/**
 * Sucht Objekte, die in beiden Bildern vorkommen, auch wenn sonst alles anders ist. Viele kleine Ausschnitte suchen unabhängig
 * voneinander ihre Stelle im anderen Bild. Wo benachbarte Ausschnitte alle denselben Weg nennen, ist es dasselbe Objekt.
 * known sagt, welche Stellen schon erklärt sind und nicht mehr gesucht werden.
 */
private fun objects(p: FloatArray, q: FloatArray, w: Int, h: Int, known: (Int, Int) -> Boolean): List<List<Seen>> {
    class Big(val k: Float, val w: Int, val h: Int, val q: FloatArray)
    val sizes = floatArrayOf(.8f, 1f, 1.25f).map { k -> val bw = (w / k).roundToInt(); val bh = (h / k).roundToInt(); Big(k, bw, bh, FloatArray(bw * bh) { at(q, w, h, (it % bw) * (w - 1f) / (bw - 1), (it / bw) * (h - 1f) / (bh - 1)) }) }
    val spots = (PATCH until h - PATCH step STEP).flatMap { y -> (PATCH until w - PATCH step STEP).map { x -> x to y } }.filter { (x, y) -> !known(x, y) }
    val seen = spots.parallelStream().map { (x, y) ->
        var pp = 1e-6f
        for (j in -PATCH..PATCH) for (i in -PATCH..PATCH) p[(y + j) * w + x + i].let { pp += it * it }
        // Glatte Flächen sehen überall gleich aus und sagen nichts
        if (pp < .4f * (2 * PATCH + 1) * (2 * PATCH + 1)) return@map emptyList<Seen>()
        sizes.mapNotNull { b ->
            var best = 0f; var bu = 0; var bv = 0
            fun look(u: Int, v: Int) { if (u < PATCH || v < PATCH || u >= b.w - PATCH || v >= b.h - PATCH) return; val f = same(p, w, x, y, pp, b.q, b.w, u, v); if (f > best) { best = f; bu = u; bv = v } }
            for (v in PATCH until b.h - PATCH step 2) if (abs(v * b.k - y) < h * .45f) for (u in PATCH until b.w - PATCH step 2) look(u, v)
            val cu = bu; val cv = bv
            for (v in cv - 1..cv + 1) for (u in cu - 1..cu + 1) look(u, v)
            if (best < .8f) null else Seen(x, y, bu * (w - 1f) / (b.w - 1), bv * (h - 1f) / (b.h - 1), b.k, best)
        }
    }.toList().flatten().toMutableList()
    val found = mutableListOf<List<Seen>>()
    while (found.size < 3) {
        val best = seen.map { a -> seen.filter { b -> abs(b.x - a.x) + abs(b.y - a.y) < w * .75f && b.k == a.k && abs(b.tx - a.tx - (b.x - a.x) * a.k) < 2f && abs(b.ty - a.ty - (b.y - a.y) * a.k) < 2f }.distinctBy { it.x to it.y } }
            .maxByOrNull { l -> l.sumOf { (it.fit - .7f).toDouble() } } ?: break
        if (best.size < 7) break
        found += best
        val gone = best.map { it.x to it.y }.toSet()
        seen.removeAll { (it.x to it.y) in gone }
    }
    return found
}

/** Ein Bild zum Vergleichen: klein für die Formen, größer für feine Punkte wie Sterne, dazu die Schablone seines Motivs, falls es eins hat. */
class Sight(val w: Int, val h: Int, val small: FloatArray, val bw: Int, val bh: Int, val big: FloatArray, val front: FloatArray?)

private fun grow(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
    val b = FloatArray(a.size) { val x = it % w; var m = 0f; for (k in max(0, x - r)..min(w - 1, x + r)) m = max(m, a[it - x + k]); m }
    return FloatArray(a.size) { val y = it / w; var m = 0f; for (k in max(0, y - r)..min(h - 1, y + r)) m = max(m, b[k * w + it % w]); m }
}
private fun resize(a: FloatArray, w: Int, h: Int, nw: Int, nh: Int) = FloatArray(nw * nh) { at(a, w, h, (it % nw + .5f) * w / nw - .5f, (it / nw + .5f) * h / nh - .5f) }
private fun layer(shape: FloatArray, w: Int, h: Int) = Layer(w, h, shape, soft(grow(shape, w, h, max(1, w / 90)), w, h, 1))

/** Feinarbeit: schiebt jede Stelle noch ein wenig, bis p auf q liegt. */
private fun refine(p: FloatArray, q: FloatArray, w: Int, h: Int, x0: FloatArray, y0: FloatArray): Pair<FloatArray, FloatArray> {
    var ux = x0
    var uy = y0
    val gx = FloatArray(w * h) { val x = it % w; (q[it - x + min(w - 1, x + 1)] - q[it - x + max(0, x - 1)]) / 2 }
    val gy = FloatArray(w * h) { val y = it / w; (q[min(h - 1, y + 1) * w + it % w] - q[max(0, y - 1) * w + it % w]) / 2 }
    for (n in 0 until 90) {
        for (i in ux.indices) {
            val tx = i % w + ux[i]
            val ty = i / w + uy[i]
            val d = p[i] - at(q, w, h, tx, ty)
            val vx = at(gx, w, h, tx, ty)
            val vy = at(gy, w, h, tx, ty)
            val s = d / (vx * vx + vy * vy + d * d * .3f + .02f)
            ux[i] += s * vx
            uy[i] += s * vy
        }
        val r = if (n < 40) 4 else 2
        ux = soft(soft(ux, w, h, r), w, h, r)
        uy = soft(soft(uy, w, h, r), w, h, r)
    }
    return ux to uy
}

/**
 * Bringt zwei Motive zur Deckung, auch wenn eins höher oder breiter ist. Ihr Umriss zählt am meisten, dazu ihre Zeichnung.
 * Gibt den Weg jeder Stelle zurück und wie gut sich beide danach decken, null bei zu verschiedenen.
 */
private fun align(a: Sight, b: Sight, ma: FloatArray, mb: FloatArray): Pair<FloatArray, FloatArray>? {
    val w = a.w
    val h = a.h
    val p = shapes(a.small, w, h).let { s -> FloatArray(s.size) { ma[it] * 2 - 1 + .35f * s[it] * ma[it] } }
    val q = shapes(b.small, w, h).let { s -> FloatArray(s.size) { mb[it] * 2 - 1 + .35f * s[it] * mb[it] } }
    val sw = w / 2
    val sh = h / 2
    val ps = half(p, w, h)
    val qs = half(q, w, h)
    class Pose(val kx: Float, val ky: Float, val x: Float, val y: Float, val fit: Float)
    fun pose(kx: Float, ky: Float, x: Float, y: Float): Pose {
        var pq = 0f; var pp = 1e-6f; var qq = 1e-6f
        for (j in 0 until sh step 2) for (i in 0 until sw step 2) { val s = ps[j * sw + i]; val t = at(qs, sw, sh, sw / 2f + (i - sw / 2f) * kx + x, sh + (j - sh) * ky + y); pq += s * t; pp += s * s; qq += t * t }
        return Pose(kx, ky, x, y, pq / sqrt(pp * qq) - .05f * (abs(x) / sw + abs(y) / sh + abs(kx - 1) + abs(ky - 1)))
    }
    var best = pose(1f, 1f, 0f, 0f)
    val ks = floatArrayOf(.7f, .85f, 1f, 1.18f, 1.4f)
    for (kx in ks) for (ky in ks) for (y in -sh / 4..sh / 4 step 3) for (x in -sw / 2..sw / 2 step 2) pose(kx, ky, x.toFloat(), y.toFloat()).let { if (it.fit > best.fit) best = it }
    for (step in floatArrayOf(1f, .5f)) { val c = best; for (kx in -1..1) for (ky in -1..1) for (y in -1..1) for (x in -1..1) pose(c.kx + kx * .07f * step, c.ky + ky * .07f * step, c.x + x * step, c.y + y * step).let { if (it.fit > best.fit) best = it } }
    var ux = FloatArray(w * h) { (it % w - w / 2f) * (best.kx - 1) + best.x * 2 }
    var uy = FloatArray(w * h) { (it / w - h.toFloat()) * (best.ky - 1) + best.y * 2 }
    fun cover(): Float { var lo = 0f; var hi = 1e-6f; for (i in ma.indices) { val t = at(mb, w, h, i % w + ux[i], i / w + uy[i]); lo += min(ma[i], t); hi += max(ma[i], t) }; return lo / hi }
    if (cover() < .72f) return null
    refine(p, q, w, h, ux, uy).let { ux = it.first; uy = it.second }
    return if (cover() < .9f) null else ux to uy
}

/**
 * Bleibt alles stehen, was nicht unter hide liegt? Entscheidend sind feine Punkte wie Sterne: Liegen sie an derselben Stelle, oder erst,
 * wenn das ganze Bild mitwandert? Um einen Punkt Ungenauigkeit geht es dabei nicht.
 */
private fun calmBehind(a: Sight, b: Sight, whole: Match?, hide: FloatArray): Boolean {
    if (whole == null) return true
    val w = a.bw
    val h = a.bh
    val p = soft(a.big, w, h, 1).let { m -> soft(a.big, w, h, 4).let { n -> FloatArray(m.size) { m[it] - n[it] } } }
    val q = soft(b.big, w, h, 1).let { m -> soft(b.big, w, h, 4).let { n -> FloatArray(m.size) { m[it] - n[it] } } }
    val k = w / a.w.toFloat()
    fun fit(moved: Boolean): Float = (-2..2).maxOf { dy -> (-2..2).maxOf { dx ->
        var pq = 0f; var pp = 1e-6f; var qq = 1e-6f
        for (y in 2 until h - 2 step 2) for (x in 2 until w - 2 step 2) {
            if (hide[y * w + x] > .02f) continue
            val tx = x + dx + if (moved) at(whole.x, a.w, a.h, x / k, y / k) * k else 0f
            val ty = y + dy + if (moved) at(whole.y, a.w, a.h, x / k, y / k) * k else 0f
            if (tx < 0 || ty < 0 || tx > w - 1 || ty > h - 1 || at(hide, w, h, tx, ty) > .02f) continue
            val s = p[y * w + x]; val t = at(q, w, h, tx, ty)
            pq += s * t; pp += s * s; qq += t * t
        }
        pq / sqrt(pp * qq)
    } }
    val go = fit(true)
    return !(go > .3f && go > fit(false) + .1f)
}

/** Ein Objekt, das sich bewegt: der Weg hin und zurück und seine Form in beiden Bildern. */
private class Piece(val x: FloatArray, val y: FloatArray, val bx: FloatArray, val by: FloatArray, val a: FloatArray, val b: FloatArray, val grows: Boolean = false)

private fun close(m: FloatArray, w: Int, h: Int, r: Int) = grow(m, w, h, r).let { g -> grow(FloatArray(g.size) { 1 - g[it] }, w, h, r).let { e -> FloatArray(e.size) { 1 - e[it] } } }

/** Verschiebt um x, y und ändert die Größe um k, von cx, cy aus gesehen. Alles in Punkten des großen Vergleichsbildes. */
private class Move(val cx: Float, val cy: Float, val k: Float, val x: Float, val y: Float) {
    fun tx(px: Float) = cx + (px - cx) * k + x
    fun ty(py: Float) = cy + (py - cy) * k + y
    fun sx(qx: Float) = cx + (qx - cx - x) / k
    fun sy(qy: Float) = cy + (qy - cy - y) / k
}

/** Sucht rund um m die genaueste Lage. spots sind die Stellen, auf die es ankommt. */
private fun settle(a: Sight, b: Sight, m: Move, spots: IntArray): Pair<Move, Float> {
    val w = a.bw
    fun error(n: Move): Float { var e = 0f; for (o in spots) e += abs(a.big[o] - at(b.big, w, b.bh, n.tx((o % w).toFloat()), n.ty((o / w).toFloat()))); return e / spots.size }
    var best = m
    var low = error(m)
    for (step in floatArrayOf(4f, 2f, 1f, .5f)) repeat(2) {
        val c = best
        for (k in -1..1) for (y in -1..1) for (x in -1..1) { val n = Move(c.cx, c.cy, c.k * (1 + k * .02f * step), c.x + x * step, c.y + y * step); val e = error(n); if (e < low) { low = e; best = n } }
    }
    return best to low
}
private fun thin(m: FloatArray, w: Int): IntArray { val all = m.indices.filter { m[it] > .5f && it % w % 2 == 0 && it / w % 2 == 0 }; val n = max(1, all.size / 900); return all.filterIndexed { i, _ -> i % n == 0 }.toIntArray() }

/** Die Form ma nach der Bewegung m. Was dafür außerhalb des Bildes läge, gibt es nicht. */
private fun landed(ma: FloatArray, m: Move, w: Int, h: Int) = FloatArray(w * h) { val x = m.sx((it % w).toFloat()); val y = m.sy((it / w).toFloat()); if (x >= 0 && y >= 0 && x <= w - 1 && y <= h - 1 && at(ma, w, h, x, y) > .5f) 1f else 0f }
/** Am äußersten Rand leer, damit sich ein Objekt dort nicht nach draußen fortsetzt. */
private fun FloatArray.framed(w: Int, h: Int) = also { m -> for (x in 0 until w) { m[x] = 0f; m[(h - 1) * w + x] = 0f }; for (y in 0 until h) { m[y * w] = 0f; m[y * w + w - 1] = 0f } }

private fun part(a: Sight, m: Move, ma: FloatArray, mb: FloatArray): Piece {
    val f = a.bw / a.w.toFloat()
    fun way(g: (Float) -> Float, y: Boolean) = FloatArray(a.w * a.h) { val v = ((if (y) it / a.w else it % a.w) + .5f) * f; (g(v) - v) / f }
    return Piece(way(m::tx, false), way(m::ty, true), way(m::sx, false), way(m::sy, true), ma, mb)
}

/** Alles, worin sich zwei sonst gleiche Bilder unterscheiden, als zusammenhängende Flecken. Einzelne Punkte zählen nicht, stehen aber in der zweiten Karte. */
private fun spots(a: Sight, b: Sight): Pair<List<FloatArray>, FloatArray> {
    val w = a.bw
    val h = a.bh
    val p = soft(a.big, w, h, 1)
    val q = soft(b.big, w, h, 1)
    val d = close(FloatArray(p.size) { if (abs(p[it] - q[it]) > .03f) 1f else 0f }, w, h, 5)
    val seen = BooleanArray(d.size)
    val out = mutableListOf<IntArray>()
    val todo = IntArray(d.size)
    for (i in d.indices) if (d[i] > .5f && !seen[i]) {
        var n = 0; var k = 0
        todo[n++] = i; seen[i] = true
        while (k < n) { val o = todo[k++]; val x = o % w; for (t in intArrayOf(if (x > 0) o - 1 else o, if (x < w - 1) o + 1 else o, max(0, o - w).let { if (o < w) o else it }, if (o + w < d.size) o + w else o)) if (!seen[t] && d[t] > .5f) { seen[t] = true; todo[n++] = t } }
        if (n > d.size * .0025f) out += todo.copyOf(n)
    }
    return out.sortedByDescending { it.size }.take(6).map { c -> FloatArray(d.size).also { m -> for (o in c) m[o] = 1f } } to d
}

/** Ein echtes Objekt hebt sich ringsum ab, und zwar in beiden Bildern. Zwei Kanten, die sich zufällig gleichen, tun das nicht. */
private fun outlined(a: Sight, b: Sight, m: Move, ma: FloatArray): Boolean {
    val w = a.bw
    val h = a.bh
    var rim = 0; var seenA = 0; var seenB = 0
    for (y in 4 until h - 4) for (x in 4 until w - 4) {
        val o = y * w + x
        if (ma[o] < .5f || (ma[o - 1] > .5f && ma[o + 1] > .5f && ma[o - w] > .5f && ma[o + w] > .5f)) continue
        rim++
        fun step(at: (Int, Int) -> Float): Boolean { var lo = 1f; var hi = 0f; for (j in -4..4 step 2) for (i in -4..4 step 2) { val v = at(x + i, y + j); lo = min(lo, v); hi = max(hi, v) }; return hi - lo > .06f }
        if (step { i, j -> a.big[j * w + i] }) seenA++
        if (step { i, j -> at(b.big, w, h, m.tx(i.toFloat()), m.ty(j.toFloat())) }) seenB++
    }
    return rim > 0 && max(seenA, seenB) >= rim * .75f && min(seenA, seenB) >= rim * .45f
}

/** Ein Objekt, das vor gleichem Hintergrund woanders steht, wie ein Mond, der weitergezogen ist. c ist der Fleck im linken Bild, all sind alle. */
private fun moved(a: Sight, b: Sight, c: FloatArray, all: FloatArray): Piece? {
    val w = a.bw
    val h = a.bh
    val wide = grow(c, w, h, 3)
    val s = thin(wide, w)
    val mean = s.sumOf { a.big[it].toDouble() }.toFloat() / s.size
    // Gleichmäßiger Himmel passt überall, das ist kein Objekt
    if (s.sumOf { abs(a.big[it] - mean).toDouble() } / s.size < .03) return null
    val still = s.sumOf { abs(a.big[it] - b.big[it]).toDouble() }.toFloat() / s.size
    val inside = thin(c, w)
    val cx = inside.sumOf { it % w }.toFloat() / inside.size
    val cy = inside.sumOf { it / w }.toFloat() / inside.size
    val few = s.filterIndexed { i, _ -> i % max(1, s.size / 120) == 0 }.toIntArray()
    val core = inside.filterIndexed { i, _ -> i % max(1, inside.size / 40) == 0 }.toIntArray()
    val q = soft(b.big, w, h, 1)
    val p = soft(a.big, w, h, 1)
    var best: Move? = null
    var low = still * .6f
    for (k in floatArrayOf(.7f, .84f, 1f, 1.19f, 1.4f)) for (y in 0 until h step 3) for (x in 0 until w step 3) {
        if (all[y * w + x] < .5f) continue
        val m = Move(cx, cy, k, x - cx, y - cy)
        // Dort muss sich auch etwas geändert haben
        if (core.count { at(all, w, h, m.tx((it % w).toFloat()), m.ty((it / w).toFloat())) > .5f } < core.size * .6f) continue
        var e = 0f
        for (o in few) { e += abs(p[o] - at(q, w, h, m.tx((o % w).toFloat()), m.ty((o / w).toFloat()))); if (e > low * few.size) break }
        if (e < low * few.size) { low = e / few.size; best = m }
    }
    val (m, e) = settle(a, b, best ?: return null, s)
    // Was halb aus dem Bild liefe, ist kein sicherer Treffer
    if (s.count { m.tx((it % w).toFloat()) in -2f..w + 1f && m.ty((it / w).toFloat()) in -2f..h + 1f } < s.size * .9f) return null
    if (e > still * .3f || abs(m.x) + abs(m.y) + abs(m.k - 1) * 20 < 1.5f) return null
    val near = soft(FloatArray(w * h) { abs(a.big[it] - at(b.big, w, h, m.tx((it % w).toFloat()), m.ty((it / w).toFloat()))) }, w, h, 1)
    val ma = close(FloatArray(w * h) { if (c[it] > .5f && near[it] < .09f && at(all, w, h, m.tx((it % w).toFloat()), m.ty((it / w).toFloat())) > .5f) 1f else 0f }, w, h, 3)
    if (ma.sum() < c.sum() * .4f || !outlined(a, b, m, ma)) return null
    return part(a, m, ma, landed(ma, m, w, h))
}

/** Ein Objekt, das vor gleichem Hintergrund seine Form ändert, wie ein Berg, der höher wird. Sein Fuß bleibt ungefähr, wo er ist. */
private fun reshaped(a: Sight, b: Sight, c: FloatArray, dots: FloatArray, p: FloatArray, q: FloatArray): Piece? {
    val w = a.w
    val h = a.h
    val m = resize(c, a.bw, a.bh, w, h)
    val on = m.indices.filter { m[it] > .5f }
    if (on.size < 60) return null
    val x0 = on.minOf { it % w }; val x1 = on.maxOf { it % w }; val y0 = on.minOf { it / w }; val y1 = on.maxOf { it / w }
    val cx = (x0 + x1) / 2f
    class Pose(val kx: Float, val ky: Float, val x: Float, val y: Float, val fit: Float)
    // Der Fuß liegt dort, wo der Fleck den Rand des Bildes berührt, sonst unten
    val foot = if (y0 < 3 && y1 < h - 4) y0.toFloat() else y1.toFloat()
    fun pose(kx: Float, ky: Float, x: Float, y: Float): Pose {
        var pq = 0f; var pp = 1e-6f; var qq = 1e-6f; var n = 0; var all = 0
        for (o in on) { if ((o % w + o / w) % 2 != 0) continue; all++
            val tx = cx + (o % w - cx) * kx + x; val ty = foot + (o / w - foot) * ky + y
            if (tx < 0 || ty < 0 || tx > w - 1 || ty > h - 1 || at(m, w, h, tx, ty) < .5f) continue
            val s = p[o]; val t = at(q, w, h, tx, ty); pq += s * t; pp += s * s; qq += t * t; n++ }
        if (n < all * .4f) return Pose(kx, ky, x, y, -1f)
        return Pose(kx, ky, x, y, pq / sqrt(pp * qq) - .02f * (abs(kx - 1) + abs(ky - 1)) - .02f * (1 - n / all.toFloat()))
    }
    val zero = pose(1f, 1f, 0f, 0f)
    var best = zero
    val ks = floatArrayOf(.6f, .7f, .8f, .9f, 1f, 1.12f, 1.26f, 1.42f, 1.62f)
    for (ky in ks) for (kx in floatArrayOf(.8f, .9f, 1f, 1.12f, 1.26f)) for (y in -4..4 step 2) for (x in -8..8 step 2) pose(kx, ky, x.toFloat(), y.toFloat()).let { if (it.fit > best.fit) best = it }
    for (step in floatArrayOf(1f, .5f, .25f)) { val o = best; for (kx in -1..1) for (ky in -1..1) for (y in -1..1) for (x in -1..1) pose(o.kx + kx * .06f * step, o.ky + ky * .06f * step, o.x + x * step, o.y + y * step).let { if (it.fit > best.fit) best = it } }
    val t = best
    if (t.fit < .55f) return null
    val (ux, uy) = refine(p, q, w, h, FloatArray(w * h) { (it % w - cx) * (t.kx - 1) + t.x }, FloatArray(w * h) { (it / w - foot) * (t.ky - 1) + t.y })
    val (bx, by) = inverse(ux, uy, w, h)
    val f = a.bw / w.toFloat()
    // Eine Spitze, die nur durch eine dunkle Stelle getrennt ist, gehört dazu
    val near = grow(c, a.bw, a.bh, 45).let { g -> FloatArray(g.size) { g[it] * dots[it] } }
    fun cut(gx: FloatArray, gy: FloatArray) = close(FloatArray(a.bw * a.bh) { val x = it % a.bw; val y = it / a.bw; if (near[it] > .5f && at(near, a.bw, a.bh, x + at(gx, w, h, x / f, y / f) * f, y + at(gy, w, h, x / f, y / f) * f) > .5f) 1f else 0f }, a.bw, a.bh, 5)
    val ma = cut(ux, uy)
    val mb = cut(bx, by)
    // Hat es sich gelohnt? Danach müssen die Bilder dort deutlich besser aufeinanderliegen
    var before = 0f; var after = 0f; var n = 0
    for (o in on) { val x = o % w + ux[o]; val y = o / w + uy[o]; if (at(m, w, h, x, y) < .5f || x < 0 || y < 0 || x > w - 1 || y > h - 1) continue; before += abs(p[o] - q[o]); after += abs(p[o] - at(q, w, h, x, y)); n++ }
    if (n < on.size * .35f || on.count { o -> ma[((o / w + .5f) * f).toInt().coerceAtMost(a.bh - 1) * a.bw + ((o % w + .5f) * f).toInt().coerceAtMost(a.bw - 1)] > .5f && (o % w + ux[o] !in -1f..w.toFloat() || o / w + uy[o] !in -1f..h.toFloat()) } > on.size * .15f || after > before * .55f) return null
    // Auch im großen Bild müssen die Stellen aufeinanderliegen, nicht nur die groben Formen
    val u = soft(a.big, a.bw, a.bh, 2)
    val v = soft(b.big, a.bw, a.bh, 2)
    var still = 0f; var gone = 0f; var k = 0
    for (o in thin(ma, a.bw)) { val x = o % a.bw; val y = o / a.bw; still += abs(u[o] - v[o]); gone += abs(u[o] - at(v, a.bw, a.bh, x + at(ux, w, h, x / f, y / f) * f, y + at(uy, w, h, x / f, y / f) * f)); k++ }
    if (k == 0 || gone > still * .5f || gone / k > .07f) return null
    return Piece(ux, uy, bx, by, ma, mb, true)
}

/** Dasselbe Objekt vor ganz verschiedenen Hintergründen. l sind die Ausschnitte, die es verraten haben. Seine Form wächst von dort, solange beide Bilder übereinstimmen. */
private fun found(raw: Sight, b: Sight, l: List<Seen>): Piece? {
    val w = raw.bw
    val h = raw.bh
    var a = raw
    val f = w / a.w.toFloat()
    val cx = l.sumOf { it.x }.toFloat() / l.size
    val cy = l.sumOf { it.y }.toFloat() / l.size
    val k = l[0].k
    val sx = l.sumOf { (it.tx - cx - (it.x - cx) * k).toDouble() }.toFloat() / l.size
    val sy = l.sumOf { (it.ty - cy - (it.y - cy) * k).toDouble() }.toFloat() / l.size
    val seed = FloatArray(w * h)
    for (o in l) for (j in ((o.y - 2.5f) * f).toInt()..((o.y + 3.5f) * f).toInt()) for (i in ((o.x - 2.5f) * f).toInt()..((o.x + 3.5f) * f).toInt()) if (i in 0 until w && j in 0 until h) seed[j * w + i] = 1f
    val s = thin(seed, w)
    // Onyx dunkelt helle Fotos ab, dasselbe Objekt kann also heller oder dunkler sein. Das gleicht sich hier aus
    fun level(m: Move) {
        var ma = 0f; var mb = 0f; var ab = 0f; var aa = 1e-6f; var bb = 1e-6f
        val t = FloatArray(s.size) { at(b.big, w, h, m.tx((s[it] % w).toFloat()), m.ty((s[it] / w).toFloat())) }
        for (i in s.indices) { ma += raw.big[s[i]] / s.size; mb += t[i] / s.size }
        for (i in s.indices) { val u = raw.big[s[i]] - ma; val v = t[i] - mb; ab += u * v; aa += u * u; bb += v * v }
        val g = if (ab > 0) sqrt(bb / aa).coerceIn(.4f, 2.5f) else 1f
        val o = (mb - ma * g).coerceIn(-.1f, .1f)
        a = Sight(raw.w, raw.h, raw.small, w, h, FloatArray(w * h) { raw.big[it] * g + o }, null)
    }
    val rough = Move((cx + .5f) * f, (cy + .5f) * f, k, sx * f, sy * f)
    level(rough)
    val first = settle(a, b, rough, s).first
    level(first)
    val m = settle(a, b, first, s).first
    // Bestätigt es sich auch im großen Bild? Kleine Ausschnitte ähneln sich manchmal zufällig
    var pa = 0f; var pb = 0f
    val t = FloatArray(s.size) { at(b.big, w, h, m.tx((s[it] % w).toFloat()), m.ty((s[it] / w).toFloat())) }
    for (i in s.indices) { pa += a.big[s[i]] / s.size; pb += t[i] / s.size }
    var pq = 0f; var pp = 1e-6f; var qq = 1e-6f
    for (i in s.indices) { val u = a.big[s[i]] - pa; val v = t[i] - pb; pq += u * v; pp += u * u; qq += v * v }
    if (pq / sqrt(pp * qq) < .85f || abs(pa - pb) > .12f || pp / s.size < .0008f) return null
    val near = soft(FloatArray(w * h) { abs(a.big[it] - at(b.big, w, h, m.tx((it % w).toFloat()), m.ty((it / w).toFloat()))) }, w, h, 1)
    val x0 = s.minOf { it % w }; val x1 = s.maxOf { it % w }; val y0 = s.minOf { it / w }; val y1 = s.maxOf { it / w }
    val rx = max(20, x1 - x0); val ry = max(20, y1 - y0)
    val on = FloatArray(w * h)
    val todo = IntArray(w * h)
    var n = 0; var i = 0
    fun add(o: Int) { if (on[o] == 0f && near[o] < .07f) { on[o] = 1f; todo[n++] = o } }
    for (o in seed.indices) if (seed[o] > 0) add(o)
    while (i < n) { val o = todo[i++]; val x = o % w; val y = o / w; if (x > max(0, x0 - rx)) add(o - 1); if (x < min(w - 1, x1 + rx)) add(o + 1); if (y > max(0, y0 - ry)) add(o - w); if (y < min(h - 1, y1 + ry)) add(o + w) }
    if (n > w * h * .5f) return null
    // Kleine Teile, die lose dazugehören, wie der Korb unter einem Ballon
    val calm = soft(a.big, w, h, 12)
    val calmB = soft(b.big, w, h, 12)
    fun loose(o: Int): Boolean { if (abs(a.big[o] - calm[o]) > .06f) return true; val u = m.tx((o % w).toFloat()); val v = m.ty((o / w).toFloat()); return abs(at(b.big, w, h, u, v) - at(calmB, w, h, u, v)) > .06f }
    for (y in max(0, y0 - ry)..min(h - 1, y1 + ry)) for (x in max(0, x0 - rx)..min(w - 1, x1 + rx)) { val o = y * w + x; if (near[o] < .05f && loose(o)) on[o] = 1f }
    val ma = close(on, w, h, 4)
    if (!outlined(a, b, m, ma)) return null
    // Eine einfarbige Fläche verrät nichts, erst eine Zeichnung darin macht ein Objekt unverwechselbar
    val inner = thin(grow(FloatArray(w * h) { 1 - ma[it] }, w, h, 5).let { g -> FloatArray(w * h) { 1 - g[it] } }, w)
    val mean = inner.sumOf { a.big[it].toDouble() } / max(1, inner.size)
    if (inner.size < 12 || inner.sumOf { abs(a.big[it] - mean) } / inner.size < .03) return null
    return part(a, m, ma, landed(ma, m, w, h))
}

/** Der weiche Hintergrund ohne das Objekt und ohne feine Punkte: sein Leuchten, sein Dunst, sein Verlauf. */
fun haze(v: FloatArray, l: Layer) = soft(soft(fill(v, grow(l.hole, l.w, l.h, 2), l.w, l.h), l.w, l.h, 5), l.w, l.h, 5)

/**
 * Wo sich der Schein der beiden Himmel unterscheidet und besser passt, wenn er mit dem Objekt wandert, gehört er dazu.
 * Wo er gleich ist, wie bei der Milchstraße, bleibt alles stehen. go und back sind die Wege des Objekts als Gitter.
 */
private fun glow(a: Sight, b: Sight, la: Layer, lb: Layer, go: FloatArray, back: FloatArray): FloatArray {
    val w = a.bw
    val h = a.bh
    val p = haze(a.big, la)
    val q = haze(b.big, lb)
    val still = soft(FloatArray(p.size) { abs(p[it] - q[it]) }, w, h, 6)
    fun with(p: FloatArray, q: FloatArray, g: FloatArray): FloatArray {
        val gx = FloatArray(g.size / 2) { g[it * 2] * w }
        val gy = FloatArray(g.size / 2) { g[it * 2 + 1] * h }
        val c = Flow.COLS + 1
        val moved = soft(FloatArray(p.size) {
            val x = it % w; val y = it / w
            val u = x * (c - 1f) / (w - 1); val v = y * Flow.ROWS / (h - 1f)
            val tx = x + at(gx, c, Flow.ROWS + 1, u, v); val ty = y + at(gy, c, Flow.ROWS + 1, u, v)
            if (tx < 0 || ty < 0 || tx > w - 1 || ty > h - 1) 1f else abs(p[it] - at(q, w, h, tx, ty))
        }, w, h, 6)
        return FloatArray(p.size) { if (moved[it] < still[it] * .7f) ((abs(p[it] - q[it]) - .01f) / .02f).coerceIn(0f, 1f) else 0f }
    }
    val one = with(p, q, go)
    val two = with(q, p, back)
    return soft(soft(grow(FloatArray(p.size) { max(one[it], two[it]) }, w, h, 8), w, h, 8), w, h, 8)
}

/** Mehrere Objekte in einem Weg. In der Nähe eines Objekts gilt seiner. */
private fun together(parts: List<Piece>, a: Sight, b: Sight, mixed: Boolean): Flow {
    val w = a.w
    val h = a.h
    fun mix(mask: (Piece) -> FloatArray, way: (Piece) -> FloatArray): FloatArray {
        if (parts.size == 1) return way(parts[0])
        val near = parts.map { p -> soft(soft(resize(mask(p), a.bw, a.bh, w, h), w, h, 4), w, h, 4).let { m -> FloatArray(m.size) { val v = m[it] + 1e-3f; v * v * v * v } } }
        return FloatArray(w * h) { i -> var s = 0f; var n = 0f; for ((j, p) in parts.withIndex()) { s += way(p)[i] * near[j][i]; n += near[j][i] }; s / n }
    }
    fun all(mask: (Piece) -> FloatArray) = layer(soft(FloatArray(a.bw * a.bh) { i -> parts.maxOf { mask(it)[i] } }, a.bw, a.bh, 1), a.bw, a.bh).also { if (parts.none { p -> p.grows }) it.shape.framed(a.bw, a.bh) }
    val la = all { it.a }
    val lb = all { it.b }
    val go = net(mix({ it.a }) { it.x }, mix({ it.a }) { it.y }, w, h)
    val back = net(mix({ it.b }) { it.bx }, mix({ it.b }) { it.by }, w, h)
    return Flow(go, back, la to lb, mixed = mixed, glow = if (mixed) null else glow(a, b, la, lb, go, back))
}

/**
 * Wie das linke Bild ins rechte übergeht. Haben beide ein ähnliches Motiv, wandert oder wächst nur das, und was dahinter liegt, bleibt stehen.
 * Ist es dasselbe Bild in anderem Ausschnitt, wandert alles. Sonst wandern einzelne Objekte, die in beiden vorkommen.
 * null heißt: nichts Gemeinsames. kin steht für zwei Bergbilder von Onyx, da genügt weniger.
 */
fun compare(a: Sight, b: Sight, kin: Boolean = false): Flow? {
    val w = a.w
    val h = a.h
    val m = match(a.small, b.small, w, h)
    val whole = m.takeIf { if (kin) it.like > .38f else it.like > ALIKE && it.rough > ALIKE * .7f }
    // Dasselbe Bild in einem anderen Ausschnitt. Haben beide ein Motiv, entscheidet sich weiter unten, ob der Himmel stehen bleibt
    if ((a.front == null || b.front == null) && m.like > .93f && FloatArray(w * h) { abs(m.x[it]) + abs(m.y[it]) }.also { it.sort() }[w * h / 2] > 1f) return wholeFlow(m.x, m.y, w, h)
    val p = shapes(a.small, w, h)
    val q = shapes(b.small, w, h)
    if (a.front != null && b.front != null) {
        val ma = resize(a.front, a.bw, a.bh, w, h)
        val mb = resize(b.front, b.bw, b.bh, w, h)
        val way = align(a, b, ma, mb)
        // Steht das Motiv in beiden gleich da, bewegt sich höchstens etwas anderes
        if (way != null && ma.indices.count { ma[it] > .5f && abs(way.first[it]) + abs(way.second[it]) > 1.2f } > ma.count { it > .5f } * .04f) {
            val la = layer(a.front, a.bw, a.bh)
            val lb = layer(b.front, b.bw, b.bh)
            if (calmBehind(a, b, whole, FloatArray(la.hole.size) { max(la.hole[it], lb.hole[it]) })) {
                // Ist auch der Himmel ein anderer, darf er am Rand des Motivs nicht durchscheinen
                var far = 0; var n = 0
                for (i in a.big.indices) if (la.hole[i] < .02f && lb.hole[i] < .02f) { if (abs(a.big[i] - b.big[i]) > .03f) far++; n++ }
                val mixed = n == 0 || far > n * .5f
                // Rückt ein Motiv, das bis an den Bildrand reicht, von ihm weg, klafft dort eine Lücke. Vor fremdem Himmel sähe man sie
                if (mixed && !kin && ma.indices.any { ma[it] > .5f && (it % w == 0 || it % w == w - 1) && abs(way.first[it]) > w * .04f }) return null
                return wholeFlow(way.first, way.second, w, h, la to lb, mixed, if (mixed) null else ({ go, back -> glow(a, b, la, lb, go, back) }))
            }
        }
    }
    val (spots, dots) = spots(a, b)
    val all = FloatArray(a.big.size) { i -> spots.maxOfOrNull { it[i] } ?: 0f }
    val calm = 1 - all.sum() / all.size
    if (whole != null && (calm < .2f || !calmBehind(a, b, whole, grow(all, a.bw, a.bh, 4)))) return wholeFlow(whole.x, whole.y, w, h)
    val parts = mutableListOf<Piece>()
    var mixed = false
    if (calm > .3f) for (c in spots) {
        if (parts.size == 3) break
        // Hier ist schon ein anderes Objekt angekommen
        if (parts.any { o -> c.indices.count { c[it] > .5f && o.b[it] > .5f } > c.sum() * .5f }) continue
        (moved(a, b, c, all) ?: reshaped(a, b, c, dots, p, q))?.let { parts += it }
    }
    // Erklären die Objekte nur wenig von dem, was anders ist, sind es doch zwei verschiedene Bilder
    if (parts.isNotEmpty() && all.indices.count { i -> all[i] > .5f && parts.any { it.a[i] > .5f || it.b[i] > .5f } } < all.sum() * .6f) parts.clear()
    if (parts.isEmpty()) for (l in objects(p, q, w, h) { _, _ -> false }) {
        if (l.all { abs(it.tx - it.x) + abs(it.ty - it.y) < 1.5f }) continue
        val o = found(a, b, l) ?: continue
        if (parts.none { t -> o.a.indices.count { o.a[it] > .5f && t.a[it] > .5f } > o.a.sum() * .3f }) { parts += o; mixed = true }
    }
    if (parts.isNotEmpty()) return together(parts, a, b, mixed)
    return whole?.let { wholeFlow(it.x, it.y, w, h) }
}

/** Breite des größeren Vergleichsbildes, zugleich die der Schablonen. */
private const val FINE = 270
fun lookOf(x: Wall): Sight {
    val pic = x.sharp.asAndroidBitmap()
    val h = (64f * x.h / x.w).roundToInt().coerceIn(32, 200)
    val H = (FINE.toFloat() * x.h / x.w).roundToInt()
    val front = x.front?.let { f ->
        val s = Bitmap.createBitmap(FINE, H, Bitmap.Config.ARGB_8888)
        Canvas(s).apply { scale(FINE / f.width.toFloat(), H / f.height.toFloat()); drawBitmap(f, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { color = 0xFF000000.toInt() }) }
        val px = IntArray(FINE * H).also { s.getPixels(it, 0, FINE, 0, 0, FINE, H) }
        FloatArray(px.size) { (px[it] ushr 24) / 255f }.takeIf { m -> m.average() in .03..0.97 }
    }
    return Sight(64, h, light(pic, 64, h), FINE, H, light(pic, FINE, H), front)
}
fun flowOf(a: Wall, b: Wall, kin: Boolean): Flow? = compare(lookOf(a), lookOf(b), kin)?.also { f ->
    val (la, lb) = f.layer ?: return@also
    fun stencil(l: Layer) = Bitmap.createBitmap(IntArray(l.w * l.h) { 0xFF000000.toInt() or ((l.shape[it].coerceIn(0f, 1f) * 255).roundToInt() shl 16) or ((l.hole[it].coerceIn(0f, 1f) * 255).roundToInt() shl 8) or ((f.glow?.get(it) ?: 0f).coerceIn(0f, 1f) * 255).roundToInt() }, l.w, l.h, Bitmap.Config.ARGB_8888)
    f.stencils = stencil(la) to stencil(lb)
    f.plates = plate(a, la) to plate(b, lb)
}

/** Dasselbe in Farbe. Die Lücke des Objekts füllt sich dabei mit den Farben von ihrem Rand. */
private fun plate(x: Wall, l: Layer): Bitmap {
    val px = IntArray(l.w * l.h).also { Bitmap.createScaledBitmap(x.sharp.asAndroidBitmap(), l.w, l.h, true).getPixels(it, 0, l.w, 0, 0, l.w, l.h) }
    val c = listOf(16, 8, 0).map { s -> haze(FloatArray(px.size) { (px[it] shr s and 255).toFloat() }, l) }
    return Bitmap.createBitmap(IntArray(px.size) { 0xFF000000.toInt() or (c[0][it].roundToInt().coerceIn(0, 255) shl 16) or (c[1][it].roundToInt().coerceIn(0, 255) shl 8) or c[2][it].roundToInt().coerceIn(0, 255) }, l.w, l.h, Bitmap.Config.ARGB_8888)
}

/** Füllt v überall dort, wo gap liegt, aus der Umgebung: erst grob im halben Bild, dann glatt gezogen. */
fun fill(v: FloatArray, gap: FloatArray, w: Int, h: Int): FloatArray {
    val open = { i: Int -> gap[i] > .02f }
    val out = v.copyOf()
    if (w > 4 && h > 4) {
        val hw = (w + 1) / 2; val hh = (h + 1) / 2
        val s = FloatArray(hw * hh); val g = FloatArray(hw * hh)
        for (y in 0 until hh) for (x in 0 until hw) { var n = 0; var t = 0f; for (j in 0..1) for (i in 0..1) { val o = min(h - 1, 2 * y + j) * w + min(w - 1, 2 * x + i); if (!open(o)) { t += v[o]; n++ } }; if (n > 0) s[y * hw + x] = t / n else g[y * hw + x] = 1f }
        val r = if (g.any { it > 0f }) fill(s, g, hw, hh) else s
        for (i in v.indices) if (open(i)) out[i] = at(r, hw, hh, (i % w - .5f) / 2, (i / w - .5f) / 2)
    }
    val o = v.indices.filter(open).toIntArray()
    repeat(12) { for (i in o) { val x = i % w; out[i] = (out[if (x > 0) i - 1 else i] + out[if (x < w - 1) i + 1 else i] + out[if (i >= w) i - w else i] + out[if (i + w < out.size) i + w else i]) / 4 } }
    return out
}

/** Kleines Helligkeitsbild. In Schritten verkleinert, damit feine Linien nicht zufällig wegfallen. */
fun light(src: Bitmap, w: Int, h: Int): FloatArray {
    var s = src
    while (s.width >= w * 4) s = Bitmap.createScaledBitmap(s, s.width / 2, s.height / 2, true)
    s = Bitmap.createScaledBitmap(s, w, h, true)
    val px = IntArray(w * h).also { s.getPixels(it, 0, w, 0, 0, w, h) }
    return FloatArray(w * h) { val c = px[it]; ((c shr 16 and 255) * .3f + (c shr 8 and 255) * .59f + (c and 255) * .11f) / 255 }
}

/** Zwei ähnliche Hintergründe nebeneinander liegender Seiten. t = 0 zeigt den linken, 1 den rechten. Bildschirm, Glas und Uhr rechnen mit derselben Formel, deshalb passt immer alles zusammen. */
@RequiresApi(33)
class Warp(private val a: Wall, private val b: Wall, val flow: Flow) {
    private val scene by lazy { Behind(RuntimeShader(SCENE), a, 0f) }
    private val cutter by lazy { RuntimeShader(CUT) }
    private val paint = Paint()
    fun draw(c: Canvas, t: Float) {
        scene.set(Next(b, t, this, true))
        paint.shader = scene.shader
        c.drawRect(0f, 0f, a.w.toFloat(), a.h.toFloat(), paint)
    }
    /** Nimmt der Uhr, was das Motiv gerade verdeckt. Gezeichnet wird in Bildpunkten des Bildschirms. */
    fun cut(c: Canvas, t: Float, paint: Paint) {
        val moves = flow.layer == null || flow.byFront
        val m = maps(t)
        cutter.setInputBuffer("mapA", smooth(m.first)); cutter.setInputBuffer("mapB", smooth(m.second))
        cutter.setFloatUniform("screen", a.w.toFloat(), a.h.toFloat())
        cutter.setFloatUniform("moving", if (moves) 1f else 0f)
        cutter.setFloatUniform("part", t)
        for ((n, f) in listOf("A" to a.front, "B" to b.front)) { val x = f ?: NOTHING; cutter.setInputBuffer("front$n", smooth(x)); cutter.setFloatUniform("size$n", x.width.toFloat(), x.height.toFloat()) }
        paint.shader = cutter
        c.drawRect(0f, 0f, a.w.toFloat(), a.h.toFloat(), paint)
        paint.shader = null
    }

    /** Für das Glas: welche Stelle jedes Bildes gerade wo zu sehen ist, als kleine Karte je Bild. Alle Glasflächen eines Bildes der Animation teilen sie sich. */
    private var mapT = -1f
    private var maps: Pair<Bitmap, Bitmap>? = null
    private val fromA = FloatArray(flow.go.size)
    private val fromB = FloatArray(flow.go.size)
    fun maps(t: Float): Pair<Bitmap, Bitmap> {
        maps?.takeIf { mapT == t }?.let { return it }
        // Kleine Schritte beim Wischen: Die letzte Lösung ist schon fast die neue
        val near = abs(t - mapT) < .1f
        solve(flow.go, t, fromA, if (near) 8 else 30)
        solve(flow.back, 1 - t, fromB, if (near) 8 else 30)
        mapT = t
        return (card(fromA) to card(fromB)).also { maps = it }
    }
    /** Welche Stelle s liegt gerade bei p, wenn jede um k * g(s) gewandert ist? out bekommt s - p. */
    private fun solve(g: FloatArray, k: Float, out: FloatArray, steps: Int) {
        val n = Flow.COLS + 1
        var i = 0
        for (r in 0..Flow.ROWS) for (c in 0..Flow.COLS) {
            val px = c / Flow.COLS.toFloat()
            val py = r / Flow.ROWS.toFloat()
            var sx = px + out[i]
            var sy = py + out[i + 1]
            repeat(steps) {
                val fx = (sx * Flow.COLS).coerceIn(0f, Flow.COLS - .001f); val fy = (sy * Flow.ROWS).coerceIn(0f, Flow.ROWS - .001f)
                val o = (fy.toInt() * n + fx.toInt()) * 2
                val u = fx - fx.toInt(); val v = fy - fy.toInt()
                val gx = (g[o] * (1 - u) + g[o + 2] * u) * (1 - v) + (g[o + 2 * n] * (1 - u) + g[o + 2 * n + 2] * u) * v
                val gy = (g[o + 1] * (1 - u) + g[o + 3] * u) * (1 - v) + (g[o + 2 * n + 1] * (1 - u) + g[o + 2 * n + 3] * u) * v
                sx -= (sx + k * gx - px) * .6f
                sy -= (sy + k * gy - py) * .6f
            }
            out[i] = (sx - px).coerceIn(-1f, 1f)
            out[i + 1] = (sy - py).coerceIn(-1f, 1f)
            i += 2
        }
    }
    /**
     * Halbe Kommazahlen, um null herum: Nur dort sind sie fein genug. Um .5 herum wären es Sprünge von fast fünf Bildpunkten,
     * und langsames Wischen würde stocken.
     */
    private fun card(d: FloatArray): Bitmap {
        val b = java.nio.ShortBuffer.allocate(d.size * 2)
        for (i in d.indices step 2) { b.put(Half.toHalf(d[i])); b.put(Half.toHalf(d[i + 1])); b.put(0); b.put(Half.toHalf(1f)) }
        b.rewind()
        return Bitmap.createBitmap(Flow.COLS + 1, Flow.ROWS + 1, Bitmap.Config.RGBA_F16).also { it.copyPixelsFromBuffer(b) }
    }
}
