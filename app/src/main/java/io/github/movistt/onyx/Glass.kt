package io.github.movistt.onyx

import android.graphics.Bitmap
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

/** Was hinter dem Glas liegt. Beim Wischen kommt der Hintergrund der Nachbarseite mit dem Anteil part dazu. */
private const val BEHIND = """
uniform shader sharp;
uniform shader soft;
uniform float2 softScale;
uniform shader sharp2;
uniform shader soft2;
uniform float2 softScale2;
uniform float part;
uniform float haze;
float3 look(float2 p) {
    float3 c = mix(float3(sharp.eval(p).rgb), float3(soft.eval(p * softScale).rgb), haze);
    if (part > 0.0) c = mix(c, mix(float3(sharp2.eval(p).rgb), float3(soft2.eval(p * softScale2).rgb), haze), part);
    return c;
}
"""

private const val GLASS = BEHIND + """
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

/** Der Hintergrund einer Nachbarseite und wie weit er beim Wischen schon zu sehen ist. right: Sie liegt rechts. warp: Er geht in ihn über, statt zu überblenden. */
class Next(val wall: Wall, val part: Float, val warp: Warp? = null, val right: Boolean = true)

@RequiresApi(33)
private class Behind(private val shader: RuntimeShader, wall: Wall, haze: Float) {
    private var second = wall
    init { put(wall, ""); put(wall, "2"); shader.setFloatUniform("part", 0f); shader.setFloatUniform("haze", haze) }
    private fun put(w: Wall, n: String) {
        shader.setInputShader("sharp$n", BitmapShader(w.sharp.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        shader.setInputShader("soft$n", BitmapShader(w.blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        shader.setFloatUniform("softScale$n", w.blur.width / w.w.toFloat(), w.blur.height / w.h.toFloat())
    }
    fun set(next: Next?) {
        if (next != null && next.wall !== second) { second = next.wall; put(second, "2") }
        shader.setFloatUniform("part", next?.part ?: 0f)
    }
}

/** Eine Glasfläche samt Schatten. at sagt ihr beim Zeichnen, wo sie gerade auf dem Bildschirm liegt. */
@RequiresApi(33)
class Lens(wall: Wall, private val w: Float, private val h: Float, radius: Float, dp: Float, top: Int, low: Int) {
    private val out = 24 * dp
    private val shader = RuntimeShader(GLASS).apply {
        // Die weichen Ecken wirken etwas enger, deshalb ein wenig mehr Radius
        val r = (radius * 1.12f).coerceAtMost(minOf(w, h) / 2)
        setFloatUniform("at", 0f, 0f)
        setFloatUniform("size", w, h)
        setFloatUniform("radius", r)
        setFloatUniform("bezel", (14 * dp).coerceAtMost(r))
        setFloatUniform("dp", dp)
        setFloatUniform("top", rgba(top))
        setFloatUniform("low", rgba(low))
    }
    private val behind = Behind(shader, wall, .88f)
    private val paint = Paint()

    fun draw(c: Canvas, at: Offset, next: Next?, grow: Offset = ONE) {
        behind.set(next)
        shader.setFloatUniform("at", at.x, at.y)
        val x = w * grow.x
        val y = h * grow.y
        shader.setFloatUniform("size", x, y)
        paint.shader = shader
        c.save()
        c.scale(1 / grow.x, 1 / grow.y)
        c.drawRect(-out, -out, x + out, y + out, paint)
        c.restore()
    }
    private fun rgba(c: Int) = floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, Color.alpha(c) / 255f)
}

// Die Glas-Uhr in Bewegung. Form, Wölbung und Lichtkante sind schon gerechnet (siehe bakeClock), nur der Blick auf den
// Hintergrund entsteht in jedem Bild neu. Die Formeln für Brechung, Schleier und Licht sind dieselben wie dort.
private const val CLOCK = BEHIND + """
uniform shader bend;
uniform shader edge;
uniform float2 at;
uniform float2 off;
uniform float reach;
uniform float2 grow;
uniform float glass;
uniform float2 span;

half4 main(float2 p) {
    float2 q = p - off;
    float3 e = float3(edge.eval(q).rgb);
    float cover = e.b;
    if (cover <= 0.0) return half4(0.0, 0.0, 0.0, half(e.g));
    float3 b = float3(bend.eval(q / 3.0).rgb);
    float2 n = b.xy * 2.0 - 1.0;
    float2 s = n * -reach * b.z;
    float2 o = p * grow + at;
    float3 c = float3(look(o + s * 0.94).r, look(o + s).g, look(o + s * 1.06).b);
    float veil = 0.10 + 0.48 * glass - min(0.10, 0.20 * glass) * clamp((p.y - span.x) / (span.y - span.x), 0.0, 1.0);
    float add = e.r + b.z * b.z * 0.13 + dot(n, float2(-0.5, -0.866)) * 0.09;
    c = clamp(c * (1.0 - veil) + veil + add, 0.0, 1.0);
    return half4(half3(c * cover), half(cover + e.g * (1.0 - cover)));
}
"""

/** bend ist die Wölbung in einem Drittel der Auflösung, edge enthält Lichtkante, Schatten und Form. off ist ihr Versatz zum Widget. */
@RequiresApi(33)
class ClockLens(wall: Wall, bend: Bitmap, private val edge: Bitmap, private val off: Offset, reach: Float, glass: Float, top: Float, bottom: Float) {
    private val shader = RuntimeShader(CLOCK).apply {
        // Das sind Zahlen und keine Farben, deshalb ohne Farbumrechnung
        setInputBuffer("bend", BitmapShader(bend, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        setInputBuffer("edge", BitmapShader(edge, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        setFloatUniform("at", 0f, 0f)
        setFloatUniform("grow", 1f, 1f)
        setFloatUniform("off", off.x, off.y)
        setFloatUniform("reach", reach)
        setFloatUniform("glass", glass)
        setFloatUniform("span", top, bottom)
    }
    private val behind = Behind(shader, wall, (115 + 140 * glass) / 255)
    private val paint = Paint()

    fun draw(c: Canvas, at: Offset, next: Next?, grow: Offset = ONE) {
        behind.set(next)
        shader.setFloatUniform("at", at.x, at.y)
        shader.setFloatUniform("grow", grow.x, grow.y)
        paint.shader = shader
        c.drawRect(off.x, off.y, off.x + edge.width, off.y + edge.height, paint)
    }
}
