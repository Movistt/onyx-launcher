package io.github.movistt.onyx

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.media.*
import android.net.Uri
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Restzeit als Text. Angefangene Sekunden zählen noch mit, so steht 0:00 erst da, wenn die Zeit wirklich um ist. */
fun restText(ms: Long): String { val s = (ms + 999) / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

/** Der eine Timer von Onyx. Android weckt zum Ende selbst, deshalb klingelt er auch, wenn das Handy schläft oder Onyx nicht läuft. */
class Countdown(private val ctx: Context, private val prefs: SharedPreferences) {
    /** Eingestellte Dauer in Millisekunden. */
    var total by mutableLongStateOf(prefs.getLong("timerTotal", 600_000)); private set
    /** Zeitpunkt, zu dem er klingelt. 0 heißt: Er läuft nicht. */
    var end by mutableLongStateOf(prefs.getLong("timerEnd", 0)); private set
    /** Rest eines angehaltenen Timers. */
    var left by mutableLongStateOf(prefs.getLong("timerLeft", 0)); private set
    var ringing by mutableStateOf(false)
    /** Klingelton, null ist der Alarmton des Handys. */
    var sound by mutableStateOf(prefs.getString("timerSound", null)); private set
    var loud by mutableFloatStateOf(prefs.getFloat("timerLoud", .8f)); private set
    var shake by mutableStateOf(prefs.getBoolean("timerShake", true)); private set

    val running get() = end > 0
    fun rest(now: Long = System.currentTimeMillis()) = if (end > 0) (end - now).coerceIn(0, maxOf(total, 60_000)) else if (left > 0) left else total

    init {
        // Nach einem Neustart des Handys sind Androids Wecker weg
        if (end > System.currentTimeMillis()) arm() else if (end > 0) keep(0, 0)
    }

    private fun keep(end: Long, left: Long, total: Long = this.total) {
        this.end = end; this.left = left; this.total = total
        prefs.edit().putLong("timerEnd", end).putLong("timerLeft", left).putLong("timerTotal", total).apply()
    }
    fun choose(ms: Long) { disarm(); keep(0, 0, ms) }
    fun start() { val ms = if (left > 0) left else total; if (ms > 0) { keep(System.currentTimeMillis() + ms, 0); arm() } }
    fun pause() { val r = rest(); disarm(); keep(0, r) }
    fun reset() { disarm(); keep(0, 0) }
    fun flip() { if (running) pause() else start() }
    /** Es klingelt: Der Timer steht danach wieder auf seiner vollen Zeit. */
    fun rang() { keep(0, 0); ringing = true }
    fun more(ms: Long) { ringing = false; keep(System.currentTimeMillis() + ms, 0); arm() }

    fun changeSound(uri: String?) { sound = uri; prefs.edit().putString("timerSound", uri).apply() }
    fun changeLoud(v: Float) { loud = v; prefs.edit().putFloat("timerLoud", v).apply() }
    fun changeShake(v: Boolean) { shake = v; prefs.edit().putBoolean("timerShake", v).apply() }
    /** Fragt das Handy nach dem Namen, also nicht im Hauptfaden aufrufen. */
    fun soundName(): String = sound?.let { runCatching { RingtoneManager.getRingtone(ctx, Uri.parse(it))?.getTitle(ctx) }.getOrNull() } ?: "Alarmton des Handys"

    private val alarms get() = ctx.getSystemService(AlarmManager::class.java)
    private fun bell() = PendingIntent.getForegroundService(ctx, 1, Intent(ctx, Bell::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun arm() {
        val show = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching { alarms.setAlarmClock(AlarmManager.AlarmClockInfo(end, show), bell()) }.onFailure { runCatching { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, bell()) } }
    }
    private fun disarm() { runCatching { alarms.cancel(bell()) } }
}

/**
 * Der Klang des Alarms. Er läuft als Wecker und damit auch bei „Lautlos“ und „Vibrieren“. Die Weckerlautstärke des Handys wird
 * dafür kurz auf den eingestellten Wert gebracht und danach zurückgestellt.
 */
class Chime(private val ctx: Context, private val timer: Countdown) {
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val shaker = ctx.getSystemService(VibratorManager::class.java).defaultVibrator
    private val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(how).build()
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var before = -1
    private var mine = -1
    private var on = false

    fun start() {
        if (on) return
        on = true
        runCatching { audio.requestAudioFocus(focus) }
        runCatching { before = audio.getStreamVolume(AudioManager.STREAM_ALARM) }
        volume()
        if (timer.shake) runCatching {
            val wave = VibrationEffect.createWaveform(longArrayOf(0, 500, 300, 500, 900), 0)
            if (Build.VERSION.SDK_INT >= 33) shaker.vibrate(wave, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)) else @Suppress("DEPRECATION") shaker.vibrate(wave, how)
        }
        play(listOfNotNull(timer.sound?.let { Uri.parse(it) }, RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_ALARM), RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_RINGTONE)))
    }
    /** Bringt den Wecker auf die eingestellte Lautstärke, mindestens auf die leiseste hörbare. */
    fun volume() {
        if (on) runCatching { mine = ceil(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * timer.loud).toInt().coerceAtLeast(1); audio.setStreamVolume(AudioManager.STREAM_ALARM, mine, 0) }
    }
    /** Lässt sich ein Ton nicht abspielen, kommt der nächste dran, zuletzt ein einfacher Piepton. */
    private fun play(l: List<Uri>) {
        if (!on) return
        val u = l.firstOrNull() ?: return beep()
        val p = MediaPlayer()
        player = p
        fun next() { if (player === p) { player = null; runCatching { p.release() }; play(l.drop(1)) } }
        try {
            p.setAudioAttributes(how)
            p.setDataSource(ctx, u)
            p.isLooping = true
            p.setOnPreparedListener { if (player === p) runCatching { p.start() }.onFailure { next() } }
            p.setOnErrorListener { _, _, _ -> next(); true }
            p.prepareAsync()
        } catch (_: Exception) { next() }
    }
    private fun beep() {
        if (!on) return
        if (tone == null) tone = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull()
        tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 700)
        main.postDelayed(::beep, 1200)
    }
    fun stop() {
        if (!on) return
        on = false
        main.removeCallbacksAndMessages(null)
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        tone?.release()
        tone = null
        runCatching { shaker.cancel() }
        // Hat jemand während des Klingelns selbst an der Lautstärke gedreht, gilt das
        runCatching { if (before >= 0 && audio.getStreamVolume(AudioManager.STREAM_ALARM) == mine) audio.setStreamVolume(AudioManager.STREAM_ALARM, before, 0) }
        runCatching { audio.abandonAudioFocusRequest(focus) }
    }
}

/** Klingelt, bis jemand stoppt, höchstens zehn Minuten. */
class Bell : Service() {
    private val timer get() = (application as OnyxApp).store.timer
    private var chime: Chime? = null
    private var lock: PowerManager.WakeLock? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            STOP -> { timer.ringing = false; stopSelf() }
            MORE -> { timer.more(60_000); stopSelf() }
            else -> ring()
        }
        return START_NOT_STICKY
    }
    private fun ring() {
        val note = note()
        try { if (Build.VERSION.SDK_INT >= 34) startForeground(7, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED) else startForeground(7, note) } catch (_: Exception) { getSystemService(NotificationManager::class.java).notify(7, note) }
        if (chime != null) return
        timer.rang()
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "onyx:timer").apply { acquire(LONGEST + 5_000) }
        chime = Chime(this, timer).also { it.start() }
        main.postDelayed({ timer.ringing = false; stopSelf() }, LONGEST)
    }
    private fun note(): Notification {
        val m = getSystemService(NotificationManager::class.java)
        // Den Ton macht Chime. Der Kanal selbst bleibt still, sonst klänge beides
        m.createNotificationChannel(NotificationChannel("timer", "Timer", NotificationManager.IMPORTANCE_HIGH).apply { description = "Wenn ein Timer abgelaufen ist"; setSound(null, null); enableVibration(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        fun act(a: String) = PendingIntent.getService(this, a.hashCode(), Intent(this, Bell::class.java).setAction(a), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val full = PendingIntent.getActivity(this, 3, Intent(this, BellActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun button(t: String, a: String) = Notification.Action.Builder(null, t, act(a)).build()
        return Notification.Builder(this, "timer").setSmallIcon(R.drawable.ic_timer).setContentTitle("Timer abgelaufen").setContentText("Tippe auf Stopp, um den Alarm zu beenden").setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true).setContentIntent(full).setFullScreenIntent(full, true).setDeleteIntent(act(STOP)).addAction(button("Stopp", STOP)).addAction(button("1 Minute mehr", MORE))
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).build()
    }
    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        chime?.stop()
        chime = null
        timer.ringing = false
        lock?.let { if (it.isHeld) it.release() }
        getSystemService(NotificationManager::class.java).cancel(7)
        super.onDestroy()
    }
    companion object {
        const val STOP = "stopp"
        const val MORE = "mehr"
        private const val LONGEST = 600_000L
        fun tell(c: Context, a: String) { runCatching { c.startService(Intent(c, Bell::class.java).setAction(a)) } }
    }
}

/** Zeigt den Alarm auch über dem Sperrbildschirm. */
class BellActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        val timer = (application as OnyxApp).store.timer
        setContent {
            LaunchedEffect(timer.ringing) { if (!timer.ringing) finish() }
            Ringing(timer) { Bell.tell(this, it) }
        }
    }
}

/** Der abgelaufene Timer, groß über allem. */
@Composable
fun Ringing(timer: Countdown, tell: (String) -> Unit) = Box(Modifier.fillMaxSize().background(Color(0xF508090B)).pointerInput(Unit) { detectTapGestures { } }.systemBarsPadding().padding(28.dp)) {
    BackHandler { }
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        Glyph("alarm", 64.dp)
        T("Zeit ist um", 34.dp, Modifier.padding(top = 22.dp), w = 600, align = TextAlign.Center, tight = -.02f, system = true)
        T("Timer über ${restText(timer.total)}", 17.dp, Modifier.padding(top = 6.dp), color = Soft, align = TextAlign.Center, system = true)
    }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Button("Stopp", true, Modifier.fillMaxWidth().heightIn(min = 68.dp)) { tell(Bell.STOP) }
        Button("1 Minute mehr", false, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { tell(Bell.MORE) }
    }
}
