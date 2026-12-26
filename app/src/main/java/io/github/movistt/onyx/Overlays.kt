package io.github.movistt.onyx

import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.onFocusChanged
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import android.view.HapticFeedbackConstants
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation

@Composable
fun Overlay(ui: Ui, geo: Geo, o: Over) = key(o) {
    when (o) {
        is Over.Menu -> Menu(ui, geo, o)
        is Over.Free -> FreeMenu(ui, geo, o)
        is Over.Folder -> FolderView(ui, geo, o)
        is Over.Widgets -> WidgetSheet(ui)
        is Over.Symbols -> SymbolSheet(ui, o)
        is Over.Rename -> RenameSheet(ui, o)
        is Over.Move -> MoveSheet(ui, o)
        is Over.Fill -> FillSheet(ui, o)
        is Over.Resize -> ResizeFrame(ui, geo, o)
        is Over.Tune -> TunePanel(ui, geo, o)
        is Over.Cube -> CubeSheet(ui, o)
        Over.Arrange -> ArrangeSheet(ui)
        Over.Search -> {} // siehe AppMenu
        Over.Options -> Options(ui)
        Over.AddApps -> AddApps(ui)
        Over.HiddenApps -> HiddenApps(ui)
        Over.CityPick -> CityPick(ui)
        Over.Access -> Access(ui)
        Over.Timer -> TimerSheet(ui)
    }
}

// ---------- Bausteine

@Composable
private fun Scrim(ui: Ui) = Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClickLabel = "Schließen") { ui.over = null })

@Composable
private fun appear(ms: Int = 260): State<Float> {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(ms, easing = FastOutSlowInEasing)) }
    return a.asState()
}

/** Der Finger auf dem App-Menü, gemessen am Bildschirm. Das Menü wandert mit, seine eigene Liste sähe deshalb nur den halben Weg. */
private class Finger {
    var y = 0f; set(v) { before = field; field = v }
    private var before = 0f
    val speed = VelocityTracker()
    private var from = Float.NaN
    private var rise = 1f
    /** Hält das Menü am Finger, ab da, wo der Zug begonnen hat. */
    fun pull(ui: Ui, way: Float) {
        if (from.isNaN()) { from = before; rise = ui.rise }
        ui.lift(rise - (y - from) / way)
        if (ui.rise >= 1f && y <= from) from = Float.NaN
    }
    fun end() { from = Float.NaN }
}
private fun Modifier.follow(f: Finger) = pointerInput(f) { awaitPointerEventScope { while (true) { val c = awaitPointerEvent(PointerEventPass.Initial).changes.first(); f.speed.addPointerInputChange(c); f.y = c.position.y } } }

/**
 * Runterwischen schließt: Steht die Liste ganz oben, folgt das Menü dem Finger und geht nach genug Weg oder Schwung zu.
 * Sonst scrollt die Liste ganz normal. Funktioniert auch neben der Liste, zum Beispiel am Suchfeld.
 */
@Composable
private fun Modifier.pullToClose(ui: Ui, f: Finger): Modifier {
    val dp = LocalDensity.current.density
    val way = RISE.value * dp
    fun end() {
        f.end()
        if (ui.rise >= 1f) return
        val speed = f.speed.calculateVelocity().y
        val open = if (kotlin.math.abs(speed) > 500 * dp) speed < 0 || ui.rise > .95f else ui.rise > .65f
        ui.settle(open, -speed / way)
        if (!open) ui.over = null
    }
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (ui.rise >= 1f || available.y >= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                f.pull(ui, way)
                return Offset(0f, available.y)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                f.pull(ui, way)
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (ui.rise >= 1f) return Velocity.Zero
                end()
                return available
            }
        }
    }
    return nestedScroll(nested).draggable(rememberDraggableState { f.pull(ui, way) }, Orientation.Vertical, onDragStopped = { end() })
}

/** Fläche von unten mit Titel und Schließen-Knopf. */
@Composable
private fun Sheet(ui: Ui, title: String, full: Boolean = false, close: () -> Unit = { ui.over = null }, content: @Composable ColumnScope.() -> Unit) {
    Scrim(ui)
    val a by appear()
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 24.dp).imePadding(), Alignment.BottomCenter) {
        Column(Modifier.graphicsLayer { translationY = (1 - a) * 120.dp.toPx(); alpha = a }.fillMaxWidth().then(if (full) Modifier.fillMaxHeight() else Modifier)
            .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Color(0xFA131316)).pointerInput(Unit) { detectTapGestures { } }.navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                T(title, 21.dp, Modifier.weight(1f).semantics { heading() }, w = 600, system = true)
                Box(Modifier.size(48.dp).clip(CircleShape).clickable { close() }.semantics { contentDescription = "Schließen" }, Alignment.Center) {
                    Box(Modifier.size(30.dp).background(Color(0x24FFFFFF), CircleShape), Alignment.Center) { Glyph("x", 16.dp) }
                }
            }
            content()
        }
    }
}

@Composable
private fun Field(value: String, hint: String, modifier: Modifier = Modifier, glyph: String? = "magnifying-glass", focus: Boolean = true, action: ImeAction = ImeAction.Search, look: Modifier = Modifier.background(Color(0xD91C1C21), CircleShape).border(1.dp, Hair, CircleShape), onTap: () -> Unit = {}, onGo: () -> Unit = {}, f: FocusRequester = remember { FocusRequester() }, onChange: (String) -> Unit) {
    val touch = remember { MutableInteractionSource() }
    LaunchedEffect(Unit) { touch.interactions.collect { if (it is PressInteraction.Release) onTap() } }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (focus) { delay(20); f.requestFocus(); keyboard?.show() } }
    Row(modifier.fillMaxWidth().heightIn(min = 50.dp).then(look).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (glyph != null) { Glyph(glyph, 20.dp); Spacer(Modifier.width(10.dp)) }
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) T(hint, 16.dp, color = Soft, system = true)
            BasicTextField(value, onChange, Modifier.fillMaxWidth().focusRequester(f).semantics { contentDescription = hint }, singleLine = true, interactionSource = touch, cursorBrush = SolidColor(Color.White),
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp, fontFamily = Inter, fontWeight = FontWeight(400)), keyboardOptions = KeyboardOptions(imeAction = action), keyboardActions = KeyboardActions { onGo() })
        }
        if (value.isNotEmpty()) Box(Modifier.size(44.dp).clip(CircleShape).clickable { onChange("") }.semantics { contentDescription = "Leeren" }, Alignment.Center) { Glyph("x", 16.dp, color = Soft) }
    }
}

@Composable
private fun Line(glyph: String, text: String, sub: String? = null, end: (@Composable () -> Unit)? = null, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(glyph, 24.dp, color = Soft)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) { T(text, 16.dp, lines = 2, system = true); if (sub != null) T(sub, 13.dp, Modifier.padding(top = 2.dp), color = Mute, lines = 3, system = true) }
        end?.invoke()
    }

@Composable
private fun Head(text: String) = T(text, 13.dp, Modifier.padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 12.dp).semantics { heading() }, w = 600, color = Mute, system = true)

@OptIn(ExperimentalFoundationApi::class)
/** Merkt sich, wo etwas liegt, und misst erst auf Nachfrage. So stimmt es auch, wenn sich das Menü noch bewegt. */
private class Spot { var on: LayoutCoordinates? = null; operator fun invoke() = on?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero }

@Composable
private fun AppRow(ui: Ui, a: AppInfo, checked: Boolean? = null, onLong: ((Rect) -> Unit)? = null, onClick: (Rect) -> Unit) {
    val at = remember { Spot() }
    Row(Modifier.fillMaxWidth().heightIn(min = 70.dp).combinedClickable(onLongClick = onLong?.let { { it(at()) } }) { onClick(at()) }.padding(horizontal = 22.dp, vertical = 6.dp).semantics { if (checked != null) { role = Role.Checkbox; toggleableState = if (checked) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off } }, verticalAlignment = Alignment.CenterVertically) {
        IconTile(ui.store, a, ui.store.glyphOf(a), 50.dp, Modifier.onPlaced { at.on = it })
        Spacer(Modifier.width(16.dp))
        T(ui.store.nameOf(a), 16.dp, Modifier.weight(1f), w = 500, system = true)
        if (checked != null) Box(Modifier.size(26.dp).background(if (checked) Ice else Color.Transparent, CircleShape).border(1.5.dp, if (checked) Ice else Color(0x59FFFFFF), CircleShape), Alignment.Center) { if (checked) Glyph("check", 16.dp, color = Ink) }
    }
}

// ---------- Menüs

/** Für Nebensachen im Menü: zurückhaltend, aber mit gut 3:1 noch erkennbar. */
private val Faint = Color(0xFF6F737A)

private class Act(val glyph: String, val text: String, val icon: ImageBitmap? = null, val pin: (() -> Unit)? = null, val run: () -> Unit)

@Composable
private fun Popup(ui: Ui, geo: Geo, at: Rect, title: String?, acts: List<Act>, pages: Boolean = false) {
    val d = LocalDensity.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    val a by appear(200)
    val gap = 12 * geo.dp
    val below = at.bottom + gap + size.height < geo.H - geo.bottom - gap
    val y = (if (below) at.bottom + gap else at.top - gap - size.height).coerceIn(geo.top + gap, maxOf(geo.top + gap, geo.H - geo.bottom - gap - size.height))
    val x = (at.center.x - size.width / 2).coerceIn(gap, maxOf(gap, geo.W - gap - size.width))
    Column(Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.onSizeChanged { size = it }.graphicsLayer { val s = .92f + .08f * a; scaleX = s; scaleY = s; alpha = if (size == IntSize.Zero) 0f else a }
        .width(256.dp).heightIn(max = with(d) { (geo.H - geo.top - geo.bottom - 2 * gap).toDp() }).clip(RoundedCornerShape(24.dp)).background(Panel).border(1.dp, Hair, RoundedCornerShape(24.dp)).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
        if (title != null) T(title, 13.dp, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), w = 600, color = Soft, system = true)
        for (i in acts) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = i.run).padding(start = 18.dp, end = if (i.pin != null) 4.dp else 18.dp, top = if (i.pin != null) 0.dp else 6.dp, bottom = if (i.pin != null) 0.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // Funktionen der App: links ihr Symbol, rechts ein Plus, das sie als Widget auf den Start legt
            if (i.pin != null) {
                Box(Modifier.size(26.dp), Alignment.Center) { if (i.icon != null) Image(i.icon, null, Modifier.requiredSize(42.dp)) else Glyph(i.glyph, 20.dp, color = Soft) }
                Spacer(Modifier.width(12.dp))
            }
            T(i.text, 15.dp, Modifier.weight(1f), lines = 2, system = true)
            if (i.pin != null) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = i.pin).semantics { contentDescription = "${i.text} als Widget hinzufügen" }, Alignment.Center) { Glyph("plus-circle", 16.dp, color = Faint) }
            else { Spacer(Modifier.width(12.dp)); val plus = i.glyph == "plus-circle"; if (i.icon != null) Image(i.icon, null, Modifier.size(22.dp)) else Box(Modifier.size(22.dp), Alignment.Center) { Glyph(i.glyph, if (plus) 16.dp else 22.dp, color = if (plus) Faint else Color.White) } }
        }
        // Neue Seite links oder rechts von dieser
        if (pages) Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            T("Neue Seite", 15.dp, Modifier.weight(1f), system = true)
            for (left in listOf(true, false)) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { ui.over = null; ui.addPage(left) }.semantics { contentDescription = if (left) "Neue Seite links" else "Neue Seite rechts" }, Alignment.Center) { Glyph("arrow-right", 22.dp, if (left) Modifier.graphicsLayer { rotationZ = 180f } else Modifier) }
        }
    }
}

@Composable
private fun Menu(ui: Ui, geo: Geo, o: Over.Menu) {
    val store = ui.store
    val i = o.item
    Scrim(ui)
    if (i != null && i.kind != Kind.EXT) ItemView(ui, geo, i, Modifier.offset { IntOffset(o.at.left.roundToInt(), o.at.top.roundToInt()) }.graphicsLayer { scaleX = 1.04f; scaleY = 1.04f }.clearAndSetSemantics { }) { o.at.topLeft }
    val key = o.key ?: i?.takeIf { it.kind == Kind.APP }?.key
    val app = key?.let { store.app(it) }
    val shorts by produceState(emptyList<Act>(), key) {
        if (app != null) value = withContext(Dispatchers.IO) {
            ui.act.shortcuts(app).map { s ->
                val ic = runCatching { store.launcher.getShortcutIconDrawable(s, 480)?.let { shortcutLogo(it) } }.getOrNull()
                val text = (s.shortLabel ?: s.longLabel ?: "Kurzbefehl").toString()
                Act("arrow-right", text, talkGlyph(text)?.let { glyphLogo(it) } ?: ic?.asImageBitmap(), pin = { ui.over = null; ui.go(store.addShort(app, s.id, text, ic, ui.page)); ui.toast = "Als Widget hinzugefügt" }) { ui.leave { ui.act.openShortcut(s) } }
            }
        }
    }
    val acts = buildList {
        fun add(g: String, t: String, close: Boolean = true, f: () -> Unit) { add(Act(g, t) { if (close) ui.over = null; f() }) }
        if (app != null) {
            addAll(shorts)
            if (key !in store.onHome) add("plus-circle", "Zum Start hinzufügen") { ui.go(store.addApps(listOf(key), ui.page)); ui.toast = "Hinzugefügt" }
            if (i != null) add("check-circle", "Mehrere auswählen") { ui.sel = setOf(i.id) }
            if (i == null && o.folder == null) add("swap", "Würfel wechseln", false) { ui.over = Over.Move(key) }
            add("paint-brush", "Symbol ändern", false) { ui.over = Over.Symbols(null, key) }
            add("pencil-simple", "Umbenennen", false) { ui.over = Over.Rename(null, key) }
            if (o.folder != null) add("folder-simple", "Aus dem Ordner nehmen") { val f = o.folder; store.items.firstOrNull { it.id == f.id }?.let { store.replace(it.copy(kids = it.kids - key)) }; ui.go(store.addApps(listOf(key), ui.page)) }
            if (i != null) add("minus-circle", "Vom Start entfernen") { store.remove(setOf(i.id)) }
            add("eye-slash", "App ausblenden") { store.hide(key, true); ui.toast = "Ausgeblendet. Zurückholen in den Einstellungen" }
            add("info", "App-Info") { ui.act.appInfo(app) }
            if (app.pkg != ui.act.packageName) add("trash", "Deinstallieren") { ui.act.uninstall(app) }
        } else if (i != null) when (i.kind) {
            Kind.FOLDER -> {
                add("pencil-simple", "Umbenennen", false) { ui.over = Over.Rename(i, null) }
                add("paint-brush", "Symbol ändern", false) { ui.over = Over.Symbols(i, null) }
                add("check-circle", "Mehrere auswählen") { ui.sel = setOf(i.id) }
                add("folder-simple", "Ordner auflösen") { store.dissolve(i) }
            }
            Kind.OWN -> {
                when (Own.valueOf(i.key)) {
                    Own.TALL, Own.ROUND, Own.CLOCK, Own.WORDS -> {
                        add("clock", "Uhr-Stil wechseln") { store.nextClock(i) }
                        if (i.key == Own.TALL.name) add("paint-brush", "Uhr anpassen", false) { ui.over = Over.Tune(i.id) }
                    }
                    Own.PHOTO -> add("images", "Foto wählen") { ui.act.pickPhoto(i.id) }
                    Own.WEATHER, Own.SKY -> add("map-trifold", "Stadt ändern", false) { ui.over = Over.CityPick }
                    else -> {}
                }
                if (i.canGrow) add("swap", "Größe ändern", false) { ui.over = Over.Resize(i.id) }
                add("plus-circle", "Apps hinzufügen", false) { ui.over = Over.AddApps }
                add("puzzle-piece", "Widget hinzufügen", false) { ui.over = Over.Widgets() }
                add("image", "Hintergrund und Einstellungen", false) { ui.over = Over.Options }
                add("minus-circle", "Widget entfernen") { store.remove(setOf(i.id)) }
            }
            Kind.EXT -> {
                add("swap", "Größe ändern", false) { ui.over = Over.Resize(i.id) }
                if (store.widgets.getAppWidgetInfo(i.wid)?.let { it.configure != null && it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0 } == true) add("gear-six", "Widget einrichten") { ui.act.reconfigure(i.wid) }
                add("minus-circle", "Widget entfernen") { store.remove(setOf(i.id)) }
            }
            Kind.SHORT -> {
                add("pencil-simple", "Umbenennen", false) { ui.over = Over.Rename(i, null) }
                add("minus-circle", "Widget entfernen") { store.remove(setOf(i.id)) }
            }
            Kind.APP -> add("minus-circle", "Vom Start entfernen") { store.remove(setOf(i.id)) }
        }
    }
    Popup(ui, geo, o.at, app?.let { store.nameOf(it) } ?: i?.takeIf { it.kind == Kind.FOLDER }?.name, acts, pages = i?.kind == Kind.OWN || i?.kind == Kind.EXT)
}

@Composable
private fun FreeMenu(ui: Ui, geo: Geo, o: Over.Free) {
    val dock = ui.store.dockOn(ui.page)
    Scrim(ui)
    Popup(ui, geo, Rect(o.at, 1f), null, pages = true, acts = listOfNotNull(
        Act("plus-circle", "Apps hinzufügen") { ui.over = Over.AddApps },
        Act("puzzle-piece", "Widget hinzufügen") { ui.over = Over.Widgets() },
        Act("check-circle", "Mehrere auswählen") { ui.over = null; ui.sel = emptySet() },
        Act(if (dock) "eye-slash" else "eye", if (dock) "Leiste hier ausblenden" else "Leiste hier einblenden") {
            ui.over = null
            ui.dock(ui.page, !dock)
        },
        Act("image", "Hintergrund und Einstellungen") { ui.over = Over.Options },
        if (ui.page in ui.store.blank && ui.store.pages > 1) Act("trash", "Leere Seite entfernen") { ui.over = null; ui.store.dropPage(ui.page) } else null,
    ))
}

// ---------- Ordner („Fächer“)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderView(ui: Ui, geo: Geo, o: Over.Folder) {
    val store = ui.store
    val f = store.items.firstOrNull { it.id == o.id && it.kind == Kind.FOLDER }
    if (f == null) { LaunchedEffect(Unit) { ui.over = null }; return }
    val apps = f.kids.mapNotNull { store.app(it) }
    val a by appear(420)
    Scrim(ui)
    Column(Modifier.fillMaxSize().padding(horizontal = 26.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Umbenennen") { ui.over = Over.Rename(f, null) }.padding(12.dp)) { T(f.name, 24.dp, w = 600, system = true) }
        Spacer(Modifier.height(8.dp))
        val s = with(LocalDensity.current) { geo.s.toDp() }
        Box(Modifier.fillMaxWidth().heightIn(max = 460.dp).graphicsLayer { alpha = a }.background(Color(0xB318181C), RoundedCornerShape(26.dp)).border(1.dp, Hair, RoundedCornerShape(26.dp))) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 22.dp, horizontal = 10.dp), Arrangement.spacedBy(18.dp)) {
                apps.chunked(3).forEachIndexed { r, row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEachIndexed { c, app ->
                            var at by remember { mutableStateOf(Rect.Zero) }
                            Column(Modifier.weight(1f).graphicsLayer {
                                val t = ((a * 1.6f) - (r * 3 + c) * .06f).coerceIn(0f, 1f)
                                val e = 1 - t
                                translationX = e * (1 - c) * size.width; translationY = e * (120 - r * 60) * density; rotationZ = e * (c - 1) * 38f - e * 10f; alpha = t
                            }.combinedClickable(interactionSource = null, indication = null, onLongClick = { ui.buzz(); ui.over = Over.Menu(null, app.key, at, f) }) { ui.launch(app.key, at) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                IconTile(store, app, store.glyphOf(app), s, Modifier.onGloballyPositioned { at = it.boundsInRoot() })
                                T(store.nameOf(app), 12.5.dp, Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp), w = 500, align = TextAlign.Center, system = true)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

// ---------- Suche

private val SETTINGS = listOf(
    Triple("WLAN", "wifi internet", Settings.ACTION_WIFI_SETTINGS), Triple("Bluetooth", "kopfhörer koppeln", Settings.ACTION_BLUETOOTH_SETTINGS), Triple("Mobile Daten", "sim netz internet", Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
    Triple("Flugmodus", "", Settings.ACTION_AIRPLANE_MODE_SETTINGS), Triple("Display", "helligkeit bildschirm dunkel", Settings.ACTION_DISPLAY_SETTINGS), Triple("Ton und Vibration", "lautstärke klingelton", Settings.ACTION_SOUND_SETTINGS),
    Triple("Akku", "batterie energie", Intent.ACTION_POWER_USAGE_SUMMARY), Triple("Speicher", "platz", Settings.ACTION_INTERNAL_STORAGE_SETTINGS), Triple("Standort", "gps ort", Settings.ACTION_LOCATION_SOURCE_SETTINGS),
    Triple("Sicherheit", "pin sperre fingerabdruck", Settings.ACTION_SECURITY_SETTINGS), Triple("Apps verwalten", "", Settings.ACTION_APPLICATION_SETTINGS), Triple("Datum und Uhrzeit", "zeit", Settings.ACTION_DATE_SETTINGS),
    Triple("Sprache", "", Settings.ACTION_LOCALE_SETTINGS), Triple("Tastatur", "eingabe", Settings.ACTION_INPUT_METHOD_SETTINGS), Triple("NFC", "bezahlen", Settings.ACTION_NFC_SETTINGS), Triple("Bedienungshilfen", "barrierefrei", Settings.ACTION_ACCESSIBILITY_SETTINGS),
    Triple("Telefoninfo", "version android gerät", Settings.ACTION_DEVICE_INFO_SETTINGS), Triple("Einstellungen", "", Settings.ACTION_SETTINGS),
).map { Term(it.first, it.second.split(' ').filter(String::isNotEmpty)) to it }

/** Die Fläche des App-Menüs. Glas darin misst seine Lage von hier aus, sonst zählte der Weg beim Hochziehen mit. */
private val LocalBase = compositionLocalOf<() -> LayoutCoordinates?> { { null } }

/** Glasfläche, die ihre Lage selbst verfolgt. Für alles, was im Menü liegt oder mitscrollt. */
@Composable
private fun Modifier.pane(ui: Ui, radius: Dp, top: Color = Color(0x80343840), low: Color = Color(0x8024272D)): Modifier {
    var at by remember { mutableStateOf(Offset.Zero) }
    val r = with(LocalDensity.current) { radius.toPx() }
    val base = LocalBase.current
    // Erst wenn der Seitenwechsel fertig ist, damit das bereitliegende Menü beim Wischen nichts neu aufbaut
    val wall by remember { derivedStateOf { ui.store.wallAt(ui.pager.settledPage) } }
    return onGloballyPositioned { at = base()?.takeIf { b -> b.isAttached }?.localPositionOf(it) ?: it.positionInRoot() }.glass(roundPath(r), top, low, wall, r) { at }
}

/** Was das App-Menü gerade zeigt: Würfel, alle Apps oder einen Bereich. */
private class Part(val title: String, val apps: List<AppInfo>, val id: String? = null)

/**
 * Das App-Menü. Es liegt nach dem Start fertig aufgebaut bereit und wird beim Hochwischen nur noch hingeschoben. Solange es nicht zu
 * sehen ist, wird es nicht gezeichnet und nimmt keine Berührung an.
 */
@Composable
fun AppMenu(ui: Ui) {
    val open by remember { derivedStateOf { ui.over == Over.Search } }
    val seen by remember { derivedStateOf { open || ui.rise > 0f } }
    val shown = remember { { open } }
    val visible = remember { { seen } }
    var ready by remember { mutableStateOf(false) }
    val finger = remember { Finger() }
    LaunchedEffect(Unit) { delay(1600); ready = true }
    LaunchedEffect(Unit) { snapshotFlow { open }.drop(1).collect { ui.settle(it) } }
    // Einmal aufgebaut bleibt es. Danach liest hier nichts mehr mit, ob es offen ist, sonst würde es dabei doch neu aufgebaut
    if (!ready) { if (seen) SideEffect { ready = true } else return }
    // Beim Hochziehen und Zugleiten liegt das Menü weit neben dem Bildschirm und wird nur hierher gezeichnet.
    // So gehen Berührungen durch, und man kann sofort weiterwischen
    Box(Modifier.fillMaxSize()
        .drawWithContent { if (open) drawContent() else translate(-3 * size.width) { this@drawWithContent.drawContent() } }
        .layout { m, c -> val p = m.measure(c); layout(p.width, p.height) { if (seen) p.place(if (open) 0 else 3 * p.width, 0) } }
        .follow(finger)
        // Als ein Bild bewegt: Das Glas darin muss dafür nur einmal gerechnet werden
        .graphicsLayer { val p = ui.rise; translationY = (1 - p) * RISE.toPx(); alpha = ((p - .15f) / .5f).coerceIn(0f, 1f); compositingStrategy = if (p < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    ) { Search(ui, finger, shown, visible) }
}

@Composable
private fun BackIf(on: () -> Boolean, back: () -> Unit) = BackHandler(on(), back)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Search(ui: Ui, finger: Finger, shown: () -> Boolean, seen: () -> Boolean) {
    val store = ui.store
    var q by remember { mutableStateOf("") }
    var part by remember { mutableStateOf<Part?>(null) }
    val focus = LocalFocusManager.current
    val t = q.trim()
    val all = remember(store.apps, store.hidden) { store.apps.filter { it.key !in store.hidden } }
    // Beim Schließen zurück auf Anfang. „Oft benutzt“ zählt danach neu, wenn gerade nichts zu sehen ist
    var turn by remember { mutableIntStateOf(0) }
    val grid = rememberLazyGridState()
    LaunchedEffect(Unit) { snapshotFlow(seen).drop(1).collectLatest { if (!it) { q = ""; part = null; grid.scrollToItem(0); delay(300); turn++ } } }
    val type = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        var was = false
        snapshotFlow(shown).collectLatest { on ->
            if (on) { was = true; withFrameNanos { }; type.requestFocus(); keyboard?.show() } else if (was) { was = false; focus.clearFocus(); keyboard?.hide() }
        }
    }
    val terms = remember(all, store.names, store.picks, store.cubeNames) { all.map { it to store.termOf(it) } }
    val found = remember(t, terms) {
        val l = if (t.isEmpty()) emptyList() else terms.mapNotNull { (a, x) -> (if (store.isTaught(t, a.key)) -1 else x.score(t))?.let { it to a } }.sortedWith(compareBy({ it.first }, { -store.uses(it.second) }))
        // Vermutete Tippfehler nur, wenn sonst nichts passt
        if (l.any { it.first < 5 }) l.filter { it.first < 5 } else l
    }
    val hits = found.map { it.second }
    val guess = found.firstOrNull()?.first == 5
    val sum = remember(t) { calc(t) }
    val sets = remember(t, hits) { if (t.length < 2) emptyList() else SETTINGS.mapNotNull { (x, s) -> x.score(t)?.takeIf { it != 3 && (it < 5 || hits.isEmpty()) }?.let { it to s } }.sortedBy { it.first }.map { it.second }.take(3) }
    val tiles = remember(all, store.picks, store.cubeNames, store.cubeOrder, turn) { store.tiles().map { (id, l) -> Part(store.cubeName(id), l, id) } }
    fun back() { q = ""; part = null; focus.clearFocus() }
    fun go() { when { sum != null -> {}; hits.isNotEmpty() -> { store.teach(t, hits[0].key); ui.launch(hits[0].key) } sets.isNotEmpty() -> ui.leave { ui.act.open(Intent(sets[0].third)) }; t.isNotEmpty() -> ui.leave { ui.act.web(t) } } }
    fun LazyListScope.rows(l: List<AppInfo>, tag: String) = items(l, key = { tag + it.key }) { x -> AppRow(ui, x, onLong = { r -> ui.buzz(); ui.over = Over.Menu(null, x.key, r) }) { r -> if (t.isNotEmpty()) store.teach(t, x.key); ui.launch(x.key, r) } }
    if (part != null || t.isNotEmpty()) BackIf(shown) { back() }
    // Der Platz für die Tastatur wird einmal freigehalten, statt die Liste in jedem Bild ihrer Animation neu auszumessen
    val keys = with(LocalDensity.current) { WindowInsets.imeAnimationTarget.getBottom(this).toDp() }
    val scrolled = remember { object : NestedScrollConnection { override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { if (available.y < -1f) focus.clearFocus(); return Offset.Zero } } }
    Scrim(ui)
    val base = remember { arrayOfNulls<LayoutCoordinates>(1) }
    CompositionLocalProvider(LocalBase provides { base[0] }) { Column(Modifier.fillMaxSize().onPlaced { base[0] = it }.nestedScroll(scrolled).pullToClose(ui, finger).statusBarsPadding()) {
        Field(q, "Apps suchen", Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp), focus = false, f = type, action = ImeAction.Go, look = Modifier.pane(ui, 25.dp, Color(0x80454952), Color(0x803A3E46)),
            onTap = { if (part == null) part = Part("Alle Apps", all) }, onGo = ::go) { q = it }
        val open = part
        if (open == null && t.isEmpty()) Cubes(ui, tiles, keys, grid) { focus.clearFocus(); part = it }
        else key(open) {
            val b by appear(220)
            LazyColumn(Modifier.weight(1f, fill = false).padding(start = 16.dp, end = 16.dp, bottom = 16.dp + keys).graphicsLayer { alpha = b; scaleX = .96f + .04f * b; scaleY = scaleX; transformOrigin = TransformOrigin(.5f, 0f) }
                .pane(ui, 30.dp).clip(RoundedCornerShape(30.dp)), contentPadding = PaddingValues(vertical = 8.dp)) {
                if (t.isEmpty() && open != null) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { back() }.semantics { contentDescription = "Zurück zu den Bereichen" }, Alignment.Center) { Glyph("arrow-left", 20.dp, color = Soft) }
                            T(open.title, 17.dp, Modifier.weight(1f).padding(start = 6.dp).semantics { heading() }, w = 600, system = true)
                            if (open.id != null) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { focus.clearFocus(); ui.over = Over.Cube(open.id) }.semantics { contentDescription = "${open.title} bearbeiten" }, Alignment.Center) { Glyph("pencil-simple", 20.dp, color = Soft) }
                            if (open.id != null && open.id != OFTEN) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { focus.clearFocus(); ui.over = Over.Fill(open.id) }.semantics { contentDescription = "Apps in ${open.title} einfügen" }, Alignment.Center) { Glyph("plus-circle", 22.dp, color = Soft) }
                        }
                    }
                    rows(open.apps, "a")
                } else {
                    if (sum != null) item { Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { Glyph("calculator", 30.dp); Spacer(Modifier.width(16.dp)); T("= $sum", 32.dp, w = 300, system = true) } }
                    if (guess) item { Head("Meintest du?") }
                    rows(hits, "h")
                    if (sets.isNotEmpty()) { item { Head("Einstellungen") }; items(sets) { s -> Line("gear-six", s.first) { ui.leave { ui.act.open(Intent(s.third)) } } } }
                    if (sum == null) item { Head("Web"); Line("globe-simple", "„$t“ im Web suchen") { ui.leave { ui.act.web(t) } } }
                }
            }
        }
    } }
}

/** Die Bereiche als Glas-Würfel: drei große Apps, unten rechts vier kleine. Die kleinen öffnen die ganze Liste. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColumnScope.Cubes(ui: Ui, tiles: List<Part>, keys: Dp, state: LazyGridState, open: (Part) -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f), state, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp + keys), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items(tiles, key = { it.id!! }) { p ->
            val id = p.id!!
            // In der Vorschau stehen die am meisten benutzten vorn, in der Liste gilt das Alphabet
            val l = remember(p) { if (id == OFTEN) p.apps else p.apps.sortedByDescending { ui.store.uses(it) } }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).pane(ui, 32.dp)) {
                    val pad = maxWidth * .08f
                    val cell = (maxWidth - pad * 2) / 2
                    val more = l.size > 4
                    if (l.isEmpty()) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).clickable(role = Role.Button) { ui.over = Over.Fill(id) }.semantics { contentDescription = "Apps in ${p.title} einfügen" }, Alignment.Center) { Glyph("plus-circle", 34.dp, color = Soft) }
                    l.take(if (more) 3 else 4).forEachIndexed { n, x ->
                        Box(Modifier.offset(pad + cell * (n % 2), pad + cell * (n / 2)).size(cell), Alignment.Center) { CubeApp(ui, x, cell * .74f) }
                    }
                    if (more) Box(Modifier.offset(pad + cell, pad + cell).size(cell).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button) { open(p) }.semantics { contentDescription = "${p.title}: alle ${p.apps.size} Apps zeigen" }) {
                        val small = cell * .4f
                        l.drop(3).take(4).forEachIndexed { n, x -> Box(Modifier.offset(cell * .08f + cell * .42f * (n % 2), cell * .08f + cell * .42f * (n / 2)).size(cell * .42f), Alignment.Center) { IconTile(ui.store, x, ui.store.glyphOf(x), small) } }
                    }
                }
                T(p.title, 13.5.dp, Modifier.fillMaxWidth().clip(CircleShape).combinedClickable(role = Role.Button, onLongClickLabel = "Würfel bearbeiten", onLongClick = { ui.buzz(); ui.over = Over.Cube(id) }) { if (l.isEmpty()) ui.over = Over.Fill(id) else open(p) }.padding(vertical = 8.dp), w = 500, color = Color(0xFFE4E7EB), align = TextAlign.Center, system = true)
            }
        }
        item(key = "unten", span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                for ((text, to) in listOf("Neuer Würfel" to Over.Cube(null), "Anordnen" to Over.Arrange)) Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button) { ui.over = to }.padding(horizontal = 18.dp), Alignment.Center) { T(text, 14.dp, w = 500, color = Soft, system = true) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CubeApp(ui: Ui, x: AppInfo, s: Dp) {
    val at = remember { Spot() }
    Box(Modifier.clip(RoundedCornerShape(20.dp)).combinedClickable(role = Role.Button, onLongClick = { ui.buzz(); ui.over = Over.Menu(null, x.key, at()) }) { ui.launch(x.key, at()) }.semantics { contentDescription = ui.store.nameOf(x) }) {
        IconTile(ui.store, x, ui.store.glyphOf(x), s, Modifier.onPlaced { at.on = it })
    }
}

// ---------- Flächen

@Composable
private fun ColumnScope.PickApps(ui: Ui, button: (Int) -> String, start: Set<String>, filter: (AppInfo) -> Boolean, onDone: (List<String>) -> Unit) {
    var q by remember { mutableStateOf("") }
    var on by remember { mutableStateOf(start.toList()) }
    val terms = remember(ui.store.apps, ui.store.names) { ui.store.apps.associate { it.key to ui.store.termOf(it) } }
    Field(q, "Apps suchen", Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp), focus = false) { q = it }
    Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 104.dp)) {
            items(ui.store.apps.filter { filter(it) && (q.isBlank() || terms.getValue(it.key).score(q) != null) }, key = { it.key }) { a -> AppRow(ui, a, a.key in on) { on = if (a.key in on) on - a.key else on + a.key } }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color(0x00131316), .3f to Color(0xFF131316))).padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 14.dp)) {
            Button(button(on.size), on.isNotEmpty(), Modifier.fillMaxWidth().heightIn(min = 54.dp)) { onDone(on) }
        }
    }
}

@Composable
private fun AddApps(ui: Ui) = Sheet(ui, "Apps hinzufügen", true) {
    val home = remember { ui.store.onHome }
    PickApps(ui, { if (it == 0) "Apps auswählen" else if (it == 1) "1 App hinzufügen" else "$it Apps hinzufügen" }, emptySet(), { it.key !in home && it.key !in ui.store.hidden }) { l ->
        if (l.isNotEmpty()) { ui.over = null; ui.go(ui.store.addApps(l, ui.page)); ui.toast = if (l.size == 1) "1 App hinzugefügt" else "${l.size} Apps hinzugefügt" }
    }
}

@Composable
private fun HiddenApps(ui: Ui) = Sheet(ui, "Ausgeblendete Apps", true) {
    PickApps(ui, { if (it == 0) "Nichts ausblenden" else "Fertig, $it ausgeblendet" }, remember { ui.store.hidden }, { true }) { l ->
        val old = ui.store.hidden
        (old - l.toSet()).forEach { ui.store.hide(it, false) }
        (l.toSet() - old).forEach { ui.store.hide(it, true) }
        ui.over = null
    }
}

/** Eine App mit ihren Widgets. */
private class Source(val pkg: String, val name: String, val list: List<Pair<String, AppWidgetProviderInfo>>)

/** Kopfzeile einer App. Ein Tipp klappt ihre Widgets auf oder zu. */
@Composable
private fun Fold(ui: Ui, pkg: String, name: String, count: Int, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(220), label = "pfeil")
    val app = remember(pkg, ui.store.apps) { ui.store.apps.firstOrNull { it.pkg == pkg } }
    Row(modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { stateDescription = if (open) "Aufgeklappt" else "Zugeklappt" }.padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp), Alignment.Center) { if (app != null) IconTile(ui.store, app, ui.store.glyphOf(app), 38.dp) else Glyph("puzzle-piece", 28.dp, color = Soft) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) { T(name, 16.dp, w = 500, system = true); T(if (count == 1) "1 Widget" else "$count Widgets", 13.dp, color = Soft, system = true) }
        Glyph("caret-down", 20.dp, Modifier.graphicsLayer { rotationZ = turn }, Soft)
    }
}

@Composable
private fun WidgetSheet(ui: Ui) = Sheet(ui, "Widget hinzufügen", true) {
    val store = ui.store
    val pm = store.ctx.packageManager
    val sources by produceState<List<Source>?>(null) {
        value = withContext(Dispatchers.IO) {
            store.launcher.profiles.flatMap { store.widgets.getInstalledProvidersForProfile(it) }.filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }.groupBy { it.provider.packageName }
                .map { (pkg, l) -> Source(pkg, store.apps.firstOrNull { it.pkg == pkg }?.let { store.nameOf(it) } ?: runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg), l.map { it.loadLabel(pm) to it }.sortedBy { norm(it.first) }) }.sortedBy { norm(it.name) }
        }
    }
    var open by remember { mutableStateOf(emptySet<String>()) }
    fun flip(k: String) { open = if (k in open) open - k else open + k }
    val me = store.ctx.packageName
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = me) { Fold(ui, me, "Onyx", Own.entries.size, me in open, Modifier) { flip(me) } }
        val rows = Own.entries.filter { it.wide }.map { listOf(it) } + listOf(listOf(Own.SKY)) + Own.entries.filter { !it.wide && it != Own.SKY }.chunked(2)
        if (me in open) items(rows, key = { it[0].name }) { row ->
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
                val full = maxWidth
                val half = (full - 16.dp) / 2
                val high = if (row[0] == Own.TALL) full * .72f else if (row[0].h == 1) 112.dp else half
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    for (t in row) {
                        val w = if (t.wide) full else half
                        val d = LocalDensity.current
                        fun add() { ui.over = null; ui.go(store.addWidget(ui.page, Kind.OWN, t.w, t.h, t.name)); ui.toast = "Widget hinzugefügt" }
                        Column(Modifier.width(w), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(w, high).then(if (t == Own.TALL) Modifier.liquidClock(store.now.de("HH:mm"), null, Offset.Zero, false, null) else if (t.bare) Modifier else Modifier.glass(roundPath(with(d) { 24.dp.toPx() }), Color(0xFF212228), Color(0xFF18181C)))) {
                                OwnWidget(store, t, w, high, 24.dp)
                                Box(Modifier.matchParentSize().clip(RoundedCornerShape(24.dp)).clickable { add() }.semantics { contentDescription = "${t.label} hinzufügen" })
                            }
                            T(t.label, 13.dp, Modifier.padding(top = 6.dp), w = 500, color = Soft, system = true)
                        }
                    }
                }
            }
        }
        val all = sources
        if (all == null || all.isEmpty()) item { T(if (all == null) "Widgets deiner Apps werden geladen …" else "Deine Apps haben keine Widgets", 15.dp, Modifier.padding(22.dp), color = Soft, system = true) }
        all?.forEach { g ->
            item(key = g.pkg) { Fold(ui, g.pkg, g.name, g.list.size, g.pkg in open, Modifier) { flip(g.pkg) } }
            if (g.pkg in open) items(g.list, key = { it.second.provider.flattenToString() + it.second.profile.hashCode() }) { (name, i) ->
                val (w, h) = remember(i) { ui.act.cells(i) }
                val pic by produceState<ImageBitmap?>(null, i) { value = withContext(Dispatchers.IO) { runCatching { (i.loadPreviewImage(store.ctx, 240) ?: i.loadIcon(store.ctx, 240))?.let { p ->
                    val k = 220f / maxOf(1, p.intrinsicWidth, p.intrinsicHeight)
                    val b = android.graphics.Bitmap.createBitmap(maxOf(1, (p.intrinsicWidth * k).toInt()), maxOf(1, (p.intrinsicHeight * k).toInt()), android.graphics.Bitmap.Config.ARGB_8888)
                    p.setBounds(0, 0, b.width, b.height); p.draw(android.graphics.Canvas(b)); b.asImageBitmap()
                } }.getOrNull() } }
                Row(Modifier.fillMaxWidth().clickable { ui.over = null; ui.act.addForeign(i, ui.page) }.padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(84.dp, 64.dp).background(Color(0x14FFFFFF), RoundedCornerShape(16.dp)).padding(6.dp), Alignment.Center) { pic?.let { Image(it, null, contentScale = ContentScale.Fit) } }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) { T(name, 15.dp, w = 500, lines = 2, system = true); T("$w × $h Felder", 13.dp, color = Soft, system = true) }
                }
            }
        }
    }
}

@Composable
private fun SymbolSheet(ui: Ui, o: Over.Symbols) = Sheet(ui, "Symbol wählen", true) {
    val store = ui.store
    val app = o.key?.let { store.app(it) }
    fun pick(g: String?) { if (o.item != null) store.replace(o.item.copy(glyph = g ?: "folder-open")) else store.setGlyph(o.key!!, g); ui.over = null }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
        Button(if (app != null) "Automatisch" else "Standard") { pick(null) }
        if (app != null) { Button("Logo in Linien") { pick("@line") }; Button("Original in Grau") { pick("@gray") } }
    }
    LazyVerticalGrid(GridCells.Adaptive(68.dp), Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
        items(Glyphs.names) { g -> Box(Modifier.padding(5.dp).aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(Color(0x1FFFFFFF)).clickable { pick(g) }.semantics { contentDescription = g.replace('-', ' ') }, Alignment.Center) { Glyph(g, 32.dp) } }
    }
}

/** In welchem Würfel liegt die App? Auch leere stehen zur Wahl, sie tauchen dann im Menü auf. */
@Composable
private fun MoveSheet(ui: Ui, o: Over.Move) {
    val store = ui.store
    val app = store.app(o.key)
    if (app == null) { LaunchedEffect(Unit) { ui.over = null }; return }
    val menu = { ui.over = Over.Search }
    val now = store.cubes().firstOrNull { c -> c.second.any { it.key == o.key } }?.first
    Sheet(ui, "${store.nameOf(app)} einsortieren", close = menu) {
        BackHandler { menu() }
        LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 14.dp)) {
            item { Line("plus-circle", "Neuer Würfel") { ui.over = Over.Cube(null, o.key) } }
            items(store.cubeOrder.filter { it != OFTEN }) { a -> Line(if (a == now) "check-circle" else "folder-simple", store.cubeName(a)) { store.place(o.key, a); ui.toast = "Liegt jetzt in ${store.cubeName(a)}"; menu() } }
            if (o.key in store.picks) item { Line("sparkle", "Automatisch einsortieren") { store.place(o.key, null); menu() } }
        }
    }
}

@Composable
private fun FillSheet(ui: Ui, o: Over.Fill) {
    val store = ui.store
    val menu = { ui.over = Over.Search }
    Sheet(ui, "Apps in ${store.cubeName(o.cube)}", true, menu) {
        BackHandler { menu() }
        PickApps(ui, { if (it == 0) if (store.isOwn(o.cube)) "Leer lassen" else "Mindestens eine App wählen" else if (it == 1) "Fertig, 1 App" else "Fertig, $it Apps" }, remember { store.cubes().firstOrNull { it.first == o.cube }?.second.orEmpty().map { it.key }.toSet() }, { it.key !in store.hidden }) { l -> if (l.isNotEmpty() || store.isOwn(o.cube)) { store.fill(o.cube, l.toSet()); menu() } }
    }
}

/** Einen Würfel anlegen, umbenennen oder löschen. */
@Composable
private fun CubeSheet(ui: Ui, o: Over.Cube) {
    val store = ui.store
    val close = { ui.over = if (o.back) Over.Arrange else Over.Search }
    val app = o.key?.let { store.app(it) }
    var t by remember { mutableStateOf(o.id?.let { store.cubeName(it) }.orEmpty()) }
    var sure by remember { mutableStateOf(false) }
    val usual = Area.entries.firstOrNull { it.name == o.id }?.label ?: if (o.id == OFTEN) "Oft benutzt" else null
    fun save() {
        if (o.id != null) { store.nameCube(o.id, if (t.trim() == usual) "" else t); close() }
        else { val id = store.newCube(t); if (app != null) { store.place(app.key, id); ui.toast = "Liegt jetzt in ${store.cubeName(id)}"; close() } else ui.over = Over.Fill(id) }
    }
    Sheet(ui, if (o.id == null) "Neuer Würfel" else "Würfel bearbeiten", close = close) {
        BackHandler { close() }
        Field(t, usual ?: "Name, zum Beispiel Schule", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), glyph = "pencil-simple", action = ImeAction.Done, onGo = ::save) { t = it }
        Button(if (o.id != null) "Speichern" else if (app != null) "Anlegen" else "Weiter zu den Apps", true, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) { save() }
        if (o.id != null && o.id != OFTEN) Button("Apps wählen", false, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) { store.nameCube(o.id, if (t.trim() == usual) "" else t); ui.over = Over.Fill(o.id) }
        if (o.id != null && store.isOwn(o.id)) Button(if (sure) "Wirklich löschen? Die Apps bleiben" else "Würfel löschen", false, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) { if (sure) { store.dropCube(o.id); ui.toast = "Würfel gelöscht"; close() } else sure = true }
        Spacer(Modifier.height(16.dp))
    }
}

/** Reihenfolge der Würfel. Ziehen am Griff verschiebt eine Zeile, die anderen rücken weich nach. */
@Composable
private fun ArrangeSheet(ui: Ui) {
    val store = ui.store
    val menu = { ui.over = Over.Search }
    val rows = remember { store.tiles().map { Triple(it.first, store.cubeName(it.first), it.second.size) } }
    var order by remember { mutableStateOf(rows.map { it.first }) }
    var held by remember { mutableStateOf<String?>(null) }
    var pull by remember { mutableFloatStateOf(0f) }
    val high = with(LocalDensity.current) { 60.dp.toPx() }
    fun put(id: String, to: Int) { val n = to.coerceIn(0, order.lastIndex); if (order.indexOf(id) != n) { order = (order - id).toMutableList().apply { add(n, id) }; ui.buzz(android.view.HapticFeedbackConstants.CLOCK_TICK) } }
    Sheet(ui, "Würfel anordnen", close = menu) {
        BackHandler { menu() }
        T("Zieh am Griff rechts. Tipp auf einen Würfel, um ihn zu bearbeiten.", 13.dp, Modifier.padding(start = 22.dp, end = 22.dp, bottom = 8.dp), color = Soft, lines = 2, system = true)
        Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(60.dp * rows.size)) {
                for ((id, name, count) in rows) key(id) {
                    val up = held == id
                    val y by animateFloatAsState(if (up) pull else order.indexOf(id) * high, if (up) snap() else tween(200), label = "zeile")
                    Row(Modifier.zIndex(if (up) 1f else 0f).graphicsLayer { translationY = y }.fillMaxWidth().height(60.dp).background(if (up) Color(0xFF26272C) else Color.Transparent)
                        .clickable(role = Role.Button) { ui.over = Over.Cube(id, back = true) }.semantics {
                            customActions = listOf(CustomAccessibilityAction("Nach oben") { put(id, order.indexOf(id) - 1); store.arrangeCubes(order); true }, CustomAccessibilityAction("Nach unten") { put(id, order.indexOf(id) + 1); store.arrangeCubes(order); true })
                        }.padding(start = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                        T(name, 16.dp, Modifier.weight(1f), w = 500, system = true)
                        T(if (count == 1) "1 App" else "$count Apps", 13.dp, color = Mute, system = true)
                        Column(Modifier.size(64.dp, 60.dp).pointerInput(id) {
                            detectVerticalDragGestures(onDragStart = { pull = order.indexOf(id) * high; held = id }, onDragEnd = { held = null; store.arrangeCubes(order) }, onDragCancel = { held = null; store.arrangeCubes(order) }) { c, d ->
                                c.consume()
                                pull = (pull + d).coerceIn(0f, order.lastIndex * high)
                                put(id, (pull / high).roundToInt())
                            }
                        }, Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { repeat(2) { Box(Modifier.size(20.dp, 2.dp).background(Soft, CircleShape)) } }
                    }
                }
            }
        }
        Button("Neuer Würfel", false, Modifier.fillMaxWidth().padding(16.dp)) { ui.over = Over.Cube(null) }
    }
}

@Composable
private fun RenameSheet(ui: Ui, o: Over.Rename) = Sheet(ui, "Umbenennen") {
    val app = o.key?.let { ui.store.app(it) }
    var t by remember { mutableStateOf(o.item?.name ?: app?.let { ui.store.nameOf(it) }.orEmpty()) }
    fun save() { if (o.item != null) ui.store.replace(o.item.copy(name = t.trim().ifEmpty { if (o.item.kind == Kind.SHORT) o.item.name else "Ordner" })) else o.key?.let { ui.store.rename(it, if (t.trim() == app?.label) "" else t) }; ui.over = null }
    Field(t, app?.label ?: "Name", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), glyph = "pencil-simple", action = ImeAction.Done, onGo = ::save) { t = it }
    Button("Speichern", true, Modifier.fillMaxWidth().padding(16.dp)) { save() }
}

/** Größe ändern: An jedem Rand sitzt ein Griff. Das Widget rastet beim Ziehen gleich ein, ein Tipp daneben beendet es. */
@Composable
private fun ResizeFrame(ui: Ui, geo: Geo, o: Over.Resize) {
    val store = ui.store
    val i = store.items.firstOrNull { it.id == o.id }
    if (i == null || !i.canGrow) { LaunchedEffect(Unit) { ui.over = null }; return }
    val d = LocalDensity.current
    val now by rememberUpdatedState(i)
    val dp = geo.dp
    /** Der Stand beim Öffnen. Von ihm aus wird jede Größe gerechnet, so kehren verdrängte Apps an ihren Platz zurück. */
    var first by remember { mutableStateOf(store.items) }
    fun base(): List<Item> { if (first.map { it.id }.toSet() != store.items.map { it.id }.toSet()) first = store.items; return first }
    /** Der gezogene Rand hängt am Finger, bis man loslässt. */
    var pull by remember { mutableStateOf<Pair<Side, Float>?>(null) }
    val r = geo.rect(i)
    @Composable fun edge(v: Float, s: Side): Float {
        val held = pull?.takeIf { it.first == s }?.second
        val a by animateFloatAsState(held ?: v, if (held != null) snap() else spring(.8f, 700f), label = "rand")
        return held ?: a
    }
    val box = Rect(edge(r.left, Side.LEFT), edge(r.top, Side.TOP), edge(r.right, Side.RIGHT), edge(r.bottom, Side.BOTTOM))
    fun sides(x: Item) = Side.entries.filter { (if (it == Side.LEFT || it == Side.RIGHT) x.spanW else x.spanH).let { l -> l.first < l.last } }
    fun Rect.at(s: Side) = when (s) { Side.LEFT -> centerLeft; Side.TOP -> topCenter; Side.RIGHT -> centerRight; Side.BOTTOM -> bottomCenter }
    fun Rect.edge(s: Side) = when (s) { Side.LEFT -> left; Side.TOP -> top; Side.RIGHT -> right; Side.BOTTOM -> bottom }
    /** Nimmt die Größe, deren Rand v am nächsten liegt und die hineinpasst. */
    fun snapTo(from: Item, s: Side, v: Float): Boolean {
        val all = from.sizes(s, from.spanW, from.spanH, store.bare.rows(from.page)).sortedBy { abs(geo.rect(it).edge(s) - v) }
        val (n, l) = all.firstNotNullOfOrNull { n -> base().settle(n, store.bare)?.let { n to it } } ?: return false
        if (n.w != now.w || n.h != now.h || n.r != now.r || n.c != now.c) { ui.buzz(HapticFeedbackConstants.CLOCK_TICK); store.update(l.map { if (it.id == n.id) geo.fill(it) else it }) }
        return n == all.first()
    }
    Box(Modifier.fillMaxSize().pointerInput(geo) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val from = now
            val rect = geo.rect(from)
            val s = sides(from).minByOrNull { (rect.at(it) - down.position).getDistance() }?.takeIf { (rect.at(it) - down.position).getDistance() < 40 * dp }
            if (s == null) {
                if (waitForUpOrCancellation() != null && !rect.contains(down.position)) ui.over = null
                return@awaitEachGesture
            }
            val flat = s == Side.LEFT || s == Side.RIGHT
            val start = rect.edge(s)
            val ends = from.sizes(s, from.spanW, from.spanH, store.bare.rows(from.page)).map { geo.rect(it).edge(s) }
            var fits = true
            try {
                drag(down.id) { c ->
                    c.consume()
                    val m = c.position - down.position
                    val v = (start + if (flat) m.x else m.y).coerceIn(ends.min() - 10 * dp, ends.max() + 10 * dp)
                    pull = s to v
                    fits = snapTo(from, s, v)
                }
            } finally { pull = null }
            if (!fits) ui.toast = "Hier ist kein Platz mehr"
        }
    }) {
        Box(Modifier.offset { IntOffset(box.left.roundToInt(), box.top.roundToInt()) }.size(with(d) { box.width.coerceAtLeast(1f).toDp() }, with(d) { box.height.coerceAtLeast(1f).toDp() }).border(1.5.dp, Color(0xCCFFFFFF), RoundedCornerShape(with(d) { (geo.s * .36f).toDp() })))
        for (s in sides(i)) {
            val flat = s == Side.LEFT || s == Side.RIGHT
            val at = box.at(s)
            fun step(n: Int): Boolean { val v = if (flat) i.w + n else i.h + n; val x = i.sizes(s, i.spanW, i.spanH, store.bare.rows(i.page)).firstOrNull { (if (flat) it.w else it.h) == v } ?: return false; return snapTo(i, s, geo.rect(x).edge(s)) }
            Box(Modifier.offset { IntOffset((at.x - 24 * dp).roundToInt(), (at.y - 24 * dp).roundToInt()) }.size(48.dp).semantics {
                contentDescription = when (s) { Side.LEFT -> "Linker Rand"; Side.TOP -> "Oberer Rand"; Side.RIGHT -> "Rechter Rand"; Side.BOTTOM -> "Unterer Rand" }
                customActions = listOf(CustomAccessibilityAction("Größer") { step(1) }, CustomAccessibilityAction("Kleiner") { step(-1) })
            }, Alignment.Center) { Box(Modifier.size(if (flat) 7.dp else 34.dp, if (flat) 34.dp else 7.dp).background(Color.White, CircleShape)) }
        }
    }
}

/** Welche Breiten und Höhen erlaubt sind. */
private val Item.spanW get() = if (kind == Kind.EXT) 1..COLS else if (kind == Kind.OWN) Own.valueOf(key).spanW else w..w
private val Item.spanH get() = if (kind == Kind.EXT) 1..ROWS + 1 else if (kind == Kind.OWN) Own.valueOf(key).spanH else h..h
private val Item.canGrow get() = spanW.let { it.first < it.last } || spanH.let { it.first < it.last }

/** Die Ziffern der Glas-Uhr füllen ihr Feld, wenn man es größer oder kleiner zieht. */
private fun Geo.fill(i: Item): Item {
    if (i.key != Own.TALL.name) return i
    val r = rect(i)
    val look = ClockLook.of(i.glyph)
    return i.copy(glyph = look.copy(high = ((r.height - look.top(r.width)) / look.digit(r.width)).coerceIn(CLOCK_LOW, CLOCK_HIGH)).toString())
}

/** Regler von 0 bis 1 mit Namen und Wert darüber. */
@Composable
private fun Slide(name: String, text: String, value: Float, onChange: (Float) -> Unit) {
    val set by rememberUpdatedState(onChange)
    Row(Modifier.padding(start = 22.dp, end = 22.dp, top = 14.dp)) { T(name, 16.dp, Modifier.weight(1f), system = true); T(text, 16.dp, w = 500, system = true) }
    Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 22.dp).semantics {
        contentDescription = name
        stateDescription = text
        progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
        setProgress { set(it.coerceIn(0f, 1f)); true }
    }.pointerInput(Unit) { detectTapGestures { set((it.x / size.width).coerceIn(0f, 1f)) } }.pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> set((c.position.x / size.width).coerceIn(0f, 1f)) } }, Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(Color(0x24FFFFFF), CircleShape))
        Box(Modifier.fillMaxWidth(value.coerceAtLeast(.08f)), Alignment.CenterEnd) { Box(Modifier.fillMaxWidth().height(4.dp).background(Mute, CircleShape)); Box(Modifier.size(22.dp).background(Color(0xFFD5D8DC), CircleShape)) }
    }
}

/** Glas-Uhr anpassen. Der Start bleibt scharf, damit man jede Änderung sofort an der echten Uhr sieht. */
@Composable
private fun TunePanel(ui: Ui, geo: Geo, o: Over.Tune) {
    val store = ui.store
    val i = store.items.firstOrNull { it.id == o.id && it.key == Own.TALL.name }
    if (i == null) { LaunchedEffect(Unit) { ui.over = null }; return }
    val r = geo.rect(i)
    val look = ClockLook.of(i.glyph)
    val high = look.fit(r.width, r.height)
    var full by remember { mutableStateOf(false) }
    /** Belegt so viele Reihen, wie die Uhr braucht. Ist darunter etwas im Weg, bleibt sie so hoch, wie es geht. */
    fun shape(size: Float, ratio: Float, w: Int = i.w): Boolean {
        val l = look.copy(size = size, high = ratio)
        val room = { h: Int -> geo.rect(i.copy(w = w, h = h)) }
        val need = l.top(room(2).width) + ratio * l.digit(room(2).width)
        val rows = store.bare.rows(i.page)
        val want = (2..rows).firstOrNull { room(it).height >= need - 1 } ?: rows
        // Wird sie am rechten Rand breiter, rückt sie nach links
        val (h, c) = (want downTo 2).firstNotNullOfOrNull { n -> (minOf(i.c, COLS - w) downTo 0).firstOrNull { c -> (w > i.w || c == i.c) && store.fits(i.page, i.r, c, w, n, i.id) }?.let { n to it } } ?: return false
        full = h < want
        store.replace(i.copy(w = w, h = h, c = c, glyph = l.copy(high = if (full) l.copy(high = ratio).fit(room(h).width, room(h).height).coerceAtLeast(CLOCK_LOW) else ratio).toString()))
        return true
    }
    fun step(v: Float) = (v * 50).roundToInt() / 50f
    Scrim(ui)
    val a by appear()
    // Das Feld liegt dort, wo die Uhr nicht ist
    val low = r.center.y > geo.H * .55f
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(12.dp), if (low) Alignment.TopCenter else Alignment.BottomCenter) {
        Column(Modifier.graphicsLayer { translationY = (1 - a) * (if (low) -60 else 60).dp.toPx(); alpha = a }.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Color(0xFF131316)).pointerInput(Unit) { detectTapGestures { } }.padding(top = 4.dp, bottom = 12.dp)) {
            Slide("Größe", "${(look.size * 100).roundToInt()} %", (look.size - .5f) * 2) { shape(.5f + step(it) / 2, high.coerceIn(CLOCK_LOW, CLOCK_HIGH)) }
            val part = ((high - CLOCK_LOW) / (CLOCK_HIGH - CLOCK_LOW)).coerceIn(0f, 1f)
            Slide("Höhe", "${(part * 100).roundToInt()} %", part) { shape(look.size, CLOCK_LOW + step(it) * (CLOCK_HIGH - CLOCK_LOW)) }
            Slide("Glasstärke", if (look.glass < .02f) "Klar" else if (look.glass > .98f) "Milchig" else "${(look.glass * 100).roundToInt()} %", look.glass) { store.replace(i.copy(glyph = look.copy(glass = step(it)).toString())) }
            // Weniger Spalten machen neben der Uhr Platz für Apps
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                T("Spalten", 16.dp, Modifier.weight(1f), system = true)
                fun wide(w: Int) { if (w in 2..COLS && !shape(look.size, high.coerceIn(CLOCK_LOW, CLOCK_HIGH), w)) ui.toast = "Neben der Uhr ist kein Platz" }
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { wide(i.w - 1) }.semantics { contentDescription = "Weniger Spalten" }, Alignment.Center) { Glyph("minus-circle", 24.dp, color = if (i.w > 2) Color.White else Faint) }
                T("${i.w}", 16.dp, w = 500, system = true)
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { wide(i.w + 1) }.semantics { contentDescription = "Mehr Spalten" }, Alignment.Center) { Glyph("plus-circle", 24.dp, color = if (i.w < COLS) Color.White else Faint) }
            }
            if (full) T("Mehr geht nur mit freiem Platz unter der Uhr.", 13.dp, Modifier.padding(horizontal = 22.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Soft, lines = 2, system = true)
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp), Arrangement.spacedBy(8.dp)) {
                Button("Zurücksetzen", false, Modifier.weight(1f)) { full = false; store.replace(i.copy(glyph = "", h = (3 downTo 2).firstOrNull { store.fits(i.page, i.r, i.c, i.w, it, i.id) } ?: i.h)) }
                Button("Fertig", true, Modifier.weight(1f)) { ui.over = null }
            }
        }
    }
}

@Composable
private fun CityPick(ui: Ui) = Sheet(ui, "Deine Stadt", true) {
    var q by remember { mutableStateOf("") }
    var res by remember { mutableStateOf<List<City>?>(emptyList()) }
    LaunchedEffect(q) { if (q.trim().length < 2) res = emptyList() else { delay(350); res = ui.store.findCity(q) } }
    Field(q, "Stadt eingeben", Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { q = it }
    LazyColumn(Modifier.weight(1f)) {
        val l = res
        if (l == null) item { T("Keine Verbindung. Prüf dein Internet und versuch es noch einmal.", 15.dp, Modifier.padding(22.dp), color = Soft, lines = 3, system = true) }
        else items(l) { c -> Line("map-trifold", c.name, c.detail) { ui.store.changeCity(c); ui.over = null } }
        item { T("Das Wetter kommt von Open-Meteo.com. Dorthin geht nur der Ort, den du hier wählst.", 13.dp, Modifier.padding(22.dp), color = Soft, lines = 3, system = true) }
    }
}

@Composable
private fun Access(ui: Ui) = Sheet(ui, "Musik verbinden") {
    Column(Modifier.padding(horizontal = 22.dp).verticalScroll(rememberScrollState())) {
        T("Android zeigt Titel und Cover nur Apps, die Zugriff auf Benachrichtigungen haben. Onyx liest deine Benachrichtigungen nicht und speichert nichts davon.", 15.dp, color = Color(0xFFDADCDF), lines = 8, system = true)
        T("1. Tipp auf „Zugriff öffnen“ und schalte Onyx ein.", 15.dp, Modifier.padding(top = 14.dp), lines = 3, system = true)
        T("2. Ist der Schalter grau? Öffne die App-Info, tipp oben rechts auf die drei Punkte und dann auf „Eingeschränkte Einstellungen zulassen“. Danach geht Schritt 1.", 15.dp, Modifier.padding(top = 10.dp), lines = 6, system = true)
        Button("Zugriff öffnen", true, Modifier.fillMaxWidth().padding(top = 18.dp)) { ui.act.musicSettings() }
        Button("App-Info öffnen", false, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 18.dp)) { ui.act.ownInfo() }
    }
}

/** Dauer, Alarmton, Lautstärke und Vibration des Timers. */
@Composable
private fun TimerSheet(ui: Ui) = Sheet(ui, "Timer") {
    val t = ui.store.timer
    val chime = remember { Chime(ui.act, t) }
    var trying by remember { mutableStateOf(false) }
    // Die Probe endet von selbst und spätestens, wenn das Blatt zugeht
    LaunchedEffect(trying) { if (trying) { chime.start(); delay(6000); trying = false } else chime.stop() }
    DisposableEffect(Unit) { onDispose { chime.stop() } }
    val busy = t.running || t.left > 0
    val now by produceState(System.currentTimeMillis(), t.end) { while (t.running) { value = System.currentTimeMillis(); delay(200) } }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
        if (busy) T(restText(t.rest(now)), 64.dp, Modifier.fillMaxWidth().padding(vertical = 34.dp).semantics { contentDescription = "Noch ${restText(t.rest(now))}" }, w = 200, align = TextAlign.Center, tight = -.04f)
        else {
            val s = (t.total / 1000).toInt()
            fun set(h: Int, m: Int, x: Int) = t.choose((h * 3600L + m * 60 + x) * 1000)
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp), Arrangement.Center, Alignment.CenterVertically) {
                Wheel("Std", s / 3600, 24) { set(it, s / 60 % 60, s % 60) }
                Wheel("Min", s / 60 % 60, 60) { set(s / 3600, it, s % 60) }
                Wheel("Sek", s % 60, 60) { set(s / 3600, s / 60 % 60, it) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { for (m in listOf(1, 3, 5, 10, 15, 25, 45, 60)) Button("$m Min", t.total == m * 60_000L) { t.choose(m * 60_000L) } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            if (busy) Button("Abbrechen", false, Modifier.weight(1f)) { t.reset() }
            Button(if (t.running) "Pause" else if (t.left > 0) "Weiter" else "Starten", true, Modifier.weight(1f)) { if (t.rest() > 0) { trying = false; ui.act.flipTimer() } else ui.toast = "Stell zuerst eine Zeit ein" }
        }
        Head("Alarm")
        val name by produceState("", t.sound) { value = withContext(Dispatchers.IO) { t.soundName() } }
        Line("music-notes", "Alarmton", name.ifEmpty { null }) { trying = false; ui.act.pickSound() }
        Slide("Lautstärke", "${(t.loud * 100).roundToInt()} %", t.loud) { t.changeLoud(it.coerceAtLeast(.05f)); chime.volume() }
        Line("alarm", "Vibrieren", end = { Switch(t.shake) }) { trying = false; t.changeShake(!t.shake) }
        Line(if (trying) "pause-fill" else "play-fill", if (trying) "Probe beenden" else "Probe hören") { trying = !trying }
        T("Klingelt auch bei „Lautlos“ und „Vibrieren“. Nur wenn du bei „Bitte nicht stören“ Alarme ausgeschaltet hast, bleibt er stumm.", 13.dp, Modifier.padding(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 22.dp), color = Mute, lines = 4, system = true)
    }
}

/** Eine Zahl zum Drehen. Nach oben ziehen zählt hoch. */
@Composable
private fun Wheel(name: String, value: Int, count: Int, onChange: (Int) -> Unit) {
    val now by rememberUpdatedState(value)
    val set by rememberUpdatedState(onChange)
    val view = LocalView.current
    var off by remember { mutableFloatStateOf(0f) }
    Column(Modifier.width(92.dp).semantics(mergeDescendants = true) {
        contentDescription = name
        stateDescription = "$value"
        progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..(count - 1f), count - 2)
        setProgress { set(it.roundToInt().coerceIn(0, count - 1)); true }
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(156.dp).clipToBounds().pointerInput(count) {
            val step = 52.dp.toPx()
            detectVerticalDragGestures(onDragEnd = { off = 0f }, onDragCancel = { off = 0f }) { c, y ->
                c.consume()
                off += y
                val n = (off / step).roundToInt()
                if (n != 0) { off -= n * step; set(Math.floorMod(now - n, count)); view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
            }
        }.pointerInput(count) { detectTapGestures { val n = if (it.y < size.height / 3) -1 else if (it.y > size.height * 2 / 3) 1 else 0; if (n != 0) set(Math.floorMod(now + n, count)) } }, Alignment.Center) {
            for (n in -2..2) T("%02d".format(Math.floorMod(value + n, count)), 40.dp, Modifier.graphicsLayer { val y = n * 52.dp.toPx() + off; translationY = y; val k = (abs(y) / 52.dp.toPx()).coerceIn(0f, 2f); alpha = (1 - k * .72f).coerceAtLeast(0f); scaleX = 1 - k * .16f; scaleY = scaleX }, w = 300, tight = -.03f)
        }
        T(name, 13.dp, w = 500, color = Mute, system = true)
    }
}

@Composable
private fun Switch(on: Boolean) = Box(Modifier.size(48.dp, 28.dp).background(if (on) Color(0xFF7D828A) else Color(0x1FFFFFFF), CircleShape).padding(3.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(22.dp).background(if (on) Color.White else Mute, CircleShape)) }

@Composable
private fun Options(ui: Ui) = Sheet(ui, "Einstellungen", true) {
    val store = ui.store
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        UpdateCard(ui)
        Head("Hintergrund")
        // Haben Seiten eigene Bilder, ist die sichtbare vorgewählt. Sonst überschreibt ein Tipp versehentlich alle
        var page by remember { mutableStateOf(if (store.pageWalls.isEmpty()) null else ui.page) }
        if (store.pages > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp)) {
            for (p in listOf(null) + (0 until store.pages)) Button(if (p == null) "Alle Seiten" else "Seite ${p + 1}", page == p, Modifier.semantics { selected = page == p }) { page = p }
        } else T("Ab zwei Seiten kann jede Seite einen eigenen Hintergrund haben.", 13.dp, Modifier.padding(start = 22.dp, end = 22.dp, bottom = 14.dp), color = Mute, lines = 2, system = true)
        Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(16.dp)) {
            for (row in (Walls.names + "Foto").chunked(4)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                for (n in row) {
                    val on = store.wallNameAt(page).substringBefore('/') == n && (page != null || store.pageWalls.isEmpty())
                    val pic by produceState<ImageBitmap?>(null, n) { if (n != "Foto") value = withContext(Dispatchers.Default) { Walls.draw(n, 180, 330).asImageBitmap() } }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(.55f).clip(RoundedCornerShape(18.dp)).background(Color(0x14FFFFFF)).border(if (on) 1.5.dp else 1.dp, if (on) Ice else Hair, RoundedCornerShape(18.dp)).clickable { if (n == "Foto") ui.act.pickPhoto(page = page) else store.changeWall(n, page) }.semantics { contentDescription = if (n == "Foto") "Eigenes Foto wählen" else "Hintergrund $n"; selected = on }, Alignment.Center) {
                            if (n == "Foto") Glyph("images", 24.dp, color = Soft) else pic?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        }
                        T(n, 11.5.dp, Modifier.padding(top = 8.dp), w = 500, color = if (on) Color.White else Mute)
                    }
                }
            }
        }
        if (store.photos.isNotEmpty()) {
            T("Deine Fotos", 15.dp, Modifier.padding(start = 22.dp, end = 22.dp, top = 20.dp), w = 500, system = true)
            T("Tippen zum Verwenden, halten zum Löschen", 13.dp, Modifier.padding(start = 22.dp, end = 22.dp, top = 2.dp, bottom = 10.dp), color = Soft, system = true)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 22.dp), Arrangement.spacedBy(12.dp)) { for (f in store.photos) key(f) { PhotoTile(ui, f, page) } }
        }
        Spacer(Modifier.height(10.dp))
        Line("mountains", "Uhr hinter dem Motiv", "Berge oder Palmen stehen vor der Glas-Uhr, wenn es zum Bild passt", end = { Switch(store.depth) }) { store.changeDepth(!store.depth) }
        Line("lock-simple", "Auf den Sperrbildschirm legen", "Ersetzt dort dein jetziges Bild") { store.lockWall(page ?: ui.page) { ok -> ui.toast = if (ok) "Liegt jetzt auf dem Sperrbildschirm" else "Das hat nicht geklappt" } }
        Slide("Glas-Durchsichtigkeit", "${(store.clear * 100).roundToInt()} %", store.clear) { store.changeClear(it) }
        Head("Leiste unten")
        for (p in 0 until store.pages) Line(if (store.dockOn(p)) "eye" else "eye-slash", "Auf Seite ${p + 1} zeigen", if (store.dockOn(p)) null else "Dafür eine Reihe mehr", end = { Switch(store.dockOn(p)) }) { ui.dock(p, !store.dockOn(p)) }
        Head("Start")
        Line("tag", "App-Namen anzeigen", end = { Switch(store.showNames) }) { store.changeNames(!store.showNames) }
        Line("eye-slash", "Ausgeblendete Apps", if (store.hidden.isEmpty()) "Keine" else "${store.hidden.size}") { ui.over = Over.HiddenApps }
        Line("house-line", "Standard-Launcher", if (store.isDefault) "Onyx ist dein Standard" else "Onyx ist noch nicht der Standard") { ui.act.askDefault() }
        Line("music-notes", "Musik-Widget", if (store.musicOk) "Verbunden" else "Zugriff fehlt") { ui.over = Over.Access }
        Head("Über Onyx")
        T("Symbole: Phosphor Icons (MIT). Logos: Simple Icons (CC0). Schrift: Inter (SIL OFL). Wetter: Open-Meteo.com (CC BY 4.0). Markenlogos gehören ihren Inhabern.", 13.dp, Modifier.padding(start = 22.dp, end = 22.dp, bottom = 30.dp), color = Soft, lines = 6, system = true)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoTile(ui: Ui, file: String, page: Int?) {
    val store = ui.store
    val name = store.photoName(file)
    val on = store.wallNameAt(page) == name && (page != null || store.pageWalls.isEmpty())
    val pic by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(java.io.File(store.ctx.filesDir, file).path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 })?.asImageBitmap() } }
    Box(Modifier.size(72.dp, 130.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x14FFFFFF)).border(if (on) 1.5.dp else 1.dp, if (on) Ice else Hair, RoundedCornerShape(18.dp))
        .combinedClickable(role = Role.Button, onLongClickLabel = "Foto löschen", onLongClick = { ui.buzz(); if (store.photoUsed(file)) ui.toast = "Dieses Foto ist gerade ein Hintergrund" else { store.deletePhoto(file); ui.toast = "Foto gelöscht" } }) { store.changeWall(name, page) }
        .semantics { contentDescription = "Eigenes Foto"; selected = on }) { pic?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
}

@Composable
private fun UpdateCard(ui: Ui) {
    val up = ui.store.updater
    val s = up.state
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().background(Color(0xFF1B1B20), RoundedCornerShape(26.dp)).border(1.dp, Hair, RoundedCornerShape(26.dp)).padding(22.dp)) {
        T("Onyx", 20.dp, w = 600, system = true)
        T("Version ${up.version}", 15.dp, color = Soft, system = true)
        T(when (s) {
            Update.Idle -> "Such auf GitHub nach einer neuen Version."
            Update.Checking -> "Suche läuft …"
            Update.Current -> "Du hast die neueste Version."
            is Update.Found -> "Version ${s.version} ist da (${"%.1f".format(java.util.Locale.GERMANY, s.size / 1e6)} MB)."
            is Update.Loading -> if (s.part < 1f) "Version ${s.version} lädt: ${(s.part * 100).toInt()} %" else "Bestätige jetzt die Installation."
            is Update.Failed -> s.text
        }, 15.dp, Modifier.padding(top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, lines = 3, system = true)
        if (s is Update.Loading && s.part < 1f) Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(Color(0x33FFFFFF))) { Box(Modifier.fillMaxWidth(s.part).fillMaxHeight().background(Color.White)) }
        else if (s is Update.Found) Button("Jetzt aktualisieren", true, Modifier.fillMaxWidth().padding(top = 14.dp)) { if (!up.install(s)) { ui.toast = "Erlaube Onyx das Installieren und tipp dann noch einmal"; ui.act.open(up.permission) } }
        else Button(if (s is Update.Checking) "Suche läuft …" else "Nach Updates suchen", s !is Update.Checking, Modifier.fillMaxWidth().padding(top = 14.dp)) { up.check() }
    }
}
