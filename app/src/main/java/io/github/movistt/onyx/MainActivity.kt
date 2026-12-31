package io.github.movistt.onyx

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.*
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Color
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import kotlin.math.ceil

private const val CONFIGURE = 71

class MainActivity : ComponentActivity() {
    private val store get() = (application as OnyxApp).store
    private var ui: Ui? = null
    var isVisible = false; private set
    /** Der Start war ganz verdeckt, zum Beispiel von einer App. */
    private var away = false

    private var photoFor = -1L
    private var photoPage = -1
    private var pending = 0
    private var pendingPage = 0

    private val photo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) { val fail = { ui?.toast = "Das Foto lässt sich nicht laden" }; if (photoFor < 0) store.photoWall(u, photoPage.takeIf { it >= 0 }, fail) else store.photoFor(photoFor, u, fail) } }
    private val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) configure() else dropPending() }
    private val simple = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    private val calendar = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        store.readAgenda()
        if (!ok && !shouldShowRequestPermissionRationale(android.Manifest.permission.READ_CALENDAR)) { ui?.toast = "Erlaube den Kalender unter Berechtigungen"; ownInfo() }
    }
    private val bluetooth = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        store.gear.start()
        if (!ok && !shouldShowRequestPermissionRationale(android.Manifest.permission.BLUETOOTH_CONNECT)) { ui?.toast = "Erlaube „Geräte in der Nähe“ unter Berechtigungen"; ownInfo() }
    }
    fun askBluetooth() = bluetooth.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
    fun openBluetooth() = open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    private val notes = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    /** Startet oder pausiert den Timer. Beim ersten Mal fragt Onyx, ob es den Alarm als Mitteilung zeigen darf. Klingeln tut er auch ohne. */
    fun flipTimer() {
        store.timer.flip()
        if (store.timer.running && android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED && !store.askedNotes) { store.askedNotes = true; notes.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    }
    private val tones = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) @Suppress("DEPRECATION") store.timer.changeSound(r.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)?.takeIf { it != Settings.System.DEFAULT_ALARM_ALERT_URI }?.toString())
    }
    fun pickSound() {
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM).putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Alarmton").putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true).putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, Settings.System.DEFAULT_ALARM_ALERT_URI).putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, store.timer.sound?.let { Uri.parse(it) } ?: Settings.System.DEFAULT_ALARM_ALERT_URI)
        runCatching { tones.launch(i) }.onFailure { ui?.toast = "Dein Handy hat keine Auswahl für Töne" }
    }
    fun askCalendar() = calendar.launch(android.Manifest.permission.READ_CALENDAR)

    /** Entsperrt: Erst jetzt ist der Start zu sehen. */
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (isVisible) ui?.come() }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        window.isNavigationBarContrastEnforced = false
        b?.let { photoFor = it.getLong("photoFor", -1); photoPage = it.getInt("photoPage", -1); pending = it.getInt("pending"); pendingPage = it.getInt("page") }
        registerReceiver(screen, IntentFilter(Intent.ACTION_USER_PRESENT))
        setContent {
            val scope = rememberCoroutineScope()
            val view = LocalView.current
            HomeScreen(remember { Ui(store, this, scope, view).also { ui = it; if (b == null) settings(intent) } })
        }
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putLong("photoFor", photoFor); o.putInt("photoPage", photoPage); o.putInt("pending", pending); o.putInt("page", pendingPage) }
    override fun onStart() { super.onStart(); isVisible = true; store.start() }
    override fun onResume() { super.onResume(); away = false; if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) ui?.come() }
    override fun onWindowFocusChanged(on: Boolean) { super.onWindowFocusChanged(on); if (on) ui?.come() }
    override fun onStop() { super.onStop(); isVisible = false; away = true; ui?.hide(); store.stop() }
    override fun onDestroy() { unregisterReceiver(screen); super.onDestroy() }
    /**
     * Auch wer aus einer App nach Hause wischt, löst das hier aus. Dann bleibt die Seite, auf der man war. Nur wer schon auf dem Start ist,
     * kommt damit zur ersten Seite. isVisible taugt dafür nicht, je nach Android ist es hier schon wieder wahr.
     */
    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (i.hasCategory(Intent.CATEGORY_HOME)) { if (away) { ui?.over = null; ui?.sel = null } else store.homeTick++ }
        settings(i)
    }
    /** Über das Onyx-Icon geöffnet: Einstellungen zeigen, außer beim allerersten Start. */
    private fun settings(i: Intent) { if (i.hasCategory(Intent.CATEGORY_LAUNCHER) && !store.hint) ui?.over = Over.Options }

    // ---------- Öffnen. Gibt false zurück, wenn nichts Passendes installiert ist.

    private fun fog(): Bundle = ActivityOptions.makeCustomAnimation(this, R.anim.fog_in, R.anim.fog_out).toBundle()
    fun open(i: Intent): Boolean = try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), fog()); true } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
    /** Nicht jedes Handy kennt jede Seite der Einstellungen. Dann öffnen sich wenigstens die Einstellungen selbst. */
    fun setting(action: String) = open(Intent(action)) || open(Intent(Settings.ACTION_SETTINGS))
    fun openApp(a: AppInfo, from: Rect?): Boolean = try {
        store.launcher.startMainActivity(a.info.componentName, a.info.user, from?.let { android.graphics.Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }, fog()); true
    } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false } catch (_: IllegalStateException) { false }
    fun openClock() = open(Intent(AlarmClock.ACTION_SHOW_ALARMS)) || byGlyph("clock")
    fun openCalendar() = open(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(System.currentTimeMillis().toString()).build())) || byGlyph("calendar-dots")
    fun openBattery() = setting(Intent.ACTION_POWER_USAGE_SUMMARY)
    private fun byGlyph(g: String) = store.apps.firstOrNull { glyphFor(it.pkg, it.label) == g }?.let { openApp(it, null) } ?: false
    fun web(q: String) = open(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager_QUERY, q)) || open(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))))
    fun appInfo(a: AppInfo) = runCatching { store.launcher.startAppDetailsActivity(a.info.componentName, a.info.user, null, null) }.isSuccess
    fun uninstall(a: AppInfo) = open(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.pkg, null)).putExtra(Intent.EXTRA_USER, a.info.user))
    fun ownInfo() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    fun musicSettings() = open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, MusicAccess::class.java).flattenToString())) || open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    fun shortcuts(a: AppInfo): List<ShortcutInfo> = runCatching {
        if (!store.launcher.hasShortcutHostPermission()) emptyList()
        else store.launcher.getShortcuts(LauncherApps.ShortcutQuery().setPackage(a.pkg).setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST), a.info.user).orEmpty()
            .filter { it.isEnabled && (it.activity == null || it.activity == a.info.componentName) }.sortedBy { it.rank }.take(4)
    }.getOrDefault(emptyList())
    fun openShort(i: Item, from: android.graphics.Rect?): Boolean { val a = store.app(i.key) ?: return false; return runCatching { store.launcher.startShortcut(a.pkg, i.glyph, from, fog(), a.info.user) }.isSuccess }
    fun openShortcut(s: ShortcutInfo): Boolean = runCatching { store.launcher.startShortcut(s, null, fog()) }.isSuccess

    fun askDefault() {
        val r = getSystemService(RoleManager::class.java)
        if (r.isRoleAvailable(RoleManager.ROLE_HOME) && !r.isRoleHeld(RoleManager.ROLE_HOME)) simple.launch(r.createRequestRoleIntent(RoleManager.ROLE_HOME)) else open(Intent(Settings.ACTION_HOME_SETTINGS))
    }
    fun pickPhoto(id: Long = -1, page: Int? = null) { photoFor = id; photoPage = page ?: -1; photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    @SuppressLint("WrongConstant")
    fun notifications() { runCatching { Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(getSystemService("statusbar")) } }

    // ---------- Fremde Widgets: erlauben, einrichten, ablegen

    fun addForeign(info: AppWidgetProviderInfo, page: Int) {
        pending = store.host.allocateAppWidgetId()
        pendingPage = page
        if (store.widgets.bindAppWidgetIdIfAllowed(pending, info.profile, info.provider, null)) configure()
        else bind.launch(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pending).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile))
    }
    private fun configure() {
        val info = store.widgets.getAppWidgetInfo(pending) ?: return dropPending()
        val optional = info.widgetFeatures.let { it and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0 && it and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0 }
        if (info.configure == null || optional) return place()
        try { store.host.startAppWidgetConfigureActivityForResult(this, pending, 0, CONFIGURE, null) } catch (_: Exception) { dropPending() }
    }
    fun reconfigure(wid: Int) { runCatching { store.host.startAppWidgetConfigureActivityForResult(this, wid, 0, CONFIGURE + 1, null) } }
    private fun place() {
        val info = store.widgets.getAppWidgetInfo(pending) ?: return dropPending()
        val (w, h) = cells(info)
        val p = store.addWidget(pendingPage, Kind.EXT, w, h, wid = pending)
        pending = 0
        ui?.go(p)
    }
    private fun dropPending() { if (pending != 0) store.host.deleteAppWidgetId(pending); pending = 0 }
    fun cells(i: AppWidgetProviderInfo): Pair<Int, Int> {
        val d = resources.displayMetrics.density
        fun n(target: Int, min: Int, step: Int, most: Int) = (if (target > 0) target else ceil(min / d / step).toInt()).coerceIn(1, most)
        return n(i.targetCellWidth, i.minWidth, 85, COLS) to n(i.targetCellHeight, i.minHeight, 100, ROWS)
    }

    @Deprecated("AppWidgetHost kennt nur diesen Weg")
    override fun onActivityResult(q: Int, r: Int, d: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(q, r, d)
        if (q == CONFIGURE) if (r == RESULT_OK) place() else dropPending()
    }
}

private const val SearchManager_QUERY = android.app.SearchManager.QUERY
