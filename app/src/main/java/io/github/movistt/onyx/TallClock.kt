package io.github.movistt.onyx

import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

/** Oberkante der Ziffern, darüber steht das Datum. */
const val TALL_TOP = .108f

/**
 * Hohe, runde Ziffern als ein einziger Umriss, damit sie sich mit Glas füllen lassen.
 * Jede Ziffer ist eine Mittellinie mit überall gleicher Strichstärke und runden Enden, also gezeichnet und nicht gestreckt.
 */
private fun tallClock(text: String, w: Float, h: Float): Path {
    val top = w * TALL_TOP
    val colon = w * .062f
    val gap = w * .026f
    val dw = (w * .97f - colon - gap * 4) / 4
    val s = dw * .33f
    val high = minOf(h - top, dw * 3.65f)
    val line = Path()
    val dots = Path()
    var x = w * .015f
    for (ch in text) {
        if (ch == ':') {
            for (y in listOf(.35f, .65f)) dots.addCircle(x + colon / 2, top + high * y, colon / 2, Path.Direction.CW)
            x += colon + gap
        } else { digit(line, ch, x + s / 2, top + s / 2, x + dw - s / 2, top + high - s / 2); x += dw + gap }
    }
    val out = Path()
    Paint().apply { style = Paint.Style.STROKE; strokeWidth = s; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }.getFillPath(line, out)
    out.op(dots, Path.Op.UNION)
    return out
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

/** Liquid Glass: weicher Hintergrund, 55 bis 38 % Weiß, feine Lichtkante oben und ein weicher Schatten außen. */
/** rest ist der Platz der Uhr auf dem Bildschirm. Passt das Motiv dort, steht es vor den Ziffern. */
fun Modifier.liquidClock(time: String, wall: Wall?, rest: Offset?, at: (() -> Offset)?): Modifier = drawWithCache {
    val shape = tallClock(time, size.width, size.height)
    val w = size.width
    val h = size.height
    val y0 = w * TALL_TOP
    val aa = Paint.ANTI_ALIAS_FLAG
    val back = if (wall != null && at != null) Paint(aa or Paint.FILTER_BITMAP_FLAG) else null
    val shader = if (back != null) BitmapShader(wall!!.blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) else null
    val lens = if (android.os.Build.VERSION.SDK_INT >= 33 && wall != null && at != null) Lens.shape(wall, shape, w, h, density, 0x70FFFFFF, 0x4DFFFFFF) else null
    val m = Matrix()
    val front = wall?.front?.takeIf { rest != null && at != null && wall.covers(rest.x, rest.y + y0, rest.x + w, rest.y + h) }
    val cut = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = 0xFF000000.toInt(); xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    fun fade(top: Int, mid: Int, low: Int) = LinearGradient(0f, y0, w * .12f, h, intArrayOf(top, mid, low), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
    val shade = Paint(aa).apply { color = 0x52000000; maskFilter = BlurMaskFilter(11 * density, BlurMaskFilter.Blur.OUTER) }
    val veil = Paint(aa).apply { this.shader = fade(0x8CFFFFFF.toInt(), 0x6BFFFFFF, 0x61FFFFFF) }
    // Schimmer nach innen, dann die haarfeine Kante. Beide laufen nach unten aus, damit kein Rahmen entsteht.
    val sheen = Paint(aa).apply { style = Paint.Style.STROKE; strokeWidth = 7 * density; maskFilter = BlurMaskFilter(4 * density, BlurMaskFilter.Blur.NORMAL); this.shader = fade(0x4DFFFFFF, 0x1FFFFFFF, 0x14FFFFFF) }
    val rim = Paint(aa).apply { style = Paint.Style.STROKE; strokeWidth = 1.8f * density; this.shader = fade(0xE6FFFFFF.toInt(), 0x4DFFFFFF, 0x24FFFFFF) }
    onDrawBehind {
        drawIntoCanvas { cv ->
            val c = cv.nativeCanvas
            val out = 40 * density
            if (front != null) c.saveLayer(-out, -out, w + out, h + out, null)
            c.save()
            c.translate(0f, 3 * density)
            c.drawPath(shape, shade)
            c.restore()
            if (lens != null) {
                if (android.os.Build.VERSION.SDK_INT >= 33) { lens.move(at!!()); c.drawPath(shape, lens.paint) }
            } else {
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
            c.drawPath(shape, sheen)
            c.drawPath(shape, rim)
            c.restore()
            }
            if (front != null) {
                val o = at!!()
                m.setScale(wall.w / front.width.toFloat(), wall.h / front.height.toFloat())
                m.postTranslate(-o.x, -o.y)
                c.drawBitmap(front, m, cut)
                c.restore()
            }
        }
    }
}
