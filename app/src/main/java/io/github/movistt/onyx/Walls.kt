package io.github.movistt.onyx

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Hintergrund, einmal scharf und einmal klein und unscharf für das Glas. */
class Wall(val sharp: ImageBitmap, val blur: Bitmap, val w: Int, val h: Int)

private class Scene(val top: Int, val hor: Int, val far: Int, val near: Int, val glow: Int, val seed: Long)

object Walls {
    val names = listOf("Nebelberge", "Nacht", "Tiefschwarz", "Silber", "Nebel", "Abendrot", "Wald")
    private val scenes = mapOf(
        "Nacht" to Scene(0x07080a, 0x2d3338, 0x262b30, 0x040506, 0xe8edf2, 42),
        "Nebel" to Scene(0x2f3134, 0x7c7e81, 0x6a6c70, 0x0b0c0d, 0xececec, 5),
        "Abendrot" to Scene(0x25243a, 0xa8685a, 0x745365, 0x120f18, 0xffc79c, 11),
        "Wald" to Scene(0x22332e, 0x70836e, 0x587062, 0x09110e, 0xe6efc9, 23),
    )

    fun photoFile(ctx: Context) = File(ctx.filesDir, "wall_photo.jpg")

    fun load(ctx: Context, name: String, w: Int, h: Int): Wall {
        val bmp = if (name == "Foto") BitmapFactory.decodeFile(photoFile(ctx).path)?.let { fit(it, w, h) } ?: draw("Nebelberge", w, h)
        else {
            val f = File(ctx.cacheDir, "wall3_${name}_${w}x$h.jpg")
            (if (f.exists()) BitmapFactory.decodeFile(f.path) else null) ?: draw(name, w, h).also { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        }
        return Wall(bmp.asImageBitmap(), blur(Bitmap.createScaledBitmap(bmp, max(1, w / 8), max(1, h / 8), true)), w, h)
    }

    fun draw(name: String, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val g = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val W = w.toFloat()
        val H = h.toFloat()
        fun fill(s: Shader) { p.shader = s; g.drawRect(0f, 0f, W, H, p); p.shader = null }
        if (name == "Tiefschwarz") { g.drawColor(Color.BLACK); return b }
        if (name == "Nebelberge") { mist(g, p, W, H); return b }
        val s = scenes[name]
        if (s == null) {
            fill(LinearGradient(0f, 0f, W * .35f, H, intArrayOf(0xff94979d.toInt(), 0xff7d818b.toInt(), 0xff565b68.toInt(), 0xff1d2027.toInt()), floatArrayOf(0f, .35f, .7f, 1f), Shader.TileMode.CLAMP))
            fill(RadialGradient(W * .1f, H * .3f, W * .9f, 0x29ffffff, 0x00ffffff, Shader.TileMode.CLAMP))
            fill(RadialGradient(0f, H * .85f, W * .8f, 0x38000000, 0, Shader.TileMode.CLAMP))
            return b
        }
        fun o(c: Int) = c or 0xff000000.toInt()
        fun mix(a: Int, c: Int, t: Float) = Color.rgb(
            (Color.red(a) + (Color.red(c) - Color.red(a)) * t).toInt(), (Color.green(a) + (Color.green(c) - Color.green(a)) * t).toInt(), (Color.blue(a) + (Color.blue(c) - Color.blue(a)) * t).toInt())
        fill(LinearGradient(0f, 0f, 0f, H * .62f, o(s.top), o(s.hor), Shader.TileMode.CLAMP))
        val gx = W * .7f
        val gy = H * .36f
        fill(RadialGradient(gx, gy, W * .75f, s.glow or 0x57000000, s.glow, Shader.TileMode.CLAMP))
        p.color = s.glow or 0x9e000000.toInt()
        g.drawCircle(gx, gy, W * .075f, p)
        p.color = Color.BLACK
        var r = s.seed * 9301 + 7
        fun rnd(): Float { r = (r * 16807) % 2147483647; return r / 2147483647f }
        val freq = floatArrayOf(1f, 2.1f, 4.3f, 9f, 19f, 41f)
        for (l in 0 until 7) {
            val t = l / 6f
            val base = H * (.43f + .082f * l)
            val amp = H * (.075f - .004f * l)
            val waves = freq.mapIndexed { i, f -> Triple(f * (1 + rnd() * .3f), rnd() * 6.3f, 1 / 1.95f.pow(i)) }
            val path = Path().apply { moveTo(0f, H) }
            var x = 0f
            while (x <= W + 2) {
                var y = 0f
                for ((f, ph, a) in waves) y += a * (1 - 2 * abs(sin(x / W * f * 1.7f + ph)))
                path.lineTo(x, base + y * amp * .6f)
                x += 2
            }
            path.lineTo(W + 2, H)
            path.close()
            val k = t.pow(.8f)
            p.shader = LinearGradient(0f, base - amp, 0f, base + H * .2f, mix(s.far, s.near, k), mix(s.far, s.near, max(0f, k - .2f)), Shader.TileMode.CLAMP)
            g.drawPath(path, p)
        }
        return b
    }

    /**
     * Ruhige Bergketten im Nebel: oben Schiefergrau, unten Mattschwarz. Jede Kette ist am Grat dunkel und
     * löst sich nach unten im Dunst auf, die nächste steht wieder klar davor.
     */
    private fun mist(g: Canvas, p: Paint, W: Float, H: Float) {
        fun mix(a: Int, c: Int, t: Float) = Color.rgb((Color.red(a) + (Color.red(c) - Color.red(a)) * t).toInt(), (Color.green(a) + (Color.green(c) - Color.green(a)) * t).toInt(), (Color.blue(a) + (Color.blue(c) - Color.blue(a)) * t).toInt())
        p.shader = LinearGradient(0f, 0f, 0f, H, intArrayOf(0xff20242a.toInt(), 0xff2a2f36.toInt(), 0xff16181d.toInt(), 0xff0d0d0f.toInt()), floatArrayOf(0f, .42f, .72f, 1f), Shader.TileMode.CLAMP)
        g.drawRect(0f, 0f, W, H, p)
        val rnd = java.util.Random(77)
        val ridges = 6
        for (l in 0 until ridges) {
            val t = l / (ridges - 1f)
            val base = H * (.47f + .4f * t)
            val amp = H * (.075f + .035f * t)
            // Mittelpunkt-Verschiebung ergibt natürliche, unregelmäßige Grate
            val n = 1024
            val y = FloatArray(n + 1)
            y[0] = rnd.nextFloat() - .5f
            y[n] = rnd.nextFloat() - .5f
            var step = n
            var rough = 1f
            while (step > 1) {
                var i = step / 2
                while (i < n) { y[i] = (y[i - step / 2] + y[i + step / 2]) / 2 + (rnd.nextFloat() - .5f) * rough; i += step }
                step /= 2
                rough *= .5f
            }
            val path = Path().apply { moveTo(0f, H); for (i in 0..n) lineTo(W * i / n, base - y[i] * amp); lineTo(W, H); close() }
            val crest = mix(0xff1f2429.toInt(), 0xff08080a.toInt(), t.pow(.75f))
            val haze = mix(0xff363c45.toInt(), 0xff0f1013.toInt(), t.pow(.8f))
            p.shader = LinearGradient(0f, base - amp * .5f, 0f, base + H * .13f, crest, haze, Shader.TileMode.CLAMP)
            g.drawPath(path, p)
        }
        // feines Korn gegen Farbstufen in den dunklen Verläufen
        val grain = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        grain.setPixels(IntArray(128 * 128) { if (rnd.nextBoolean()) Color.argb(rnd.nextInt(6), 255, 255, 255) else Color.argb(rnd.nextInt(8), 0, 0, 0) }, 0, 128, 0, 0, 128, 128)
        p.shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        g.drawRect(0f, 0f, W, H, p)
        p.shader = null
    }

    /** Übernimmt ein Foto, verkleinert es und dunkelt helle Bilder ab, damit weiße Symbole lesbar bleiben. */
    fun importPhoto(ctx: Context, uri: Uri, to: File, dim: Boolean): Boolean = runCatching {
        val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.isMutableRequired = true
            val k = min(1f, 2600f / max(info.size.width, info.size.height))
            d.setTargetSize(max(1, (info.size.width * k).toInt()), max(1, (info.size.height * k).toInt()))
        }
        if (dim) {
            val s = Bitmap.createScaledBitmap(src, 16, 16, true)
            var v = 0.0
            for (y in 0 until 16) for (x in 0 until 16) s.getPixel(x, y).let { v += .21 * Color.red(it) + .72 * Color.green(it) + .07 * Color.blue(it) }
            v /= 256 * 255
            if (v > .4) Canvas(src).drawColor(Color.argb((255 * (1 - .4 / v)).toInt(), 0, 0, 0))
        }
        val tmp = File(to.path + ".tmp")
        tmp.outputStream().use { src.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        tmp.renameTo(to)
    }.getOrDefault(false)

    private fun fit(src: Bitmap, w: Int, h: Int): Bitmap {
        val k = max(w / src.width.toFloat(), h / src.height.toFloat())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, Matrix().apply { postScale(k, k); postTranslate((w - src.width * k) / 2, (h - src.height * k) / 2) }, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** Dreifacher Box-Blur auf dem kleinen Bild, sieht aus wie ein Gauß-Filter. */
    private fun blur(src: Bitmap, rad: Int = 4): Bitmap {
        val w = src.width
        val h = src.height
        var a = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
        var b = IntArray(w * h)
        fun pass(n: Int, m: Int, step: Int, line: Int) {
            for (j in 0 until m) for (i in 0 until n) {
                var r = 0; var g = 0; var l = 0
                for (k in -rad..rad) { val c = a[j * line + (i + k).coerceIn(0, n - 1) * step]; r += c shr 16 and 255; g += c shr 8 and 255; l += c and 255 }
                val d = 2 * rad + 1
                b[j * line + i * step] = 0xff000000.toInt() or (r / d shl 16) or (g / d shl 8) or l / d
            }
            val t = a; a = b; b = t
        }
        repeat(3) { pass(w, h, 1, w); pass(h, w, w, 1) }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }
}
