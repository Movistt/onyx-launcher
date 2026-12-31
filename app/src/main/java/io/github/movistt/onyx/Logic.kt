package io.github.movistt.onyx

import java.text.Normalizer
import android.content.Intent
import android.provider.Settings
import java.text.NumberFormat
import java.util.Locale

/** Merkt sich zu jedem Schlüssel einen Wert und den Stand, zu dem er gehört. Mit einem neuen Stand wird er neu gemacht. */
class Stock<T : Any> {
    private val all = java.util.concurrent.ConcurrentHashMap<String, Pair<String, T>>()
    fun last(key: String): T? = all[key]?.second
    fun fresh(key: String, stamp: String) = all[key]?.first == stamp
    fun remove(key: String) { all.remove(key) }
    /** [make] sagt dazu, ob der Wert taugt. Taugt er nicht, bleibt der bisherige und beim nächsten Mal wird es neu versucht. */
    fun get(key: String, stamp: String, make: () -> Pair<T, Boolean>): T {
        val had = all[key]
        if (had != null && had.first == stamp) return had.second
        val (v, ok) = make()
        if (ok) all[key] = stamp to v
        return if (ok || had == null) v else had.second
    }
}

/** Kleinbuchstaben ohne Akzente, damit „cafe“ auch „Café“ findet. */
fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
private val MARKS = Regex("\\p{M}+")

/** Für die Suche zählt „ue“ wie „ü“ und „ß“ wie „ss“, auf beiden Seiten gleich. */
fun plain(s: String): String = norm(s).replace("ß", "ss").replace("ae", "a").replace("oe", "o").replace("ue", "u")

private val GAP = Regex("(?<=\\p{Ll})(?=\\p{Lu})|[^\\p{L}\\p{N}]+")
private val NOT = Regex("[^\\p{L}\\p{N}]+")

/** Ein Name, vorbereitet für die Suche. [tags] sind Begriffe, unter denen man ihn auch finden soll, zum Beispiel „Musik“. */
class Term(name: String, tags: Collection<String> = emptyList()) {
    // „YouTube Music“ besteht aus You, Tube und Music
    private val words = name.split(GAP).map { plain(it) }.filter { it.isNotEmpty() }
    private val whole = words.joinToString("")
    private val short = if (words.size > 1) words.joinToString("") { it.take(1) } else ""
    private val tags = tags.map { plain(it).replace(NOT, "") }

    /** 0 = beginnt damit, 1 = ein Wort beginnt damit, 2 = Abkürzung oder mehrere Wortanfänge, 3 = kommt vor, 4 = Begriff, 5 = Tippfehler, null = kein Treffer. */
    fun score(query: String): Int? {
        val parts = plain(query).split(NOT).filter { it.isNotEmpty() }
        val q = parts.joinToString("")
        return when {
            q.isEmpty() -> null
            whole.startsWith(q) -> 0
            words.any { it.startsWith(q) } -> 1
            parts.size > 1 && parts.all { p -> words.any { it.startsWith(p) } } || q.length > 1 && short.startsWith(q) -> 2
            q.length > 1 && q in whole -> 3
            q.length > 2 && tags.any { it.startsWith(q) } -> 4
            q.length > 3 && (words + whole).any { (q.length > 4 || it[0] == q[0]) && typos(q, it) <= (if (q.length > 7) 2 else 1) } -> 5
            else -> null
        }
    }
}

/** So viele Tippfehler trennen [q] vom Anfang von [word]: falsche, fehlende, doppelte oder vertauschte Buchstaben. */
fun typos(q: String, word: String): Int {
    var two = IntArray(0)
    var one = IntArray(word.length + 1) { it }
    for (i in 1..q.length) {
        val row = IntArray(word.length + 1)
        row[0] = i
        for (j in 1..word.length) {
            row[j] = minOf(one[j] + 1, row[j - 1] + 1, one[j - 1] + if (q[i - 1] == word[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && q[i - 1] == word[j - 2] && q[i - 2] == word[j - 1]) row[j] = minOf(row[j], two[j - 2] + 1)
        }
        two = one
        one = row
    }
    return one.min()
}

/** Wonach man sucht, wenn einem der Name nicht einfällt. Rechts stehen Teile von Paketen oder Namen. */
private val TAGS = listOf(
    "musik lieder songs playlist podcasts hören" to "spotify soundcloud deezer tidal youtube.music android.music amazon.mp3 audible shazam",
    "videos filme serien fernsehen streaming" to "youtube netflix disney amazon.avod twitch crunchyroll videolan joyn rtli zattoo waipu dazn mediathek",
    "nachrichten messenger chats sms schreiben" to "whatsapp telegram messaging messenger securesms threema discord viber facebook.orca snapchat",
    "telefon anrufen wählen" to "dialer telefon",
    "fotos bilder galerie album" to "photos gallery galerie fotos",
    "kamera fotografieren aufnehmen selfie" to "camera kamera",
    "browser internet surfen webseiten" to "chrome firefox browser duckduckgo emmx",
    "karten navigation navi route wegbeschreibung" to "apps.maps waze osmand komoot",
    "zug fahrplan tickets bahn reisen" to "hafas bahn flixbus",
    "taxi fahrt" to "ubercab lyft mtakso freenow",
    "email post postfach" to "android.gm outlook mail",
    "shopping bestellen kaufen" to "amazon.mshop ebay zalando etsy aliexpress temu zzkko ikea kleinanzeigen",
    "supermarkt prospekt angebote lebensmittel" to "lidl aldi rewe edeka kaufland penny netto",
    "essen lieferdienst hunger" to "lieferando ubercab.eats mcdonald burgerking wolt starbucks",
    "paket sendung lieferung" to "dhl hermes dpd",
    "bank konto bezahlen überweisung" to "paypal klarna revolut number26 bank sparkasse finanz wallet transferwise",
    "wecker alarm timer stoppuhr uhr" to "deskclock clock uhr",
    "termine kalender" to "calendar kalender",
    "notizen merken einkaufsliste" to "android.keep notion obsidian evernote notes notiz",
    "taschenrechner rechnen" to "calculator rechner",
    "wetter regen temperatur" to "weather wetter",
    "übersetzer sprachen" to "translate deepl ubersetz",
    "künstliche intelligenz chatbot assistent" to "chatgpt claude gemini perplexity apps.bard copilot",
    "dateien downloads cloud" to "documentsui nbu.files dateien dropbox apps.docs nextcloud",
    "passwörter" to "bitwarden 1password keepass lastpass",
    "sport laufen training" to "strava fitbit fitness komoot nike.ntc",
    "installieren playstore appstore" to "android.vending",
    "zocken gaming" to "steam roblox epicgames minecraft supercell xbox psxandroid nintendo chess",
).map { (words, at) -> words.split(' ') to at.split(' ') }

/** Alle Begriffe, die zu einer App passen. */
fun tagsOf(pkg: String, label: String): List<String> { val at = pkg.lowercase() + " " + plain(label); return TAGS.filter { (_, l) -> l.any { it in at } }.flatMap { it.first } }

/**
 * Wie deckend das Motiv vor der Uhr beim Wischen bleibt. far ist der Weg zur Nachbarseite von 0 bis 1. Es blendet später aus als sein
 * Hintergrund: erst wenn die Uhr fast aus dem Bild ist, sonst schiene sie durch.
 */
fun hold(far: Float): Float { val t = ((far - .6f) / .35f).coerceIn(0f, 1f); return 1 - t * t * (3 - 2 * t) }

/** Ist Version a neuer als b? „1.10.0“ ist neuer als „1.9“. */
fun newer(a: String, b: String): Boolean {
    fun parts(v: String) = v.split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0); if (d != 0) return d > 0 }
    return false
}

/** Seiten der Android-Einstellungen: Name, weitere Suchwörter, Aufruf. Aufrufe als Text gibt es in Android, sie stehen nur nicht in der öffentlichen Liste. */
val SETTINGS = listOf(
    Triple("WLAN", "wifi internet", Settings.ACTION_WIFI_SETTINGS), Triple("Bluetooth", "kopfhörer koppeln", Settings.ACTION_BLUETOOTH_SETTINGS), Triple("Mobile Daten", "sim netz internet", Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
    Triple("Hotspot", "tethering teilen", "android.settings.TETHER_SETTINGS"), Triple("Datenverbrauch", "datenvolumen gigabyte", Settings.ACTION_DATA_USAGE_SETTINGS), Triple("VPN", "", Settings.ACTION_VPN_SETTINGS),
    Triple("Flugmodus", "", Settings.ACTION_AIRPLANE_MODE_SETTINGS), Triple("Bildschirm übertragen", "spiegeln cast fernseher chromecast", Settings.ACTION_CAST_SETTINGS),
    Triple("Display", "helligkeit bildschirm", Settings.ACTION_DISPLAY_SETTINGS), Triple("Dunkles Design", "dunkelmodus darkmode nachtmodus", "android.settings.DARK_THEME_SETTINGS"), Triple("Nachtlicht", "blaulicht augen", Settings.ACTION_NIGHT_DISPLAY_SETTINGS),
    Triple("Automatisch drehen", "bildschirmdrehung rotation querformat", Settings.ACTION_AUTO_ROTATE_SETTINGS), Triple("Sperrbildschirm", "always aod", "android.settings.LOCK_SCREEN_SETTINGS"), Triple("Bildschirmschoner", "", Settings.ACTION_DREAM_SETTINGS),
    Triple("Ton und Vibration", "lautstärke klingelton", Settings.ACTION_SOUND_SETTINGS), Triple("Nicht stören", "ruhe stumm lautlos fokus", "android.settings.ZEN_MODE_SETTINGS"), Triple("Benachrichtigungen", "mitteilungen", "android.settings.NOTIFICATION_SETTINGS"),
    Triple("Akku", "batterie energie", Intent.ACTION_POWER_USAGE_SUMMARY), Triple("Energiesparmodus", "stromsparen akku batterie", Settings.ACTION_BATTERY_SAVER_SETTINGS), Triple("Speicher", "platz", Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
    Triple("Standort", "gps ort", Settings.ACTION_LOCATION_SOURCE_SETTINGS), Triple("Sicherheit", "pin sperre fingerabdruck gesicht", Settings.ACTION_SECURITY_SETTINGS), Triple("Datenschutz", "berechtigungen privatsphäre", Settings.ACTION_PRIVACY_SETTINGS),
    Triple("Apps verwalten", "", Settings.ACTION_APPLICATION_SETTINGS), Triple("Standard-Apps", "browser", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS), Triple("Konten", "account synchronisieren", Settings.ACTION_SYNC_SETTINGS),
    Triple("Datum und Uhrzeit", "zeit", Settings.ACTION_DATE_SETTINGS), Triple("Sprache", "", Settings.ACTION_LOCALE_SETTINGS), Triple("Tastatur", "eingabe", Settings.ACTION_INPUT_METHOD_SETTINGS), Triple("NFC", "bezahlen", Settings.ACTION_NFC_SETTINGS),
    Triple("Bedienungshilfen", "barrierefrei", Settings.ACTION_ACCESSIBILITY_SETTINGS), Triple("System-Update", "aktualisieren softwareupdate", "android.settings.SYSTEM_UPDATE_SETTINGS"), Triple("Entwickleroptionen", "debugging", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
    Triple("Telefoninfo", "version android gerät", Settings.ACTION_DEVICE_INFO_SETTINGS), Triple("Einstellungen", "", Settings.ACTION_SETTINGS),
).map { (name, more, action) -> Term(name, more.split(' ').filter(String::isNotEmpty)) to (name to action) }

/** Die besten drei Seiten zu einer Suche. alone: Es passt keine App, dann zählen auch Tippfehler. */
fun settingsFor(q: String, alone: Boolean): List<Pair<String, String>> = if (q.length < 2) emptyList() else
    SETTINGS.mapNotNull { (x, s) -> x.score(q)?.takeIf { it != 3 && (it < 5 || alone) }?.let { it to s } }.sortedBy { it.first }.map { it.second }.take(3)

/** Rechnet einfache Ausdrücke wie „12*8+1,5“. Gibt null zurück, wenn es keine Rechnung ist. */
fun calc(input: String): String? {
    val t = input.filterNot { it.isWhitespace() }.replace(',', '.').replace('x', '*').replace('×', '*').replace('÷', '/').replace(':', '/')
    if (!Regex("[\\d.+\\-*/()]+").matches(t) || !Regex("[\\d)][+\\-*/]").containsMatchIn(t)) return null
    var i = 0
    fun sum(): Double {
        fun atom(): Double {
            if (i < t.length && t[i] == '-') { i++; return -atom() }
            if (i < t.length && t[i] == '(') {
                i++
                val v = sum()
                require(i < t.length && t[i] == ')')
                i++
                return v
            }
            val m = requireNotNull(Regex("\\d*\\.?\\d+").matchAt(t, i))
            i += m.value.length
            return m.value.toDouble()
        }
        fun product(): Double {
            var v = atom()
            while (i < t.length && t[i] in "*/") v = if (t[i++] == '*') v * atom() else v / atom()
            return v
        }
        var v = product()
        while (i < t.length && t[i] in "+-") v = if (t[i++] == '+') v + product() else v - product()
        return v
    }
    val v = try { sum() } catch (_: IllegalArgumentException) { return null }
    if (i != t.length || v.isNaN() || v.isInfinite()) return null
    return NumberFormat.getNumberInstance(Locale.GERMANY).apply { maximumFractionDigits = 8 }.format(v)
}

private val HOURS = listOf("zwölf", "eins", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn", "elf")

/** Uhrzeit in Worten, auf fünf Minuten gerundet. */
fun timeWords(hour: Int, minute: Int): List<String> {
    val five = (minute + 2) / 5
    val h = hour + if (five == 12) 1 else 0
    val a = HOURS[h % 12]
    val b = HOURS[(h + 1) % 12]
    return when (five % 12) {
        0 -> listOf("Punkt", a)
        1 -> listOf("Fünf", "nach", a)
        2 -> listOf("Zehn", "nach", a)
        3 -> listOf("Viertel", "nach", a)
        4 -> listOf("Zwanzig", "nach", a)
        5 -> listOf("Fünf vor", "halb", b)
        6 -> listOf("Halb", b)
        7 -> listOf("Fünf nach", "halb", b)
        8 -> listOf("Zwanzig", "vor", b)
        9 -> listOf("Viertel", "vor", b)
        10 -> listOf("Zehn", "vor", b)
        else -> listOf("Fünf", "vor", b)
    }
}

/** SHORT ist eine einzelne Funktion einer App, zum Beispiel „Neuer Chat“: key = App, glyph = Kennung, name = Text. */
enum class Kind { APP, FOLDER, OWN, EXT, SHORT }

/** Ein Feld auf dem Start. page = -1 ist das Dock, Reihen und Spalten zählen ab 0. */
data class Item(
    val id: Long, val kind: Kind, val page: Int, val r: Int, val c: Int, val w: Int = 1, val h: Int = 1,
    val key: String = "", val kids: List<String> = emptyList(), val name: String = "", val glyph: String = "", val wid: Int = 0,
)

/** Reihen einer Seite. Ohne Leiste kommt unten eine dazu, an ihrem Platz. */
const val ROWS = 6
fun Set<Int>.rows(page: Int) = if (page in this) ROWS + 1 else ROWS
const val COLS = 4

/** bare sind die Seiten ohne Leiste. */
fun List<Item>.fits(page: Int, r: Int, c: Int, w: Int, h: Int, except: Long = -1, bare: Set<Int> = emptySet()): Boolean {
    if (r < 0 || c < 0 || c + w > COLS || r + h > (if (page < 0) 1 else bare.rows(page)) || (page < 0 && h * w > 1)) return false
    return none { it.id != except && it.page == page && it.r < r + h && r < it.r + it.h && it.c < c + w && c < it.c + it.w }
}

/** Erstes freies Feld ab einer Seite. Hinter der letzten Seite beginnt eine neue. */
fun List<Item>.free(from: Int, w: Int, h: Int, bare: Set<Int> = emptySet()): Triple<Int, Int, Int> {
    var p = maxOf(0, from)
    while (true) {
        for (r in 0..bare.rows(p) - h) for (c in 0..COLS - w) if (fits(p, r, c, w, h, bare = bare)) return Triple(p, r, c)
        p++
    }
}

/**
 * Räumt die unterste Reihe einer Seite, damit die Leiste dort wieder Platz hat. Jedes Feld rückt in seiner Spalte so wenig wie
 * möglich nach oben, sonst auf das nächste freie Feld. bare sind die Seiten, die danach noch ohne Leiste sind.
 */
fun List<Item>.lift(page: Int, bare: Set<Int>): List<Item> {
    val low = filter { it.page == page && it.r + it.h > ROWS }
    var l = this - low.toSet()
    for (i in low.sortedByDescending { it.w * it.h }) {
        val h = minOf(i.h, ROWS)
        val (p, r, c) = (ROWS - h downTo 0).firstOrNull { l.fits(page, it, i.c, i.w, h) }?.let { Triple(page, it, i.c) } ?: l.free(page, i.w, h, bare)
        l = l + i.copy(page = p, r = r, c = c, h = h)
    }
    return l
}

/** Die belegten Seiten der Reihe nach, dazu die leeren aus [blank], die absichtlich angelegt wurden. */
fun List<Item>.used(blank: Set<Int> = emptySet()) = (filter { it.page >= 0 }.map { it.page } + blank).distinct().sorted()

/** Entfernt leere Seiten und rückt die übrigen auf. */
fun List<Item>.compact(used: List<Int> = used()): List<Item> = map { if (it.page < 0) it else it.copy(page = used.indexOf(it.page)) }

/** Eine neue Seite an Stelle [at]: Alles ab dort rückt eins weiter. */
fun Int.after(at: Int) = if (this >= at) this + 1 else this

/**
 * Setzt [i] an seinen neuen Platz oder auf seine neue Größe. Einzelne Apps, die dort liegen, weichen auf das nächste freie Feld
 * derselben Seite aus. null heißt: Es passt nicht.
 */
fun List<Item>.settle(i: Item, bare: Set<Int>): List<Item>? {
    val others = filter { it.id != i.id }
    if (!emptyList<Item>().fits(i.page, i.r, i.c, i.w, i.h, bare = bare)) return null
    val hits = others.filterNot { o -> listOf(o).fits(i.page, i.r, i.c, i.w, i.h, bare = bare) }
    if (hits.any { it.w * it.h > 1 }) return null
    var l = others - hits.toSet() + i
    for (o in hits) {
        val (r, c) = (0 until bare.rows(i.page)).flatMap { r -> (0 until COLS).map { r to it } }.filter { (r, c) -> l.fits(i.page, r, c, 1, 1, bare = bare) }
            .minByOrNull { (r, c) -> (r - o.r) * (r - o.r) + (c - o.c) * (c - o.c) } ?: return null
        l = l + o.copy(r = r, c = c)
    }
    return l
}

/** Ein Rand eines Feldes, an dem man zieht. */
enum class Side { LEFT, TOP, RIGHT, BOTTOM }

/** Alle Größen, die [i] annimmt, wenn nur dieser Rand wandert. Der Rand gegenüber bleibt stehen. */
fun Item.sizes(s: Side, wide: IntRange, high: IntRange, rows: Int): List<Item> = when (s) {
    Side.RIGHT -> wide.map { copy(w = it) }
    Side.LEFT -> wide.map { copy(c = c + w - it, w = it) }
    Side.BOTTOM -> high.map { copy(h = it) }
    Side.TOP -> high.map { copy(r = r + h - it, h = it) }
}.filter { it.r >= 0 && it.c >= 0 && it.c + it.w <= COLS && it.r + it.h <= rows }

/**
 * Findet zu jedem Feld sein Gegenstück auf der Seite links (-1) und rechts (1) davon. Beim Wischen geht das eine ins andere über,
 * statt hinaus- und hereinzuwischen. Gibt es mehrere, gehören die zusammen, die sich am nächsten liegen.
 */
fun List<Item>.twins(same: (Item, Item) -> Boolean): Map<Pair<Long, Int>, Item> = buildMap {
    val pages = this@twins.filter { it.page >= 0 }.groupBy { it.page }
    for ((p, here) in pages) {
        val there = pages[p + 1] ?: continue
        val pairs = here.flatMap { a -> there.filter { same(a, it) }.map { a to it } }
        for ((a, b) in pairs.sortedBy { (a, b) -> val x = a.c * 2 + a.w - b.c * 2 - b.w; val y = a.r * 2 + a.h - b.r * 2 - b.h; x * x + y * y })
            if (a.id to 1 !in this && b.id to -1 !in this) { put(a.id to 1, b); put(b.id to -1, a) }
    }
}

/** Wie ein Gegenstück ins andere übergeht. */
enum class Morph {
    /** Beide sehen gleich aus, also genügt immer eins davon. */
    SWAP,
    /** Erst legt sich das rechte ganz darüber, dann geht das linke. So scheint durch Glas nie eine Lücke. */
    COVER,
    /** Erst geht das eine, dann kommt das andere. So steht nie doppelter Text da. */
    THROUGH;

    /** Wie deckend das linke und das rechte sind, wenn far = 0 die linke und 1 die rechte Seite ist. */
    fun at(far: Float): Pair<Float, Float> {
        fun ease(a: Float, b: Float): Float { val t = ((far - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
        return when (this) {
            SWAP -> if (far < .5f) 1f to 0f else 0f to 1f
            COVER -> 1 - ease(.5f, .8f) to ease(.2f, .5f)
            THROUGH -> 1 - ease(.34f, .5f) to ease(.5f, .66f)
        }
    }
}

/** Nimmt Angaben zu Seiten mit, wenn leere Seiten wegfallen. [used] sind die belegten Seiten davor, der Reihe nach. */
fun Set<Int>.compact(used: List<Int>): Set<Int> = if (used.isEmpty()) this else mapNotNull { p -> used.indexOf(p).takeIf { it >= 0 } }.toSet()

/** Bereiche im App-Menü. */
enum class Area(val label: String) { SOCIAL("Soziales"), MEDIA("Medien"), SHOP("Einkaufen"), DAILY("Alltag"), GAMES("Spiele"), TRAVEL("Unterwegs"), MONEY("Geld"), PHONE("Handy"), MORE("Weitere") }

private val AREAS: Map<String, Area> = mapOf(
    Area.SOCIAL to "com.discord com.reddit.frontpage com.whatsapp com.whatsapp.w4b com.instagram.android com.instagram.lite com.instagram.barcelona com.zhiliaoapp.musically com.ss.android.ugc.trill com.snapchat.android org.telegram.messenger org.telegram.messenger.web org.thunderdog.challegram com.facebook.orca com.facebook.katana com.facebook.lite com.twitter.android xyz.blueskyweb.app org.joinmastodon.android com.pinterest com.linkedin.android com.tumblr com.bereal.ft org.thoughtcrime.securesms com.viber.voip com.tencent.mm com.skype.raider com.tinder com.bumble.app com.google.android.apps.tachyon",
    Area.MEDIA to "com.spotify.music com.spotify.lite com.soundcloud.android com.apple.android.music deezer.android.app com.aspiro.tidal com.amazon.mp3 com.audible.application com.shazam.android com.google.android.youtube app.revanced.android.youtube com.google.android.apps.youtube.music app.revanced.android.apps.youtube.music com.netflix.mediaclient com.amazon.avod.thirdpartyclient com.crunchyroll.crunchyroid tv.twitch.android.app com.plexapp.android org.videolan.vlc com.dazn com.disney.disneyplus com.google.android.videos de.zdf.android.mediathek de.swr.ard.avp.mobile.android.phone de.rtli.tvnow tv.waipu.app com.zattoo.player com.amazon.kindle com.google.android.apps.photos com.patreon.android",
    Area.SHOP to "com.ebay.mobile com.ebay.kleinanzeigen com.amazon.mShop.android.shopping com.lidl.eci.lidlplus de.aldi.nord.app de.zalando.mobile com.etsy.android com.alibaba.aliexpresshd com.zzkko com.einnovation.temu com.ingka.ikea.app com.mcdonalds.mobileapp de.mcdonalds.mcdonaldsinfoapp de.burgerking.kingfinder com.starbucks.mobilecard de.dhl.paket de.rewe.app.mobile de.edeka.app.android com.yopeso.lieferando com.ubercab.eats com.kickstarter.kickstarter com.adidas.app com.nike.omega",
    Area.DAILY to "com.google.android.gm com.microsoft.office.outlook ch.protonmail.android com.google.android.calendar com.google.android.keep com.google.android.apps.docs com.dropbox.android notion.id md.obsidian com.evernote com.trello com.figma.mirror com.canva.editor com.deepl.mobiletranslator com.google.android.apps.translate com.openai.chatgpt com.anthropic.claude ai.perplexity.app.android com.google.android.apps.bard com.Slack com.microsoft.teams us.zoom.videomeetings com.github.android org.wikipedia com.duolingo com.strava com.fitbit.FitbitMobile com.nike.ntc com.google.android.apps.fitness com.nextcloud.client com.x8bit.bitwarden com.google.android.googlequicksearchbox com.android.chrome com.chrome.beta org.mozilla.firefox com.brave.browser com.opera.browser com.opera.gx com.duckduckgo.mobile.android com.microsoft.emmx",
    Area.GAMES to "com.roblox.client com.epicgames.portal com.ea.gp.fifamobile com.scee.psxandroid com.microsoft.xboxone.smartglass com.nintendo.znca com.tencent.ig com.chess com.valvesoftware.android.steam.community com.valvesoftware.android.steam.friendsui com.google.android.play.games com.mojang.minecraftpe com.supercell.clashroyale com.supercell.brawlstars com.supercell.clashofclans",
    Area.TRAVEL to "com.google.android.apps.maps com.waze net.osmand com.ubercab me.lyft.android ee.mtakso.client de.hafas.android.db de.bahn.dbnav de.flixbus.app com.lufthansa.android.lufthansa com.airbnb.android com.booking com.tripadvisor.tripadvisor de.komoot.android com.google.android.projection.gearhead",
    Area.MONEY to "com.paypal.android.p2pmobile com.myklarnamobile com.revolut.revolut de.number26.android com.transferwise.android com.google.android.apps.walletnfcrel com.starfinanz.smob.android.sfinanzstatus de.ingdiba.bankingapp de.commerzbanking.mobil de.traderepublic.app",
    Area.PHONE to "com.google.android.dialer com.google.android.apps.messaging com.google.android.contacts com.google.android.GoogleCamera com.google.android.deskclock com.google.android.calculator com.google.android.documentsui com.google.android.apps.nbu.files com.google.android.apps.weather com.google.android.apps.recorder com.google.android.apps.safetyhub com.google.android.apps.chromecast.app com.android.vending",
).flatMap { (a, p) -> p.split(' ').map { it to a } }.toMap()

/** Ordnet eine App ein: bekannte Pakete zuerst, dann die Angabe der App selbst (ApplicationInfo.category), dann der Paketname. */
fun areaOf(pkg: String, category: Int): Area = AREAS[pkg] ?: when (category) {
    0 -> Area.GAMES
    1, 2, 3, 5 -> Area.MEDIA
    4 -> Area.SOCIAL
    6 -> Area.TRAVEL
    7 -> Area.DAILY
    else -> when {
        listOf("bank", "sparkasse", "finanz").any { it in pkg.lowercase() } -> Area.MONEY
        listOf("com.android.", "com.nothing.", "com.samsung.", "com.sec.").any { pkg.startsWith(it) } -> Area.PHONE
        else -> Area.MORE
    }
}

/** Der Würfel mit den oft benutzten Apps. Er füllt sich selbst. */
const val OFTEN = "OFT"
/** Reihenfolge der Würfel, solange niemand sie ändert. */
val CUBES = listOf(OFTEN) + Area.entries.map { it.name }

/**
 * Verteilt Apps auf Würfel und stellt sie in die Reihenfolge [order]. Mit nur einer App wandert ein Würfel zu „Weitere“, außer er steht in [keep].
 * Selbst angelegte ([own]) bleiben auch leer stehen.
 */
fun <A> cubes(apps: List<A>, order: List<String> = CUBES, keep: Set<String> = emptySet(), own: Collection<String> = emptySet(), of: (A) -> String): List<Pair<String, List<A>>> {
    val more = Area.MORE.name
    val big = apps.groupBy(of).filter { (it.value.size > 1 || it.key in keep || it.key in own) && it.key != more }
    val rest = apps.filter { of(it) !in big }
    val all = own.associateWith { emptyList<A>() } + big + if (rest.isEmpty()) emptyMap() else mapOf(more to rest)
    return order.mapNotNull { id -> all[id]?.let { id to it } }
}

/** Übernimmt die neue Reihenfolge der sichtbaren Würfel. Die gerade unsichtbaren behalten ihren Platz. */
fun arrange(full: List<String>, shown: List<String>): List<String> { val next = shown.iterator(); val set = shown.toSet(); return full.map { if (it in set) next.next() else it } }

/**
 * So sieht eine Glas-Uhr aus. size ist die Breite im Verhältnis zum Widget, high die Höhe einer Ziffer im Verhältnis zu ihrer Breite
 * (0 = so hoch, wie Platz ist), glass geht von klar bis milchig.
 */
data class ClockLook(val size: Float = 1f, val high: Float = 0f, val glass: Float = .5f) {
    override fun toString() = "$size;$high;$glass"
    companion object {
        /** Liest, was toString geschrieben hat. Alles andere ergibt die normale Uhr. */
        fun of(s: String): ClockLook = s.split(';').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 3 }?.let { (a, b, c) -> ClockLook(a.coerceIn(.5f, 1f), if (b <= 0) 0f else b.coerceIn(CLOCK_LOW, CLOCK_HIGH), c.coerceIn(0f, 1f)) } ?: ClockLook()
    }
}
const val CLOCK_LOW = 2f
const val CLOCK_HIGH = 4.8f

/** Ist eine Wischbewegung eher senkrecht gemeint? Der Daumen wischt im Bogen, deshalb zählt auch deutlich schräg noch dazu. */
fun steep(x: Float, y: Float) = kotlin.math.abs(y) > kotlin.math.abs(x) * .6f
