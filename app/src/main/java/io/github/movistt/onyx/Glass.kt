package io.github.movistt.onyx

import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap

// Glasflächen für Dock, Würfel, Listen und Widgets. Der Hintergrund liegt weich dahinter und wird nur am Rand gebrochen.
// Das Licht ist eine haarfeine Kante, die oben links am hellsten ist und zu den Seiten ausläuft, kein Rahmen.
// Form, Kantenglättung und Schatten entstehen in einem Durchgang auf der Grafikkarte, ab Android 13.

private const val GLASS = """
uniform shader sharp;
uniform shader soft;
uniform float2 softScale;
uniform float2 at;
uniform float2 size;
uniform float radius;
uniform float bezel;
uniform float dp;
uniform float4 top;
uniform float4 low;

// Abstand zum Rand (innen positiv) und Richtung nach außen. Die Ecken laufen weich in die Geraden über.
float3 field(float2 p) {
    float2 c = size * 0.5;
    float2 g = p - c;
    float2 q = abs(g) - c + radius;
    float2 f = float2(g.x < 0.0 ? -1.0 : 1.0, g.y < 0.0 ? -1.0 : 1.0);
    if (q.x > 0.0 && q.y > 0.0) {
        float l = pow(pow(q.x, 2.5) + pow(q.y, 2.5), 0.4);
        float2 n = float2(pow(q.x / l, 1.5), pow(q.y / l, 1.5));
        float k = length(n);
        return float3((radius - l) / k, n / k * f);
    }
    return q.x > q.y ? float3(radius - q.x, f.x, 0.0) : float3(radius - q.y, 0.0, f.y);
}
float3 look(float2 p) { return mix(float3(sharp.eval(p).rgb), float3(soft.eval(p * softScale).rgb), 0.88); }

half4 main(float2 p) {
    float3 f = field(p);
    float d = f.x;
    float2 n = f.yz;
    float cover = clamp(d + 0.5, 0.0, 1.0);
    float far = clamp(1.0 + field(p - float2(0.0, 4.0 * dp)).x / (18.0 * dp), 0.0, 1.0);
    float shade = 0.26 * far * far * (1.0 - cover);
    if (cover <= 0.0) return half4(0.0, 0.0, 0.0, half(shade));
    float t = clamp(d / bezel, 0.0, 1.0);
    float h = sqrt(max(0.0, 1.0 - (1.0 - t) * (1.0 - t)));
    float2 q = p + at;
    float2 s = -n * bezel * 1.5 * (1.0 - h);
    float3 c = look(q + s);
    c = max(mix(float3(dot(c, float3(0.21, 0.72, 0.07))), c, 1.2), 0.0);
    float4 v = mix(top, low, clamp(p.y / size.y, 0.0, 1.0));
    c = mix(c, v.rgb, v.a);
    float a = dot(n, float2(-0.5, -0.866));
    float up = max(a, 0.0);
    float down = max(-a, 0.0);
    float hair = 1.0 - smoothstep(0.25 * dp, 1.15 * dp, d);
    c += hair * (0.035 + 0.27 * up * up * up + 0.09 * down * down * down);
    c += (1.0 - t) * (1.0 - t) * (1.0 - t) * 0.045 * up;
    return half4(half3(clamp(c, 0.0, 1.0) * cover), half(cover + shade));
}
"""

/** Eine Glasfläche samt Schatten. at sagt ihr beim Zeichnen, wo sie gerade auf dem Bildschirm liegt. */
@RequiresApi(33)
class Lens(wall: Wall, private val w: Float, private val h: Float, radius: Float, dp: Float, top: Int, low: Int) {
    private val out = 24 * dp
    private val shader = RuntimeShader(GLASS).apply {
        // Die weichen Ecken wirken etwas enger, deshalb ein wenig mehr Radius
        val r = (radius * 1.12f).coerceAtMost(minOf(w, h) / 2)
        setInputShader("sharp", BitmapShader(wall.sharp.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        setInputShader("soft", BitmapShader(wall.blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        setFloatUniform("softScale", wall.blur.width / wall.w.toFloat(), wall.blur.height / wall.h.toFloat())
        setFloatUniform("at", 0f, 0f)
        setFloatUniform("size", w, h)
        setFloatUniform("radius", r)
        setFloatUniform("bezel", (14 * dp).coerceAtMost(r))
        setFloatUniform("dp", dp)
        setFloatUniform("top", rgba(top))
        setFloatUniform("low", rgba(low))
    }
    private val paint = Paint().apply { shader = this@Lens.shader }

    fun draw(c: Canvas, at: Offset) {
        shader.setFloatUniform("at", at.x, at.y)
        paint.shader = shader
        c.drawRect(-out, -out, w + out, h + out, paint)
    }
    private fun rgba(c: Int) = floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, Color.alpha(c) / 255f)
}
