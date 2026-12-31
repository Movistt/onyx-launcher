package io.github.movistt.onyx

import kotlinx.coroutines.flow.collectLatest
import android.app.AlarmManager
import android.app.Application
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.*
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.*
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Collator
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

class OnyxApp : Application() {
    val store by lazy { Store(this) }
}

/** Leer: Android gibt laufende Medien nur an Apps mit diesem Zugriff heraus. */
class MusicAccess : NotificationListenerService()

class AppInfo(val key: String, val pkg: String, val label: String, val info: LauncherActivityInfo) {
    /** Bei jedem Update zieht die App in einen neuen Ordner um. Daran erkennt Onyx, dass ihr Symbol neu geladen werden muss. */
    val stamp: String = runCatching { info.applicationInfo.sourceDir }.getOrNull().orEmpty()
    val area by lazy { areaOf(pkg, runCatching { info.applicationInfo.category }.getOrDefault(-1)) }
}
class Weather(val temp: Int, val code: Int, val day: Boolean, val max: Int, val min: Int, val at: Long)
class City(val name: String, val detail: String, val lat: Double, val lon: Double)
class Event(val title: String, val whenText: String)
class Song(val title: String, val artist: String, val art: ImageBitmap?, val playing: Boolean, val pos: Long, val len: Long, val at: Long, val speed: Float)

enum class Own(val label: String, val wide: Boolean = false, val h: Int = 2) {
    TALL("Uhr: Glas", true, 3), ROUND("Uhr: Rund", true), SKY("Wetter: Frei", h = 1), STRIP("Wochenleiste", true, 1), AGENDA("Termine", true, 1), DOTS("Jahr in Punkten"), CLOCK("Uhr: Ziffern"), WORDS("Uhr: In Worten"), CAL("Kalender"), BAT("Akku"), WEATHER("Wetter"), PHOTO("Foto"), TIMER("Timer"),
    DAY("Tag und Status", true), WEEK("Wochentag", true), MUSIC("Musik", true), GEAR("Akku: Alle Geräte", true, 1);
    val w get() = if (wide) 4 else 2
    /** Mögliche Breiten und Höhen beim Ziehen am Rand. Was hier nicht steht, sieht nur in seiner einen Größe gut aus. */
    val spanW get() = when (this) { TALL, ROUND, AGENDA, CLOCK, WORDS, CAL, BAT, WEATHER, PHOTO, TIMER, GEAR -> 2..COLS; WEEK, STRIP -> 3..COLS; else -> w..w }
    val spanH get() = when (this) { TALL, ROUND, PHOTO -> 2..ROWS + 1; CLOCK, WORDS, CAL, BAT, WEATHER, TIMER -> 2..4; GEAR -> 1..2; else -> h..h }
    val clock get() = this == TALL || this == ROUND || this == CLOCK || this == WORDS
    /** Schwebt frei auf dem Hintergrund, ohne Glasfläche. */
    val bare get() = this == TALL || this == ROUND || this == SKY || this == STRIP || this == AGENDA
}

/** So viele eigene Hintergrundfotos bleiben gespeichert. */
private const val KEEP = 12

class Store(val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("onyx", Context.MODE_PRIVATE)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val timer = Countdown(ctx, prefs)
    val gear = Gear(ctx, scope) { items.any { it.kind == Kind.OWN && it.key == Own.GEAR.name } }
    val launcher: LauncherApps = ctx.getSystemService(LauncherApps::class.java)
    val widgets: AppWidgetManager = AppWidgetManager.getInstance(ctx)
    val host = AppWidgetHost(ctx, 1907)
    val updater by lazy { Updater(this) }

    var apps by mutableStateOf<List<AppInfo>>(emptyList()); private set
    var items by mutableStateOf(readItems()); private set
    /** Selbst gewählte Würfel im App-Menü. Ohne Eintrag sortiert Onyx die App ein. */
    var picks by mutableStateOf(readMap("areas")); private set
    var names by mutableStateOf(readMap("names")); private set
    var glyphs by mutableStateOf(readMap("glyphs")); private set
    var hidden by mutableStateOf(prefs.getStringSet("hidden", emptySet())!!.toSet()); private set
    /** Die zuletzt gezeigte Seite, damit sie auch bleibt, wenn Android Onyx im Hintergrund beendet. */
    var lastPage = prefs.getInt("page", 0); private set
    fun keepPage(p: Int) { if (p != lastPage) { lastPage = p; prefs.edit().putInt("page", p).apply() } }
    private var counts by mutableStateOf(readMap("counts"))
    var clear by mutableFloatStateOf(prefs.getFloat("clear", .45f)); private set
    var showNames by mutableStateOf(prefs.getBoolean("showNames", false)); private set
    var wallName by mutableStateOf(prefs.getString("wall", "Nebelberge")!!); private set
    var hint by mutableStateOf(prefs.getBoolean("hint", true)); private set
    var askedNotes = prefs.getBoolean("askedNotes", false); set(v) { field = v; prefs.edit().putBoolean("askedNotes", v).apply() }
    /** Eigene Hintergründe einzelner Seiten. Ohne Eintrag gilt wallName. */
    var pageWalls by mutableStateOf(readMap("pageWalls").mapKeys { it.key.toInt() }); private set
    /** Seiten, auf denen die Leiste unten ausgeblendet ist. */
    var bare by mutableStateOf(prefs.getStringSet("bare", emptySet())!!.mapNotNull { it.toIntOrNull() }.toSet()); private set
    fun dockOn(page: Int) = page !in bare
    /** Leere Seiten, die absichtlich angelegt wurden. Sobald etwas darauf liegt, sind es gewöhnliche Seiten. */
    var blank by mutableStateOf(prefs.getStringSet("blank", emptySet())!!.mapNotNull { it.toIntOrNull() }.toSet()); private set
    private fun keepBlank(s: Set<Int>) { if (s != blank) { blank = s; prefs.edit().putStringSet("blank", s.map { it.toString() }.toSet()).apply() } }
    /** Fügt an Stelle [at] eine leere Seite ein. Sie bekommt den Hintergrund der Seite [like], von der aus sie entsteht. */
    fun addPage(at: Int, like: Int) {
        val had = pageWalls[like]
        val empty = if (items.none { it.page == like }) blank + like else blank
        keepBare(bare.map { it.after(at) }.toSet())
        keepPageWalls(pageWalls.mapKeys { it.key.after(at) } + if (had != null) mapOf(at to had) else emptyMap())
        walls = walls?.let { WallSet(it.base, pageWalls, it.img) }
        keepBlank(empty.map { it.after(at) }.toSet() + at)
        update(items.map { if (it.page < 0) it else it.copy(page = it.page.after(at)) })
    }
    fun dropPage(page: Int) { keepBlank(blank - page); update(items) }
    /** Ohne Leiste hat die Seite unten eine Reihe mehr. Kommt die Leiste zurück, rückt auf, was dort lag. Gibt die Seite zurück, falls etwas auf eine andere musste. */
    fun showDock(page: Int, on: Boolean): Int? {
        keepBare(if (on) bare - page else bare + page)
        if (!on) return null
        val l = items.lift(page, bare)
        val away = l.filter { n -> n.page != page && items.any { it.id == n.id && it.page == page } }.maxOfOrNull { it.page }
        if (l != items) update(l)
        return away
    }
    private val makers = HashMap<Int, android.content.ComponentName>()
    private fun maker(wid: Int): android.content.ComponentName? = makers.getOrPut(wid) { runCatching { widgets.getAppWidgetInfo(wid)?.provider }.getOrNull() ?: return null }
    /** Zeigen beide dasselbe? Größe, Platz und Stil dürfen verschieden sein. */
    fun same(a: Item, b: Item): Boolean = a.kind == b.kind && when (a.kind) {
        Kind.APP -> a.key == b.key
        Kind.SHORT -> a.key == b.key && a.glyph == b.glyph
        Kind.FOLDER -> a.name == b.name && a.kids.toSet() == b.kids.toSet()
        Kind.OWN -> a.key == b.key || Own.valueOf(a.key).clock && Own.valueOf(b.key).clock
        Kind.EXT -> maker(a.wid).let { it != null && it == maker(b.wid) }
    }
    fun fits(page: Int, r: Int, c: Int, w: Int, h: Int, except: Long = -1) = items.fits(page, r, c, w, h, except, bare)
    private fun keepBare(s: Set<Int>) { if (s != bare) { bare = s; prefs.edit().putStringSet("bare", s.map { it.toString() }.toSet()).apply() } }
    private var walls by mutableStateOf<WallSet?>(null)
    /** Der Hintergrund der Seite, auf der Onyx öffnet. Solange er fehlt, ist der Start noch nicht zu sehen. */
    val wall get() = wallAt(lastPage.coerceIn(0, pages - 1))
    fun wallAt(p: Int) = walls?.at(p)
    /** Zu je zwei Hintergründen, wie der eine in den anderen übergeht. null heißt: verglichen und nicht ähnlich. */
    private var flows by mutableStateOf<Map<List<Any>, Flow?>>(emptyMap())
    private fun pairAt(s: WallSet, p: Int): List<Any>? {
        val (a, b) = s.nameAt(p) to s.nameAt(p + 1)
        val x = s.img[a] ?: return null
        // Erst wenn das Motiv beider Bilder gesucht ist, lohnt der Vergleich
        return if (a == b || !x.ready || s.img[b]?.ready != true) null else listOf(a, b, x.w, x.h)
    }
    /** Der Übergang von Seite p zur nächsten, falls sich ihre Hintergründe sehr ähnlich sind. */
    private val warps by derivedStateOf {
        val s = walls ?: return@derivedStateOf emptyMap()
        if (android.os.Build.VERSION.SDK_INT < 33) return@derivedStateOf emptyMap()
        (0 until pages - 1).mapNotNull { p -> pairAt(s, p)?.let { flows[it] }?.let { p to Warp(s.at(p)!!, s.at(p + 1)!!, it) } }.toMap()
    }
    fun warpAt(p: Int) = warps[p]
    private suspend fun compareWalls(s: WallSet, pages: Int) {
        // Vergleiche früherer Hintergründe brauchen nur Speicher
        val used = (0 until pages - 1).mapNotNull { pairAt(s, it) }.toSet()
        if (flows.keys.any { it !in used }) flows = flows.filterKeys { it in used }
        for (p in 0 until pages - 1) {
            val k = pairAt(s, p) ?: continue
            if (k in flows) continue
            val f = withContext(Dispatchers.Default) { runCatching { flowOf(s.at(p)!!, s.at(p + 1)!!, listOf(k[0], k[1]).all { it in Walls.mountains }) }.getOrNull() }
            flows = flows + (k to f)
        }
    }
    fun wallNameAt(p: Int?) = p?.let { pageWalls[it] } ?: wallName
    var depth by mutableStateOf(prefs.getBoolean("depth", true)); private set
    var iconTick by mutableIntStateOf(0); private set

    var now by mutableStateOf(Calendar.getInstance()); private set
    var battery by mutableIntStateOf(100); private set
    var charging by mutableStateOf(false); private set
    /** Zählt, wie oft das Handy ans Ladegerät kam, seit Onyx läuft. Hing es beim ersten Blick schon daran, zählt das nicht. */
    var plugs by mutableIntStateOf(0); private set
    private var charge: Boolean? = null
    var alarm by mutableStateOf<String?>(null); private set
    var city by mutableStateOf(prefs.getString("city", null)?.let { JSONObject(it) }?.let { City(it.getString("name"), "", it.getDouble("lat"), it.getDouble("lon")) }); private set
    var weather by mutableStateOf(prefs.getString("weather", null)?.let { JSONObject(it) }?.let { Weather(it.getInt("t"), it.getInt("c"), it.getBoolean("d"), it.getInt("max"), it.getInt("min"), it.getLong("at")) }); private set
    var events by mutableStateOf<List<Event>>(emptyList()); private set
    var agendaOk by mutableStateOf(false); private set
    var song by mutableStateOf<Song?>(null); private set
    var musicOk by mutableStateOf(false); private set
    var isDefault by mutableStateOf(true); private set

    /** Zählt hoch, wenn die Home-Taste gedrückt wird. */
    var homeTick by mutableIntStateOf(0)

    private val icons = Stock<ImageBitmap>()
    private var player: MediaController? = null
    private var weatherJob: Job? = null

    init {
        Glyphs.load(ctx)
        Brands.load(ctx)
        Digits.face = ctx.resources.getFont(R.font.inter)
        goCalm()
        // Bis 1.11.1 blieben Hintergründe von Seiten übrig, die es nicht mehr gibt
        if (pageWalls.keys.any { it >= pages }) keepPageWalls(pageWalls.filterKeys { it < pages })
        scope.launch { snapshotFlow { walls to pages }.collectLatest { (s, n) -> if (s != null) compareWalls(s, n) } }
        launcher.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(p: String, u: UserHandle) { if (u == Process.myUserHandle()) dropPackage(p); refreshApps() }
            override fun onPackageAdded(p: String, u: UserHandle) = refreshApps()
            override fun onPackageChanged(p: String, u: UserHandle) = refreshApps()
            override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = refreshApps()
            override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) = refreshApps()
        }, Handler(Looper.getMainLooper()))
        refreshApps()
    }

    // ---------- Apps

    private var listing: Job? = null
    private fun refreshApps() {
        // Nur die neueste Abfrage zählt, sonst könnte eine ältere, langsamere sie überschreiben
        listing?.cancel()
        listing = scope.launch {
            val um = ctx.getSystemService(UserManager::class.java)
            val list = withContext(Dispatchers.IO) {
                val order = Collator.getInstance(Locale.GERMAN)
                launcher.profiles.flatMap { u ->
                    val serial = um.getSerialNumberForUser(u)
                    runCatching { launcher.getActivityList(null, u) }.getOrDefault(emptyList()).map { AppInfo("${it.componentName.flattenToShortString()}#$serial", it.componentName.packageName, german(it), it) }
                }.sortedWith { a, b -> order.compare(a.label, b.label) }
            }
            apps = list
            if (list.isNotEmpty() && !prefs.getBoolean("seeded", false)) seed()
        }
    }

    /** App-Name auf Deutsch, auch wenn das Handy auf eine andere Sprache gestellt ist. */
    private fun german(i: LauncherActivityInfo): String = runCatching {
        val pm = ctx.packageManager
        val a = pm.getActivityInfo(i.componentName, 0)
        val res = if (a.labelRes != 0) a.labelRes else a.applicationInfo.labelRes
        val conf = android.content.res.Configuration(ctx.resources.configuration).apply { setLocale(Locale.GERMAN) }
        ctx.createPackageContext(i.componentName.packageName, 0).createConfigurationContext(conf).getString(res)
    }.getOrDefault("").ifBlank { i.label.toString() }

    fun app(key: String): AppInfo? = apps.firstOrNull { it.key == key } ?: apps.firstOrNull { it.pkg == key.substringBefore('/') && it.key.substringAfter('#') == key.substringAfter('#') }
    fun nameOf(a: AppInfo) = names[a.key] ?: if (a.label.equals("whatsapp", true)) "WhatsApp" else a.label
    fun glyphOf(a: AppInfo): String? = glyphs[a.key]?.takeIf { it.isNotEmpty() && it[0] != '@' }
    private fun lookOf(a: AppInfo) = when (glyphs[a.key]) { "@line" -> Look.LINE; "@gray" -> Look.GRAY; else -> Look.AUTO }
    /** Das zuletzt geladene Symbol, während eines Updates noch das alte. */
    fun cachedIcon(a: AppInfo) = icons.last(a.key)
    /** Dieselbe App nach dem neuesten Stand. Offene Menüs halten manchmal noch den von vor dem Update. */
    private fun latest(a: AppInfo) = apps.firstOrNull { it.key == a.key } ?: a
    fun iconReady(a: AppInfo) = latest(a).let { icons.fresh(it.key, it.stamp) }
    /** Solange eine App gerade aktualisiert wird, kennt Android nur sein eigenes Ersatzsymbol. Das merkt sich Onyx nicht. */
    fun loadIcon(old: AppInfo): ImageBitmap {
        val a = latest(old)
        val pm = ctx.packageManager
        return icons.get(a.key, a.stamp) {
            // Am Bild verglichen, denn Android erkennt sein eigenes Ersatzsymbol nicht in jeder Form wieder
            val robot = pm.defaultActivityIcon
            val own = sequenceOf(
                { a.info.getIcon(640) },
                { launcher.getActivityList(a.pkg, a.info.user).first { it.componentName == a.info.componentName }.getIcon(640) },
                { pm.getApplicationIcon(a.pkg) },
            ).firstNotNullOfOrNull { from -> runCatching { from() }.getOrNull()?.takeIf { !samePicture(it, robot) } }
            appLogo(own ?: robot, a.pkg, a.label, lookOf(a)).asImageBitmap() to (own != null)
        }
    }

    /** Erster Start: Uhr, Kalender und ein Dock mit den Standard-Apps des Handys. */
    private fun seed() {
        fun find(i: Intent) = ctx.packageManager.resolveActivity(i, 0)?.activityInfo?.packageName?.let { p -> apps.firstOrNull { it.pkg == p } }
        val dock = listOf(
            find(Intent(Intent.ACTION_DIAL)),
            find(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))),
            find(Intent(MediaStore.ACTION_IMAGE_CAPTURE)) ?: find(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) ?: apps.firstOrNull { glyphFor(it.pkg, it.label) == "camera" },
            find(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)) ?: apps.firstOrNull { glyphFor(it.pkg, it.label) in setOf("google-chrome-logo", "compass") },
        )
        update(calm(1) +
            dock.withIndex().filter { it.value != null }.distinctBy { it.value!!.key }.map { (i, a) -> Item(10L + i, Kind.APP, -1, 0, i, key = a!!.key) })
        prefs.edit().putBoolean("seeded", true).putBoolean("calm", true).apply()
    }

    private fun dropPackage(pkg: String) {
        // Wird die App nur aktualisiert, bleibt alles, wie es ist
        if (runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess) return
        val gone = { k: String -> k.substringBefore('/') == pkg }
        update(items.filterNot { (it.kind == Kind.APP || it.kind == Kind.SHORT) && gone(it.key) }.map { if (it.kind == Kind.FOLDER) it.copy(kids = it.kids.filterNot(gone)) else it })
    }

    val onHome: Set<String> get() = items.flatMap { if (it.kind == Kind.FOLDER) it.kids else if (it.kind == Kind.APP) listOf(it.key) else emptyList() }.toSet()

    fun uses(a: AppInfo) = counts[a.key]?.toIntOrNull() ?: 0
    /** Am häufigsten geöffnete Apps, am Anfang danach die vom Start. */
    fun often(): List<AppInfo> {
        val seen = apps.filter { it.key !in hidden }
        return (seen.filter { uses(it) > 0 }.sortedByDescending { uses(it) } + onHome.mapNotNull { app(it) }.filter { it.key !in hidden }).distinct().take(12)
    }
    /** Welche App bei welcher Eingabe geöffnet wurde. Beim nächsten Mal steht sie dort ganz oben. Bleibt auf dem Handy. */
    private var taught = readMap("taught")
    fun teach(query: String, key: String) { val q = plain(query.trim()); if (q.isEmpty() || taught[q] == key) return; taught = (taught - q + (q to key)).entries.toList().takeLast(200).associate { it.toPair() }; saveMap("taught", taught) }
    fun isTaught(query: String, key: String) = taught[plain(query.trim())] == key
    fun termOf(a: AppInfo) = Term(nameOf(a), tagsOf(a.pkg, a.label) + a.label + cubeName(cubeOf(a)))
    fun count(key: String) { counts = counts + (key to ((counts[key]?.toIntOrNull() ?: 0) + 1).toString()); saveMap("counts", counts) }
    /** Selbst vergebene Namen der Würfel. Was mit „own“ beginnt, ist ein selbst angelegter. */
    var cubeNames by mutableStateOf(readMap("cubeNames")); private set
    private val ownCubes get() = cubeNames.keys.filter { isOwn(it) }
    /** Alle Würfel der Reihe nach, auch die gerade leeren. */
    var cubeOrder by mutableStateOf(prefs.getString("cubeOrder", "")!!.split(',').filter { it in CUBES || it in cubeNames }.let { l -> l + (CUBES + ownCubes).filter { it !in l } }); private set
    fun isOwn(id: String) = id.startsWith("own")
    fun cubeName(id: String) = cubeNames[id] ?: if (id == OFTEN) "Oft benutzt" else Area.entries.firstOrNull { it.name == id }?.label ?: "Würfel"
    private fun keepOrder(l: List<String>) { cubeOrder = l; prefs.edit().putString("cubeOrder", l.joinToString(",")).apply() }

    private fun cubeOf(a: AppInfo) = picks[a.key]?.takeIf { it in cubeOrder } ?: a.area.name
    /** Alle Würfel mit ihren Apps. Selbst befüllte bleiben auch mit einer einzigen App stehen. */
    fun cubes(): List<Pair<String, List<AppInfo>>> = apps.filter { it.key !in hidden }.let { l -> cubes(l, cubeOrder, l.filter { it.key in picks }.map { cubeOf(it) }.toSet(), ownCubes) { cubeOf(it) } }
    /** Dasselbe samt „Oft benutzt“, so wie das App-Menü sie zeigt. */
    fun tiles(): List<Pair<String, List<AppInfo>>> = (listOf(OFTEN to often()).filter { it.second.isNotEmpty() } + cubes()).sortedBy { cubeOrder.indexOf(it.first) }
    /** Legt eine App in einen Würfel, null sortiert sie wieder automatisch ein. */
    fun place(key: String, cube: String?) { picks = if (cube == null) picks - key else picks + (key to cube); saveMap("areas", picks) }
    /** Füllt einen Würfel mit genau diesen Apps. Abgewählte gehen an ihren üblichen Platz zurück oder zu „Weitere“. */
    fun fill(cube: String, keys: Set<String>) {
        val had = cubes().firstOrNull { it.first == cube }?.second.orEmpty().map { it.key }.toSet()
        for (k in keys - had) place(k, cube)
        for (k in had - keys) app(k)?.let { place(k, if (it.area.name == cube) Area.MORE.name else null) }
    }
    /** Neuer Würfel, gleich vorn nach „Oft benutzt“. Gibt seine Kennung zurück. */
    fun newCube(name: String): String {
        val id = "own${System.currentTimeMillis()}"
        cubeNames = cubeNames + (id to name.trim().ifEmpty { "Neuer Würfel" })
        saveMap("cubeNames", cubeNames)
        val at = if (cubeOrder.first() == OFTEN) 1 else 0
        keepOrder(cubeOrder.take(at) + id + cubeOrder.drop(at))
        return id
    }
    /** Leer heißt: wieder der übliche Name, ein eigener Würfel behält dann seinen. */
    fun nameCube(id: String, name: String) { cubeNames = if (name.isNotBlank()) cubeNames + (id to name.trim()) else if (isOwn(id)) cubeNames else cubeNames - id; saveMap("cubeNames", cubeNames) }
    /** Löscht einen eigenen Würfel. Seine Apps sortiert Onyx wieder automatisch ein. */
    fun dropCube(id: String) {
        if (!isOwn(id)) return
        picks = picks.filterValues { it != id }; saveMap("areas", picks)
        cubeNames = cubeNames - id; saveMap("cubeNames", cubeNames)
        keepOrder(cubeOrder - id)
    }
    fun arrangeCubes(shown: List<String>) = keepOrder(arrange(cubeOrder, shown))

    fun rename(key: String, n: String) { names = if (n.isBlank()) names - key else names + (key to n.trim()); saveMap("names", names) }
    fun setGlyph(key: String, g: String?) { glyphs = if (g == null) glyphs - key else glyphs + (key to g); saveMap("glyphs", glyphs); icons.remove(key); iconTick++ }
    fun hide(key: String, on: Boolean) {
        hidden = if (on) hidden + key else hidden - key
        prefs.edit().putStringSet("hidden", hidden).apply()
        if (on) takeOff(setOf(key))
    }

    // ---------- Start

    val pages: Int get() = maxOf(1, maxOf(items.maxOfOrNull { it.page } ?: 0, blank.maxOrNull() ?: 0) + 1)

    fun update(l: List<Item>) {
        // Ordner mit nur einer App lösen sich auf, leere verschwinden
        val clean = l.mapNotNull { if (it.kind != Kind.FOLDER) it else when (it.kids.size) { 0 -> null; 1 -> it.copy(kind = Kind.APP, key = it.kids[0], kids = emptyList(), name = "", glyph = ""); else -> it } }.let { kept ->
            // Fällt eine leere Seite weg, wandern Hintergründe und ausgeblendete Leisten der folgenden Seiten mit
            val free = blank.filter { p -> kept.none { it.page == p } }.toSet()
            val used = kept.used(free)
            if (used.isNotEmpty() && (used != used.indices.toList() || pageWalls.keys.any { it !in used })) {
                keepPageWalls(pageWalls.filterKeys { it in used }.mapKeys { used.indexOf(it.key) })
                walls = walls?.let { WallSet(it.base, pageWalls, it.img) }
            }
            keepBare(bare.compact(used))
            keepBlank(free.compact(used))
            kept.compact(used)
        }
        val lost = items.filter { o -> o.kind == Kind.EXT && clean.none { it.wid == o.wid } }
        val gone = items.filter { o -> o.kind == Kind.SHORT && clean.none { it.id == o.id } }
        val pics = items.filter { o -> o.kind == Kind.OWN && o.key == Own.PHOTO.name && o.name.isNotEmpty() && clean.none { it.name == o.name } }
        items = clean
        lost.forEach { host.deleteAppWidgetId(it.wid) }
        gone.forEach { shortFile(it).delete() }
        pics.forEach { File(ctx.filesDir, it.name).delete() }
        gone.mapNotNull { app(it.key) }.distinct().forEach { pin(it) }
        prefs.edit().putString("items", JSONArray(clean.map { i ->
            JSONObject().put("id", i.id).put("kind", i.kind.name).put("p", i.page).put("r", i.r).put("c", i.c).put("w", i.w).put("h", i.h)
                .put("key", i.key).put("kids", JSONArray(i.kids)).put("name", i.name).put("glyph", i.glyph).put("wid", i.wid)
        }).toString()).apply()
    }

    private fun readItems(): List<Item> = runCatching {
        val a = JSONArray(prefs.getString("items", "[]"))
        // Ein unlesbarer Eintrag darf nicht den ganzen Start kosten
        (0 until a.length()).mapNotNull { n -> runCatching { a.getJSONObject(n).let { o ->
            val k = o.getJSONArray("kids")
            Item(o.getLong("id"), Kind.valueOf(o.getString("kind")), o.getInt("p"), o.getInt("r"), o.getInt("c"), o.getInt("w"), o.getInt("h"), o.getString("key"), List(k.length()) { k.getString(it) }, o.getString("name"), o.getString("glyph"), o.getInt("wid")).also { if (it.kind == Kind.OWN) Own.valueOf(it.key) }
        } }.getOrNull() }
    }.getOrDefault(emptyList())

    fun newId() = (items.maxOfOrNull { it.id } ?: 100L).coerceAtLeast(100L) + 1

    /** Legt Apps der Reihe nach auf die nächsten freien Felder. Gibt die Seite der letzten zurück. */
    fun addApps(keys: List<String>, page: Int, to: List<Item> = items): Int {
        var l = to
        // Passen nicht alle auf eine reine Widget-Seite, bleiben sie zusammen und starten auf der nächsten
        val open = (0 until bare.rows(page)).sumOf { r -> (0 until COLS).count { c -> l.fits(page, r, c, 1, 1, bare = bare) } }
        val from = if (open < keys.size && l.none { it.page == page && it.kind != Kind.OWN && it.kind != Kind.EXT }) page + 1 else page
        var last = from
        for (k in keys) { val (p, r, c) = l.free(from, 1, 1, bare); l = l + Item((l.maxOfOrNull { it.id } ?: 100L) + 1, Kind.APP, p, r, c, key = k); last = p }
        update(l)
        return last.coerceAtMost(pages - 1)
    }
    fun addWidget(page: Int, kind: Kind, w: Int, h: Int, key: String = "", wid: Int = 0, name: String = "", glyph: String = ""): Int {
        val (p, r, c) = items.free(page, w, h, bare)
        update(items + Item(newId(), kind, p, r, c, w, h, key = key, wid = wid, name = name, glyph = glyph))
        if (key == Own.GEAR.name) gear.read()
        return p.coerceAtMost(pages - 1)
    }

    // ---------- Funktionen einer App als Widget

    fun shortFile(i: Item) = File(ctx.filesDir, "short_${i.id}.png")

    /** Legt eine App-Funktion auf den Start und merkt sich ihr Bild. Angeheftet bleibt sie gültig, auch wenn die App sie später nicht mehr vorschlägt. */
    fun addShort(a: AppInfo, id: String, text: String, icon: Bitmap?, page: Int): Int {
        val f = shortFile(Item(newId(), Kind.SHORT, 0, 0, 0))
        f.delete()
        if (icon != null) runCatching { f.outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return addWidget(page, Kind.SHORT, 2, 1, key = a.key, name = text, glyph = id).also { pin(a) }
    }
    private fun pin(a: AppInfo) { runCatching { launcher.pinShortcuts(a.pkg, items.filter { it.kind == Kind.SHORT && app(it.key)?.let { o -> o.pkg == a.pkg && o.info.user == a.info.user } == true }.map { it.glyph }.distinct(), a.info.user) } }

    fun takeOff(keys: Set<String>) = update(items.filterNot { it.kind == Kind.APP && it.key in keys }.map { if (it.kind == Kind.FOLDER) it.copy(kids = it.kids - keys) else it })
    fun remove(ids: Set<Long>) = update(items.filterNot { it.id in ids })
    fun replace(i: Item) = update(items.map { if (it.id == i.id) i else it })

    fun merge(ids: Collection<Long>, at: Item) {
        val l = ids.mapNotNull { id -> items.firstOrNull { it.id == id } }.filter { it.kind == Kind.APP || it.kind == Kind.FOLDER }
        val into = l.firstOrNull { it.kind == Kind.FOLDER }
        update(items.filterNot { it.id in ids } + Item(at.id, Kind.FOLDER, at.page, at.r, at.c, kids = l.flatMap { if (it.kind == Kind.FOLDER) it.kids else listOf(it.key) }.distinct(), name = into?.name ?: "Ordner", glyph = into?.glyph ?: "folder-open"))
    }
    fun dissolve(f: Item) { addApps(f.kids, maxOf(0, f.page), items - f) }
    fun moveTo(ids: Set<Long>, page: Int): Int {
        var l = items.filterNot { it.id in ids }
        var last = page
        items.filter { it.id in ids }.forEach { i -> val (p, r, c) = l.free(page, 1, 1, bare); l = l + i.copy(page = p, r = r, c = c); last = p }
        update(l)
        return last.coerceAtMost(pages - 1)
    }

    private fun calm(from: Long) = listOf(
        Item(from, Kind.OWN, 0, 0, 0, 4, 3, key = Own.TALL.name), Item(from + 1, Kind.OWN, 0, 3, 0, 2, 1, key = Own.SKY.name),
        Item(from + 2, Kind.OWN, 0, 4, 0, 4, 1, key = Own.STRIP.name), Item(from + 3, Kind.OWN, 0, 5, 0, 4, 1, key = Own.AGENDA.name))

    /** Version 1.2: neue ruhige erste Seite. Alles, was vorher da war, rückt eine Seite weiter, nur Uhr, Kalender und Wetter werden ersetzt. */
    private fun goCalm() {
        if (prefs.getBoolean("calm", false)) return
        prefs.edit().putBoolean("calm", true).apply()
        if (!prefs.getBoolean("seeded", false)) return
        val old = setOf(Own.TALL, Own.ROUND, Own.CLOCK, Own.WORDS, Own.CAL, Own.WEATHER).map { it.name }
        val rest = items.filterNot { it.page == 0 && it.kind == Kind.OWN && it.key in old }
        val up = rest.filter { it.page == 0 }.minOfOrNull { it.r } ?: 0
        update(calm(newId()) + rest.map { if (it.page < 0) it else it.copy(page = it.page + 1, r = if (it.page == 0) it.r - up else it.r) })
        if (wallName == "Nacht") { wallName = "Nebelberge"; prefs.edit().putString("wall", wallName).apply() }
        if (clear == .65f) changeClear(.45f)
    }

    /** Nächster Uhr-Stil. Die breite Uhr sucht sich bei Platzmangel ein freies Feld. */
    fun nextClock(i: Item) {
        val next = when (Own.valueOf(i.key)) { Own.TALL -> Own.ROUND; Own.ROUND -> Own.CLOCK; Own.CLOCK -> Own.WORDS; else -> Own.TALL }
        val rest = items - i
        val (p, r, c) = if (rest.fits(i.page, i.r, i.c, next.w, next.h, bare = bare)) Triple(i.page, i.r, i.c) else if (rest.fits(i.page, i.r, 0, next.w, next.h, bare = bare)) Triple(i.page, i.r, 0) else rest.free(i.page, next.w, next.h, bare)
        update(rest + i.copy(key = next.name, w = next.w, h = next.h, page = p, r = r, c = c))
    }

    // ---------- Einstellungen

    fun changeClear(v: Float) { clear = v; prefs.edit().putFloat("clear", v).apply() }
    fun changeNames(v: Boolean) { showNames = v; prefs.edit().putBoolean("showNames", v).apply() }
    fun hintDone() { hint = false; prefs.edit().putBoolean("hint", false).apply() }

    private var size = 0 to 0
    private var wallJob: Job? = null
    fun screen(w: Int, h: Int) { if (w > 0 && h > 0 && size != w to h) { size = w to h; loadWall() } }
    fun changeDepth(v: Boolean) { depth = v; prefs.edit().putBoolean("depth", v).apply() }
    /** page = null gilt für alle Seiten. */
    fun changeWall(n: String, page: Int? = null) {
        if (page == null) { wallName = n; prefs.edit().putString("wall", n).apply(); keepPageWalls(emptyMap()) }
        else keepPageWalls(if (n == wallName) pageWalls - page else pageWalls + (page to n))
        // Frühere Fotos bleiben zum Zurückholen, nur die ältesten unbenutzten gehen
        listPhotos().drop(KEEP).filterNot { photoUsed(it) }.forEach { File(ctx.filesDir, it).delete() }
        photos = listPhotos()
        loadWall()
    }

    /** Eigene Fotos als Dateinamen, neueste zuerst. */
    var photos by mutableStateOf(listPhotos()); private set
    private fun listPhotos() = ctx.filesDir.listFiles { f -> f.name.startsWith("wall_") && f.name.endsWith(".jpg") }.orEmpty().sortedByDescending { it.lastModified() }.map { it.name }
    fun photoName(file: String) = if (file == "wall_photo.jpg") "Foto" else "Foto/$file"
    fun photoUsed(file: String) = photoName(file).let { it == wallName || it in pageWalls.values }
    fun deletePhoto(file: String) { if (!photoUsed(file)) { File(ctx.filesDir, file).delete(); photos = listPhotos() } }
    private fun keepPageWalls(m: Map<Int, String>) {
        pageWalls = m
        saveMap("pageWalls", m.mapKeys { it.key.toString() })
    }
    private fun loadWall() {
        val (w, h) = size
        if (w == 0) return
        val base = wallName
        val own = pageWalls
        // In anderer Größe wird neu geladen, bis dahin bleiben die alten Bilder stehen
        val have = walls?.img.orEmpty().filterValues { it.w == w && it.h == h }
        wallJob?.cancel()
        wallJob = scope.launch {
            val names = (listOf(own[lastPage.coerceIn(0, pages - 1)] ?: base, own[0] ?: base) + own.values + base).distinct()
            val img = have.filterKeys { it in names }.toMutableMap()
            // Jedes Bild erscheint, sobald es geladen ist, das der Seite, auf der Onyx öffnet, zuerst
            for (n in names) if (n !in img) { img[n] = withContext(Dispatchers.Default) { Walls.load(ctx, n, w, h) }; walls = WallSet(base, own, img.toMap()) }
            walls = WallSet(base, own, img.toMap())
            for (n in names) img[n]?.takeIf { !it.ready }?.let { x -> img[n] = withContext(Dispatchers.Default) { Walls.withMask(ctx, n, x) }; walls = WallSet(base, own, img.toMap()) }
        }
    }
    fun photoWall(u: Uri, page: Int?, fail: () -> Unit) = scope.launch {
        val n = "Foto/wall_${System.currentTimeMillis()}.jpg"
        if (withContext(Dispatchers.IO) { Walls.importPhoto(ctx, u, Walls.photoFile(ctx, n), true) }) changeWall(n, page) else fail()
    }
    fun photoFor(id: Long, u: Uri, fail: () -> Unit) = scope.launch {
        val f = File(ctx.filesDir, "photo_${id}_${System.currentTimeMillis()}.jpg")
        if (withContext(Dispatchers.IO) { Walls.importPhoto(ctx, u, f, false) }) items.firstOrNull { it.id == id }?.let { o ->
            if (o.name.isNotEmpty()) File(ctx.filesDir, o.name).delete()
            replace(o.copy(name = f.name))
        } ?: f.delete() else fail()
    }

    // ---------- Uhr, Akku, Wecker, Musik, Wetter

    private val clockRx = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { tick() } }
    private val batteryRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            battery = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / scale
            charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (charging && charge == false) plugs++
            charge = charging
        }
    }
    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }
    private val playerCb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(s: PlaybackState?) = readSong()
        override fun onMetadataChanged(m: MediaMetadata?) = readSong()
        override fun onSessionDestroyed() { player = null; readSong() }
    }

    private var seen = -1
    fun start() {
        tick()
        // Falls Onyx ein Update im Hintergrund nicht mitbekommen hat
        runCatching { ctx.packageManager.getChangedPackages(maxOf(seen, 0)) }.getOrNull().let { if (it != null && seen >= 0) refreshApps(); seen = it?.sequenceNumber ?: maxOf(seen, 0) }
        ctx.registerReceiver(clockRx, IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_DATE_CHANGED) })
        ctx.registerReceiver(batteryRx, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        gear.start()
        runCatching { host.startListening() }
        isDefault = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName == ctx.packageName
        val me = ComponentName(ctx, MusicAccess::class.java)
        musicOk = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty().split(':').any { ComponentName.unflattenFromString(it) == me }
        if (musicOk) runCatching {
            val m = ctx.getSystemService(MediaSessionManager::class.java)
            m.addOnActiveSessionsChangedListener(sessions, me)
            pick(m.getActiveSessions(me))
        }
    }
    fun stop() {
        runCatching { ctx.unregisterReceiver(clockRx) }
        runCatching { ctx.unregisterReceiver(batteryRx) }
        gear.stop()
        runCatching { host.stopListening() }
        runCatching { ctx.getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessions) }
        player?.unregisterCallback(playerCb)
        player = null
    }
    private fun tick() {
        val day = now[Calendar.DAY_OF_YEAR]
        now = Calendar.getInstance()
        // Neuer Tag: Das Kalender-Symbol zeigt das Datum und wird neu gezeichnet
        if (now[Calendar.DAY_OF_YEAR] != day) { apps.filter { glyphFor(it.pkg, it.label) == "calendar-dots" }.forEach { icons.remove(it.key) }; iconTick++ }
        alarm = ctx.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime?.takeIf { it - System.currentTimeMillis() < 86_400_000 }?.let { t -> Calendar.getInstance().apply { timeInMillis = t }.let { "%d:%02d".format(it[Calendar.HOUR_OF_DAY], it[Calendar.MINUTE]) } }
        refreshWeather()
        readAgenda()
    }

    /** Die nächsten zwei Termine der kommenden 14 Tage aus dem Kalender des Handys. */
    fun readAgenda() {
        agendaOk = ctx.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!agendaOk) { events = emptyList(); return }
        scope.launch { events = withContext(Dispatchers.IO) { runCatching { nextEvents() }.getOrDefault(emptyList()) } }
    }
    private fun nextEvents(): List<Event> {
        val t = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().appendPath((t - 86_400_000).toString()).appendPath((t + 14 * 86_400_000L).toString()).build()
        val rows = mutableListOf<Triple<Long, Boolean, String>>()
        ctx.contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY), CalendarContract.Instances.VISIBLE + "=1 AND " + CalendarContract.Instances.SELF_ATTENDEE_STATUS + "!=" + CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED, null, null)?.use { c ->
            while (c.moveToNext()) {
                val all = c.getInt(3) == 1
                // ganztägige Termine stehen in UTC im Kalender
                fun local(x: Long) = if (all) x - java.util.TimeZone.getDefault().getOffset(x) else x
                if (local(c.getLong(2)) > t) rows += Triple(local(c.getLong(1)), all, c.getString(0).orEmpty().ifBlank { "Ohne Titel" })
            }
        }
        val today = Calendar.getInstance()
        return rows.sortedBy { it.first }.take(2).map { (at, all, title) ->
            val d = Calendar.getInstance().apply { timeInMillis = at }
            val next = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
            fun same(a: Calendar, b: Calendar) = a[Calendar.YEAR] == b[Calendar.YEAR] && a[Calendar.DAY_OF_YEAR] == b[Calendar.DAY_OF_YEAR]
            Event(title, (if (at <= t || same(d, today)) "Heute" else if (same(d, next)) "Morgen" else d.de("EEEE, d. MMMM")) + if (all) ", ganztägig" else ", " + d.de("HH:mm"))
        }
    }

    /** Legt den aktuellen Hintergrund auf den Sperrbildschirm. */
    fun lockWall(page: Int, done: (Boolean) -> Unit) {
        val b = wallAt(page)?.sharp ?: return
        scope.launch { done(withContext(Dispatchers.IO) { runCatching { android.app.WallpaperManager.getInstance(ctx).setBitmap(b.asAndroidBitmap(), null, true, android.app.WallpaperManager.FLAG_LOCK) }.isSuccess }) }
    }

    private fun pick(l: List<MediaController>?) {
        player?.unregisterCallback(playerCb)
        player = l?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l?.firstOrNull { it.metadata != null }
        player?.registerCallback(playerCb)
        readSong()
    }
    private var artOf: Bitmap? = null
    private var art: ImageBitmap? = null
    private fun readSong() {
        val m = player?.metadata
        val s = player?.playbackState
        song = if (m == null) null else {
            val b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            if (b !== artOf) { artOf = b; art = b?.asImageBitmap() }
            Song(m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "Ohne Titel", m.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(), art,
                s?.state == PlaybackState.STATE_PLAYING, s?.position ?: 0, m.getLong(MediaMetadata.METADATA_KEY_DURATION), s?.lastPositionUpdateTime ?: 0, s?.playbackSpeed ?: 1f)
        }
    }
    fun music(step: Int) = player?.transportControls?.run { when { step < 0 -> skipToPrevious(); step > 0 -> skipToNext(); song?.playing == true -> pause(); else -> play() } }
    fun playerIntent(): Intent? = player?.packageName?.let { ctx.packageManager.getLaunchIntentForPackage(it) }

    internal suspend fun get(url: String): JSONObject = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        try { JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    }
    /** null = keine Verbindung */
    suspend fun findCity(q: String): List<City>? = try {
        val a = get("https://geocoding-api.open-meteo.com/v1/search?count=6&language=de&name=" + URLEncoder.encode(q.trim(), "UTF-8")).optJSONArray("results") ?: JSONArray()
        List(a.length()) { i -> a.getJSONObject(i).let { City(it.getString("name"), listOf(it.optString("admin1"), it.optString("country")).filter(String::isNotBlank).joinToString(", "), it.getDouble("latitude"), it.getDouble("longitude")) } }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    fun changeCity(c: City) {
        city = c
        weather = null
        prefs.edit().putString("city", JSONObject().put("name", c.name).put("lat", c.lat).put("lon", c.lon).toString()).remove("weather").apply()
        weatherJob?.cancel()
        weatherJob = null
        refreshWeather()
    }
    private fun refreshWeather() {
        val c = city ?: return
        if (weatherJob?.isActive == true || System.currentTimeMillis() - (weather?.at ?: 0) < 30 * 60_000) return
        weatherJob = scope.launch {
            try {
                val o = get("https://api.open-meteo.com/v1/forecast?latitude=${c.lat}&longitude=${c.lon}&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1")
                val n = o.getJSONObject("current")
                val d = o.getJSONObject("daily")
                val w = Weather(n.getDouble("temperature_2m").roundToInt(), n.getInt("weather_code"), n.getInt("is_day") == 1, d.getJSONArray("temperature_2m_max").getDouble(0).roundToInt(), d.getJSONArray("temperature_2m_min").getDouble(0).roundToInt(), System.currentTimeMillis())
                weather = w
                prefs.edit().putString("weather", JSONObject().put("t", w.temp).put("c", w.code).put("d", w.day).put("max", w.max).put("min", w.min).put("at", w.at).toString()).apply()
            } catch (e: CancellationException) { throw e } catch (_: Exception) { /* offline: alter Wert bleibt, nächster Versuch in einer Minute */ }
        }
    }

    private fun readMap(k: String): Map<String, String> = runCatching { JSONObject(prefs.getString(k, "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.getOrDefault(emptyMap())
    private fun saveMap(k: String, m: Map<String, String>) = prefs.edit().putString(k, JSONObject(m).toString()).apply()
}
