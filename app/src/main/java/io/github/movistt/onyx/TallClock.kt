package io.github.movistt.onyx

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.Half
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Oberkante der Ziffern, darüber steht das Datum. */
const val TALL_TOP = .108f

/**
 * Hohe, runde Ziffern als Mittellinien mit überall gleicher Strichstärke und runden Enden, also gezeichnet und nicht gestreckt.
 * dots sind die Punkte des Doppelpunkts als x, y.
 */
private class Strokes(val lines: List<Path>, val width: Float, val dots: List<Offset>, val dot: Float, val bottom: Float)

/** Das Datum schrumpft mit einer kleinen Uhr nur bis hierhin mit, damit es lesbar bleibt. */
fun ClockLook.date() = max(size, .75f)
fun ClockLook.top(w: Float) = w * TALL_TOP * date()
/** Breite einer Ziffer bei dieser Breite des Widgets. */
fun ClockLook.digit(w: Float) = w * size * .201f
/** Unterkante der Ziffern. */
fun ClockLook.low(w: Float, h: Float) = top(w) + digit(w) * fit(w, h)
/** Verdeckt das Motiv des Hintergrunds einen Teil dieser Uhr? spot ist ihr Platz auf dem Bildschirm. */
fun ClockLook.misses(wall: Wall, spot: Offset, w: Float, h: Float): Boolean { val side = w * (1 - size) / 2; return wall.misses(spot.x + side, spot.y + top(w), spot.x + w - side, spot.y + low(w, h)) }
fun ClockLook.behind(wall: Wall, spot: Offset, w: Float, h: Float): Boolean { val side = w * (1 - size) / 2; return wall.front != null && wall.covers(spot.x + side, spot.y + top(w), spot.x + w - side, spot.y + low(w, h)) }
/** Höhe einer Ziffer im Verhältnis zu ihrer Breite, so wie sie in dieses Feld passt. */
fun ClockLook.fit(w: Float, h: Float) = min((h - top(w)) / digit(w), if (high > 0) high else 3.65f)

private fun strokes(text: String, full: Float, h: Float, look: ClockLook): Strokes {
    val w = full * look.size
    return strokes(text, (full - w) / 2, look.top(full), w, look.digit(full) * look.fit(full, h))
}

/** Dieselben Ziffern in einem Feld der Breite w und Höhe high. */
private fun strokes(text: String, left: Float, top: Float, w: Float, high: Float): Strokes {
    val colon = w * .062f
    val gap = w * .026f
    val dw = w * .201f
    val s = dw * .33f
    val lines = mutableListOf<Path>()
    val dots = mutableListOf<Offset>()
    var x = left + w * .015f
    for (ch in text) {
        if (ch == ':') { for (y in listOf(.35f, .65f)) dots += Offset(x + colon / 2, top + high * y); x += colon + gap }
        else { lines += Path().also { digit(it, ch, x + s / 2, top + s / 2, x + dw - s / 2, top + high - s / 2) }; x += dw + gap }
    }
    return Strokes(lines, s, dots, colon / 2, top + high)
}

private fun digit(p: Path, ch: Char, l: Float, t: Float, r: Float, b: Float) {
    val k = (r - l) / 2
    val mx = l + k
    val h = b - t
    val my = t + h * .48f
    fun box(y0: Float, y1: Float) = p.addRoundRect(l, y0, r, y1, k, k, Path.Direction.CW)
    fun arc(y0: Float, from: Float, sweep: Float) = p.arcTo(l, y0, r, y0 + 2 * k, from, sweep, false)
    val hook = k * 1.35f
    when (ch) {
        '0' -> box(t, b)
        '1' -> { p.moveTo(l + k * .2f, t + k * .95f); p.lineTo(mx + k * .45f, t); p.lineTo(mx + k * .45f, b) }
        '2' -> { p.moveTo(l, t + hook); p.lineTo(l, t + k); arc(t, 180f, 180f); p.lineTo(r, t + h * .3f); p.cubicTo(r, t + h * .56f, l, t + h * .66f, l, b); p.lineTo(r, b) }
        '3' -> {
            p.moveTo(l, t + hook); p.lineTo(l, t + k); arc(t, 180f, 180f); p.lineTo(r, my - k); arc(my - 2 * k, 0f, 90f); p.lineTo(mx - k * .2f, my)
            p.moveTo(mx, my); arc(my, 270f, 90f); p.lineTo(r, b - k); arc(b - 2 * k, 0f, 180f); p.lineTo(l, b - hook)
        }
        '4' -> { val x = r - k * .42f; val y = t + h * .73f; p.moveTo(x, b); p.lineTo(x, t); p.lineTo(l, y); p.lineTo(r, y) }
        '5' -> { val y = t + h * .38f; p.moveTo(r - k * .1f, t); p.lineTo(l, t); p.lineTo(l, y + k * .5f); arc(y, 216f, 144f); p.lineTo(r, b - k); arc(b - 2 * k, 0f, 180f); p.lineTo(l, b - hook) }
        '6' -> { p.moveTo(r, t + hook); p.lineTo(r, t + k); arc(t, 0f, -180f); p.lineTo(l, b - k); box(t + h * .4f, b) }
        '7' -> { p.moveTo(l, t); p.lineTo(r, t); p.lineTo(mx - k * .3f, b) }
        '8' -> { box(t, my); box(my, b) }
        '9' -> { p.moveTo(l, b - hook); p.lineTo(l, b - k); arc(b - 2 * k, 180f, -180f); p.lineTo(r, t + k); box(t, b - h * .4f) }
    }
}

/**
 * Die fertig gerechnete Uhr. x und y sind ihr Versatz zum Widget, cut ist dieselbe Uhr mit dem Motiv davor.
 * loose heißt: Das Motiv reicht hier nicht bis an die Uhr. Wandert es beim Wischen, kann es sie unterwegs trotzdem verdecken.
 * lens zeichnet sie in Bewegung, ab Android 13. Gibt es lens und cut, wird glass nie gebraucht und fehlt.
 */
class ClockPic(val glass: Bitmap?, val cut: Bitmap?, val x: Float, val y: Float, val lens: ClockLens?, val loose: Boolean = false) {
    val w get() = (cut ?: glass)?.width ?: 0
    val h get() = (cut ?: glass)?.height ?: 0
}

/**
 * Rechnet die Glas-Uhr einmal Bildpunkt für Bildpunkt aus. Weil der Abstand zur Mittellinie genau bekannt ist, sind Rand und
 * Lichtkante ohne Stufen. In Ruhe wird danach nur noch ein Bild gezeichnet. Beim Wischen steht der Hintergrund, während die Uhr
 * darüber gleitet, dann rechnet ClockLens den Blick durch das Glas live.
 */
fun bakeClock(time: String, wall: Wall?, spot: Offset, w: Float, h: Float, dp: Float, depth: Boolean, look: ClockLook = ClockLook()): ClockPic {
    val k = strokes(time, w, h, look)
    val y0 = look.top(w)
    val pad = ceil(30 * dp).toInt()
    val ox = -pad
    val oy = floor(y0).toInt() - pad
    val bw = ceil(w).toInt() + 2 * pad
    val bh = ceil(k.bottom).toInt() + pad - oy

    // ---------- Abstand zum Rand (innen positiv) und Richtung nach außen
    val d = FloatArray(bw * bh) { -9f }
    val nx = FloatArray(bw * bh)
    val ny = FloatArray(bw * bh)
    val r = k.width / 2
    fun segment(ax: Float, ay: Float, bx: Float, by: Float, r: Float) {
        val reach = r + 1
        val ux = bx - ax
        val uy = by - ay
        val len = ux * ux + uy * uy
        for (y in max(0, floor(min(ay, by) - reach).toInt())..min(bh - 1, ceil(max(ay, by) + reach).toInt())) for (x in max(0, floor(min(ax, bx) - reach).toInt())..min(bw - 1, ceil(max(ax, bx) + reach).toInt())) {
            val px = x + .5f - ax
            val py = y + .5f - ay
            val t = if (len > 0) ((px * ux + py * uy) / len).coerceIn(0f, 1f) else 0f
            val vx = px - ux * t
            val vy = py - uy * t
            val q = vx * vx + vy * vy
            val i = y * bw + x
            val room = r - d[i]
            if (q < room * room) { val l = sqrt(q); d[i] = r - l; if (l > 1e-3f) { nx[i] = vx / l; ny[i] = vy / l } else { nx[i] = 0f; ny[i] = 0f } }
        }
    }
    // Die Ziffern berühren sich nicht, deshalb können alle vier gleichzeitig gerechnet werden
    k.lines.parallelStream().forEach { line ->
        val m = PathMeasure(line, false)
        val a = FloatArray(2)
        val b = FloatArray(2)
        do {
            val n = max(1, ceil(m.length / 4).toInt())
            if (!m.getPosTan(0f, a, null)) continue
            for (i in 1..n) { m.getPosTan(m.length * i / n, b, null); segment(a[0] - ox, a[1] - oy, b[0] - ox, b[1] - oy, r); a[0] = b[0]; a[1] = b[1] }
        } while (m.nextContour())
    }
    for (o in k.dots) segment(o.x - ox, o.y - oy, o.x - ox, o.y - oy, k.dot)

    // ---------- Wölbung: am Rand steil, in der Mitte flach. Wo Striche zusammenlaufen, wird sie geglättet, sonst sieht man Knicke.
    // Sie ist weich, deshalb reicht dafür ein Drittel der Auflösung
    val lw = bw / 3 + 2
    val lh = bh / 3 + 2
    val inside = FloatArray(lw * lh)
    val gx = FloatArray(lw * lh)
    val gy = FloatArray(lw * lh)
    val slope = FloatArray(lw * lh)
    for (y in 0 until bh / 3) for (x in 0 until bw / 3) {
        val i = (y * 3 + 1) * bw + x * 3 + 1
        if (d[i] > -.5f) { val t = 1 - (d[i] / r).coerceIn(0f, 1f); val o = y * lw + x; inside[o] = 1f; slope[o] = t; gx[o] = nx[i] * t; gy[o] = ny[i] * t }
    }
    val wide = max(1, (r * .2f / 3).roundToInt())
    listOf(gx, gy, slope, inside).parallelStream().forEach { a -> repeat(2) { boxBlur(a, lw, lh, wide) } }
    for (i in inside.indices) if (inside[i] > 1e-3f) { val q = 1 / inside[i]; gx[i] *= q; gy[i] *= q; slope[i] *= q }

    // ---------- Hintergrund hinter der Uhr, leicht verschwommen, und der weiche Schatten
    val back = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    Canvas(back).apply {
        drawColor(0xFF17181C.toInt())
        if (wall != null) {
            translate(-spot.x - ox, -spot.y - oy)
            drawBitmap(wall.sharp.asAndroidBitmap(), 0f, 0f, null)
            drawBitmap(wall.blur, Matrix().apply { setScale(wall.w / wall.blur.width.toFloat(), wall.h / wall.blur.height.toFloat()) }, Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (115 + 140 * look.glass).roundToInt() })
        }
    }
    val bg = IntArray(bw * bh).also { back.getPixels(it, 0, bw, 0, 0, bw, bh) }
    back.recycle()
    val pic = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    Canvas(pic).apply {
        translate(-ox.toFloat(), 2 * dp - oy)
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x47000000; maskFilter = BlurMaskFilter(9 * dp, BlurMaskFilter.Blur.NORMAL); strokeWidth = k.width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        for (o in k.dots) drawCircle(o.x, o.y, k.dot, shade)
        shade.style = Paint.Style.STROKE
        for (l in k.lines) drawPath(l, shade)
    }
    val out = IntArray(bw * bh).also { pic.getPixels(it, 0, bw, 0, 0, bw, bh) }

    val live = android.os.Build.VERSION.SDK_INT >= 33 && wall != null
    val edge = if (live) IntArray(bw * bh) else null
    fun pick(x: Float, y: Float, shift: Int): Float {
        val fx = (x - .5f).coerceIn(0f, bw - 1.001f)
        val fy = (y - .5f).coerceIn(0f, bh - 1.001f)
        val i = fy.toInt() * bw + fx.toInt()
        val u = fx - fx.toInt()
        val v = fy - fy.toInt()
        fun c(j: Int) = (bg[j] shr shift and 255).toFloat()
        return ((c(i) * (1 - u) + c(i + 1) * u) * (1 - v) + (c(i + bw) * (1 - u) + c(i + bw + 1) * u) * v) / 255f
    }
    IntStream.range(0, bh).parallel().forEach { y ->
        for (x in 0 until bw) {
            val i = y * bw + x
            val cover = (d[i] + .5f).coerceIn(0f, 1f)
            val shade = out[i] ushr 24
            if (cover <= 0f) { edge?.set(i, 0xFF000000.toInt() or (shade shl 8)); continue }
            // Brechung: Am Rand schaut man schräg durch das Glas, die Farben laufen dabei minimal auseinander
            val lx = ((x - 1) / 3f).coerceIn(0f, lw - 1.001f)
            val ly = ((y - 1) / 3f).coerceIn(0f, lh - 1.001f)
            val li = ly.toInt() * lw + lx.toInt()
            val lu = lx - lx.toInt()
            val lv = ly - ly.toInt()
            fun soft(a: FloatArray) = (a[li] * (1 - lu) + a[li + 1] * lu) * (1 - lv) + (a[li + lw] * (1 - lu) + a[li + lw + 1] * lu) * lv
            val bx = soft(gx)
            val by = soft(gy)
            val steep = soft(slope)
            val s = -r * 1.1f * steep
            val veil = .10f + .48f * look.glass - min(.10f, .20f * look.glass) * ((y + oy - y0) / (k.bottom - y0)).coerceIn(0f, 1f)
            val light = nx[i] * -.5f + ny[i] * -.866f
            val up = max(light, 0f)
            val down = max(-light, 0f)
            val e = ((d[i] - .3f * dp) / (1.2f * dp)).coerceIn(0f, 1f)
            val hair = 1 - e * e * (3 - 2 * e)
            // Breiter Schimmer aus der Wölbung: Ränder heller als die Mitte, dem Licht zugewandt am hellsten
            val rise = bx * -.5f + by * -.866f
            val shine = hair * (.10f + .50f * up * up * up + .20f * down * down * down)
            val add = shine + steep * steep * .13f + rise * .09f
            fun tone(f: Float, shift: Int) = ((pick(x + .5f + bx * s * f, y + .5f + by * s * f, shift) * (1 - veil) + veil + add).coerceIn(0f, 1f))
            edge?.set(i, 0xFF000000.toInt() or ((shine.coerceAtMost(1f) * 255 + .5f).toInt() shl 16) or (shade shl 8) or (cover * 255 + .5f).toInt())
            val under = shade / 255f * (1 - cover)
            val alpha = cover + under
            fun c(v: Float) = (v * cover / alpha * 255 + .5f).toInt()
            out[i] = ((alpha * 255 + .5f).toInt() shl 24) or (c(tone(.94f, 16)) shl 16) or (c(tone(1f, 8)) shl 8) or c(tone(1.06f, 0))
        }
    }
    pic.setPixels(out, 0, bw, 0, 0, bw, bh)
    pic.prepareToDraw()
    val lens = if (edge != null && android.os.Build.VERSION.SDK_INT >= 33) {
        fun half(v: Float) = ((v * .5f + .5f).coerceIn(0f, 1f) * 255 + .5f).toInt()
        val bend = IntArray(lw * lh) { 0xFF000000.toInt() or (half(gx[it]) shl 16) or (half(gy[it]) shl 8) or (slope[it].coerceIn(0f, 1f) * 255 + .5f).toInt() }
        ClockLens(wall!!, Bitmap.createBitmap(bend, lw, lh, Bitmap.Config.ARGB_8888), Bitmap.createBitmap(edge, bw, bh, Bitmap.Config.ARGB_8888).also { it.prepareToDraw() }, look.face(w, h), Offset(ox.toFloat(), oy.toFloat()), r * 1.1f, look.glass, y0, k.bottom, dp)
    } else null

    // ---------- Dasselbe mit dem Motiv davor. Dessen Schablone ist klein, deshalb wird ihre Kante hier glatt nachgezogen
    val front = wall?.front?.takeIf { depth && look.behind(wall, spot, w, h) } ?: return ClockPic(pic, null, ox.toFloat(), oy.toFloat(), lens, depth && wall != null && look.misses(wall, spot, w, h))
    val mask = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    Canvas(mask).drawBitmap(front, Matrix().apply { setScale(wall.w / front.width.toFloat(), wall.h / front.height.toFloat()); postTranslate(-spot.x - ox, -spot.y - oy) }, Paint(Paint.FILTER_BITMAP_FLAG).apply { color = 0xFF000000.toInt() })
    val px = IntArray(bw * bh).also { mask.getPixels(it, 0, bw, 0, 0, bw, bh) }
    mask.recycle()
    val f = soften(FloatArray(px.size) { (px[it] ushr 24) / 255f }, bw, bh)
    for (i in out.indices) if (f[i] > 0f) {
        val keep = 1 - ((f[i] - .5f) * 2.2f + .5f).coerceIn(0f, 1f)
        out[i] = (((out[i] ushr 24) * keep + .5f).toInt() shl 24) or (out[i] and 0xFFFFFF)
    }
    return ClockPic(pic.takeIf { lens == null }, Bitmap.createBitmap(out, bw, bh, Bitmap.Config.ARGB_8888).also { it.prepareToDraw() }, ox.toFloat(), oy.toFloat(), lens)
}

/** Formen auf dem Weg von einer Glas-Uhr zur anderen: je Stufe der Abstand zum Rand der Ziffern in einem Drittel der Auflösung, und wie groß ihr Feld dort ist. */
class Steps(val pics: List<Bitmap>, val sizes: List<Size>)

/** Das Feld, das die Ziffern in ihrem Widget einnehmen. */
fun ClockLook.face(w: Float, h: Float): Rect { val side = w * (1 - size) / 2; return Rect(side, top(w), w - side, low(w, h)) }

/** Je verschiedener die beiden Uhren, desto mehr Stufen. So passen zwei benachbarte fast genau aufeinander. */
fun bakeSteps(time: String, a: Size, b: Size): Steps {
    val apart = max(abs(ln((a.height / a.width) / (b.height / b.width))), abs(ln(a.width / b.width)) / 3)
    val n = ceil(apart * 14).toInt().coerceIn(1, 10)
    val sizes = List(n + 1) { lerp(a, b, it / n.toFloat()) }
    return Steps(sizes.parallelStream().map { far(strokes(time, SPAN, SPAN, it.width, it.height), it) }.toList(), sizes)
}

private fun far(k: Strokes, size: Size): Bitmap {
    val w = ceil((size.width + 2 * SPAN) / 3).toInt() + 1
    val h = ceil((size.height + 2 * SPAN) / 3).toInt() + 1
    val d = FloatArray(w * h) { -SPAN }
    fun segment(ax: Float, ay: Float, bx: Float, by: Float, r: Float) {
        val reach = r + SPAN
        val ux = bx - ax
        val uy = by - ay
        val len = ux * ux + uy * uy
        for (y in max(0, floor((min(ay, by) - reach) / 3).toInt())..min(h - 1, ceil((max(ay, by) + reach) / 3).toInt())) for (x in max(0, floor((min(ax, bx) - reach) / 3).toInt())..min(w - 1, ceil((max(ax, bx) + reach) / 3).toInt())) {
            val px = x * 3 + 1.5f - ax
            val py = y * 3 + 1.5f - ay
            val t = if (len > 0) ((px * ux + py * uy) / len).coerceIn(0f, 1f) else 0f
            val vx = px - ux * t
            val vy = py - uy * t
            val l = r - sqrt(vx * vx + vy * vy)
            val i = y * w + x
            if (l > d[i]) d[i] = l
        }
    }
    val a = FloatArray(2)
    val b = FloatArray(2)
    for (line in k.lines) {
        val m = PathMeasure(line, false)
        do {
            val n = max(1, ceil(m.length / 12).toInt())
            if (!m.getPosTan(0f, a, null)) continue
            for (i in 1..n) { m.getPosTan(m.length * i / n, b, null); segment(a[0], a[1], b[0], b[1], k.width / 2); a[0] = b[0]; a[1] = b[1] }
        } while (m.nextContour())
    }
    for (o in k.dots) segment(o.x, o.y, o.x, o.y, k.dot)
    // Halbe Kommazahlen, 256 Stufen wären am Rand zu grob
    val out = java.nio.ShortBuffer.allocate(d.size * 4)
    val one = Half.toHalf(1f)
    for (v in d) { out.put(Half.toHalf(v)); out.put(0); out.put(0); out.put(one) }
    out.rewind()
    return Bitmap.createBitmap(w, h, Bitmap.Config.RGBA_F16).also { it.copyPixelsFromBuffer(out) }
}

/** Mittelwert über ein Quadrat, laufend gerechnet und damit unabhängig von der Größe gleich schnell. */
private fun boxBlur(a: FloatArray, w: Int, h: Int, r: Int) {
    val b = FloatArray(a.size)
    val n = 1f / (2 * r + 1)
    for (y in 0 until h) { val o = y * w; var s = 0f; for (x in 0 until min(r, w)) s += a[o + x]
        for (x in 0 until w) { if (x + r < w) s += a[o + x + r]; if (x - r - 1 >= 0) s -= a[o + x - r - 1]; b[o + x] = s * n } }
    val s = FloatArray(w)
    for (y in 0 until min(r, h)) for (x in 0 until w) s[x] += b[y * w + x]
    for (y in 0 until h) for (x in 0 until w) { if (y + r < h) s[x] += b[(y + r) * w + x]; if (y - r - 1 >= 0) s[x] -= b[(y - r - 1) * w + x]; a[y * w + x] = s[x] * n }
}

/** Weicher Mittelwert über fünf Punkte, waagerecht und senkrecht. */
private fun soften(a: FloatArray, w: Int, h: Int): FloatArray {
    val b = FloatArray(a.size)
    for (y in 0 until h) for (x in 0 until w) { val i = y * w; b[i + x] = (a[i + max(0, x - 2)] + 2 * a[i + max(0, x - 1)] + 3 * a[i + x] + 2 * a[i + min(w - 1, x + 1)] + a[i + min(w - 1, x + 2)]) / 9 }
    for (y in 0 until h) for (x in 0 until w) a[y * w + x] = (b[max(0, y - 2) * w + x] + 2 * b[max(0, y - 1) * w + x] + 3 * b[y * w + x] + 2 * b[min(h - 1, y + 1) * w + x] + b[min(h - 1, y + 2) * w + x]) / 9
    return a
}

/** Alles, wovon das Bild der Uhr abhängt. */
private data class Order(val time: String, val wall: Wall?, val spot: Offset, val depth: Boolean, val size: IntSize, val look: ClockLook)

/** Die letzten Uhren, damit Menü und Ziehen sofort ein Bild haben. */
private object Baked {
    private var last = listOf<Pair<Order, ClockPic>>()
    @Synchronized fun get(k: Order) = last.firstOrNull { it.first == k }?.second
    @Synchronized fun put(k: Order, p: ClockPic) { last = (listOf(k to p) + last.filter { it.first != k }).take(3) }
}

/**
 * Zeichnet die Glas-Uhr. spot ist ihr fester Platz auf dem Bildschirm, at der gerade sichtbare. Beim Wischen läuft das Motiv
 * mit dem Hintergrund und nicht mit der Uhr, und next liefert den Hintergrund der Nachbarseite. Ohne at gibt es kein Motiv davor.
 * mate ist die Uhr nebenan, in die sich diese gerade verwandelt, ready meldet das fertige Bild für sie.
 */
@Composable
fun Modifier.liquidClock(time: String, wall: Wall?, spot: Offset, depth: Boolean, at: (() -> Offset)?, look: ClockLook = ClockLook(), next: (() -> Next?)? = null, grow: (() -> Offset)? = null, mate: (() -> Mate?)? = null, ready: ((ClockPic?) -> Unit)? = null, zoom: () -> Float = { 1f }): Modifier {
    val dp = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    val order = Order(time, wall, spot, depth, size, look)
    val newest by rememberUpdatedState(order)
    var last by remember { mutableStateOf<Pair<Order, ClockPic>?>(null) }
    // Bis das neue Bild fertig ist, bleibt das alte stehen, auch beim Anpassen. An einem neuen Platz stimmt darin nur noch die Form,
    // den Blick durch das Glas rechnet dann lens. Ohne lens oder bei einem anderen Hintergrund passt es nicht mehr
    val fresh = Baked.get(order)
    val fits = last?.first?.let { it.wall === wall && it.spot == spot && it.depth == depth } == true
    val pic = fresh ?: last?.takeIf { (o, p) -> fits || p.lens != null && o.wall?.sharp === wall?.sharp }?.second
    if (ready != null) { LaunchedEffect(pic) { ready(pic) }; DisposableEffect(Unit) { onDispose { ready(null) } } }
    // Eins nach dem anderen: Während eine Uhr rechnet, zählt danach nur der neueste Wunsch. So staut sich am Regler nichts
    LaunchedEffect(Unit) {
        snapshotFlow { newest }.collect { o ->
            if (o.size.width > 0 && o.size.height > 0 && (o.wall != null || at == null)) last = o to (Baked.get(o) ?: withContext(Dispatchers.Default) { bakeClock(o.time, o.wall, o.spot, o.size.width.toFloat(), o.size.height.toFloat(), dp, o.depth, o.look) }.also { Baked.put(o, it) })
        }
    }
    val cut = remember { Paint(Paint.FILTER_BITMAP_FLAG).apply { color = 0xFF000000.toInt(); xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) } }
    val m = remember { Matrix() }
    return onSizeChanged { size = it }.drawBehind {
        val p = pic ?: return@drawBehind
        drawIntoCanvas { cv ->
            val c = cv.nativeCanvas
            val o = at?.invoke()
            val front = wall?.front
            val z = zoom()
            val g = grow?.invoke() ?: ONE
            val n = next?.invoke()
            val still = (fresh != null || fits) && (o == null || abs(o.x - spot.x) < .5f && abs(o.y - spot.y) < .5f && z >= 1f && n == null && g == ONE)
            fun glass() { if (p.glass != null && (still || p.lens == null)) c.drawBitmap(p.glass, p.x, p.y, null) else if (android.os.Build.VERSION.SDK_INT >= 33) p.lens?.draw(c, o ?: spot, n, g) }
            val pair = mate?.invoke()
            if (pair != null && o != null && p.lens != null && android.os.Build.VERSION.SDK_INT >= 33) {
                // Beide Uhren rechnen dasselbe Bild. Deshalb fällt nicht auf, wenn auf halbem Weg die andere übernimmt
                val mine = p.cut != null || p.loose
                val yours = pair.pic.cut != null || pair.pic.loose
                val here = n?.wall ?: wall
                if (!mine && !yours || wall == null) { p.lens.draw(c, o, n, g, pair); return@drawIntoCanvas }
                c.saveLayer(p.x, p.y, p.x + p.w, p.y + p.h, null)
                p.lens.draw(c, o, n, g, pair)
                fun hide(w: Wall, a: Float) {
                    val f = w.front ?: return
                    m.setScale(w.w / f.width.toFloat(), w.h / f.height.toFloat()); m.postTranslate(-o.x, -o.y); m.postScale(1 / g.x, 1 / g.y)
                    cut.alpha = (a.coerceIn(0f, 1f) * 255).roundToInt(); c.drawBitmap(f, m, cut)
                }
                val part = n?.part ?: pair.turn
                if (n?.warp != null) {
                    // Verdeckt das Motiv nur eine der beiden, geht oder kommt das unterwegs weich
                    val a = (if (mine) 1f - part else 0f) + (if (yours) part else 0f)
                    cut.alpha = ((if (mine && yours) 1f else a) * 255).roundToInt()
                    m.setTranslate(-o.x, -o.y); m.postScale(1 / g.x, 1 / g.y); c.concat(m)
                    n.warp.cut(c, if (n.right) n.part else 1 - n.part, cut)
                } else if (here !== wall) {
                    // Die Uhr bleibt, die Motive blenden über. Jedes verdeckt sie so weit, wie es selbst zu sehen ist
                    if (p.cut != null) hide(wall, 1 - part)
                    if (pair.pic.cut != null) hide(here!!, part)
                } else hide(wall, (if (p.cut != null) 1f - part else 0f) + (if (pair.pic.cut != null) part else 0f))
                c.restore()
                return@drawIntoCanvas
            }
            val passing = p.cut == null && p.loose && n?.warp?.flow?.byFront == true
            val size = p.cut ?: p.glass.takeIf { passing }
            if (size == null || o == null || front == null) glass()
            else if (still && p.cut != null) c.drawBitmap(p.cut, p.x, p.y, null)
            else {
                c.saveLayer(p.x, p.y, p.x + size.width, p.y + size.height, null)
                glass()
                m.setScale(wall.w / front.width.toFloat(), wall.h / front.height.toFloat())
                // Kommt der Start heran, wächst die Uhr um die Bildschirmmitte. Das Motiv steht still, also hier umgekehrt gerechnet
                if (z < 1f) m.postScale(1 / z, 1 / z, wall.w / 2f, wall.h / 2f)
                m.postTranslate(-o.x, -o.y)
                m.postScale(1 / g.x, 1 / g.y)
                // Das Motiv bleibt länger stehen als sein Hintergrund, genauso wie Fronts es zeichnet
                if (n?.warp != null) {
                    // Die Berge wandern gerade, also auch der Ausschnitt, den sie verdecken
                    cut.alpha = if (passing) (n.part * 5 * 255).coerceAtMost(255f).roundToInt() else 255
                    m.preScale(front.width / wall.w.toFloat(), front.height / wall.h.toFloat())
                    c.concat(m)
                    if (android.os.Build.VERSION.SDK_INT >= 33) n.warp.cut(c, if (n.right) n.part else 1 - n.part, cut)
                } else {
                    cut.alpha = (hold(n?.part ?: 0f) * 255).roundToInt()
                    c.drawBitmap(front, m, cut)
                }
                c.restore()
            }
        }
    }
}
