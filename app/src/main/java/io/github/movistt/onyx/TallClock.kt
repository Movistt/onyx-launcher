package io.github.movistt.onyx

import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

/**
 * Große Uhr in natürlichen Proportionen: Inter in Semibold, eng gesetzt, mit weich gerundeten Ecken.
 * Die Ziffern sind ein Umriss, damit das Motiv des Hintergrunds vor ihnen stehen kann.
 */
object BigClock {
    /** Wird beim Start gesetzt, die Schrift liegt in den Ressourcen. */
    lateinit var face: Typeface
    fun ink(weight: Int, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; fontVariationSettings = "'wght' $weight"; textSize = size }

    private const val TRACK = -.03f
    private const val DATE = .055f
    private val em by lazy { val p = ink(500, 100f); (4 * p.measureText("0") + p.measureText(":")) / 100f + 4 * TRACK }
    private fun size(w: Float, h: Float) = minOf(w * .93f / em, (h - w * DATE * 1.8f) * 1.2f)

    /** Schriftgröße des Datums. */
    fun date(w: Float) = w * DATE
    /** Oberkante des Datums. Darunter folgt die Uhr, beides sitzt etwas über der Mitte. */
    fun top(w: Float, h: Float) = ((h - w * DATE * 1.8f - size(w, h) * .73f) * .35f).coerceAtLeast(0f)

    fun path(text: String, w: Float, h: Float): Path {
        val s = size(w, h)
        val p = ink(500, s)
        val high = RectF().also { b -> Path().also { p.getTextPath("0", 0, 1, 0f, 0f, it) }.computeBounds(b, true) }
        val line = top(w, h) + w * DATE * 1.8f - high.top
        val all = Path()
        var x = 0f
        for (c in text) {
            val one = Path().also { p.getTextPath(c.toString(), 0, 1, x, 0f, it) }
            // Der Doppelpunkt steht auf halber Höhe der Ziffern, nicht auf der Grundlinie
            if (c == ':') { val b = RectF().also { one.computeBounds(it, true) }; one.offset(0f, high.centerY() - b.centerY()) }
            all.addPath(one)
            x += p.measureText(c.toString()) + s * TRACK
        }
        val soft = Path()
        Paint().apply { style = Paint.Style.FILL_AND_STROKE; strokeWidth = s * .028f; strokeJoin = Paint.Join.ROUND }.getFillPath(all, soft)
        val b = RectF().also { soft.computeBounds(it, true) }
        soft.offset(w / 2 - b.centerX(), line)
        return soft
    }
}

/** Ruhiges, leicht durchscheinendes Weiß mit weichem Schatten. rest ist der Platz der Uhr auf dem Bildschirm: Passt das Motiv dort, steht es vor den Ziffern. */
fun Modifier.bigClock(time: String, wall: Wall?, rest: Offset?, at: (() -> Offset)?): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val shape = BigClock.path(time, w, h)
    val box = RectF().also { shape.computeBounds(it, true) }
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, box.top, 0f, box.bottom, 0xF0FFFFFF.toInt(), 0xDBFFFFFF.toInt(), Shader.TileMode.CLAMP) }
    val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2E000000; maskFilter = BlurMaskFilter(10 * density, BlurMaskFilter.Blur.OUTER) }
    val front = wall?.front?.takeIf { rest != null && at != null && wall.covers(rest.x + box.left, rest.y + box.top, rest.x + box.right, rest.y + box.bottom) }
    val cut = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = 0xFF000000.toInt(); xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    val m = Matrix()
    onDrawBehind {
        drawIntoCanvas { cv ->
            val c = cv.nativeCanvas
            val out = 30 * density
            if (front != null) c.saveLayer(-out, -out, w + out, h + out, null)
            c.drawPath(shape, shade)
            c.drawPath(shape, fill)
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
