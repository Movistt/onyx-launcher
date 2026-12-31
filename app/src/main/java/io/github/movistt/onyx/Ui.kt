package io.github.movistt.onyx

import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.min

@OptIn(ExperimentalTextApi::class)
val Inter = FontFamily(listOf(200, 300, 400, 500, 600).map { Font(R.font.inter, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })

val Soft = Color(0xFFC3C7CC)
val Mute = Color(0xFF92969D)
val Ice = Color(0xFFE8EAED)
val Ink = Color(0xFF0A0A0B)

/** Text in fester Größe (Widgets) oder mit der Schriftgröße des Systems (Menüs und Listen). */
@Composable
fun T(text: String, size: Dp, modifier: Modifier = Modifier, w: Int = 400, color: Color = Color.White, align: TextAlign = TextAlign.Start, lines: Int = 1, tight: Float = 0f, height: Float = 1.25f, system: Boolean = false, shadow: Boolean = false) {
    val fs = if (system) size.value.sp else with(LocalDensity.current) { size.toSp() }
    BasicText(text, modifier, TextStyle(color = color, fontSize = fs, fontWeight = FontWeight(w), fontFamily = Inter, textAlign = align, letterSpacing = tight.em, lineHeight = fs * height,
        shadow = if (shadow) Shadow(Color(0xA6000000), Offset(0f, 2f), 9f) else null), overflow = TextOverflow.Ellipsis, maxLines = lines)
}

/**
 * Große Uhrzeit mit abgerundeten Ecken: Inter Medium, darüber eine feine Kontur mit runden Verbindungen.
 * Die Kontur macht die Ziffern breiter, sichtbar bleiben Semibold und etwa -0,02 em Abstand.
 * Beides liegt in einer Ebene mit 88 % Deckkraft, so scheint der Hintergrund gleichmäßig durch.
 */
@Composable
fun BigTime(time: String, size: Dp, modifier: Modifier = Modifier) = with(LocalDensity.current) {
    val fs = size.toSp()
    val style = TextStyle(color = Color.White, fontSize = fs, fontWeight = FontWeight(500), fontFamily = Inter, letterSpacing = .005.em, fontFeatureSettings = "tnum, case")
    Box(modifier.graphicsLayer { alpha = .88f; compositingStrategy = CompositingStrategy.Offscreen }) {
        BasicText(time, style = style.copy(shadow = Shadow(Color(0x2E000000), Offset(0f, 2.dp.toPx()), 14.dp.toPx())), maxLines = 1, softWrap = false)
        BasicText(time, style = style.copy(drawStyle = Stroke(size.toPx() * .03f, join = StrokeJoin.Round, cap = StrokeCap.Round)), maxLines = 1, softWrap = false)
    }
}

@Composable
fun Glyph(name: String, size: Dp, modifier: Modifier = Modifier, color: Color = Color.White) {
    val p = remember(name) { Glyphs.path(name) } ?: return
    Canvas(modifier.size(size)) { scale(this.size.width / 256f, pivot = Offset.Zero) { drawPath(p, color) } }
}

/** Maße des Startbildschirms in Pixeln. */
data class Geo(val W: Float, val H: Float, val top: Float, val bottom: Float, val dp: Float, val names: Boolean) {
    val s = min(W * .164f, H * .081f)
    val side = W * .046f
    val cw = (W - 2 * side) / 4
    val dockH = s + H * .0185f
    val dockX = W * .052f
    /** Abstand nach unten. Zeigt das Handy keine Navigationsleiste, bleibt so viel Luft wie seitlich neben der Leiste. */
    val foot = maxOf(bottom + 2 * dp, dockX)
    val dockY = H - foot - dockH
    /** Der freie Streifen zwischen der letzten Reihe und der Leiste. */
    val gapY = dockY - 24 * dp
    val gridTop = top + 6 * dp
    val ch = (gapY - 12 * dp - gridTop) / ROWS
    val lab = if (names) 19 * dp else 0f
    fun x(c: Int) = side + c * cw + (cw - s) / 2
    /** Oberkante einer Reihe. Die siebte liegt am Platz der Leiste und endet spätestens über der Navigation des Handys. */
    fun line(r: Int) = min(gridTop + r * ch, H - foot)
    fun y(r: Int) = line(r) + (line(r + 1) - line(r) - s - lab) / 2
    fun rect(i: Item): Rect = if (i.page < 0) Rect(Offset(x(i.c), dockY + (dockH - s) / 2), androidx.compose.ui.geometry.Size(s, s))
        else if ((i.kind == Kind.OWN || i.kind == Kind.SHORT) && i.h == 1) Rect(x(i.c), line(i.r) + 6 * dp, x(i.c + i.w - 1) + s, line(i.r + 1) - 6 * dp)
        else Rect(x(i.c), y(i.r), x(i.c + i.w - 1) + s, y(i.r + i.h - 1) + s)
}

/**
 * Glas: ab Android 13 als Linse (siehe Lens), wenn radius angegeben ist. Sonst ein unscharfer Ausschnitt des Hintergrunds, darüber ein dunkler Verlauf und eine Haarlinie mit 9 % Weiß.
 * grow ist die Streckung, mit der die Fläche gerade gezeichnet wird. Das Glas rechnet sie heraus, damit Ecken und Kanten dabei nicht verzerren.
 * at liefert die Position auf dem Bildschirm, next den Hintergrund der Nachbarseite. Beides wird erst beim Zeichnen gelesen, damit Wischen nichts neu aufbaut.
 */
@Composable
fun Modifier.glass(path: (Float, Float) -> Path, top: Color, low: Color, wall: Wall? = null, radius: Float = -1f, next: (() -> Next?)? = null, grow: (() -> Offset)? = null, at: (() -> Offset)? = null): Modifier {
    val spot by rememberUpdatedState(at)
    val other by rememberUpdatedState(next)
    val more by rememberUpdatedState(grow)
    // Gemerkt, damit ein Neuaufbau des Bildschirms nicht jedes Mal alle Glasflächen neu erstellt
    return then(remember(if (radius >= 0) null else path, top, low, wall, radius, at == null) { pane(path, top, low, wall, radius, { other?.invoke() }, { more?.invoke() ?: ONE }) { spot } })
}

/** Keine Streckung. */
val ONE = Offset(1f, 1f)

private fun pane(path: (Float, Float) -> Path, top: Color, low: Color, wall: Wall?, radius: Float, next: () -> Next?, grow: () -> Offset, spot: () -> (() -> Offset)?) = Modifier.drawWithCache {
    if (android.os.Build.VERSION.SDK_INT >= 33 && wall != null && spot() != null && radius >= 0) {
        val lens = Lens(wall, size.width, size.height, radius, density, top.toArgb(), low.toArgb())
        return@drawWithCache onDrawBehind { lens.draw(drawContext.canvas.nativeCanvas, spot()?.invoke() ?: Offset.Zero, next(), grow()) }
    }
    val shape = path(size.width, size.height)
    val fill = Brush.linearGradient(0f to top, .66f to low, start = Offset(size.width * .25f, 0f), end = Offset(size.width * .75f, size.height))
    val paint = if (wall != null && spot() != null) android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG) else null
    val shader = if (paint != null) BitmapShader(wall!!.blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) else null
    val m = Matrix()
    onDrawBehind {
        if (paint != null && shader != null) {
            val o = spot()?.invoke() ?: Offset.Zero
            m.setScale(wall!!.w / wall.blur.width.toFloat(), wall.h / wall.blur.height.toFloat())
            m.postTranslate(-o.x, -o.y)
            shader.setLocalMatrix(m)
            paint.shader = shader
            drawContext.canvas.nativeCanvas.drawPath(shape.asAndroidPath(), paint)
        }
        drawPath(shape, fill)
        drawPath(shape, Hair, style = Stroke(density))
    }
}

fun squirclePath(w: Float, h: Float): Path = squircle(min(w, h)).asComposePath()
fun roundPath(r: Float): (Float, Float) -> Path = { w, h -> Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, w, h, androidx.compose.ui.geometry.CornerRadius(min(r, min(w, h) / 2)))) } }

fun glassTop(black: Float) = Color(36, 37, 43, (black * 255).toInt().coerceIn(0, 255))
fun glassLow(black: Float) = Color(24, 24, 28, (black * 255).toInt().coerceIn(0, 255))
val Panel = Color(0xF018181C)
val Hair = Color(0x17FFFFFF)

/** Icon einer App oder eines Ordners, frei auf dem Hintergrund. glyph = null zeigt das Logo der App. */
@Composable
fun IconTile(store: Store, app: AppInfo?, glyph: String?, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size), Alignment.Center) {
        if (glyph != null || app == null) glyphLogo(glyph?.ifEmpty { null } ?: "folder-open")?.let { Image(it, null, Modifier.requiredSize(size * 1.12f), filterQuality = FilterQuality.High) }
        else {
            val img by produceState(store.cachedIcon(app), app.key, app.stamp, store.iconTick) {
                // Mitten in einem Update ist das Symbol manchmal noch nicht lesbar, dann etwas später noch einmal
                for (wait in listOf(0L, 2000L, 6000L, 20000L)) {
                    kotlinx.coroutines.delay(wait)
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.loadIcon(app) }
                    if (store.iconReady(app)) break
                }
            }
            img?.let { Image(it, null, Modifier.requiredSize(size * 1.12f), filterQuality = FilterQuality.High) }
        }
    }
}
