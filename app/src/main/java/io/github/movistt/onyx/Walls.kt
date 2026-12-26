package io.github.movistt.onyx

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Hintergrund, einmal scharf und einmal klein und unscharf für das Glas. front deckt ab, was vor der Uhr steht. */
/** ready = false: Das Motiv ist noch nicht gesucht, das Bild selbst ist aber schon da. */
class Wall(val sharp: ImageBitmap, val blur: Bitmap, val w: Int, val h: Int, mask: Bitmap?, private val own: Boolean, val ready: Boolean = true) {
    val front: Bitmap? = mask?.extractAlpha()
    private val cw = 90
    private val ch = max(1, cw * h / w)
    private val cover = mask?.let { f -> val s = Bitmap.createScaledBitmap(f, cw, ch, true); IntArray(cw * ch).also { s.getPixels(it, 0, cw, 0, 0, cw, ch) } }

    /** Steht das Motiv sinnvoll vor einer Uhr in diesem Feld? */
    fun covers(l: Float, t: Float, r: Float, b: Float) = share(l, t, r, b)?.let { (all, top) -> clockFits(all, top, own) } ?: false
    /** Berührt das Motiv dieses Feld höchstens ein wenig? */
    fun misses(l: Float, t: Float, r: Float, b: Float) = share(l, t, r, b)?.let { (all, _) -> all < .06f } ?: false
    /** Wie viel das Motiv vom Feld und von dessen oberem Teil verdeckt. */
    private fun share(l: Float, t: Float, r: Float, b: Float): Pair<Float, Float>? {
        val c = cover ?: return null
        var all = 0; var hit = 0; var up = 0; var upHit = 0
        for (y in (t / h * ch).toInt().coerceAtLeast(0) until (b / h * ch).toInt().coerceAtMost(ch)) for (x in (l / w * cw).toInt().coerceAtLeast(0) until (r / w * cw).toInt().coerceAtMost(cw)) {
            val on = c[y * cw + x] ushr 24 > 127
            all++; if (on) hit++
            if (y < (t + (b - t) * .45f) / h * ch) { up++; if (on) upHit++ }
        }
        return if (all > 0 && up > 0) hit / all.toFloat() to upHit / up.toFloat() else null
    }
}

/** Das Motiv eines Hintergrunds, einzeln gezeichnet. Von top bis low läuft es weich aus, damit unten nichts vor der Leiste steht. */
class Front(private val wall: Wall, top: Float, low: Float) {
    private val mask = wall.front!!
    private val size = wall.w / mask.width.toFloat()
    private val high = wall.h / mask.height.toFloat()
    // Die Schablone ist klein und wird vergrößert, das Bild darin darf dabei nicht mitwachsen
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        shader = ComposeShader(BitmapShader(wall.sharp.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP), LinearGradient(0f, top, 0f, maxOf(low, top + 1), 0xFF000000.toInt(), 0, Shader.TileMode.CLAMP), PorterDuff.Mode.DST_IN)
            .apply { setLocalMatrix(Matrix().apply { setScale(1 / size, 1 / high) }) }
    }
    fun draw(c: Canvas, alpha: Float) {
        if (alpha <= 0f) return
        paint.alpha = (alpha * 255).toInt()
        c.save(); c.scale(size, high); c.drawBitmap(mask, 0f, 0f, paint); c.restore()
    }
}

/** Alle geladenen Hintergründe: base gilt überall, own nur für einzelne Seiten. */
class WallSet(val base: String, val own: Map<Int, String>, val img: Map<String, Wall>) {
    fun nameAt(p: Int) = own[p] ?: base
    fun at(p: Int): Wall? = img[nameAt(p)] ?: img[base]
}

private class Scene(val top: Int, val hor: Int, val far: Int, val near: Int, val glow: Int, val seed: Long, val peak: Float)

object Walls {
    val names = listOf("Nebelberge", "Nacht", "Tiefschwarz", "Silber", "Nebel", "Abendrot", "Wald")
    /** Alle mit einem großen Gipfel. Sie gehen auch dann schön ineinander über, wenn der Rest verschieden ist. */
    val mountains = setOf("Nebelberge", "Nacht", "Nebel", "Abendrot", "Wald")
    private val scenes = mapOf(
        "Nacht" to Scene(0x07080a, 0x2d3338, 0x262b30, 0x040506, 0xe8edf2, 42, .34f),
        "Nebel" to Scene(0x2f3134, 0x7c7e81, 0x6a6c70, 0x0b0c0d, 0xececec, 5, .62f),
        "Abendrot" to Scene(0x25243a, 0xa8685a, 0x745365, 0x120f18, 0xffc79c, 11, .36f),
        "Wald" to Scene(0x22332e, 0x70836e, 0x587062, 0x09110e, 0xe6efc9, 23, .56f),
    )

    /** „Foto“ ist das alte gemeinsame Bild, „Foto/datei.jpg“ ein eigenes. */
    fun photoFile(ctx: Context, name: String) = File(ctx.filesDir, if (name == "Foto") "wall_photo.jpg" else name.substringAfter('/'))

    private const val FW = 540
    /** Merkt sich ein fertiges Bild für den nächsten Start. Ist der Speicher voll, geht es auch ohne. */
    private fun save(b: Bitmap, f: File, type: Bitmap.CompressFormat) { if (runCatching { f.outputStream().use { b.compress(type, 95, it) } }.getOrDefault(false) != true) f.delete() }

    private fun photo(ctx: Context, name: String) = if (name.startsWith("Foto")) photoFile(ctx, name) else null
    private fun maskFile(ctx: Context, key: String, w: Int, h: Int) = File(ctx.cacheDir, "front10_${key}_${w}x$h.png")

    /** Sucht das Motiv eines Fotos. Das dauert, deshalb erst, wenn das Foto schon zu sehen ist. */
    fun withMask(ctx: Context, name: String, wall: Wall): Wall {
        val f = photo(ctx, name) ?: return wall
        val shot = BitmapFactory.decodeFile(f.path)?.let { fit(it, wall.w, wall.h) } ?: return wall
        val front = split(shot, max(1, FW * wall.h / wall.w)).also { save(it, maskFile(ctx, "${f.name}_${f.lastModified()}", wall.w, wall.h), Bitmap.CompressFormat.PNG) }
        return Wall(wall.sharp, wall.blur, wall.w, wall.h, front.takeIf { it.width == FW }, false)
    }

    fun load(ctx: Context, name: String, w: Int, h: Int): Wall {
        val photo = photo(ctx, name)
        val shot = photo?.let { BitmapFactory.decodeFile(it.path) }?.let { fit(it, w, h) }
        val key = if (shot != null) "${photo!!.name}_${photo.lastModified()}" else if (photo != null) names[0] else name
        val pic = File(ctx.cacheDir, "wall9_${key}_${w}x$h.jpg")
        val mask = maskFile(ctx, key, w, h)
        val fh = max(1, FW * h / w)
        var front = if (mask.exists()) BitmapFactory.decodeFile(mask.path) else null
        val bmp = shot ?: (if (front != null && pic.exists()) BitmapFactory.decodeFile(pic.path) else null) ?: run {
            front = Bitmap.createBitmap(FW, fh, Bitmap.Config.ARGB_8888)
            draw(key, w, h, Canvas(front!!).apply { scale(FW / w.toFloat(), fh / h.toFloat()) }).also { save(it, pic, Bitmap.CompressFormat.JPEG); save(front!!, mask, Bitmap.CompressFormat.PNG) }
        }
        if (shot != null) dim(bmp, .22f)
        val f = front?.takeIf { it.width == FW && key != "Tiefschwarz" }
        return Wall(bmp.asImageBitmap(), blur(Bitmap.createScaledBitmap(bmp, max(1, w / 8), max(1, h / 8), true)), w, h, f, shot == null, front != null)
    }

    /** Das Motiv eines Fotos als Maske mit weicher Kante. Ohne klare Trennung ein Bild mit nur einem Punkt. */
    private fun split(b: Bitmap, h: Int): Bitmap {
        val s = Bitmap.createScaledBitmap(b, FW, h, true)
        val px = IntArray(FW * h).also { s.getPixels(it, 0, FW, 0, 0, FW, h) }
        val fg = foreground(px, FW, h) ?: return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) for (x in 0 until FW) {
            var c = 0; var n = 0
            for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(FW - 1, x + 1)) { n++; if (fg[yy * FW + xx]) c++ }
            px[y * FW + x] = (c * 255 / n) shl 24
        }
        return Bitmap.createBitmap(px, FW, h, Bitmap.Config.ARGB_8888)
    }

    /** front bekommt dieselben Berge als Maske, ohne die hinterste Kette. */
    fun draw(name: String, w: Int, h: Int, front: Canvas? = null): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val g = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val W = w.toFloat()
        val H = h.toFloat()
        val solid = Paint(Paint.ANTI_ALIAS_FLAG)
        fun fill(s: Shader) { p.shader = s; g.drawRect(0f, 0f, W, H, p); p.shader = null }
        if (name == "Tiefschwarz") { g.drawColor(Color.BLACK); return b }
        if (name == "Nebelberge") { mist(g, p, W, H, front); return b }
        val s = scenes[name]
        if (s == null) {
            fill(LinearGradient(0f, 0f, W * .35f, H, intArrayOf(0xff94979d.toInt(), 0xff7d818b.toInt(), 0xff565b68.toInt(), 0xff1d2027.toInt()), floatArrayOf(0f, .35f, .7f, 1f), Shader.TileMode.CLAMP))
            fill(RadialGradient(W * .1f, H * .3f, W * .9f, 0x29ffffff, 0x00ffffff, Shader.TileMode.CLAMP))
            fill(RadialGradient(0f, H * .85f, W * .8f, 0x38000000, 0, Shader.TileMode.CLAMP))
            // Zwei Dünen: helle Seite im Licht, dunkle Seite hinter dem geschwungenen Kamm
            fun dune(line: Path.() -> Unit, y0: Float, y1: Float, a: Int, c: Int) {
                val path = Path().apply { line(); lineTo(W, H); lineTo(0f, H); close() }
                p.shader = LinearGradient(0f, H * y0, 0f, H * y1, a, c, Shader.TileMode.CLAMP)
                g.drawPath(path, p)
                front?.drawPath(path, solid)
            }
            dune({ moveTo(0f, H * .43f); cubicTo(W * .25f, H * .41f, W * .42f, H * .29f, W * .62f, H * .285f); cubicTo(W * .76f, H * .30f, W * .86f, H * .37f, W, H * .385f) }, .285f, .62f, 0xff8d919a.toInt(), 0xff3d414b.toInt())
            p.shader = LinearGradient(0f, H * .285f, 0f, H * .60f, 0xff3b3f49.toInt(), 0xff23262d.toInt(), Shader.TileMode.CLAMP)
            g.drawPath(Path().apply { moveTo(W * .62f, H * .285f); cubicTo(W * .76f, H * .30f, W * .86f, H * .37f, W, H * .385f); lineTo(W, H * .66f); cubicTo(W * .8f, H * .60f, W * .50f, H * .56f, W * .56f, H * .45f); cubicTo(W * .60f, H * .38f, W * .66f, H * .33f, W * .62f, H * .285f); close() }, p)
            dune({ moveTo(0f, H * .56f); cubicTo(W * .3f, H * .53f, W * .55f, H * .66f, W, H * .60f) }, .54f, 1f, 0xff555963.toInt(), 0xff15171b.toInt())
            p.shader = null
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
                // Die zweite Kette hat einen Gipfel, der in die Uhr ragt
                val u = if (l == 1) H * .235f * max(0f, 1 - abs(x / W - s.peak) / .42f).pow(1.12f) else 0f
                path.lineTo(x, base - u + y * amp * .6f * (1 - u / H * 1.6f))
                x += 2
            }
            path.lineTo(W + 2, H)
            path.close()
            val k = t.pow(.8f)
            p.shader = LinearGradient(0f, base - amp, 0f, base + H * .2f, mix(s.far, s.near, k), mix(s.far, s.near, max(0f, k - .2f)), Shader.TileMode.CLAMP)
            g.drawPath(path, p)
            if (l > 0) front?.drawPath(path, solid)
        }
        return b
    }

    /** Bergkette: Höhe am Fuß, Rauheit des Grats, Gipfel als Mitte, halbe Breite und Höhe, Farben an Grat und Fuß. */
    private class Ridge(val base: Float, val amp: Float, val peaks: List<FloatArray>, val crest: Int, val haze: Int)

    /** Ruhige Bergketten im Nebel. Der Gipfel der zweiten Kette ragt in die Uhr und steht vor ihren Ziffern. */
    private fun mist(g: Canvas, p: Paint, W: Float, H: Float, front: Canvas?) {
        p.shader = LinearGradient(0f, 0f, 0f, H, intArrayOf(0xff20242a.toInt(), 0xff2f353d.toInt(), 0xff16181d.toInt(), 0xff0d0d0f.toInt()), floatArrayOf(0f, .42f, .72f, 1f), Shader.TileMode.CLAMP)
        g.drawRect(0f, 0f, W, H, p)
        var seed = 4242L
        fun next(): Float { seed = seed * 16807 % 2147483647; return seed / 2147483647f }
        repeat(6) { next() }
        val solid = Paint(Paint.ANTI_ALIAS_FLAG)
        val ridges = listOf(
            Ridge(0.415f, 0.05f, listOf(), 0xff2b3139.toInt(), 0xff343b44.toInt()),
            Ridge(0.5f, 0.11f, listOf(floatArrayOf(0.64f, 0.46f, 0.275f), floatArrayOf(0.24f, 0.32f, 0.1f)), 0xff1c2025.toInt(), 0xff323841.toInt()),
            Ridge(0.6f, 0.08f, listOf(floatArrayOf(0.12f, 0.35f, 0.06f)), 0xff16191e.toInt(), 0xff242930.toInt()),
            Ridge(0.7f, 0.085f, listOf(), 0xff111317.toInt(), 0xff1b1e23.toInt()),
            Ridge(0.8f, 0.09f, listOf(), 0xff0c0d10.toInt(), 0xff131519.toInt()),
            Ridge(0.9f, 0.1f, listOf(), 0xff08080a.toInt(), 0xff0d0e10.toInt()),
        )
        for ((l, m) in ridges.withIndex()) {
            // Mittelpunkt-Verschiebung ergibt natürliche, unregelmäßige Grate
            val n = 1024
            val y = FloatArray(n + 1)
            y[0] = next() - .5f
            y[n] = next() - .5f
            var step = n
            var rough = 1f
            while (step > 1) {
                var i = step / 2
                while (i < n) { y[i] = (y[i - step / 2] + y[i + step / 2]) / 2 + (next() - .5f) * rough; i += step }
                step /= 2
                rough *= .52f
            }
            var high = 0f
            val path = Path().apply { moveTo(0f, H) }
            for (i in 0..n) {
                val u = m.peaks.maxOfOrNull { (x, w, h) -> h * max(0f, 1 - abs(i / n.toFloat() - x) / w).pow(1.12f) } ?: 0f
                val v = u + y[i] * m.amp * (1 - u * .6f)
                high = max(high, v)
                path.lineTo(W * i / n, (m.base - v) * H)
            }
            path.lineTo(W, H)
            path.close()
            p.shader = LinearGradient(0f, (m.base - high) * H, 0f, (m.base + .10f) * H, m.crest, m.haze, Shader.TileMode.CLAMP)
            g.drawPath(path, p)
            if (l > 0) front?.drawPath(path, solid)
        }
        val rnd = java.util.Random(77)
        // feines Korn gegen Farbstufen in den dunklen Verläufen
        val grain = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        grain.setPixels(IntArray(128 * 128) { if (rnd.nextBoolean()) Color.argb(rnd.nextInt(6), 255, 255, 255) else Color.argb(rnd.nextInt(8), 0, 0, 0) }, 0, 128, 0, 0, 128, 128)
        p.shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        g.drawRect(0f, 0f, W, H, p)
        p.shader = null
    }

    /** Dunkelt ein Bild ab, bis es im Mittel höchstens so hell wie [most] ist. */
    private fun dim(b: Bitmap, most: Float) {
        val s = Bitmap.createScaledBitmap(b, 16, 16, true)
        var v = 0f
        for (y in 0 until 16) for (x in 0 until 16) s.getPixel(x, y).let { v += .21f * Color.red(it) + .72f * Color.green(it) + .07f * Color.blue(it) }
        v /= 256 * 255
        if (v > most) Canvas(b).drawColor(Color.argb((255 * (1 - most / v)).toInt(), 0, 0, 0))
    }

    /** Übernimmt ein Foto, verkleinert es und dunkelt helle Bilder ab, damit weiße Symbole lesbar bleiben. */
    fun importPhoto(ctx: Context, uri: Uri, to: File, dim: Boolean): Boolean = runCatching {
        val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.isMutableRequired = true
            val k = min(1f, 2600f / max(info.size.width, info.size.height))
            d.setTargetSize(max(1, (info.size.width * k).toInt()), max(1, (info.size.height * k).toInt()))
        }
        if (dim) dim(src, .4f)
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
