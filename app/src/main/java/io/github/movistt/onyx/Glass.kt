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
// Geht ein Hintergrund in den anderen über, sagen zwei kleine Karten, welche Stelle jedes Bildes gerade hier zu sehen ist.
// mode 1: Das ganze Bild wandert. mode 2: Nur das Objekt in den Schablonen wandert, dahinter bleibt alles stehen.
// mode 3: Ebenso, aber die Hintergründe sind verschieden. plate ist je Bild der weiche Hintergrund ohne das Objekt.
uniform shader mapA;
uniform shader mapB;
uniform shader maskA;
uniform shader maskB;
uniform shader plateA;
uniform shader plateB;
uniform float2 maskSize;
uniform float2 screen;
uniform float mode;
float3 first(float2 p) { return mix(float3(sharp.eval(p).rgb), float3(soft.eval(p * softScale).rgb), haze); }
float3 second(float2 p) { return mix(float3(sharp2.eval(p).rgb), float3(soft2.eval(p * softScale2).rgb), haze); }
float inside(float2 p) { float2 e = min(p, screen - p) / (0.02 * screen.x) + 1.0; return clamp(min(e.x, e.y), 0.0, 1.0); }
float3 look(float2 p) {
    if (part <= 0.0) return first(p);
    if (mode < 0.5) return mix(first(p), second(p), part);
    float2 g = p / screen * float2(${Flow.COLS}.0, ${Flow.ROWS}.0) + 0.5;
    float2 a = p + (float2(mapA.eval(g).rg) - 0.5) * 4.0 * screen;
    float2 b = p + (float2(mapB.eval(g).rg) - 0.5) * 4.0 * screen;
    if (mode < 1.5) {
        // Was vom Rand her neu ins Bild kommt, gibt es nur in einem der beiden Bilder
        float wa = inside(a) * (1.0 - part) + 0.001 * (1.0 - part);
        float wb = inside(b) * part + 0.001 * part;
        return (first(a) * wa + second(b) * wb) / (wa + wb);
    }
    float2 k = maskSize / screen;
    float3 a0 = first(p);
    float3 b0 = second(p);
    float3 ma = float3(maskA.eval(p * k).rgb);
    float hb = float(maskB.eval(p * k).g);
    // Dahinter zwei Schichten. Der weiche Schein wandert mit, wo er zum Objekt gehört
    float3 la = float3(plateA.eval(p * k).rgb);
    float3 lb = float3(plateB.eval(p * k).rgb);
    float3 back = mix(la, lb, part);
    if (ma.b > 0.004) back = mix(back, mix(float3(plateA.eval(a * k).rgb), float3(plateB.eval(b * k).rgb), part), ma.b);
    // Feines wie Sterne steht still. Wo das Objekt es in einem Bild verdeckt, kommt es ganz aus dem anderen
    float wa = (1.0 - ma.g) * (1.0 - part);
    float wb = (1.0 - hb) * part;
    // Hinter Glas ist davon kaum etwas zu sehen. Das weiche Bild darf hier nicht dienen, in ihm hängt noch der Schein des Objekts
    float3 fine = ((float3(sharp.eval(p).rgb) - la) * wa + (float3(sharp2.eval(p).rgb) - lb) * wb) * (1.0 - haze);
    if (mode < 2.5) fine *= clamp(2.0 - ma.g - hb, 0.0, 1.0) / max(wa + wb, 0.02);
    back = clamp(back + fine, 0.0, 1.0);
    float fa = float(maskA.eval(a * k).r) * (1.0 - part);
    float fb = float(maskB.eval(b * k).r) * part;
    float f = fa + fb;
    // Am Bildrand kommt das Objekt aus dem Bild, das dort noch etwas zeigt
    float ga = fa * (inside(a) + 0.001);
    float gb = fb * (inside(b) + 0.001);
    float3 c = f > 0.001 ? mix(back, (first(a) * ga + second(b) * gb) / (ga + gb), f) : back;
    // Ganz am Anfang und am Ende steht genau das jeweilige Bild da
    float e = smoothstep(0.0, 0.05, part) * smoothstep(0.0, 0.05, 1.0 - part);
    return mix(part < 0.5 ? a0 : b0, c, e);
}
"""

/** Nur der Hintergrund, während er in den nächsten übergeht. */
const val SCENE = BEHIND + """
half4 main(float2 p) { return half4(half3(look(p)), 1.0); }
"""

/** Was das Motiv in diesem Augenblick von der Uhr verdeckt. */
const val CUT = """
uniform shader mapA;
uniform shader mapB;
uniform shader frontA;
uniform shader frontB;
uniform float2 sizeA;
uniform float2 sizeB;
uniform float2 screen;
uniform float moving;
uniform float part;
half4 main(float2 p) {
    float2 a = p;
    float2 b = p;
    if (moving > 0.0) {
        float2 g = p / screen * float2(${Flow.COLS}.0, ${Flow.ROWS}.0) + 0.5;
        a += (float2(mapA.eval(g).rg) - 0.5) * 4.0 * screen;
        b += (float2(mapB.eval(g).rg) - 0.5) * 4.0 * screen;
    }
    float f = mix(float(frontA.eval(a / screen * sizeA).a), float(frontB.eval(b / screen * sizeB).a), part);
    return half4(0.0, 0.0, 0.0, half(clamp((f - 0.5) * 1.6 + 0.5, 0.0, 1.0)));
}
"""

fun smooth(b: Bitmap) = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { if (android.os.Build.VERSION.SDK_INT >= 33) filterMode = BitmapShader.FILTER_MODE_LINEAR }
/** Leeres Bild für alles, was gerade nicht gebraucht wird. */
val NOTHING: Bitmap by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }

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

/** Versorgt einen Shader mit dem Hintergrund und dem, was beim Wischen von nebenan dazukommt. */
@RequiresApi(33)
class Behind(val shader: RuntimeShader, wall: Wall, haze: Float) {
    private var second = wall
    private var maps: Pair<Bitmap, Bitmap>? = null
    private var masks: Pair<Bitmap, Bitmap>? = null
    init {
        put(wall, ""); put(wall, "2")
        for (n in listOf("mapA", "mapB", "maskA", "maskB")) shader.setInputBuffer(n, smooth(NOTHING))
        for (n in listOf("plateA", "plateB")) shader.setInputShader(n, smooth(NOTHING))
        shader.setFloatUniform("maskSize", 1f, 1f)
        shader.setFloatUniform("screen", wall.w.toFloat(), wall.h.toFloat())
        shader.setFloatUniform("mode", 0f)
        shader.setFloatUniform("part", 0f)
        shader.setFloatUniform("haze", haze)
    }
    private fun put(w: Wall, n: String) {
        shader.setInputShader("sharp$n", smooth(w.sharp.asAndroidBitmap()))
        shader.setInputShader("soft$n", smooth(w.blur))
        shader.setFloatUniform("softScale$n", w.blur.width / w.w.toFloat(), w.blur.height / w.h.toFloat())
    }
    private fun both(n: String, m: Pair<Bitmap, Bitmap>, right: Boolean) { shader.setInputBuffer("${n}A", smooth(if (right) m.first else m.second)); shader.setInputBuffer("${n}B", smooth(if (right) m.second else m.first)) }
    fun set(next: Next?) {
        if (next != null && next.wall !== second) { second = next.wall; put(second, "2") }
        shader.setFloatUniform("part", next?.part ?: 0f)
        // Karten und Schablonen gelten von links nach rechts, im Shader kommt das eigene Bild zuerst
        val w = next?.warp
        if (w != null) {
            w.maps(if (next.right) next.part else 1 - next.part).let { if (it !== maps) { maps = it; both("map", it, next.right) } }
            w.flow.plates?.let { if (w.flow.stencils !== masks) { shader.setInputShader("plateA", smooth(if (next.right) it.first else it.second)); shader.setInputShader("plateB", smooth(if (next.right) it.second else it.first)) } }
            w.flow.stencils?.let { if (it !== masks) { masks = it; both("mask", it, next.right); shader.setFloatUniform("maskSize", it.first.width.toFloat(), it.first.height.toFloat()) } }
        }
        shader.setFloatUniform("mode", if (w == null) 0f else if (w.flow.layer == null) 1f else if (w.flow.mixed) 3f else 2f)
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
    float3 c = look(o + s);
    // Die Farben laufen am Rand minimal auseinander. Während eines Übergangs sieht das niemand
    if (mode < 0.5) c = float3(look(o + s * 0.94).r, c.g, look(o + s * 1.06).b);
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
