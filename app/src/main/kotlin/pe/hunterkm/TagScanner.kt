package pe.hunterkm

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import pe.hunterkm.core.TagAdvert
import pe.hunterkm.core.TagKind

/**
 * Busca la etiqueta BLE de la camioneta (Xiaomi Tag u otra de Find Hub / Find My).
 *
 * - En segundo plano usa un escaneo con PendingIntent: Android lo mantiene aunque la app esté
 *   cerrada y despierta a [TagScanReceiver] cuando aparece una etiqueta.
 * - Durante un viaje, [TrackingService] hace además un escaneo directo para saber si la etiqueta
 *   sigue cerca.
 */
object TagScanner {
    private val FMDN_UUID: ParcelUuid = ParcelUuid.fromString(TagAdvert.FMDN_SERVICE_UUID)

    fun filters(kind: TagKind?): List<ScanFilter> {
        val google = ScanFilter.Builder()
            .setServiceData(FMDN_UUID, byteArrayOf(0x40), byteArrayOf(0xFE.toByte())) // 0x40 o 0x41
            .build()
        val apple = ScanFilter.Builder()
            .setManufacturerData(TagAdvert.APPLE_COMPANY_ID, byteArrayOf(0x12), byteArrayOf(0xFF.toByte()))
            .build()
        return when (kind) {
            TagKind.GOOGLE -> listOf(google)
            TagKind.APPLE -> listOf(apple)
            null -> listOf(google, apple)
        }
    }

    fun classify(r: ScanResult): TagKind? {
        val rec = r.scanRecord ?: return null
        return TagAdvert.classify(rec.getManufacturerSpecificData(TagAdvert.APPLE_COMPANY_ID), rec.getServiceData(FMDN_UUID))
    }

    fun canScan(ctx: Context): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= 31) Manifest.permission.BLUETOOTH_SCAN else Manifest.permission.ACCESS_FINE_LOCATION
        return ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED &&
            ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun scanner(ctx: Context): BluetoothLeScanner? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner

    private fun backgroundIntent(ctx: Context): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(ctx, 20, Intent(ctx, TagScanReceiver::class.java), flags)
    }

    /** Activa (o desactiva) el escaneo en segundo plano según los ajustes. */
    @SuppressLint("MissingPermission")
    fun syncBackgroundScan(ctx: Context): String? {
        val prefs = Prefs(ctx)
        val s = scanner(ctx)
        runCatching { s?.stopScan(backgroundIntent(ctx)) }
        if (!prefs.tagEnabled || !prefs.autoDetect || prefs.tagThreshold == null) return null
        if (!canScan(ctx)) return "Faltan permisos de Bluetooth o ubicación"
        if (s == null) return "Bluetooth apagado"
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .build()
        val code = s.startScan(filters(prefs.tagKind), settings, backgroundIntent(ctx))
        return if (code == 0) null else "Android no aceptó el escaneo (código $code)"
    }

    /**
     * Escaneo directo. Devuelve una función para detenerlo.
     * [onTag] recibe el tipo de etiqueta y la señal (RSSI, en dBm; más cerca de 0 = más cerca).
     */
    @SuppressLint("MissingPermission")
    fun scanNow(ctx: Context, kind: TagKind?, lowLatency: Boolean, onTag: (TagKind, Int) -> Unit): (() -> Unit)? {
        if (!canScan(ctx)) return null
        val s = scanner(ctx) ?: return null
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                classify(result)?.let { onTag(it, result.rssi) }
            }
            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { r -> classify(r)?.let { onTag(it, r.rssi) } }
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_BALANCED)
            .build()
        s.startScan(filters(kind), settings, cb)
        return { runCatching { s.stopScan(cb) } }
    }

    data class LearnResult(val kind: TagKind?, val strongest: Int, val countByKind: Map<TagKind, Int>)

    /** Escucha 15 s dentro de la camioneta para aprender el tipo de etiqueta y su señal. */
    fun learn(ctx: Context, seconds: Int = 15, done: (LearnResult?) -> Unit) {
        val best = HashMap<TagKind, Int>()
        val count = HashMap<TagKind, Int>()
        val stop = scanNow(ctx, null, lowLatency = true) { k, rssi ->
            synchronized(best) {
                best[k] = maxOf(best[k] ?: -127, rssi)
                count[k] = (count[k] ?: 0) + 1
            }
        }
        if (stop == null) { done(null); return }
        Handler(Looper.getMainLooper()).postDelayed({
            stop()
            synchronized(best) {
                val top = best.maxByOrNull { it.value }
                done(LearnResult(top?.key, top?.value ?: -127, HashMap(count)))
            }
        }, seconds * 1000L)
    }
}

/** Lo despierta Android cuando el escaneo en segundo plano ve una etiqueta. */
class TagScanReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = Prefs(ctx)
        val threshold = prefs.tagThreshold ?: return
        val results: List<ScanResult> = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT, ScanResult::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT)
        } ?: return
        val near = results.any { r -> TagScanner.classify(r)?.let { k -> (prefs.tagKind == null || k == prefs.tagKind) && r.rssi >= threshold } == true }
        if (!near) return

        val now = System.currentTimeMillis()
        prefs.lastTagSeen = now
        if (prefs.trackingActive || !prefs.autoDetect || now < prefs.tagCooldownUntil) return
        try {
            TrackingService.start(ctx, "tag")
        } catch (e: Exception) {
            CarBluetoothReceiver.notifyDetected(ctx, "Toca para empezar a registrar el viaje")
            prefs.tagCooldownUntil = now + 10 * 60_000L
        }
    }
}

/** Vuelve a activar el escaneo en segundo plano al prender el celular o actualizar la app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Prefs(ctx).trackingActive = false
        TagScanner.syncBackgroundScan(ctx)
        DriveNudge.sync(ctx)
    }
}
