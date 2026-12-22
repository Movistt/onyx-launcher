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
val Ink = Color(0xFF0A0A0B)

/** Text in fester Größe (Widgets) oder mit der Schriftgröße des Systems (Menüs und Listen). */
@Composable
fun T(text: String, size: Dp, modifier: Modifier = Modifier, w: Int = 400, color: Color = Color.White, align: TextAlign = TextAlign.Start, lines: Int = 1, tight: Float = 0f, height: Float = 1.25f, system: Boolean = false, shadow: Boolean = false) {
    val fs = if (system) size.value.sp else with(LocalDensity.current) { size.toSp() }
    BasicText(text, modifier, TextStyle(color = color, fontSize = fs, fontWeight = FontWeight(w), fontFamily = Inter, textAlign = align, letterSpacing = tight.em, lineHeight = fs * height,
        shadow = if (shadow) Shadow(Color(0x99000000), Offset(0f, 2f), 6f) else null), overflow = TextOverflow.Ellipsis, maxLines = lines)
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
    val dockH = s + H * .026f
    val dockY = H - bottom - 6 * dp - dockH
    val dockX = W * .03f
    val pillY = dockY - 48 * dp
    val gridTop = top + 6 * dp
    val ch = (pillY - 10 * dp - gridTop) / ROWS
    val lab = if (names) 19 * dp else 0f
    fun x(c: Int) = side + c * cw + (cw - s) / 2
    fun y(r: Int) = gridTop + r * ch + (ch - s - lab) / 2
    fun rect(i: Item): Rect = if (i.page < 0) Rect(Offset(x(i.c), dockY + (dockH - s) / 2), androidx.compose.ui.geometry.Size(s, s))
        else Rect(x(i.c), y(i.r), x(i.c + i.w - 1) + s, y(i.r + i.h - 1) + s)
}

private val EDGE = Brush.verticalGradient(0f to Color(0x73FFFFFF), .22f to Color(0x24FFFFFF), 1f to Color(0x0FFFFFFF))

/**
 * Schwarzes Glas: unscharfer Ausschnitt des Hintergrunds, darüber ein dunkler Verlauf und eine feine Kante.
 * at liefert die Position auf dem Bildschirm. Sie wird erst beim Zeichnen gelesen, damit Wischen nichts neu aufbaut.
 */
fun Modifier.glass(path: (Float, Float) -> Path, top: Color, low: Color, wall: Wall? = null, at: (() -> Offset)? = null): Modifier = drawWithCache {
    val shape = path(size.width, size.height)
    val fill = Brush.linearGradient(0f to top, .66f to low, start = Offset(size.width * .25f, 0f), end = Offset(size.width * .75f, size.height))
    val paint = if (wall != null && at != null) android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG) else null
    val shader = if (paint != null) BitmapShader(wall!!.blur, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) else null
    val m = Matrix()
    onDrawBehind {
        if (paint != null && shader != null) {
            val o = at!!()
            m.setScale(wall!!.w / wall.blur.width.toFloat(), wall.h / wall.blur.height.toFloat())
            m.postTranslate(-o.x, -o.y)
            shader.setLocalMatrix(m)
            paint.shader = shader
            drawContext.canvas.nativeCanvas.drawPath(shape.asAndroidPath(), paint)
        }
        drawPath(shape, fill)
        drawPath(shape, EDGE, style = Stroke(1f * density))
    }
}

fun squirclePath(w: Float, h: Float): Path = squircle(min(w, h)).asComposePath()
fun roundPath(r: Float): (Float, Float) -> Path = { w, h -> Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, w, h, androidx.compose.ui.geometry.CornerRadius(min(r, min(w, h) / 2)))) } }

fun glassTop(black: Float) = Color(44, 46, 51, (black * 255 + 8).toInt().coerceIn(0, 255))
fun glassLow(black: Float) = Color(6, 6, 8, (black * 255).toInt().coerceIn(0, 255))
val Panel = Color(0xE6141517)

/** Icon einer App oder eines Ordners. glyph = null zeigt das Original-Logo der App in Schwarz-Weiß. */
@Composable
fun IconTile(store: Store, app: AppInfo?, glyph: String?, size: Dp, modifier: Modifier = Modifier, at: (() -> Offset)? = null) {
    if (glyph != null || app == null) {
        val b = 1 - store.clear
        Box(modifier.size(size).glass(::squirclePath, glassTop(b), glassLow(b), store.wall, at), Alignment.Center) { Glyph(glyph ?: "folder-open", size * .56f) }
    } else {
        val img by produceState(store.cachedIcon(app), app.key, store.iconTick) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.loadIcon(app) } }
        Box(modifier.size(size).glass(::squirclePath, glassTop(1 - store.clear), glassLow(1 - store.clear), store.wall, at)) { img?.let { Image(it, null, Modifier.fillMaxSize(), filterQuality = FilterQuality.High) } }
    }
}
