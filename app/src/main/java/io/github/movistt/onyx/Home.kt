package io.github.movistt.onyx

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.Image
import android.os.Bundle
import android.util.SizeF
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlin.math.roundToInt

sealed interface Over {
    data class Menu(val item: Item?, val key: String?, val at: Rect, val folder: Item? = null) : Over
    data class Free(val at: Offset) : Over
    data class Folder(val id: Long, val from: Rect) : Over
    data class Widgets(val replace: Item? = null) : Over
    data class Symbols(val item: Item?, val key: String?) : Over
    data class Rename(val item: Item?, val key: String?) : Over
    data class Resize(val id: Long) : Over
    data object Search : Over
    /** Einen Würfel für eine App wählen. */
    data class Move(val key: String) : Over
    /** Apps für einen Würfel wählen. */
    data class Fill(val cube: String) : Over
    /** Einen Würfel benennen oder löschen. Ohne id entsteht ein neuer, mit key gleich mit dieser App. back = zurück zum Anordnen. */
    data class Cube(val id: String?, val key: String? = null, val back: Boolean = false) : Over
    data object Arrange : Over
    /** Die Glas-Uhr anpassen, dabei bleibt der Start scharf zu sehen. */
    data class Tune(val id: Long) : Over
    data object Options : Over
    data object AddApps : Over
    data object HiddenApps : Over
    data object CityPick : Over
    data object Access : Over
    data object Timer : Over
}

class Drag(val item: Item, val start: Offset, val rect: Rect)

class Ui(val store: Store, val act: MainActivity, val scope: CoroutineScope, val view: View) {
    var over by mutableStateOf<Over?>(null)
    var sel by mutableStateOf<Set<Long>?>(null)
    var drag by mutableStateOf<Drag?>(null)
    var dragAt by mutableStateOf(Offset.Zero)
    var toast by mutableStateOf<String?>(null)
    /** Die laufende Berührung war ein langes Drücken. */
    var held = false
    var geo by mutableStateOf<Geo?>(null)
    /** Die fertigen Glas-Uhren nach Nummer ihres Widgets, damit sich zwei beim Wischen ineinander verwandeln können. */
    val clocks = mutableStateMapOf<Long, ClockPic>()
    /** Zu zwei Glas-Uhren nebeneinander die Zwischenformen, von links nach rechts. */
    val steps = mutableStateMapOf<Pair<Long, Long>, Steps>()
    /** Verwandeln sich beim Wischen von Seite p nach rechts zwei Glas-Uhren ineinander? */
    fun joined(p: Int) = steps.keys.any { (a, b) -> clocks[a]?.lens != null && clocks[b]?.lens != null && store.items.any { it.id == a && it.page == p } }
    lateinit var pager: PagerState
    val fog = Animatable(0f)
    /** Wie weit das App-Menü hochgezogen ist: 0 = nicht zu sehen, 1 = offen. Folgt dem Finger. */
    var rise by mutableFloatStateOf(0f); private set
    private var settling: Job? = null
    private var target = false

    /** Zieht das Menü mit dem Finger. Ein laufendes Gleiten hört dabei sofort auf. */
    fun lift(p: Float) { settling?.cancel(); rise = p.coerceIn(0f, 1f) }
    /** Lässt das Menü auf- oder zugleiten. push ist der Schwung des Fingers in Menüwegen je Sekunde. */
    fun settle(open: Boolean, push: Float = 0f) {
        if (target == open && settling?.isActive == true) return
        settling?.cancel()
        target = open
        settling = scope.launch { animate(rise, if (open) 1f else 0f, push, spring(1f, 520f, .002f)) { v, _ -> rise = v.coerceIn(0f, 1f) } }
    }
    /** Wie nah der Start schon da ist, 0 = noch fern und unsichtbar. Verlässt man eine App, kommt er als Ganzes heran. */
    var near by mutableFloatStateOf(0f); private set
    val zoom get() = .92f + .08f * near
    private var coming: Job? = null
    /** Der Start ist verdeckt und wartet auf come(). */
    fun hide() {
        coming?.cancel(); near = 0f
        // Glitt das App-Menü gerade noch, liefe es sonst erst beim Zurückkommen zu Ende
        settling?.cancel(); target = over == Over.Search; rise = if (target) 1f else 0f
        scope.launch(start = CoroutineStart.UNDISPATCHED) { fog.snapTo(0f) }
    }
    fun come() { if (near < 1f && coming?.isActive != true && store.wall != null) coming = scope.launch { animate(near, 1f, 0f, tween(340, easing = CubicBezierEasing(.2f, 0f, 0f, 1f))) { v, _ -> near = v } } }
    val page get() = pager.currentPage.coerceIn(0, store.pages - 1)

    /** Leiste einer Seite ein- oder ausblenden, mit Hinweis, was dabei mit der untersten Reihe geschieht. */
    fun dock(p: Int, on: Boolean) {
        val away = store.showDock(p, on)
        if (!on) toast = "Unten ist jetzt Platz für eine Reihe mehr" else if (away != null) toast = "Was nicht passte, liegt auf Seite ${away + 1}"
    }

    /** Neue leere Seite neben der jetzigen, auf der man danach steht. */
    fun addPage(left: Boolean) {
        val p = page
        store.addPage(if (left) p else p + 1, p)
        // Links eingefügt rückt alles eins weiter. Erst unbemerkt mitrücken, dann hinüberwischen
        if (left) pager.requestScrollToPage(p + 1)
        go(if (left) p else p + 1)
        toast = "Länger drücken fügt hier etwas hinzu"
    }

    fun buzz(kind: Int = HapticFeedbackConstants.LONG_PRESS) { view.performHapticFeedback(kind) }
    fun go(p: Int) = scope.launch { delay(30); pager.animateScrollToPage(p.coerceIn(0, max(0, pager.pageCount - 1)), animationSpec = tween(420, easing = FastOutSlowInEasing)) }

    /** Der Start löst sich in Nebel auf, während die App erscheint. */
    fun launch(key: String, from: Rect? = null) {
        val a = store.app(key) ?: return
        store.count(a.key)
        if (a.pkg == act.packageName) { over = Over.Options; return }
        leave { act.openApp(a, from) }
    }
    fun leave(open: () -> Boolean) {
        over = null
        scope.launch { fog.animateTo(1f, tween(260)) }
        if (!open()) { toast = "Das lässt sich gerade nicht öffnen"; clearFog() }
        else scope.launch { delay(1800); if (act.isVisible) clearFog() }
    }
    fun clearFog() { scope.launch { fog.animateTo(0f, tween(320)) } }
}

/** So weit muss der Finger das App-Menü ziehen, bis es ganz offen ist. */
val RISE = 230.dp

@Composable
fun HomeScreen(ui: Ui) {
    val store = ui.store
    val density = LocalDensity.current
    ui.pager = rememberPagerState(store.lastPage.coerceIn(0, store.pages - 1)) { store.pages + if (ui.drag != null) 1 else 0 }
    val pager = ui.pager
    LaunchedEffect(store.wall != null) { ui.come() }
    LaunchedEffect(Unit) { snapshotFlow { pager.settledPage }.collect { store.keepPage(it) } }
    // Wird der Bildschirm neu aufgebaut, darf ein früherer Druck auf „Home“ nicht noch einmal zählen
    val before = remember { store.homeTick }
    LaunchedEffect(store.homeTick) {
        if (store.homeTick == before) return@LaunchedEffect
        if (ui.over != null || ui.sel != null) { ui.over = null; ui.sel = null } else if (pager.currentPage != 0) pager.animateScrollToPage(0)
    }
    LaunchedEffect(ui.toast) { if (ui.toast != null) { delay(2200); ui.toast = null } }
    BackHandler { if (ui.over != null) ui.over = null else if (ui.sel != null) ui.sel = null else if (pager.currentPage != 0) ui.go(0) }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF08090B))) {
        val W = constraints.maxWidth.toFloat()
        val H = constraints.maxHeight.toFloat()
        val top = WindowInsets.statusBars.getTop(density).toFloat()
        val bottom = WindowInsets.navigationBars.getBottom(density).toFloat()
        val geo = remember(W, H, top, bottom, store.showNames) { Geo(W, H, top, bottom, density.density, store.showNames) }
        SideEffect { ui.geo = geo }
        // Aus einer App im Querformat meldet Android kurz die falsche Größe. Nur was bleibt, zählt
        LaunchedEffect(W, H) { if (store.wall != null) delay(400); store.screen(W.toInt(), H.toInt()) }
        // Als Zustand weitergereicht und erst beim Zeichnen gelesen, sonst baut sich der Start in jedem Bild der Animation neu auf
        val blur = remember { Animatable(0f) }
        LaunchedEffect(Unit) { snapshotFlow { ui.over.let { it != null && it !is Over.Resize && it !is Over.Tune && it != Over.Search } }.collectLatest { blur.animateTo(if (it) 1f else 0f, tween(260)) } }
        // Hinter dem App-Menü liegt statt der teuren Unschärfe der schon fertig verschwommene Hintergrund, und der Start blendet aus
        val soft = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
        val lock by remember { derivedStateOf { ui.drag != null || ui.over.let { it != null && it != Over.Search } } }
        // Seiten, auf denen ein Motiv vor der Glas-Uhr steht
        val fronts by remember(geo) { derivedStateOf { if (!store.depth) emptyMap() else store.items.filter { it.page >= 0 && it.key == Own.TALL.name }.mapNotNull { i -> val r = geo.rect(i); val look = ClockLook.of(i.glyph)
            store.wallAt(i.page)?.takeIf { look.behind(it, r.topLeft, r.width, r.height) }?.let { i.page to Front(it, r.top + look.low(r.width, r.height), geo.dockY) } }.toMap() } }
        val px = { v: Float -> with(density) { v.toDp() } }

        val pos = { pager.currentPage + pager.currentPageOffsetFraction }
        val show = dockShow(ui, pos)
        // Die Symbole folgen der Leiste nacheinander, beim Zurückkommen in umgekehrter Reihenfolge
        fun sunk(lag: Float) = ((1 - show()) * 1.36f - lag).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        val depth = geo.H - geo.dockY + 24 * geo.dp

        // Beim Einstecken läuft Licht über den Start. Ging das Handy dabei gerade erst an oder lag eine App davor, sobald er wieder da ist
        val surge = remember { Animatable(0f) }
        val light = remember { if (android.os.Build.VERSION.SDK_INT >= 33) Surge() else null }
        LaunchedEffect(Unit) {
            var seen = store.plugs
            snapshotFlow { if (ui.near == 1f) store.plugs else null }.collectLatest { surge.snapTo(0f); if (it != null && it != seen) { seen = it; surge.animateTo(1f, tween(2200, easing = LinearEasing)) } }
        }

        // ---------- Startbildschirm
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { val b = max(blur.value * 20f, ui.fog.value * 14f) * geo.dp; renderEffect = if (b > 1f) BlurEffect(b, b, TileMode.Clamp) else null }
                .homeGestures(ui, geo)
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // Haben zwei Seiten verschiedene Hintergründe, blendet Wischen weich über
                val full = IntSize(size.width.toInt(), size.height.toInt())
                val at = pos().coerceAtLeast(0f)
                val a = store.wallAt(at.toInt())
                val b = store.wallAt(at.toInt() + 1)
                a?.let { drawImage(it.sharp, dstSize = full) }
                val far = at % 1
                val warp = store.warpAt(at.toInt())
                // Sehr ähnliche Bilder gehen ineinander über: Jeder Berg wandert an seinen neuen Platz
                if (warp != null && far > .001f && android.os.Build.VERSION.SDK_INT >= 33) warp.draw(drawContext.canvas.nativeCanvas, far)
                else if (b != null && b !== a && far > .001f) {
                    drawImage(b.sharp, dstSize = full, alpha = far)
                    // Wo ein Motiv vor der Uhr steht, bleibt es stehen, bis die Uhr fast weg ist. Sonst schiene sie durch
                    // Verwandelt sie sich dagegen in die Uhr nebenan, bleibt sie da und schneidet sich selbst aus
                    if (!ui.joined(at.toInt())) {
                        fronts[at.toInt()]?.draw(drawContext.canvas.nativeCanvas, hold(far))
                        fronts[at.toInt() + 1]?.draw(drawContext.canvas.nativeCanvas, hold(1 - far))
                    }
                }
                val up = ui.rise
                if (up > 0f) (if (far > .5f) b ?: a else a)?.let { w -> soft.alpha = (up * 255).roundToInt(); drawContext.canvas.nativeCanvas.drawBitmap(w.blur, null, android.graphics.Rect(0, 0, full.width, full.height), soft) }
            }
            // Erst geht der Start, dann kommt das Menü, damit nie beides übereinander steht
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = ui.near * (1 - ui.fog.value) * (1 - ui.rise / .4f).coerceAtLeast(0f); scaleX = ui.zoom; scaleY = ui.zoom
                renderEffect = if (light != null && surge.value > 0f && surge.value < 1f) light.at(surge.value, size.width, size.height, geo.dp).asComposeRenderEffect() else null
                if (ui.rise > 0f || ui.near < 1f) compositingStrategy = CompositingStrategy.Offscreen }) {
                val twins = remember(store.items, store.apps) { store.items.twins(store::same) }
                HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, userScrollEnabled = !lock) { p ->
                    // Wo die Seite wirklich liegt, in ganzen Bildpunkten. Nur so steht still, was beim Wischen stehen bleiben soll
                    var pageX by remember { mutableFloatStateOf(0f) }
                    Box(Modifier.fillMaxSize().onPlaced { pageX = it.positionInParent().x }.afterHold(ui)) {
                        store.items.filter { it.page == p }.forEach { i ->
                            key(i.id) {
                                val r = geo.rect(i)
                                // „Welle“: untere Reihen folgen beim Wischen später
                                val wave = { (p - pos()).coerceIn(-1f, 1f) * (i.r + 1) * W * .12f }
                                // Liegt nebenan dasselbe, wischt es nicht hinaus: Es bleibt stehen und nimmt unterwegs Platz und Größe des anderen an
                                val left = twins[i.id to -1]
                                val right = twins[i.id to 1]
                                val twin = { val far = pos() - p; if (far > .001f) right else if (far < -.001f) left else null }
                                val way = { abs(pos() - p).coerceAtMost(1f) }
                                val spot = { j: Item -> meet(geo, i, j, way()) }
                                val tall = i.kind == Kind.OWN && i.key == Own.TALL.name
                                val pair = { twin()?.takeIf { tall && it.key == i.key && ui.clocks[i.id]?.lens != null }?.let { j -> ui.clocks[j.id]?.takeIf { it.lens != null }?.let { pic ->
                                    val toRight = j.page > i.page
                                    val steps = ui.steps[if (toRight) i.id to j.id else j.id to i.id] ?: return@let null
                                    val to = meet(geo, j, i, 1 - way())
                                    val b = geo.rect(j)
                                    Mate(pic, to.topLeft, Offset(to.width / b.width, to.height / b.height), way(), steps, toRight)
                                } } }
                                if (tall && right?.key == i.key && android.os.Build.VERSION.SDK_INT >= 33) {
                                    val b = geo.rect(right)
                                    val time = store.now.de("HH:mm")
                                    val one = ClockLook.of(i.glyph).face(r.width, r.height).size
                                    val two = ClockLook.of(right.glyph).face(b.width, b.height).size
                                    LaunchedEffect(time, one, two, right.id) { ui.steps[i.id to right.id] = withContext(Dispatchers.Default) { bakeSteps(time, one, two) } }
                                    DisposableEffect(right.id) { onDispose { ui.steps.remove(i.id to right.id) } }
                                }
                                // Zwei Glas-Uhren zeigen unterwegs beide dieselbe Zwischenform, also genügt immer eine davon
                                val how = { j: Item -> if (tall && pair() != null) Morph.SWAP else store.morph(i, j) }
                                val glass = { j: Item -> i.kind == Kind.OWN && j.kind == Kind.OWN && how(j) == Morph.THROUGH && !Own.valueOf(i.key).bare && !Own.valueOf(j.key).bare }
                                ItemView(ui, geo, i, Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }.graphicsLayer {
                                    val j = twin()
                                    val gone = ui.drag?.item?.id == i.id
                                    if (j == null) { translationX = wave(); alpha = if (gone) 0f else 1f; return@graphicsLayer }
                                    val to = spot(j)
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    translationX = to.left - r.left.roundToInt() - pageX
                                    translationY = to.top - r.top.roundToInt()
                                    scaleX = to.width / r.width
                                    scaleY = to.height / r.height
                                    val first = j.page > i.page
                                    val far = if (first) way() else 1 - way()
                                    val kind = how(j)
                                    // Haben beide eine Glasfläche, bleibt sie stehen und nur ihr Inhalt wechselt
                                    val (a, b) = (if (glass(j)) Morph.SWAP else kind).at(far)
                                    alpha = if (gone) 0f else if (first) a else b
                                    // Sonst schnitte Android den Schatten am Rand ab
                                    if (i.kind == Kind.OWN && i.key != Own.TALL.name) compositingStrategy = CompositingStrategy.ModulateAlpha
                                }, ink = if (left == null && right == null) null else { { twin()?.takeIf { glass(it) }?.let { j -> if (j.page > i.page) how(j).at(way()).first else how(j).at(1 - way()).second } ?: 1f } }, grow = if (left == null && right == null) null else { { twin()?.let { val to = spot(it); Offset(to.width / r.width, to.height / r.height) } ?: ONE } }, next = {
                                    // Beim Wischen blendet der Hintergrund über, das Glas muss dasselbe zeigen
                                    val far = pos() - p
                                    store.wallAt(if (far < 0) p - 1 else p + 1)?.takeIf { abs(far) > .001f && it !== store.wallAt(p) }?.let { Next(it, abs(far).coerceAtMost(1f), store.warpAt(if (far < 0) p - 1 else p), far > 0) }
                                }, mate = if (tall && (left != null || right != null)) pair else null, title = if (!tall) null else { {
                                    // Auch das Datum darüber wächst nur mit, statt verzerrt zu werden
                                    twin()?.takeIf { pair() != null }?.let { j ->
                                        val b = geo.rect(j)
                                        val big = b.width * ClockLook.of(j.glyph).date() / (r.width * ClockLook.of(i.glyph).date())
                                        Offset(1 + (big - 1) * way(), r.top + (b.top - r.top) * way() - spot(j).top)
                                    }
                                } }, ready = if (tall) { { if (it != null) ui.clocks[i.id] = it else ui.clocks.remove(i.id) } } else null) { twin()?.let { spot(it).topLeft } ?: Offset(r.left + (p - pos()) * W + wave(), r.top) }
                            }
                        }
                    }
                }
                if (store.hint && store.wall != null && store.items.none { it.page >= 0 && (it.kind == Kind.APP || it.kind == Kind.FOLDER) }) Hint(ui, Modifier.offset { IntOffset(0, (geo.y(4) - 22 * geo.dp).roundToInt()) }.graphicsLayer { translationX = -pos() * W; alpha = (1 - pos()).coerceIn(0f, 1f) })

                // Dock: vier Icons auf einer Glasfläche
                DockGlass(ui, geo, pos) { sunk(.36f) }
                store.items.filter { it.page < 0 }.forEach { i ->
                    key(i.id) {
                        val r = geo.rect(i)
                        ItemView(ui, geo, i, Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }.graphicsLayer {
                            val low = sunk(i.c * .1f)
                            translationY = low * depth; alpha = if (ui.drag?.item?.id == i.id) 0f else 1 - low
                        }, at = null)
                    }
                }
            }
        }

        // ---------- darüber
        ui.sel?.let { SelectBar(ui, geo, it) }
        ui.drag?.let { d ->
            val r = d.rect
            Box(Modifier.offset { IntOffset((r.left + ui.dragAt.x - d.start.x).roundToInt(), (r.top + ui.dragAt.y - d.start.y).roundToInt()) }.graphicsLayer { scaleX = 1.1f; scaleY = 1.1f; alpha = .92f }) {
                if (d.item.kind == Kind.EXT) Box(Modifier.size(px(r.width), px(r.height)).clip(RoundedCornerShape(px(geo.s * .36f))).background(Panel), Alignment.Center) { Glyph("puzzle-piece", 40.dp) }
                else ItemView(ui, geo, d.item, Modifier, at = null)
            }
            EdgePaging(ui, geo)
        }
        val dim by remember { derivedStateOf { blur.value > .01f || ui.rise > .01f } }
        if (dim) Box(Modifier.fillMaxSize().graphicsLayer { alpha = max(blur.value, ui.rise) }.background(Color(0x6B000000)))
        AppMenu(ui)
        Above(ui, geo)
        ui.toast?.let { t ->
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = px(geo.H - geo.gapY + 8 * geo.dp)).background(Panel, CircleShape).padding(horizontal = 18.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }) { T(t, 14.dp, w = 500, system = true) }
        }
    }
}

/** Was gerade über dem Start liegt. Eigene Funktion, damit Öffnen und Schließen nicht den ganzen Start neu aufbauen. */
@Composable
private fun Above(ui: Ui, geo: Geo) { ui.over?.let { Overlay(ui, geo, it) }; if (ui.store.timer.ringing) Ringing(ui.store.timer) { Bell.tell(ui.act, it) } }

/**
 * Wo i gerade steht, wenn es zu t auf dem Weg zu seinem Gegenstück j ist. Bei zwei Glas-Uhren wandern die Ziffern aufeinander zu und
 * nicht ihre Felder, denn deren Ränder sind je nach Größe verschieden breit.
 */
private fun meet(g: Geo, i: Item, j: Item, t: Float): Rect {
    val a = g.rect(i)
    val b = g.rect(j)
    if (i.key != Own.TALL.name || j.key != i.key) return lerp(a, b, t)
    fun face(x: Item, r: Rect): Rect { val l = ClockLook.of(x.glyph); val side = r.width * (1 - l.size) / 2; return Rect(r.left + side, r.top + l.top(r.width), r.right - side, r.top + l.low(r.width, r.height)) }
    val from = face(i, a)
    val to = lerp(from, face(j, b), t)
    val x = to.width / from.width
    val y = to.height / from.height
    val left = to.left - (from.left - a.left) * x
    val top = to.top - (from.top - a.top) * y
    return Rect(left, top, left + a.width * x, top + a.height * y)
}

/** Welcher Übergang zu zwei Gegenstücken passt. */
private fun Store.morph(a: Item, b: Item): Morph {
    val tall = a.key == Own.TALL.name && b.key == a.key
    fun bareCopy(i: Item) = i.copy(id = 0, page = 0, r = 0, c = 0)
    return when {
        // Ein fremdes Widget ordnet sich in jeder Größe anders an, übereinander sähe man es doppelt
        a.kind == Kind.EXT -> if (a.w == b.w && a.h == b.h) Morph.COVER else Morph.THROUGH
        bareCopy(a) == bareCopy(b) && !(tall && wallAt(a.page) !== wallAt(b.page)) -> Morph.SWAP
        tall || a.kind == Kind.OWN && a.key == Own.PHOTO.name && b.key == a.key -> Morph.COVER
        else -> Morph.THROUGH
    }
}

@Composable
fun ItemView(ui: Ui, geo: Geo, i: Item, modifier: Modifier, next: (() -> Next?)? = null, ink: (() -> Float)? = null, grow: (() -> Offset)? = null, mate: (() -> Mate?)? = null, title: (() -> Offset?)? = null, ready: ((ClockPic?) -> Unit)? = null, at: (() -> Offset)?) {
    val store = ui.store
    val d = LocalDensity.current
    val r = geo.rect(i)
    val s = with(d) { geo.s.toDp() }
    val radius = s * .36f
    if (i.kind == Kind.APP || i.kind == Kind.FOLDER) {
        val app = if (i.kind == Kind.APP) store.app(i.key) else null
        if (i.kind == Kind.APP && app == null) return
        val label = if (app != null) store.nameOf(app) else i.name
        val picked = ui.sel?.contains(i.id)
        val turn = if (picked != null) rememberInfiniteTransition(label = "wackeln").animateFloat(-2f, 2f, infiniteRepeatable(tween(130, easing = FastOutSlowInEasing), RepeatMode.Reverse, StartOffset(((i.r * 4 + i.c) % 2) * 130)), label = "w") else null
        Box(modifier.width(s).semantics(mergeDescendants = true) {
            contentDescription = if (app == null) "Ordner $label" else label
            role = Role.Button
            onClick { ui.tap(i, geo); true }
            onLongClick { ui.over = Over.Menu(i, null, r); true }
            if (picked != null) selected = picked
        }) {
            IconTile(store, app, if (app != null) store.glyphOf(app) else i.glyph, s, Modifier.graphicsLayer { rotationZ = turn?.value ?: 0f })
            if (geo.names && i.page >= 0) T(label, 11.5.dp, Modifier.offset(x = 0.dp, y = s + 3.dp).wrapContentWidth(Alignment.CenterHorizontally, unbounded = true).width(with(d) { (geo.cw - 4 * geo.dp).toDp() }), w = 500, align = TextAlign.Center, shadow = true)
            if (picked != null) Box(Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).size(22.dp).background(if (picked) Color.White else Color(0xB3141517), CircleShape).border(1.5.dp, Color.White, CircleShape), Alignment.Center) { if (picked) Glyph("check-circle", 22.dp, color = Ink) }
        }
        return
    }
    val w = with(d) { r.width.toDp() }
    val h = with(d) { r.height.toDp() }
    if (i.kind == Kind.OWN) {
        val type = Own.valueOf(i.key)
        val look = remember(i.glyph) { ClockLook.of(i.glyph) }
        val b = 1 - store.clear
        Box(modifier.semantics { contentDescription = "Widget ${type.label}"; onClick { ui.tap(i, geo); true }; onLongClick { ui.over = Over.Menu(i, null, r); true } }
            .size(w, h).then(if (type == Own.TALL) Modifier.liquidClock(store.now.de("HH:mm"), store.wallAt(i.page), Offset(r.left, r.top), store.depth, at, look, next, grow, mate, ready) { ui.zoom } else if (type.bare) Modifier else Modifier.glass(roundPath(with(d) { radius.toPx() }), glassTop(b), glassLow(b), store.wallAt(i.page), with(d) { radius.toPx() }, next, grow, at))) {
            // Wird das Feld gerade gestreckt, bleibt der Inhalt unverzerrt in der Mitte. Uhr und Foto füllen es dagegen ganz
            Box(if (type == Own.TALL && grow != null && title != null) Modifier.graphicsLayer {
                val (big, top) = title() ?: return@graphicsLayer
                val g = grow()
                transformOrigin = TransformOrigin(.5f, 0f)
                scaleX = big / g.x; scaleY = big / g.y; translationY = top / g.y
            } else if (grow == null || type == Own.TALL || type == Own.PHOTO) Modifier else Modifier.graphicsLayer { val g = grow(); val u = min(g.x, g.y); scaleX = u / g.x; scaleY = u / g.y; alpha = ink?.invoke() ?: 1f }) { OwnWidget(store, type, w, h, radius, i.name, look, { ui.act.flipTimer() }) { ui.over = Over.Access } }
        }
    } else if (i.kind == Kind.SHORT) {
        val from = store.app(i.key)?.let { store.nameOf(it) }
        val img by produceState<ImageBitmap?>(null, i.id, i.name) { value = talkGlyph(i.name)?.let { glyphLogo(it) } ?: withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(store.shortFile(i).path)?.asImageBitmap() } ?: glyphLogo("arrow-right") }
        Box(modifier.semantics(mergeDescendants = true) { role = Role.Button; onClick { ui.tap(i, geo); true }; onLongClick { ui.over = Over.Menu(i, null, r); true } }.size(w, h), Alignment.CenterStart) { Loose(img, i.name, from, h) }
    } else {
        val info = remember(i.wid, store.apps) { store.widgets.getAppWidgetInfo(i.wid) }
        Box(modifier.size(w, h).clip(RoundedCornerShape(radius)).semantics { onLongClick { ui.over = Over.Menu(i, null, r); true } }) {
            if (info == null) Box(Modifier.fillMaxSize().background(Panel), Alignment.Center) { T("Widget nicht verfügbar", 13.dp, color = Soft, lines = 2, align = TextAlign.Center) }
            else AndroidView({ c -> store.host.createView(c, i.wid, info).apply { setPadding(0, 0, 0, 0) } }, Modifier.fillMaxSize(), update = { it.updateAppWidgetSize(Bundle(), listOf(SizeF(w.value, h.value))) })
        }
    }
}

/**
 * Wie weit die Leiste zu sehen ist, 1 = ganz und 0 = unter dem Bildschirmrand. Zwischen zwei Seiten folgt sie dem Finger.
 * Auf Seiten ohne Leiste bleibt sie auch beim Ziehen weg, dort gehört der Platz der untersten Reihe.
 */
@Composable
private fun dockShow(ui: Ui, pos: () -> Float): () -> Float {
    val each = List(ui.pager.pageCount) { p -> key(p) { animateFloatAsState(if (ui.store.dockOn(p)) 1f else 0f, tween(460, easing = FastOutSlowInEasing), label = "leiste") } }
    return {
        val at = pos().coerceIn(0f, each.lastIndex.toFloat())
        val a = each[at.toInt()].value
        val b = each.getOrNull(at.toInt() + 1)?.value ?: a
        a + (b - a) * (at % 1)
    }
}

/** Glasfläche hinter den vier Dock-Apps. Beim Wischen blendet sie mit dem Hintergrund über. sunk = 1 heißt ganz versunken. */
@Composable
private fun DockGlass(ui: Ui, geo: Geo, pos: () -> Float, sunk: () -> Float) {
    val d = LocalDensity.current
    val r = geo.dockH * .42f
    val left by remember { derivedStateOf { pos().coerceAtLeast(0f).toInt() } }
    val a = ui.store.wallAt(left)
    val b = ui.store.wallAt(left + 1)
    val spot = Offset(geo.dockX, geo.dockY)
    val depth = geo.H - geo.dockY + 24 * geo.dp
    // Der Hintergrund der Nachbarseite kommt im Glas genauso dazu wie auf dem Bildschirm
    val next = { val far = (pos() - left).coerceIn(0f, 1f); if (b == null || b === a || far < .001f) null else Next(b, far, ui.store.warpAt(left)) }
    Box(Modifier.offset { IntOffset(spot.x.roundToInt(), spot.y.roundToInt()) }.size(with(d) { (geo.W - 2 * geo.dockX).toDp() }, with(d) { geo.dockH.toDp() })
        .graphicsLayer { val s = sunk(); translationY = s * depth; alpha = 1 - s; compositingStrategy = CompositingStrategy.ModulateAlpha }.glass(roundPath(r), Color(0x52343840), Color(0x5C202329), a, r, next) { spot.copy(y = spot.y + sunk() * depth) })
    // Suche für die Sprachausgabe, alle anderen wischen nach oben
    Box(Modifier.offset { IntOffset(spot.x.roundToInt(), geo.gapY.roundToInt()) }.size(with(d) { (geo.W - 2 * geo.dockX).toDp() }, 1.dp).semantics { contentDescription = "Apps suchen"; role = Role.Button; onClick { ui.over = Over.Search; true } })
}

@Composable
private fun Hint(ui: Ui, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 28.dp).pointerInput(Unit) { detectTapGestures { } }.background(Color(0xFF18181C), RoundedCornerShape(26.dp)).border(1.dp, Hair, RoundedCornerShape(26.dp)).padding(20.dp)) {
        T("Willkommen bei Onyx", 18.dp, w = 600, system = true)
        for ((g, t) in listOf("plus-circle" to "Länger drücken: Apps und Widgets hinzufügen", "magnifying-glass" to "Nach oben wischen: alle Apps und Suche", "folder-simple" to "App auf App ziehen: Ordner"))
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(g, 20.dp); Spacer(Modifier.width(12.dp)); T(t, 14.dp, color = Color(0xFFDADCDF), lines = 2, system = true) }
        Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
            if (!ui.store.isDefault) Button("Als Standard festlegen", true) { ui.store.hintDone(); ui.act.askDefault() }
            Button("Alles klar", ui.store.isDefault) { ui.store.hintDone() }
        }
    }
}

@Composable
fun Button(text: String, main: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (main) Color(0xFF2A2B31) else Color(0x14FFFFFF)).then(if (main) Modifier.border(1.dp, Color(0x3DFFFFFF), CircleShape) else Modifier).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), Alignment.Center) {
        T(text, 14.dp, w = 600, color = if (main) Color.White else Soft, align = TextAlign.Center, system = true)
    }

@Composable
private fun SelectBar(ui: Ui, geo: Geo, sel: Set<Long>) {
    val store = ui.store
    val d = LocalDensity.current
    fun need(n: Int, f: () -> Unit) { if (sel.size < n) ui.toast = if (n > 1) "Wähle mindestens zwei Apps" else "Tipp zuerst Apps an" else f() }
    Row(Modifier.offset { IntOffset(geo.dockX.roundToInt(), (geo.dockY - (if (store.dockOn(ui.page)) 50 else 59) * geo.dp).roundToInt()) }.width(with(d) { (geo.W - 2 * geo.dockX).toDp() }).height(46.dp).background(Panel, CircleShape).padding(start = 14.dp, end = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        T("${sel.size} gewählt", 13.dp, w = 500)
        @Composable fun act(t: String, f: () -> Unit) = Box(Modifier.fillMaxHeight().clickable(onClick = f).padding(horizontal = 6.dp), Alignment.Center) { T(t, 13.dp, w = 600) }
        act("Ordner") { need(2) {
            val first = store.items.filter { it.id in sel }.let { l -> l.firstOrNull { it.page == ui.page } ?: l.first() }
            store.merge(sel, first); ui.sel = null; ui.toast = "Ordner erstellt"
        } }
        act("Seite →") { need(1) { val p = store.moveTo(sel, ui.page + 1); ui.sel = null; ui.go(p) } }
        act("Entfernen") { need(1) { store.remove(sel); ui.sel = null } }
        Box(Modifier.height(34.dp).clip(CircleShape).background(Color(0x33FFFFFF)).clickable { ui.sel = null }.padding(horizontal = 14.dp), Alignment.Center) { T("Fertig", 13.dp, w = 600) }
    }
}

/** Beim Ziehen am Rand kurz warten, dann zur nächsten Seite. */
@Composable
private fun EdgePaging(ui: Ui, geo: Geo) {
    val side by remember(geo) { derivedStateOf { if (ui.dragAt.x > geo.W - 24 * geo.dp) 1 else if (ui.dragAt.x < 24 * geo.dp) -1 else 0 } }
    LaunchedEffect(side) {
        while (side != 0) {
            delay(550)
            val t = ui.pager.currentPage + side
            if (t in 0 until ui.pager.pageCount) ui.pager.animateScrollToPage(t)
        }
    }
}

// ---------- Tippen, Halten, Ziehen, Wischen

fun Ui.hit(p: Offset, g: Geo): Item? = store.items.firstOrNull { i ->
    (if (i.page < 0) store.dockOn(pager.currentPage) else i.page == pager.currentPage) && g.rect(i).let { r -> if (i.w * i.h == 1) Rect(r.left - (g.cw - g.s) / 2, r.top - 8 * g.dp, r.right + (g.cw - g.s) / 2, r.bottom + g.lab + 8 * g.dp) else r }.contains(p)
}

fun Ui.tap(i: Item, g: Geo) {
    val s = sel
    if (s != null) { if (i.kind == Kind.APP || i.kind == Kind.FOLDER) sel = if (i.id in s) s - i.id else s + i.id; return }
    when (i.kind) {
        Kind.APP -> launch(i.key, g.rect(i))
        Kind.FOLDER -> over = Over.Folder(i.id, g.rect(i))
        Kind.EXT -> {}
        Kind.SHORT -> leave { act.openShort(i, g.rect(i).let { android.graphics.Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }) }
        Kind.OWN -> when (Own.valueOf(i.key)) {
            Own.TALL, Own.ROUND, Own.CLOCK, Own.WORDS -> leave { act.openClock() }
            Own.AGENDA -> if (store.agendaOk) leave { act.openCalendar() } else act.askCalendar()
            Own.CAL, Own.DAY, Own.WEEK, Own.STRIP, Own.DOTS -> leave { act.openCalendar() }
            Own.BAT -> leave { act.openBattery() }
            Own.WEATHER, Own.SKY -> over = Over.CityPick
            Own.PHOTO -> if (i.name.isEmpty()) act.pickPhoto(i.id)
            Own.TIMER -> over = Over.Timer
            Own.GEAR -> if (store.gear.allowed) leave { act.openBluetooth() } else act.askBluetooth()
            Own.MUSIC -> if (store.musicOk) store.playerIntent()?.let { n -> leave { act.open(n) } } else over = Over.Access
        }
    }
}

private fun Ui.drop(g: Geo) {
    val d = drag ?: return
    val p = pager.currentPage
    val i = d.item
    val at = dragAt
    val l = store.items
    buzz(HapticFeedbackConstants.CONFIRM)
    val target = hit(at, g)?.takeIf { it.id != i.id }
    drag = null
    if (i.w * i.h == 1 && target != null) {
        when {
            // Nur Apps und Ordner lassen sich zusammenlegen. Ein kleines Widget tauscht den Platz
            (i.kind == Kind.APP || i.kind == Kind.FOLDER) && (target.kind == Kind.APP || target.kind == Kind.FOLDER) && !(i.kind == Kind.FOLDER && target.kind == Kind.APP) -> { store.merge(listOf(target.id, i.id), target); toast = if (target.kind == Kind.FOLDER) "In „${target.name}“ gelegt" else "Ordner erstellt" }
            target.w * target.h == 1 -> store.update(l.map { if (it.id == i.id) it.copy(page = target.page, r = target.r, c = target.c) else if (it.id == target.id) it.copy(page = i.page, r = i.r, c = i.c) else it })
        }
        return
    }
    val c = ((d.rect.left + at.x - d.start.x - g.x(0)) / g.cw).roundToInt().coerceIn(0, COLS - i.w)
    if (i.w * i.h == 1 && at.y > g.dockY && store.dockOn(p)) { if (l.fits(-1, 0, c, 1, 1, i.id)) store.replace(i.copy(page = -1, r = 0, c = c)); return }
    // Was sieben Reihen hoch ist, passt nur auf eine Seite ohne Leiste
    if (i.h > store.bare.rows(p)) { toast = "Zu hoch für eine Seite mit Leiste"; return }
    val r = ((d.rect.top + at.y - d.start.y - g.y(0)) / g.ch).roundToInt().coerceIn(0, store.bare.rows(p) - i.h)
    if (store.fits(p, r, c, i.w, i.h, i.id)) { store.replace(i.copy(page = p, r = r, c = c)); go(p) }
}

/**
 * Verschluckt das Loslassen nach langem Drücken, damit kein Knopf in einem Widget auslöst. Sitzt innerhalb der Seiten:
 * Diese müssen das Loslassen selbst sehen, sonst springt der nächste langsame Wisch auf die alte Seite zurück.
 */
private fun Modifier.afterHold(ui: Ui) = pointerInput(ui) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (ui.held) e.changes.forEach { it.consume() } } } }

private enum class G { TAP, SWIPE, OTHER }

private fun Modifier.homeGestures(ui: Ui, g: Geo) = pointerInput(g) {
    ui.drag = null // Dreht sich der Bildschirm mitten im Ziehen, kommt das Loslassen nie an
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        ui.held = false
        if (ui.over != null) return@awaitEachGesture
        val hit = ui.hit(down.position, g)
        val slop = viewConfiguration.touchSlop
        val speed = VelocityTracker().apply { addPointerInputChange(down) }
        var start = 0f
        // Fremde Widgets dürfen selbst scrollen. Überall sonst entscheidet die Hauptrichtung, bevor der Seitenwechsel
        // die Bewegung sieht: Bis etwa 60 Grad schräg gilt sie als Hoch- oder Runterwischen.
        val foreign = hit?.kind == Kind.EXT
        val kind = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                if (!foreign) {
                    val e = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull G.OTHER
                    speed.addPointerInputChange(e)
                    val m = e.position - down.position
                    if (e.pressed && ui.sel == null && m.getDistance() > slop && steep(m.x, m.y)) { start = m.y; e.consume(); return@withTimeoutOrNull G.SWIPE }
                }
                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull G.OTHER
                if (c.isConsumed && hit?.kind != Kind.EXT) return@withTimeoutOrNull G.OTHER
                if (!c.pressed) return@withTimeoutOrNull G.TAP
                val d = c.position - down.position
                if (foreign) speed.addPointerInputChange(c)
                if (d.getDistance() > slop) start = d.y
                if (d.getDistance() > slop) return@withTimeoutOrNull if (abs(d.y) > abs(d.x)) G.SWIPE else G.OTHER
            }
            @Suppress("UNREACHABLE_CODE") G.OTHER
        }
        when (kind) {
            G.OTHER -> {}
            G.TAP -> if (hit != null) ui.tap(hit, g)
            G.SWIPE -> if (ui.sel == null) {
                // Das Menü hängt am Finger, sobald die Richtung klar ist. Beim Loslassen zählt der Schwung, sonst der Weg
                val way = RISE.toPx()
                val from = ui.rise
                var y = start
                var lost = true
                try {
                    while (true) {
                        val c = awaitPointerEvent(if (foreign) PointerEventPass.Main else PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        if (foreign && c.isConsumed) break
                        speed.addPointerInputChange(c)
                        if (!c.pressed) { lost = false; break }
                        y = c.position.y - down.position.y
                        c.consume()
                        if (y > 48 * g.dp && ui.rise == 0f) { ui.act.notifications(); break }
                        if (y < start || ui.rise > 0f) ui.lift(from + (start - y) / way)
                    }
                } finally {
                    val v = -speed.calculateVelocity().y
                    val open = !lost && y < -20 * g.dp && if (abs(v) > 300 * g.dp) v > 0 else ui.rise > .2f
                    if (open || ui.rise > 0f) ui.settle(open, v / way)
                    if (open) ui.over = Over.Search
                }
            }
            null -> {
                if (ui.sel != null || ui.pager.isScrollInProgress) return@awaitEachGesture
                ui.buzz()
                ui.held = true
                ui.over = if (hit != null) Over.Menu(hit, null, g.rect(hit)) else Over.Free(down.position)
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break // verbraucht erst afterHold()
                    if (hit != null && ui.drag == null && (c.position - down.position).getDistance() > 14 * g.dp) {
                        ui.over = null
                        ui.dragAt = c.position
                        ui.drag = Drag(hit, down.position, g.rect(hit))
                    }
                    if (ui.drag != null) ui.dragAt = c.position
                    c.consume()
                }
                if (ui.drag != null) ui.drop(g)
            }
        }
    }
}
