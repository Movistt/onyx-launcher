package io.github.movistt.onyx

import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap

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

/** Eine Glasfläche, die mit [paint] gezeichnet wird. move sagt ihr vorher, wo sie gerade auf dem Bildschirm liegt. */
@RequiresApi(33)
class Lens private constructor(private val shader: RuntimeShader) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = this@Lens.shader }
    fun move(o: Offset) { shader.setFloatUniform("at", o.x, o.y); paint.shader = shader }

    companion object {
        private fun rgba(c: Int) = floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, Color.alpha(c) / 255f)
        private fun make(wall: Wall, w: Float, h: Float, bezel: Float, bend: Float, frost: Float, rim: Float, top: Int, low: Int) = RuntimeShader(ROUND).apply {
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
            return Lens(make(wall, w, h, bezel, bezel * 1.9f, .82f, 1.6f * dp, top, low).apply { setFloatUniform("radius", r) })
        }
    }
}
