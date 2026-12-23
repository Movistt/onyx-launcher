package io.github.movistt.onyx

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

// Liquid Glass: Die Form wirkt wie eine gewölbte Linse. Am Rand wird der Hintergrund gebrochen und leicht in Farben
// zerlegt, dazu kommen Lichtkanten von links oben. Läuft auf der Grafikkarte, ab Android 13.

private const val LENS = """
uniform shader sharp;
uniform shader soft;
uniform float2 softScale;
uniform float2 at;
uniform float2 size;
uniform float bezel;
uniform float bend;
uniform float frost;
uniform float rim;
uniform float4 top;
uniform float4 low;

float3 look(float2 p) { return mix(float3(sharp.eval(p).rgb), float3(soft.eval(p * softScale).rgb), frost); }

half4 lens(float2 p, float d, float2 n) {
    float t = clamp(d / bezel, 0.0, 1.0);
    float h = sqrt(max(0.0, 1.0 - (1.0 - t) * (1.0 - t)));
    float2 s = -n * bend * (1.0 - h);
    float2 q = p + at;
    float3 c = float3(look(q + s * 0.86).r, look(q + s).g, look(q + s * 1.14).b);
    float4 v = mix(top, low, clamp(p.y / size.y, 0.0, 1.0));
    c = mix(c, v.rgb, v.a);
    float a = dot(n, normalize(float2(-0.45, -0.9)));
    float edge = 1.0 - smoothstep(rim * 0.35, rim, d);
    c += edge * (0.10 + (a > 0.0 ? 0.62 : 0.30) * a * a);
    c += (1.0 - t) * (1.0 - t) * 0.16 * max(a, 0.0);
    c *= 1.0 - 0.16 * (1.0 - h) * max(-a, 0.0) * (1.0 - edge);
    return half4(half3(clamp(c, 0.0, 1.0)), 1.0);
}
"""

private const val ROUND = LENS + """
uniform float radius;
half4 main(float2 p) {
    float2 c = size * 0.5;
    float2 g = p - c;
    float2 q = abs(g) - c + radius;
    float d = radius - length(max(q, 0.0)) - min(max(q.x, q.y), 0.0);
    float2 n = q.x > 0.0 && q.y > 0.0 ? normalize(q) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    return lens(p, d, n * float2(g.x < 0.0 ? -1.0 : 1.0, g.y < 0.0 ? -1.0 : 1.0));
}
"""

private const val SHAPE = LENS + """
uniform shader field;
uniform float fieldScale;
uniform float deepest;
half4 main(float2 p) {
    float4 f = float4(field.eval(p * fieldScale));
    float2 n = f.gb * 2.0 - 1.0;
    float l = length(n);
    return lens(p, f.r * deepest, l > 0.02 ? n / l : float2(0.0));
}
"""

/** Eine Glasfläche, die mit [paint] gezeichnet wird. move sagt ihr vorher, wo sie gerade auf dem Bildschirm liegt. */
@RequiresApi(33)
class Lens private constructor(private val shader: RuntimeShader) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = this@Lens.shader }
    fun move(o: Offset) { shader.setFloatUniform("at", o.x, o.y); paint.shader = shader }

    companion object {
        private fun rgba(c: Int) = floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, Color.alpha(c) / 255f)
        private fun make(code: String, wall: Wall, w: Float, h: Float, bezel: Float, bend: Float, frost: Float, rim: Float, top: Int, low: Int) = RuntimeShader(code).apply {
            setInputShader("sharp", BitmapShader(wall.sharp.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
            setInputShader("soft", BitmapShader(wall.blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
            setFloatUniform("softScale", wall.blur.width / wall.w.toFloat(), wall.blur.height / wall.h.toFloat())
            setFloatUniform("at", 0f, 0f)
            setFloatUniform("size", w, h)
            setFloatUniform("bezel", bezel)
            setFloatUniform("bend", bend)
            setFloatUniform("frost", frost)
            setFloatUniform("rim", rim)
            setFloatUniform("top", rgba(top))
            setFloatUniform("low", rgba(low))
        }

        /** Abgerundete Fläche für Dock und Widgets. */
        fun round(wall: Wall, w: Float, h: Float, radius: Float, dp: Float, top: Int, low: Int): Lens {
            val r = radius.coerceAtMost(minOf(w, h) / 2)
            val bezel = (16 * dp).coerceAtMost(r)
            return Lens(make(ROUND, wall, w, h, bezel, bezel * 1.9f, .82f, 1.6f * dp, top, low).apply { setFloatUniform("radius", r) })
        }

        /** Beliebige Form, zum Beispiel Ziffern. Der Abstand zum Rand wird einmal ausgerechnet und als Bild übergeben. */
        fun shape(wall: Wall, path: Path, w: Float, h: Float, dp: Float, top: Int, low: Int): Lens {
            val k = .4f
            val fw = ceil(w * k).toInt() + 2
            val fh = ceil(h * k).toInt() + 2
            val b = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { scale(k, k); drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG)) }
            val px = IntArray(fw * fh).also { b.getPixels(it, 0, fw, 0, 0, fw, fh) }
            var d = distance(fw, fh) { px[it] ushr 24 < 128 }
            for (i in d.indices) d[i] = sqrt(d[i])
            // leicht glätten, sonst sieht man in den Lichtkanten die Pixel der kleinen Vorlage
            repeat(2) {
                val o = d.copyOf()
                for (y in 1 until fh - 1) for (x in 1 until fw - 1) { val i = y * fw + x; o[i] = (d[i] * 4 + (d[i - 1] + d[i + 1] + d[i - fw] + d[i + fw]) * 2 + d[i - fw - 1] + d[i - fw + 1] + d[i + fw - 1] + d[i + fw + 1]) / 16 }
                d = o
            }
            val most = max(1f, d.max())
            for (y in 0 until fh) for (x in 0 until fw) {
                val i = y * fw + x
                val gx = if (x in 1 until fw - 1) (d[i + 1] - d[i - 1]) / 2 else 0f
                val gy = if (y in 1 until fh - 1) (d[i + fw] - d[i - fw]) / 2 else 0f
                fun c(v: Float) = (v * 255 + .5f).toInt().coerceIn(0, 255)
                px[i] = Color.rgb(c(d[i] / most), c(.5f - gx / 2), c(.5f - gy / 2))
            }
            b.setPixels(px, 0, fw, 0, 0, fw, fh)
            val bezel = most / k
            return Lens(make(SHAPE, wall, w, h, bezel, bezel * 1.7f, .4f, 1.7f * dp, top, low).apply {
                setInputShader("field", BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
                setFloatUniform("fieldScale", k)
                setFloatUniform("deepest", bezel)
            })
        }
    }
}
