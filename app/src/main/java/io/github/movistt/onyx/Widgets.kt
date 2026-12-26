package io.github.movistt.onyx

import androidx.compose.ui.graphics.FilterQuality
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

fun Calendar.de(p: String): String = SimpleDateFormat(p, Locale.GERMAN).format(time)

fun weatherGlyph(code: Int, day: Boolean) = when (code) {
    0, 1 -> if (day) "sun" else "moon-stars"
    2 -> if (day) "cloud-sun" else "cloud"
    3 -> "cloud"
    45, 48 -> "cloud-fog"
    in 71..77, 85, 86 -> "cloud-snow"
    in 95..99 -> "cloud-lightning"
    else -> "cloud-rain"
}
fun weatherText(code: Int) = when (code) {
    0 -> "Klar"; 1 -> "Meist klar"; 2 -> "Teils bewölkt"; 3 -> "Bedeckt"; 45, 48 -> "Nebel"
    in 51..57 -> "Nieselregen"; 61, 80 -> "Leichter Regen"; 63, 81 -> "Regen"; 65, 82 -> "Starker Regen"; 66, 67 -> "Eisregen"
    71, 85 -> "Leichter Schnee"; in 72..77, 86 -> "Schnee"; in 95..99 -> "Gewitter"; else -> "Wechselhaft"
}
fun deg(n: Int) = "$n°".replace('-', '−')

/** Symbol frei auf dem Hintergrund. Das Bild hat rundum Luft, deshalb wird es größer gezeichnet als sein Platz. */
@Composable
private fun LooseIcon(img: ImageBitmap?, h: Dp) = Box(Modifier.padding(end = h * .13f).size(h * .36f), Alignment.Center) { img?.let { Image(it, null, Modifier.requiredSize(h * .62f), filterQuality = FilterQuality.High) } }

/** Symbol mit zwei Zeilen, ohne Kasten. So sehen Wetter und App-Funktionen gleich aus. */
@Composable
fun Loose(img: ImageBitmap?, title: String, sub: String?, h: Dp) = Row(verticalAlignment = Alignment.CenterVertically) {
    LooseIcon(img, h)
    Column {
        T(title, h * .15f, w = 600, lines = 2, height = 1.15f, shadow = true)
        if (sub != null) T(sub, h * .12f, Modifier.padding(top = h * .015f), w = 500, color = Ice, shadow = true)
    }
}

/** Inhalt eines eigenen Widgets. w und h sind die Außenmaße. */
@Composable
fun OwnWidget(store: Store, type: Own, w: Dp, h: Dp, radius: Dp, photo: String = "", look: ClockLook = ClockLook(), onTimer: () -> Unit = {}, onAccess: () -> Unit = {}) {
    val q = min(w, h)
    val now = store.now
    Box(Modifier.size(w, h)) {
        when (type) {
            Own.TALL -> T(now.de("EEEE, d. MMMM"), w * .055f * look.date(), Modifier.align(Alignment.TopCenter), w = 500, color = Color(0xE6FFFFFF), shadow = true)
            Own.ROUND -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                T(now.de("EEEE, d. MMMM"), min(h * .11f, w * .082f), Modifier.padding(bottom = h * .02f), w = 500, color = Color(0xF2FFFFFF), shadow = true)
                BigTime(now.de("HH:mm"), min(h * .62f, w * .325f))
            }
            Own.SKY -> Column(Modifier.fillMaxSize(), Arrangement.Center) {
                val x = store.weather
                if (store.city == null) Loose(glyphLogo("cloud-sun"), "Wetter", "Stadt wählen", h)
                else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LooseIcon(glyphLogo(x?.let { weatherGlyph(it.code, it.day) } ?: "cloud"), h)
                        T(x?.let { deg(it.temp) } ?: "–", h * .36f, w = 600, tight = -.02f, height = 1.15f, shadow = true)
                    }
                    T((x?.let { weatherText(it.code) } ?: "Lädt …").uppercase(Locale.GERMAN), h * .115f, Modifier.padding(top = h * .04f), w = 600, color = Ice, tight = .08f, shadow = true)
                    if (x != null) T("${deg(x.min)} | ${deg(x.max)}", h * .125f, Modifier.padding(top = h * .02f), w = 500, color = Ice, shadow = true)
                }
            }
            Own.STRIP -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                val today = (now[Calendar.DAY_OF_WEEK] + 5) % 7
                for (i in 0..6) {
                    val d = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, i - today) }[Calendar.DAY_OF_MONTH]
                    val on = i == today
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        T(listOf("MO", "DI", "MI", "DO", "FR", "SA", "SO")[i], h * .115f, w = 600, color = if (on) Color.White else Ice, tight = .06f, shadow = true)
                        Spacer(Modifier.height(h * .07f))
                        Box(Modifier.size(min(h * .38f, w * .115f)).then(if (on) Modifier.border(1.2.dp, Ice, CircleShape) else Modifier), Alignment.Center) { T("$d", h * .165f, w = if (on) 600 else 500, color = if (on) Color.White else Ice, shadow = true) }
                    }
                }
            }
            Own.AGENDA -> Column(Modifier.fillMaxSize().padding(horizontal = w * .01f), Arrangement.spacedBy(h * .1f, Alignment.CenterVertically)) {
                val l = if (!store.agendaOk) listOf(Event("Termine anzeigen", "Tippen und Kalender erlauben")) else store.events.ifEmpty { listOf(Event("Keine Termine", "In den nächsten 14 Tagen")) }
                for (e in l) Row(Modifier.height(h * .38f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(2.dp).fillMaxHeight().background(Color(0xB3FFFFFF), CircleShape))
                    Spacer(Modifier.width(12.dp))
                    Column { T(e.title, h * .15f, w = 500, color = Color.White, shadow = true); T(e.whenText, h * .12f, w = 500, color = Ice, shadow = true) }
                }
            }
            Own.DOTS -> {
                val days = now.getActualMaximum(Calendar.DAY_OF_YEAR)
                val day = now[Calendar.DAY_OF_YEAR]
                Column(Modifier.fillMaxSize().padding(q * .125f), Arrangement.SpaceBetween) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { T(now.de("yyyy"), q * .092f, w = 600); T("${day * 100 / days} %", q * .08f, w = 500, color = Mute) }
                    Canvas(Modifier.fillMaxWidth().height(q * .6f)) {
                        val cols = 21
                        val rows = (days + cols - 1) / cols
                        for (i in 0 until days) drawCircle(if (i + 1 == day) Color.White else if (i < day) Color(0xA6FFFFFF) else Color(0x29FFFFFF), size.width / cols * if (i + 1 == day) .42f else .28f, Offset(size.width * (i % cols + .5f) / cols, size.height * (i / cols + .5f) / rows))
                    }
                }
            }
            Own.CLOCK -> Column(Modifier.fillMaxSize(), Arrangement.spacedBy(q * -.12f, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                T("%02d".format(now[Calendar.HOUR_OF_DAY]), q * .43f, w = 200, tight = -.05f, height = .94f)
                T("%02d".format(now[Calendar.MINUTE]), q * .43f, w = 200, tight = -.05f, height = .94f, color = Color(0xFFA4A9AF))
            }
            Own.WORDS -> Column(Modifier.fillMaxSize().padding(horizontal = q * .105f), Arrangement.Center) {
                val l = timeWords(now[Calendar.HOUR_OF_DAY], now[Calendar.MINUTE])
                l.forEachIndexed { i, t -> T(t, q * .175f, w = if (i == l.lastIndex) 500 else 200, color = if (i == l.lastIndex) Color.White else Soft, tight = -.03f, height = 1.18f) }
            }
            Own.CAL -> CalendarBody(now, q)
            Own.BAT -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Canvas(Modifier.size(q * .78f)) {
                    val st = Stroke(size.width * .055f, cap = StrokeCap.Round)
                    val o = Offset(st.width / 2, st.width / 2)
                    val s = Size(size.width - st.width, size.height - st.width)
                    drawArc(Color(0x2EFFFFFF), 0f, 360f, false, o, s, style = st)
                    drawArc(Color.White, -90f, 3.6f * store.battery, false, o, s, style = st)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph(if (store.charging) "lightning" else "battery-high", q * .15f)
                    T("${store.battery} %", q * .2f, w = 200, tight = -.04f)
                }
            }
            Own.WEATHER -> {
                val x = store.weather
                Column(Modifier.fillMaxSize().padding(q * .125f), Arrangement.SpaceBetween) {
                    if (store.city == null) {
                        Glyph("cloud-sun", q * .22f)
                        T("Tippen und\nStadt wählen", q * .088f, w = 500, lines = 2, color = Soft)
                    } else {
                        Column {
                            T(store.city!!.name, q * .092f, w = 600)
                            T(x?.let { deg(it.temp) } ?: "–", q * .29f, w = 300, tight = -.04f, height = 1.12f)
                        }
                        Column {
                            Glyph(x?.let { weatherGlyph(it.code, it.day) } ?: "cloud", q * .135f)
                            T(x?.let { weatherText(it.code) } ?: "Lädt …", q * .08f, Modifier.padding(top = q * .012f), w = 500)
                            if (x != null) T("H: ${deg(x.max)}  T: ${deg(x.min)}", q * .08f, color = Soft)
                        }
                    }
                }
            }
            Own.PHOTO -> {
                val img by produceState<ImageBitmap?>(null, photo) {
                    value = withContext(Dispatchers.IO) {
                        if (photo.isEmpty()) Walls.draw("Nebel", 420, 420).asImageBitmap()
                        else BitmapFactory.decodeFile(File(store.ctx.filesDir, photo).path, BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap()
                    }
                }
                img?.let { Image(it, "Foto", Modifier.fillMaxSize().clip(RoundedCornerShape(radius)), contentScale = ContentScale.Crop) }
            }
            Own.DAY -> Row(Modifier.fillMaxSize().padding(horizontal = w * .055f), verticalAlignment = Alignment.CenterVertically) {
                val a = h * .39f
                val big = 50
                Column(verticalArrangement = Arrangement.spacedBy(h * .016f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(h * .016f)) {
                        Leaf(a, store.weather?.let { weatherGlyph(it.code, it.day) } ?: "cloud", store.weather?.let { deg(it.temp) } ?: "–", RoundedCornerShape(big, big, 18, big))
                        Leaf(a, "calendar-blank", now[Calendar.DAY_OF_MONTH].toString(), RoundedCornerShape(big, big, big, 18))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(h * .016f)) {
                        Leaf(a, if (store.charging) "lightning" else "battery-high", "${store.battery} %", RoundedCornerShape(big, 18, big, big))
                        Leaf(a, "alarm", store.alarm ?: "–", RoundedCornerShape(18, big, big, big))
                    }
                }
                Spacer(Modifier.width(w * .05f))
                Column {
                    val d = now.de("EEEE")
                    T(d, min(h * .27f, w * (.86f / d.length)), w = 200, tight = -.045f)
                    T(now.de("d. MMMM"), h * .1f, w = 500, color = Soft)
                }
            }
            Own.WEEK -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                val d = now.de("EEEE")
                T(d, min(h * .36f, w * (1.3f / d.length)), w = 200, tight = -.05f, height = 1.1f)
                T(now.de("d. MMMM yyyy"), h * .095f, w = 500, color = Soft)
                Row(Modifier.padding(top = h * .08f), Arrangement.spacedBy(h * .045f)) {
                    val today = (now[Calendar.DAY_OF_WEEK] + 5) % 7
                    repeat(7) { Box(Modifier.size(h * .042f).background(if (it == today) Color.White else Color(0x3DFFFFFF), CircleShape)) }
                }
            }
            Own.MUSIC -> MusicBody(store, w, h, radius, onAccess)
            Own.TIMER -> TimerBody(store.timer, q, onTimer)
            Own.GEAR -> GearBody(store, w, h)
        }
    }
}

@Composable
private fun Leaf(size: Dp, glyph: String, text: String, shape: RoundedCornerShape) =
    Column(Modifier.size(size).background(Color(0x1CFFFFFF), shape), Arrangement.Center, Alignment.CenterHorizontally) {
        Glyph(glyph, size * .4f)
        T(text, size * .26f, w = 500)
    }

@Composable
private fun CalendarBody(now: Calendar, q: Dp) {
    val today = now[Calendar.DAY_OF_MONTH]
    val first = (now.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
    val lead = (first[Calendar.DAY_OF_WEEK] + 5) % 7
    val last = now.getActualMaximum(Calendar.DAY_OF_MONTH)
    val rows = (lead + last + 6) / 7
    Column(Modifier.fillMaxSize().padding(start = q * .1f, end = q * .1f, top = q * .12f, bottom = q * .095f)) {
        T(now.de("MMMM"), q * .09f, Modifier.padding(start = q * .025f, bottom = q * .03f), w = 600)
        val fs = q * .062f
        @Composable fun RowScope.cell(t: String, on: Boolean = false, soft: Boolean = false) = Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
            if (on) Box(Modifier.size(q * .105f).background(Color.White, CircleShape))
            T(t, fs, w = if (on) 600 else 500, color = if (on) Ink else if (soft) Color(0xFFA5A8AD) else Color(0xFFE6E7E9), align = TextAlign.Center)
        }
        Row(Modifier.weight(1f)) { "MDMDFSS".forEach { cell(it.toString(), soft = true) } }
        for (r in 0 until rows) Row(Modifier.weight(1f)) { for (c in 0..6) { val d = r * 7 + c - lead + 1; cell(if (d in 1..last) d.toString() else "", d == today) } }
    }
}

/** Restzeit im Ring, darunter Start und Pause. Ein Tipp daneben öffnet die Einstellungen. */
@Composable
private fun TimerBody(t: Countdown, q: Dp, flip: () -> Unit) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    val end = t.end
    val now by produceState(System.currentTimeMillis(), end) { while (isActive) { value = System.currentTimeMillis(); if (end <= value) break; delay(((end - value) % 1000).let { if (it < 20) it + 1000 else it }) } }
    val rest = t.rest(if (end > 0) now else 0)
    Canvas(Modifier.size(q * .8f)) {
        val st = Stroke(size.width * .05f, cap = StrokeCap.Round)
        val o = Offset(st.width / 2, st.width / 2)
        val s = Size(size.width - st.width, size.height - st.width)
        drawArc(Color(0x2EFFFFFF), 0f, 360f, false, o, s, style = st)
        val part = if (t.total > 0) (rest / t.total.toFloat()).coerceIn(0f, 1f) else 0f
        if (part > 0) drawArc(if (t.running) Color.White else Color(0x99FFFFFF), -90f, 360f * part, false, o, s, style = st)
    }
    val text = restText(rest)
    T(text, q * if (text.length > 5) .15f else .2f, Modifier.offset(y = q * -.05f), w = 300, tight = -.04f, color = if (t.running || t.left == 0L) Color.White else Soft)
    Box(Modifier.offset(y = q * .16f).size(q * .3f).clip(CircleShape).clickable(role = Role.Button, onClick = flip).semantics { contentDescription = if (t.running) "Timer pausieren" else "Timer starten" }, Alignment.Center) { Glyph(if (t.running) "pause-fill" else "play-fill", q * .11f) }
}

/** Akku des Handys und aller verbundenen Geräte als Ringe. Sie werden so groß, wie es das Feld erlaubt. */
@Composable
private fun GearBody(store: Store, w: Dp, h: Dp) {
    val all = listOf(Charge("Handy", "device-mobile", store.battery)) + store.gear.list
    if (all.size == 1 && w < h * 1.5f) return Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        val d = min(w, h) * .46f
        ChargeRing(all[0], d, store.charging)
        T("${store.battery} %", d * .27f, Modifier.padding(top = d * .1f), w = 500, tight = -.02f)
        T(if (store.gear.allowed) "Nur das Handy" else "Tippen für\nKopfhörer und Uhr", d * .16f, Modifier.padding(top = d * .02f), color = Soft, align = TextAlign.Center, lines = 2)
    }
    if (all.size == 1) return Row(Modifier.fillMaxSize().padding(horizontal = h * .16f), verticalAlignment = Alignment.CenterVertically) {
        val d = min(h * .62f, w * .34f)
        ChargeRing(all[0], d, store.charging)
        Spacer(Modifier.width(d * .22f))
        Column {
            T("${store.battery} %", d * .3f, w = 500, tight = -.02f)
            T(if (store.gear.allowed) "Kein Gerät verbunden" else "Tippen für Kopfhörer und Uhr", d * .17f, Modifier.padding(top = d * .03f), color = Soft, lines = 2)
        }
    }
    val shown = all.take(if (w > h * 1.6f && h < 160.dp && w < 260.dp) 2 else 4)
    // Die Aufteilung, bei der die Ringe am größten werden
    val cols = (1..shown.size).maxBy { c -> min(w / c, h / ((shown.size + c - 1) / c)).value }
    Column(Modifier.fillMaxSize().padding(horizontal = w * .02f), Arrangement.SpaceEvenly) {
        for (row in shown.chunked(cols)) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            val slot = min(w / cols, h / ((shown.size + cols - 1) / cols))
            for (c in row) Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "${c.name}: ${c.level?.let { "$it Prozent" } ?: "Akku unbekannt"}" }, horizontalAlignment = Alignment.CenterHorizontally) {
                ChargeRing(c, slot * .6f, c.glyph == "device-mobile" && store.charging)
                T(c.level?.let { "$it %" } ?: "–", slot * .135f, Modifier.padding(top = slot * .05f), w = 500)
            }
            repeat(cols - row.size) { Spacer(Modifier.width(slot * .6f)) }
        }
    }
}

@Composable
private fun ChargeRing(c: Charge, d: Dp, plug: Boolean) = Box(Modifier.size(d), Alignment.Center) {
    Canvas(Modifier.fillMaxSize()) {
        val st = Stroke(size.width * .085f, cap = StrokeCap.Round)
        val o = Offset(st.width / 2, st.width / 2)
        val s = Size(size.width - st.width, size.height - st.width)
        drawArc(Color(0x2EFFFFFF), 0f, 360f, false, o, s, style = st)
        c.level?.let { drawArc(Color.White, -90f, 3.6f * it, false, o, s, style = st) }
    }
    Glyph(c.glyph, d * .42f)
    if (plug) Box(Modifier.align(Alignment.TopCenter).offset(y = d * -.06f).size(d * .24f).background(Color(0xFF1C1D22), CircleShape), Alignment.Center) { Glyph("lightning", d * .18f) }
}

@Composable
private fun MusicBody(store: Store, w: Dp, h: Dp, radius: Dp, onAccess: () -> Unit) {
    val s = store.song
    Row(Modifier.fillMaxSize().padding(horizontal = w * .05f), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(h * .76f).clip(RoundedCornerShape(radius * .68f)).background(Color(0x1CFFFFFF)), Alignment.Center) {
            if (s?.art != null) Image(s.art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Glyph("music-notes", h * .3f)
        }
        Spacer(Modifier.width(w * .05f))
        Column(Modifier.weight(1f)) {
            if (!store.musicOk) {
                T("Musik verbinden", h * .115f, w = 600)
                T("Einmal Zugriff erlauben, dann siehst du hier deinen Titel.", h * .088f, color = Soft, lines = 3)
                Box(Modifier.padding(top = h * .06f).clip(CircleShape).background(Color(0x24FFFFFF)).border(1.dp, Color(0x38FFFFFF), CircleShape).clickable(onClick = onAccess).padding(horizontal = h * .11f, vertical = h * .05f)) { T("Einrichten", h * .09f, w = 600) }
                return@Column
            }
            T(s?.title ?: "Keine Musik", h * .115f, w = 600)
            T(s?.artist?.ifEmpty { null } ?: if (s == null) "Starte etwas in deiner Musik-App" else " ", h * .09f, color = Soft)
            val part by produceState(0f, s) {
                while (isActive) {
                    value = if (s == null || s.len <= 0) 0f else ((s.pos + if (s.playing) ((SystemClock.elapsedRealtime() - s.at) * s.speed).toLong() else 0L) / s.len.toFloat()).coerceIn(0f, 1f)
                    if (s?.playing != true) break
                    delay(1000)
                }
            }
            Box(Modifier.padding(top = h * .06f, bottom = h * .02f).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0x40FFFFFF))) { Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(Color.White)) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                for ((g, step, label) in listOf(Triple("skip-back-fill", -1, "Zurück"), Triple(if (s?.playing == true) "pause-fill" else "play-fill", 0, if (s?.playing == true) "Pause" else "Abspielen"), Triple("skip-forward-fill", 1, "Weiter")))
                    Box(Modifier.size(44.dp, h * .27f).clip(CircleShape).clickable(enabled = s != null) { store.music(step) }.semantics { contentDescription = label }, Alignment.Center) { Glyph(g, h * .16f, color = if (s != null) Color.White else Color(0x66FFFFFF)) }
            }
        }
    }
}
