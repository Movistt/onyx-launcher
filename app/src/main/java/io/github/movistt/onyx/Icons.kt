package io.github.movistt.onyx

import android.content.Context
import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.PathParser
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Linien-Symbole aus Phosphor Icons, abgelegt als „Name<TAB>Pfad“. */
object Glyphs {
    private lateinit var raw: Map<String, String>
    private val cache = ConcurrentHashMap<String, Path>()
    fun load(ctx: Context) {
        raw = ctx.assets.open("glyphs.txt").bufferedReader().useLines { l -> l.associate { it.substringBefore('\t') to it.substringAfter('\t') } }
    }
    val names: List<String> get() = raw.keys.filter { !it.endsWith("-fill") }
    fun path(name: String): Path? = cache[name] ?: raw[name]?.let { d -> PathParser().parsePathString(d).toPath().also { cache[name] = it } }
}

private val BY_PACKAGE: Map<String, String> = mapOf(
    "phone" to "com.google.android.dialer com.android.dialer com.samsung.android.dialer com.nothing.dialer",
    "chat-teardrop-dots" to "com.google.android.apps.messaging com.android.messaging com.samsung.android.messaging com.android.mms org.thoughtcrime.securesms",
    "camera" to "com.nothing.camera com.google.android.GoogleCamera com.android.camera com.android.camera2 com.sec.android.app.camera",
    "whatsapp-logo" to "com.whatsapp com.whatsapp.w4b",
    "instagram-logo" to "com.instagram.android com.instagram.lite",
    "threads-logo" to "com.instagram.barcelona",
    "tiktok-logo" to "com.zhiliaoapp.musically com.ss.android.ugc.trill",
    "snapchat-logo" to "com.snapchat.android",
    "discord-logo" to "com.discord",
    "telegram-logo" to "org.telegram.messenger org.telegram.messenger.web org.thunderdog.challegram",
    "messenger-logo" to "com.facebook.orca",
    "facebook-logo" to "com.facebook.katana com.facebook.lite",
    "x-logo" to "com.twitter.android",
    "reddit-logo" to "com.reddit.frontpage",
    "pinterest-logo" to "com.pinterest",
    "linkedin-logo" to "com.linkedin.android",
    "spotify-logo" to "com.spotify.music com.spotify.lite",
    "soundcloud-logo" to "com.soundcloud.android",
    "youtube-logo" to "com.google.android.youtube app.revanced.android.youtube",
    "music-notes" to "com.google.android.apps.youtube.music com.apple.android.music deezer.android.app com.amazon.mp3",
    "film-slate" to "com.netflix.mediaclient com.amazon.avod.thirdpartyclient com.disney.disneyplus",
    "television" to "de.zdf.android.mediathek de.swr.ard.avp.mobile.android.phone de.rtli.tvnow tv.waipu.app com.zattoo.player com.google.android.videos",
    "twitch-logo" to "tv.twitch.android.app",
    "google-chrome-logo" to "com.android.chrome com.chrome.beta",
    "compass" to "org.mozilla.firefox com.brave.browser com.opera.browser com.microsoft.emmx com.duckduckgo.mobile.android com.sec.android.app.sbrowser org.chromium.webview_shell",
    "google-logo" to "com.google.android.googlequicksearchbox",
    "envelope-simple" to "com.google.android.gm com.microsoft.office.outlook de.gmx.mobile.android.mail de.web.mobile.android.mail com.samsung.android.email.provider",
    "map-trifold" to "com.google.android.apps.maps com.waze net.osmand",
    "google-photos-logo" to "com.google.android.apps.photos",
    "images" to "com.nothing.gallery com.sec.android.gallery3d com.android.gallery3d com.google.android.apps.photosgo",
    "google-drive-logo" to "com.google.android.apps.docs",
    "calendar-dots" to "com.google.android.calendar com.android.calendar com.samsung.android.calendar",
    "google-play-logo" to "com.android.vending",
    "storefront" to "org.fdroid.fdroid com.aurora.store com.sec.android.app.samsungapps",
    "paypal-logo" to "com.paypal.android.p2pmobile",
    "amazon-logo" to "com.amazon.mShop.android.shopping",
    "train-simple" to "de.hafas.android.db de.bahn.dbnav",
    "open-ai-logo" to "com.openai.chatgpt",
    "asterisk" to "com.anthropic.claude",
    "sparkle" to "com.google.android.apps.bard",
    "github-logo" to "com.github.android",
    "gear-six" to "com.android.settings",
    "clock" to "com.google.android.deskclock com.android.deskclock com.nothing.clock com.sec.android.app.clockpackage",
    "calculator" to "com.google.android.calculator com.android.calculator2 com.nothing.calculator com.sec.android.app.popupcalculator",
    "user-circle" to "com.google.android.contacts com.android.contacts com.samsung.android.app.contacts",
    "folder-simple" to "com.google.android.apps.nbu.files com.google.android.documentsui com.android.documentsui com.sec.android.app.myfiles",
    "cloud-sun" to "com.nothing.weather com.google.android.apps.weather de.dwd.warnapp",
    "microphone" to "com.nothing.soundrecorder com.google.android.apps.recorder com.sec.android.app.voicenote",
    "note-pencil" to "com.google.android.keep com.nothing.notes com.samsung.android.app.notes",
    "video-camera" to "com.google.android.apps.tachyon us.zoom.videomeetings com.google.android.apps.meetings",
    "translate" to "com.google.android.apps.translate com.deepl.mobiletranslator",
    "wallet" to "com.google.android.apps.walletnfcrel",
    "house-line" to "com.google.android.apps.chromecast.app",
    "headphones" to "com.nothing.smartcenter",
    "microsoft-teams-logo" to "com.microsoft.teams",
    "notion-logo" to "notion.id",
    "steam-logo" to "com.valvesoftware.android.steam.community",
    "dropbox-logo" to "com.dropbox.android",
    "slack-logo" to "com.Slack",
    "shield-check" to "com.google.android.apps.safetyhub com.google.android.apps.authenticator2 com.azure.authenticator",
    "bank" to "com.starfinanz.smob.android.sfinanzstatus de.number26.android de.ingdiba.bankingapp de.commerzbanking.mobil de.traderepublic.app com.revolut.revolut",
    "bicycle" to "com.strava",
    "book-open-text" to "com.duolingo com.amazon.kindle",
    "shopping-cart" to "com.lidl.eci.lidlplus de.rewe.app.mobile de.edeka.app.android com.ebay.kleinanzeigen com.ebay.mobile de.zalando.mobile com.einnovation.temu com.zzkko",
    "pizza" to "com.yopeso.lieferando com.ubercab.eats",
    "car" to "com.ubercab ee.mtakso.client com.google.android.projection.gearhead",
    "heartbeat" to "com.google.android.apps.fitness com.google.android.apps.healthdata",
    "game-controller" to "com.google.android.play.games com.mojang.minecraftpe com.roblox.client com.supercell.clashroyale com.supercell.brawlstars com.supercell.clashofclans",
).flatMap { (g, p) -> p.split(' ').map { it to g } }.toMap()

private val BY_LABEL = mapOf(
    "telefon" to "phone", "phone" to "phone", "nachrichten" to "chat-teardrop-dots", "messages" to "chat-teardrop-dots", "kamera" to "camera", "camera" to "camera",
    "galerie" to "images", "gallery" to "images", "wetter" to "cloud-sun", "weather" to "cloud-sun", "uhr" to "clock", "clock" to "clock", "rechner" to "calculator",
    "taschenrechner" to "calculator", "calculator" to "calculator", "kalender" to "calendar-dots", "calendar" to "calendar-dots", "einstellungen" to "gear-six",
    "settings" to "gear-six", "kontakte" to "user-circle", "contacts" to "user-circle", "dateien" to "folder-simple", "files" to "folder-simple", "notizen" to "note-pencil",
    "rekorder" to "microphone", "recorder" to "microphone", "taschenlampe" to "flashlight", "radio" to "radio",
)

/** Diese Symbole stehen für Apps des Handys selbst. Alle anderen Apps zeigen ihr eigenes Logo. */
private val SYSTEM = setOf("phone", "chat-teardrop-dots", "camera", "images", "calendar-dots", "gear-six", "clock", "calculator", "user-circle", "folder-simple", "cloud-sun", "microphone", "note-pencil", "headphones", "flashlight", "radio")

/** Eigene, gefüllte Logos in der Originalform. Formen aus Simple Icons (CC0), Zeile: Name, Pakete, Pfad. */
object Brands {
    private lateinit var raw: Map<String, String>
    fun load(ctx: Context) {
        raw = ctx.assets.open("brands.txt").bufferedReader().useLines { l -> l.flatMap { val (_, p, d) = it.split('\t'); p.split(' ').map { k -> k to d } }.toMap() }
    }
    fun path(pkg: String, label: String): Path? = raw[pkg]?.let { PathParser().parsePathString(it).toPath() }
        ?: glyphFor(pkg, label)?.takeIf { it in SYSTEM }?.let { Glyphs.path("$it-fill") }
}

fun glyphFor(pkg: String, label: String): String? = BY_PACKAGE[pkg] ?: BY_LABEL[norm(label)]

/** Superellipse wie bei iOS-Icons. */
fun squircle(size: Float, n: Float = 4.6f): android.graphics.Path = android.graphics.Path().apply {
    val a = size / 2
    for (i in 0 until 120) {
        val t = i / 120.0 * 2 * Math.PI
        val x = a + a * sign(cos(t)).toFloat() * abs(cos(t)).pow(2.0 / n).toFloat()
        val y = a + a * sign(sin(t)).toFloat() * abs(sin(t)).pow(2.0 / n).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** Wie das Logo einer App gezeichnet wird. AUTO: eigene Originalform, sonst das freigestellte Logo aus der App. */
enum class Look { AUTO, LINE, GRAY }

private const val PIC = 288

/** Zeichnet ein Logo mittig und in einheitlicher optischer Größe. */
private fun placed(w: Float, h: Float, draw: Canvas.(Float) -> Unit): Bitmap = Bitmap.createBitmap(PIC, PIC, Bitmap.Config.ARGB_8888).also {
    val k = min(PIC * .5f / kotlin.math.sqrt(w * h), PIC * .62f / max(w, h))
    Canvas(it).apply { translate((PIC - w * k) / 2, (PIC - h * k) / 2); scale(k, k); draw(k) }
}.let { silver(it, h * min(PIC * .5f / kotlin.math.sqrt(w * h), PIC * .62f / max(w, h))) }

/** Weicher Metallglanz: Verlauf von Weiß nach Grau, feines Licht an der Oberkante und ein kleiner Schatten. */
private fun silver(b: Bitmap, h: Float): Bitmap {
    val y0 = (PIC - h) / 2
    val n = PIC.toFloat()
    val light = Bitmap.createBitmap(PIC, PIC, Bitmap.Config.ARGB_8888)
    Canvas(light).apply {
        drawBitmap(b, 0f, 0f, null)
        drawRect(0f, 0f, n, n, Paint().apply { color = Color.WHITE; xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
        drawBitmap(b, 0f, 3f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
    }
    Canvas(b).drawRect(0f, 0f, n, n, Paint(Paint.DITHER_FLAG).apply {
        shader = LinearGradient(0f, y0, 0f, y0 + h, intArrayOf(Color.WHITE, 0xFFCDD1D7.toInt(), 0xFF858B94.toInt()), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
    })
    val out = Bitmap.createBitmap(PIC, PIC, Bitmap.Config.ARGB_8888)
    val at = IntArray(2)
    val shade = b.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(16f, BlurMaskFilter.Blur.NORMAL) }, at)
    Canvas(out).apply {
        drawBitmap(shade, at[0].toFloat(), at[1] + 7f, Paint().apply { color = 0x73000000 })
        drawBitmap(b, 0f, 0f, null)
        drawBitmap(light, 0f, 0f, Paint().apply { alpha = 150 })
    }
    return out
}

private val drawn = ConcurrentHashMap<String, androidx.compose.ui.graphics.ImageBitmap>()

/** Ein Symbol aus der Liste im selben Stil wie die Logos, gefüllt, wenn es das gibt. */
fun glyphLogo(name: String): androidx.compose.ui.graphics.ImageBitmap? = drawn[name] ?: (Glyphs.path("$name-fill") ?: Glyphs.path(name))?.let { shape(it) }?.asImageBitmap()?.also { drawn[name] = it }

private fun shape(path: Path): Bitmap? {
    val p = path.asAndroidPath()
    val b = RectF().also { p.computeBounds(it, true) }
    return if (b.isEmpty) null else placed(b.width(), b.height()) { translate(-b.left, -b.top); drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }) }
}

/** Inter für gezeichnete Symbole. Die Schrift wird beim Start gesetzt, sie liegt in den Ressourcen. */
object Digits {
    lateinit var face: android.graphics.Typeface
    fun ink(weight: Int, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; fontVariationSettings = "'wght' $weight"; textSize = size }
}

/** Kalenderblatt mit dem heutigen Tag. */
private fun dayLogo(day: Int): Bitmap = placed(22f, 24f) {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
    val gone = Digits.ink(680, 11.6f).apply { textAlign = Paint.Align.CENTER; strokeCap = Paint.Cap.ROUND; xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    drawRoundRect(0f, 2.4f, 22f, 24f, 4.6f, 4.6f, fill)
    gone.strokeWidth = 1.2f
    drawLine(0f, 8f, 22f, 8f, gone)
    for (x in listOf(6f, 16f)) {
        gone.strokeWidth = 4.2f; drawLine(x, 1.2f, x, 4.2f, gone)
        fill.strokeWidth = 2f; drawLine(x, 1.2f, x, 4.2f, fill)
    }
    drawText("$day", 11f, 20.2f, gone)
}

/** Symbol für App-Funktionen, deren Name ein Gespräch meint. Sonst gilt das Bild der App. */
fun talkGlyph(text: String) = if (listOf("chat", "nachricht", "message").any { it in norm(text) }) "chat-teardrop-dots" else null

/** Das Logo einer App ohne Hintergrund. */
fun appLogo(d: Drawable, pkg: String, label: String, look: Look): Bitmap {
    if (look == Look.LINE) return lines(d)
    if (look == Look.AUTO && glyphFor(pkg, label) == "calendar-dots") return dayLogo(java.util.Calendar.getInstance()[java.util.Calendar.DAY_OF_MONTH])
    if (look == Look.AUTO) Brands.path(pkg, label)?.let { shape(it) }?.let { return it }
    return free(d, look == Look.AUTO)
}

/** Zeigen zwei Symbole dasselbe Bild? Verglichen wird die Mitte, denn der Rand hängt von der Form des Handys ab. */
fun samePicture(a: Drawable, b: Drawable): Boolean {
    val n = 96; val m = 48
    fun mid(d: Drawable) = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).let { x -> d.setBounds(0, 0, n, n); d.draw(Canvas(x)); IntArray(m * m).also { x.getPixels(it, 0, m, (n - m) / 2, (n - m) / 2, m, m) } }
    val p = mid(a); val q = mid(b)
    return p.indices.sumOf { i -> (0..24 step 8).sumOf { abs((p[i] ushr it and 255) - (q[i] ushr it and 255)) } } < m * m * 4 * 6
}

/** Symbol einer App-Funktion, freigestellt und im selben Silber wie die Logos. */
fun shortcutLogo(d: Drawable): Bitmap = free(d, true)

/** Stellt das Logo frei: bevorzugt die einfarbige Version der App, sonst das Icon ohne seinen Hintergrund. */
private fun free(d: Drawable, single: Boolean): Bitmap {
    val n = 384
    val icon = d as? AdaptiveIconDrawable
    val mono = if (single && Build.VERSION.SDK_INT >= 33) icon?.monochrome else null
    for (src in listOfNotNull(mono, icon?.foreground ?: d, d).distinct()) {
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val e = if (icon != null && src !== d) n / 4 else 0
        src.setBounds(-e, -e, n + e, n + e)
        src.draw(Canvas(b))
        val px = IntArray(n * n).also { b.getPixels(it, 0, n, 0, 0, n, n) }
        if (src === mono) for (i in px.indices) px[i] = px[i] or 0xFFFFFF
        else if (!cutout(px, n)) continue
        var x0 = n; var y0 = n; var x1 = -1; var y1 = -1; var count = 0
        for (i in px.indices) if (px[i] ushr 24 > 60) { count++; x0 = min(x0, i % n); x1 = max(x1, i % n); y0 = min(y0, i / n); y1 = max(y1, i / n) }
        // fast leer oder eine volle Fläche: das ist kein Logo
        if (count < n * n * .008f || src === mono && count > n * n * .8f) continue
        b.setPixels(px, 0, n, 0, 0, n, n)
        return placed(x1 - x0 + 1f, y1 - y0 + 1f) { drawBitmap(b, -x0.toFloat(), -y0.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
    }
    return small(monoIcon(d))
}

/** Das Logo als Linienzeichnung mit gleichmäßiger Strichstärke, wählbar unter „Symbol ändern“. */
private fun lines(d: Drawable): Bitmap {
    val n = 448
    fun lum(c: Int) = (.21f * Color.red(c) + .72f * Color.green(c) + .07f * Color.blue(c)) / 255
    fun render(x: Drawable, l: Float, t: Float, size: Float): IntArray {
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        x.setBounds(l.toInt(), t.toInt(), (l + size).toInt(), (t + size).toInt())
        x.draw(Canvas(b))
        return IntArray(n * n).also { b.getPixels(it, 0, n, 0, 0, n, n); b.recycle() }
    }
    val adaptive = d as? AdaptiveIconDrawable
    val mono = if (Build.VERSION.SDK_INT >= 33) adaptive?.monochrome else null
    val src = mono ?: adaptive?.foreground ?: d
    val first = if (adaptive != null) render(src, -n / 4f, -n / 4f, n * 1.5f) else render(src, 0f, 0f, n.toFloat())

    // Welche Punkte gehören zum Logo?
    val solid = first.filter { Color.alpha(it) > 128 }
    if (solid.isEmpty()) return free(d, false)
    val full = solid.size > n * n * .72f
    val ground = if (full) lum(first[n * n / 2 + n / 10]) else 0f
    val ls = solid.map { lum(it) }.sorted()
    val lo = ls[ls.size / 20]
    val hi = ls[ls.size * 19 / 20]
    val mean = ls.sum() / ls.size
    val mid = (lo + hi) / 2
    val on: (Int) -> Boolean = when {
        full -> { c -> Color.alpha(c) > 128 && abs(lum(c) - ground) > .22f }
        hi - lo < .3f -> { c -> Color.alpha(c) > 128 }
        // zwei Töne: der häufigere ist die Fläche, der andere wird zur Aussparung
        mean >= mid -> { c -> Color.alpha(c) > 128 && lum(c) > mid }
        else -> { c -> Color.alpha(c) > 128 && lum(c) < mid }
    }
    var x0 = n; var y0 = n; var x1 = -1; var y1 = -1; var count = 0
    for (y in 0 until n) for (x in 0 until n) if (on(first[y * n + x])) { count++; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
    if (count < n * n * .012f || (full && count > n * n * .7f)) return free(d, false)

    // gleiche optische Größe: ähnliche Fläche, aber nie breiter oder höher als 54 % der Kachel
    val w = (x1 - x0 + 1).toFloat()
    val h = (y1 - y0 + 1).toFloat()
    val k = min(n * .47f / kotlin.math.sqrt(w * h), n * .54f / max(w, h))
    val base = if (adaptive != null) -n / 4f else 0f
    val px = render(src, n / 2f - ((x0 + x1) / 2f - base) * k, n / 2f - ((y0 + y1) / 2f - base) * k, (if (adaptive != null) n * 1.5f else n.toFloat()) * k)

    // Kräftige Formen werden zum Umriss, schmale zu ihrer Mittellinie. Beides mit derselben Strichstärke.
    // Entschieden wird je zusammenhängender Form, damit sich in einem Logo nichts mischt.
    val t = n * .029f
    val deep = t * 1.7f
    val inside = distance(n, n) { !on(px[it]) }
    val depth = FloatArray(n * n) { kotlin.math.sqrt(inside[it]) }
    val wide = BooleanArray(n * n)
    val seen = BooleanArray(n * n)
    val queue = IntArray(n * n)
    for (s in 0 until n * n) if (depth[s] > 0f && !seen[s]) {
        var head = 0
        var tail = 1
        var most = 0f
        queue[0] = s; seen[s] = true
        while (head < tail) {
            val i = queue[head++]
            most = max(most, depth[i])
            for (j in intArrayOf(i - 1, i + 1, i - n, i + n)) if (j in 0 until n * n && depth[j] > 0f && !seen[j]) { seen[j] = true; queue[tail++] = j }
        }
        if (most > deep) for (q in 0 until tail) wide[queue[q]] = true
    }
    val room = distance(n, n) { depth[it] > t * 1.35f }
    val middle = distance(n, n) { i ->
        val x = i % n
        val y = i / n
        if (x == 0 || y == 0 || x == n - 1 || y == n - 1 || wide[i] || depth[i] <= t * .25f) false else {
            val gx = (depth[i + 1] - depth[i - 1]) / 2
            val gy = (depth[i + n] - depth[i - n]) / 2
            gx * gx + gy * gy < .28f
        }
    }
    var ink = 0
    for (i in px.indices) {
        val on1 = if (wide[i]) depth[i] <= t || room[i] > (t * .4f) * (t * .4f) else middle[i] <= t * t / 4
        px[i] = if (on1 && (depth[i] > 0f || !wide[i] && middle[i] <= t * t / 4)) { ink++; Color.WHITE } else 0
    }
    if (ink == 0) return free(d, false)
    val big = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    return Bitmap.createScaledBitmap(big, n / 2, n / 2, true)
}

/** Graustufen-Icon auf die optische Größe der Linien-Logos verkleinert. */
private fun small(b: Bitmap): Bitmap = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also {
    val e = b.width * .19f
    Canvas(it).drawBitmap(b, null, RectF(e, e, b.width - e, b.height - e), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
}

/** Das Originalbild einer App in Graustufen, auf die Squircle-Form zugeschnitten. */
fun monoIcon(d: Drawable, n: Int = 192): Bitmap {
    val raw = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
    val c = Canvas(raw)
    if (d is AdaptiveIconDrawable) {
        val e = n / 4
        listOfNotNull(d.background, d.foreground).forEach { it.setBounds(-e, -e, n + e, n + e); it.draw(c) }
    } else {
        c.drawColor(Color.rgb(16, 17, 19))
        val e = n / 6
        d.setBounds(e, e, n - e, n - e)
        d.draw(c)
    }
    val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
    Canvas(out).drawPath(squircle(n.toFloat()), Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(raw, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        // etwas abgedunkelt, damit helle Logos neben dem schwarzen Glas nicht blenden
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f); postConcat(ColorMatrix().apply { setScale(.82f, .82f, .82f, 1f) }) })
    })
    return out
}
