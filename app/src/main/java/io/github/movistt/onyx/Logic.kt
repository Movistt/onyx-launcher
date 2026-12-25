package io.github.movistt.onyx

import java.text.Normalizer
import java.text.NumberFormat
import java.util.Locale

/** Kleinbuchstaben ohne Akzente, damit „cafe“ auch „Café“ findet. */
fun norm(s: String): String =
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

/** 0 = beginnt damit, 1 = ein Wort beginnt damit, 2 = kommt vor, null = kein Treffer. */
fun rank(label: String, query: String): Int? {
    val l = norm(label)
    val q = norm(query)
    return when {
        l.startsWith(q) -> 0
        l.split(' ', '-', '.').any { it.startsWith(q) } -> 1
        q in l -> 2
        else -> null
    }
}

/** Ist Version a neuer als b? „1.10.0“ ist neuer als „1.9“. */
fun newer(a: String, b: String): Boolean {
    fun parts(v: String) = v.split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0); if (d != 0) return d > 0 }
    return false
}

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

const val ROWS = 6
const val COLS = 4

fun List<Item>.fits(page: Int, r: Int, c: Int, w: Int, h: Int, except: Long = -1): Boolean {
    if (r < 0 || c < 0 || c + w > COLS || r + h > (if (page < 0) 1 else ROWS) || (page < 0 && h * w > 1)) return false
    return none { it.id != except && it.page == page && it.r < r + h && r < it.r + it.h && it.c < c + w && c < it.c + it.w }
}

/** Erstes freies Feld ab einer Seite. Hinter der letzten Seite beginnt eine neue. */
fun List<Item>.free(from: Int, w: Int, h: Int): Triple<Int, Int, Int> {
    var p = maxOf(0, from)
    while (true) {
        for (r in 0..ROWS - h) for (c in 0..COLS - w) if (fits(p, r, c, w, h)) return Triple(p, r, c)
        p++
    }
}

/** Entfernt leere Seiten und rückt die übrigen auf. */
fun List<Item>.compact(): List<Item> {
    val used = filter { it.page >= 0 }.map { it.page }.distinct().sorted()
    return map { if (it.page < 0) it else it.copy(page = used.indexOf(it.page)) }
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
