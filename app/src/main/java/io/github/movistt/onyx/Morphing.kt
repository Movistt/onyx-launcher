package io.github.movistt.onyx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Wohin jede Stelle eines Hintergrunds wandert, damit sie auf dieselbe Stelle eines sehr ähnlichen fällt. Beides sind Gitter aus
 * [COLS] mal [ROWS] Feldern mit x und y je Ecke, als Anteil von Breite und Höhe. go führt vom linken zum rechten Bild, back zurück.
 */
class Flow(val go: FloatArray, val back: FloatArray) { companion object { const val COLS = 14; const val ROWS = 30 } }

/** Ab hier gelten zwei Hintergründe als sehr ähnlich. 1 heißt, dass alle Kanten aufeinanderfallen. */
const val ALIKE = .6f

/** Das Ergebnis des Vergleichs: like sagt, wie gut die Bilder nach dem Verschieben aufeinanderpassen. */
class Match(val like: Float, val rough: Float, val flow: Flow)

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

    // ---------- Als Gitter. Der Rückweg ist der Hinweg, von der anderen Seite aus gesehen
    val go = FloatArray((Flow.COLS + 1) * (Flow.ROWS + 1) * 2)
    val back = FloatArray(go.size)
    var i = 0
    for (r in 0..Flow.ROWS) for (c in 0..Flow.COLS) {
        val x = c * (w - 1f) / Flow.COLS
        val y = r * (h - 1f) / Flow.ROWS
        fun put(g: FloatArray, dx: Float, dy: Float) {
            // Der Rand darf nur nach außen, sonst zeigte sich dort eine Lücke
            g[i] = (dx / w).let { if (c == 0) min(it, 0f) else if (c == Flow.COLS) max(it, 0f) else it }.coerceIn(-.4f, .4f)
            g[i + 1] = (dy / h).let { if (r == 0) min(it, 0f) else if (r == Flow.ROWS) max(it, 0f) else it }.coerceIn(-.4f, .4f)
        }
        put(go, at(ux, w, h, x, y), at(uy, w, h, x, y))
        var bx = 0f
        var by = 0f
        repeat(12) { val nx = -at(ux, w, h, x + bx, y + by); by = -at(uy, w, h, x + bx, y + by); bx = nx }
        put(back, bx, by)
        i += 2
    }
    return Match(like, rough, Flow(go, back))
}

/** Vergleicht zwei Hintergründe. null heißt: nicht ähnlich genug, dann blenden sie wie bisher über. kin steht für zwei Bergbilder von Onyx, da genügt weniger. */
fun flowOf(a: Wall, b: Wall, kin: Boolean): Flow? {
    val w = 64
    val h = (64f * a.h / a.w).roundToInt().coerceIn(32, 200)
    val m = match(light(a.sharp.asAndroidBitmap(), w, h), light(b.sharp.asAndroidBitmap(), w, h), w, h)
    return m.flow.takeIf { if (kin) m.like > .38f else m.like > ALIKE && m.rough > ALIKE * .7f }
}

/** Kleines Helligkeitsbild. In Schritten verkleinert, damit feine Linien nicht zufällig wegfallen. */
fun light(src: Bitmap, w: Int, h: Int): FloatArray {
    var s = src
    while (s.width >= w * 4) s = Bitmap.createScaledBitmap(s, s.width / 2, s.height / 2, true)
    s = Bitmap.createScaledBitmap(s, w, h, true)
    val px = IntArray(w * h).also { s.getPixels(it, 0, w, 0, 0, w, h) }
    return FloatArray(w * h) { val c = px[it]; ((c shr 16 and 255) * .3f + (c shr 8 and 255) * .59f + (c and 255) * .11f) / 255 }
}

/** Zwei sehr ähnliche Hintergründe nebeneinander liegender Seiten. t = 0 zeigt den linken, 1 den rechten, dazwischen wandert jede Form an ihren neuen Platz. */
class Warp(private val a: Wall, private val b: Wall, private val flow: Flow) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val mesh = FloatArray(flow.go.size)
    /** left sagt, von welchem der beiden Bilder pic stammt. Gezeichnet wird in Bildpunkten des Bildschirms. */
    fun draw(c: Canvas, pic: Bitmap, left: Boolean, t: Float, paint: Paint) {
        val g = if (left) flow.go else flow.back
        val k = if (left) t else 1 - t
        var i = 0
        for (r in 0..Flow.ROWS) for (n in 0..Flow.COLS) {
            mesh[i] = (n / Flow.COLS.toFloat() + g[i] * k) * a.w
            mesh[i + 1] = (r / Flow.ROWS.toFloat() + g[i + 1] * k) * a.h
            i += 2
        }
        c.drawBitmapMesh(pic, Flow.COLS, Flow.ROWS, mesh, 0, null, 0, paint)
    }
    fun draw(c: Canvas, t: Float) {
        paint.alpha = 255
        draw(c, a.sharp.asAndroidBitmap(), true, t, paint)
        paint.alpha = (t * 255).roundToInt()
        draw(c, b.sharp.asAndroidBitmap(), false, t, paint)
    }
}
