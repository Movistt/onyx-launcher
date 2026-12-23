package io.github.movistt.onyx

import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

/** Oberkante der Ziffern, darüber steht das Datum. */
const val TALL_TOP = .115f

/**
 * Hohe, schmale Ziffern als ein einziger Umriss, damit sie sich mit Glas füllen lassen.
 * Jede Ziffer ist eine Mittellinie mit gleichmäßiger Strichstärke und füllt die ganze Höhe.
 */
private fun tallClock(text: String, w: Float, h: Float): Path {
    val top = w * TALL_TOP
    val colon = w * .095f
    val gap = w * .03f
    val dw = (w - colon - gap * 4) / 4
    val s = minOf(dw * .29f, (h - top) * .13f)
    val line = Path()
    val dots = Path()
    var x = 0f
    for (ch in text) {
        if (ch == ':') {
            for (y in listOf(.32f, .68f)) dots.addCircle(x + colon / 2, top + (h - top) * y, colon * .42f, Path.Direction.CW)
            x += colon + gap
        } else { digit(line, ch, x + s / 2, top + s / 2, x + dw - s / 2, h - s / 2, s); x += dw + gap }
    }
    val out = Path()
    Paint().apply { style = Paint.Style.STROKE; strokeWidth = s; strokeJoin = Paint.Join.MITER; strokeMiter = 3f }.getFillPath(line, out)
    out.op(dots, Path.Op.UNION)
    val soft = Path()
    Paint().apply { style = Paint.Style.FILL; pathEffect = CornerPathEffect(s * .16f) }.getFillPath(out, soft)
    soft.fillType = out.fillType // sonst laufen Löcher wie in der 6 zu
    return soft
}

private fun digit(p: Path, ch: Char, l: Float, t: Float, r: Float, b: Float, s: Float) {
    val k = (r - l) / 2
    val mx = l + k
    val h = b - t
    val my = t + h * .48f
    val e = s / 2
    fun box(y0: Float, y1: Float) = p.addRoundRect(l, y0, r, y1, k, k, Path.Direction.CW)
    fun arc(y0: Float, from: Float, sweep: Float) = p.arcTo(l, y0, r, y0 + 2 * k, from, sweep, false)
    val hook = k * 1.9f
    when (ch) {
        '0' -> box(t, b)
        '1' -> { p.moveTo(l + k * .1f, t + k * .95f); p.lineTo(mx + k * .4f, t + e * .5f); p.lineTo(mx + k * .4f, b + e) }
        '2' -> { p.moveTo(l, t + hook); p.lineTo(l, t + k); arc(t, 180f, 180f); p.lineTo(r, t + h * .36f); p.lineTo(l, b); p.lineTo(r + e, b) }
        '3' -> {
            p.moveTo(l, t + hook); p.lineTo(l, t + k); arc(t, 180f, 180f); p.lineTo(r, my - k); arc(my - 2 * k, 0f, 90f); p.lineTo(mx - k * .3f, my)
            p.moveTo(mx, my); arc(my, 270f, 90f); p.lineTo(r, b - k); arc(b - 2 * k, 0f, 180f); p.lineTo(l, b - hook)
        }
        '4' -> { val y = t + h * .74f; p.moveTo(mx + k * .1f, t - e); p.lineTo(l, y); p.lineTo(r + e, y); p.moveTo(mx + k * .5f, my); p.lineTo(mx + k * .5f, b + e) }
        '5' -> { val y = t + h * .37f; p.moveTo(r + e * .6f, t); p.lineTo(l, t); p.lineTo(l, y + k); arc(y, 180f, 180f); p.lineTo(r, b - k); arc(b - 2 * k, 0f, 180f); p.lineTo(l, b - hook) }
        '6' -> { p.moveTo(r, t + hook); p.lineTo(r, t + k); arc(t, 0f, -180f); p.lineTo(l, b - k); box(t + h * .4f, b) }
        '7' -> { p.moveTo(l - e, t); p.lineTo(r, t); p.lineTo(mx - k * .3f, b + e) }
        '8' -> { box(t, my); box(my, b) }
        '9' -> { p.moveTo(l, b - hook); p.lineTo(l, b - k); arc(b - 2 * k, 180f, -180f); p.lineTo(r, t + k); box(t, b - h * .4f) }
    }
}

/** Klare Glasziffern ohne Rahmen: weicher Hintergrund, heller Schleier und ein kaum sichtbarer Glanz zum Rand hin. */
fun Modifier.liquidClock(time: String, wall: Wall?, at: (() -> Offset)?): Modifier = drawWithCache {
    val shape = tallClock(time, size.width, size.height)
    val aa = Paint.ANTI_ALIAS_FLAG
    val back = if (wall != null && at != null) Paint(aa or Paint.FILTER_BITMAP_FLAG) else null
    val shader = if (back != null) BitmapShader(wall!!.blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) else null
    val m = Matrix()
    val veil = Paint(aa).apply { this.shader = LinearGradient(0f, size.width * TALL_TOP, 0f, size.height, intArrayOf(0xB8FFFFFF.toInt(), 0x80FFFFFF.toInt(), 0x66FFFFFF), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP) }
    val glow = Paint(aa).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10 * density
        maskFilter = BlurMaskFilter(7 * density, BlurMaskFilter.Blur.NORMAL)
        this.shader = LinearGradient(0f, 0f, size.width * .3f, size.height, 0x26FFFFFF, 0x1AFFFFFF, Shader.TileMode.CLAMP)
    }
    onDrawBehind {
        drawIntoCanvas { cv ->
            val c = cv.nativeCanvas
            if (back != null && shader != null) {
                val o = at!!()
                m.setScale(wall!!.w / wall.blur.width.toFloat(), wall.h / wall.blur.height.toFloat())
                m.postTranslate(-o.x, -o.y)
                shader.setLocalMatrix(m)
                back.shader = shader
                c.drawPath(shape, back)
            }
            c.drawPath(shape, veil)
            c.save()
            c.clipPath(shape)
            c.drawPath(shape, glow)
            c.restore()
        }
    }
}
