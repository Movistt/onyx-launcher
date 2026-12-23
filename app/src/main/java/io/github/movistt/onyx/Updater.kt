package io.github.movistt.onyx

import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val LATEST = "https://api.github.com/repos/Movistt/onyx-launcher/releases/latest"
private const val STATUS = "io.github.movistt.onyx.INSTALL"

sealed interface Update {
    data object Idle : Update
    data object Checking : Update
    data object Current : Update
    data class Found(val version: String, val url: String, val size: Long) : Update
    data class Loading(val version: String, val part: Float) : Update
    data class Failed(val text: String) : Update
}

/** Sucht auf Knopfdruck die neueste Version auf GitHub, lädt sie und übergibt sie dem Installer von Android. */
class Updater(private val store: Store) {
    private val ctx = store.ctx
    val version: String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty()
    var state by mutableStateOf<Update>(Update.Idle); private set

    init {
        ContextCompat.registerReceiver(ctx, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                        runCatching { ctx.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                    PackageInstaller.STATUS_SUCCESS -> state = Update.Current
                    PackageInstaller.STATUS_FAILURE_ABORTED -> state = Update.Idle
                    else -> state = Update.Failed("Die Installation hat nicht geklappt. Versuch es noch einmal.")
                }
            }
        }, IntentFilter(STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun check() {
        if (state.let { it is Update.Checking || it is Update.Loading && it.part < 1f }) return
        state = Update.Checking
        store.scope.launch {
            state = try {
                val o = store.get(LATEST)
                val v = o.getString("tag_name").removePrefix("v")
                val files = o.getJSONArray("assets")
                val apk = (0 until files.length()).map { files.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }
                if (apk == null || !newer(v, version)) Update.Current else Update.Found(v, apk.getString("browser_download_url"), apk.getLong("size"))
            } catch (e: CancellationException) { throw e } catch (_: Exception) { Update.Failed("GitHub ist nicht erreichbar. Prüf dein Internet und versuch es noch einmal.") }
        }
    }

    /** Gibt false zurück, wenn Onyx erst noch die Erlaubnis zum Installieren braucht. */
    fun install(f: Update.Found): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) return false
        state = Update.Loading(f.version, 0f)
        store.scope.launch {
            try { withContext(Dispatchers.IO) { load(f) } } catch (e: CancellationException) { throw e } catch (_: Exception) { state = Update.Failed("Das Laden hat nicht geklappt. Versuch es noch einmal.") }
        }
        return true
    }
    val permission get() = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", ctx.packageName, null))

    // Android nimmt das Update nur an, wenn es mit demselben Schlüssel signiert ist wie die installierte App.
    private suspend fun load(f: Update.Found) {
        val pi = ctx.packageManager.packageInstaller
        pi.mySessions.forEach { runCatching { pi.abandonSession(it.sessionId) } }
        val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(ctx.packageName); setSize(f.size) })
        try {
            pi.openSession(id).use { s ->
                val c = URL(f.url).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000
                c.readTimeout = 20_000
                try {
                    if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
                    s.openWrite("onyx.apk", 0, f.size).use { out ->
                        c.inputStream.use { inp ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = inp.read(buf)
                                if (n < 0) break
                                currentCoroutineContext().ensureActive()
                                out.write(buf, 0, n)
                                done += n
                                val part = done / f.size.toFloat()
                                withContext(Dispatchers.Main) { state = Update.Loading(f.version, part.coerceAtMost(1f)) }
                            }
                            if (done != f.size) throw IOException("unvollständig")
                        }
                        s.fsync(out)
                    }
                } finally { c.disconnect() }
                s.commit(PendingIntent.getBroadcast(ctx, id, Intent(STATUS).setPackage(ctx.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
            }
        } catch (e: Exception) { runCatching { pi.abandonSession(id) }; throw e }
    }
}
