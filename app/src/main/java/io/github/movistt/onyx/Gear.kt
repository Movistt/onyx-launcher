package io.github.movistt.onyx

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Ein Gerät mit Akku. level = null heißt: Es ist verbunden, verrät seinen Stand aber nicht. */
data class Charge(val name: String, val glyph: String, val level: Int?)

/** Symbol für ein Bluetooth-Gerät: erst nach dem Namen, dann nach der Art, als die es sich meldet. */
fun gearGlyph(name: String, major: Int, kind: Int): String {
    val n = norm(name)
    fun has(vararg w: String) = w.any { it in n }
    return when {
        has("buds", "airpods", "earbud", "earphone", "in-ear", "freebuds", "galaxy buds", "ear (", "nothing ear", "earfun") -> "earbuds"
        has("watch", "band", "fitbit", "garmin", "uhr") || major == BluetoothClass.Device.Major.WEARABLE -> "watch"
        has("controller", "dualsense", "dualshock", "xbox", "joy-con") -> "game-controller"
        major == BluetoothClass.Device.Major.AUDIO_VIDEO -> when (kind) {
            BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER, BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO, BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO -> "speaker-high"
            BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO, BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE -> "car"
            else -> "headphones"
        }
        else -> "bluetooth"
    }
}

/** Verbundene Bluetooth-Geräte und ihr Akku. Fragt nur, solange der Start zu sehen ist und ein Widget es braucht. */
@SuppressLint("MissingPermission")
class Gear(private val ctx: Context, private val scope: CoroutineScope, private val wanted: () -> Boolean) {
    var list by mutableStateOf<List<Charge>>(emptyList()); private set
    var allowed by mutableStateOf(may()); private set
    private var on = false
    private var job: Job? = null
    /** Selbst nachgefragte Stände je Adresse mit Zeitpunkt, für Uhren, die ihren Stand Android nicht melden. */
    private val asked = ConcurrentHashMap<String, Pair<Long, Int?>>()

    private fun may() = ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    private val rx = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = read(if (i.action == BluetoothDevice.ACTION_ACL_DISCONNECTED) 900 else 200) }

    fun start() {
        allowed = may()
        if (!on) {
            // Diese Meldungen kommen vom Bluetooth-Dienst und nicht vom System selbst, deshalb exportiert. Andere Apps dürfen sie nicht senden
            val f = IntentFilter().apply { addAction(LEVEL); addAction(BluetoothDevice.ACTION_ACL_CONNECTED); addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED); addAction(BluetoothAdapter.ACTION_STATE_CHANGED) }
            on = runCatching { if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(rx, f, Context.RECEIVER_EXPORTED) else ctx.registerReceiver(rx, f) }.isSuccess
        }
        read(0)
    }
    fun stop() { if (on) runCatching { ctx.unregisterReceiver(rx) }; on = false; job?.cancel() }

    fun read(wait: Long = 0) {
        if (!allowed || !wanted()) return
        job?.cancel()
        job = scope.launch {
            delay(wait)
            val devices = withContext(Dispatchers.IO) { runCatching { linked() }.getOrDefault(emptyList()) }
            fun show() { list = devices.map { d -> Charge(label(d), glyph(d), level(d) ?: asked[d.address]?.second) }.sortedBy { it.level == null } }
            show()
            for (d in devices) if (level(d) == null && runCatching { d.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_CLASSIC) != BluetoothDevice.DEVICE_TYPE_CLASSIC) {
                if (System.currentTimeMillis() - (asked[d.address]?.first ?: 0) < 600_000) continue
                val v = ask(d)
                asked[d.address] = System.currentTimeMillis() to (v ?: asked[d.address]?.second)
                show()
            }
        }
    }

    // Beides gibt es bei Android nur ohne eigenen Eintrag in den Entwicklerdateien. Nötig ist dafür dieselbe Erlaubnis
    private fun joined(d: BluetoothDevice) = runCatching { BluetoothDevice::class.java.getMethod("isConnected").invoke(d) as Boolean }.getOrDefault(false)
    private fun level(d: BluetoothDevice): Int? = runCatching { BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(d) as Int }.getOrNull()?.takeIf { it in 0..100 }

    private fun linked(): List<BluetoothDevice> {
        val m = ctx.getSystemService(BluetoothManager::class.java) ?: return emptyList()
        val a = m.adapter?.takeIf { it.isEnabled } ?: return emptyList()
        val le = runCatching { m.getConnectedDevices(BluetoothProfile.GATT) }.getOrDefault(emptyList()).map { it.address }.toSet()
        return a.bondedDevices.orEmpty().filter { joined(it) || it.address in le }
    }
    private fun label(d: BluetoothDevice) = runCatching { d.alias ?: d.name }.getOrNull()?.ifBlank { null } ?: "Gerät"
    private fun glyph(d: BluetoothDevice) = runCatching { gearGlyph(label(d), d.bluetoothClass?.majorDeviceClass ?: 0, d.bluetoothClass?.deviceClass ?: 0) }.getOrDefault("bluetooth")

    /** Liest den Akku direkt beim Gerät, über den dafür vorgesehenen Standarddienst. */
    private suspend fun ask(d: BluetoothDevice): Int? {
        val got = CompletableDeferred<Int?>()
        val back = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, now: Int) { if (now == BluetoothProfile.STATE_CONNECTED) { if (runCatching { g.discoverServices() }.getOrDefault(false) != true) got.complete(null) } else got.complete(null) }
            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { val c = g.getService(uuid("180f"))?.getCharacteristic(uuid("2a19")); if (c == null || runCatching { g.readCharacteristic(c) }.getOrDefault(false) != true) got.complete(null) }
            @Deprecated("Vor Android 13")
            override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { @Suppress("DEPRECATION") done(c.value, status) }
            override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, v: ByteArray, status: Int) = done(v, status)
            private fun done(v: ByteArray?, status: Int) { got.complete(v?.firstOrNull()?.toInt()?.takeIf { status == BluetoothGatt.GATT_SUCCESS && it in 0..100 }) }
        }
        val g = runCatching { d.connectGatt(ctx, false, back, BluetoothDevice.TRANSPORT_LE) }.getOrNull() ?: return null
        return try { withTimeoutOrNull(8_000) { got.await() } } finally { runCatching { g.disconnect() }; runCatching { g.close() } }
    }
    private fun uuid(s: String) = UUID.fromString("0000$s-0000-1000-8000-00805f9b34fb")

    private companion object { const val LEVEL = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED" }
}
