package pe.hunterkm

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Escucha cuando el celular se conecta / desconecta por Bluetooth.
 * Si el equipo es la radio de la Hunter (elegida en Ajustes), arranca o cierra el viaje.
 */
class CarBluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = Prefs(ctx)
        if (!prefs.autoDetect) return
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        val car = prefs.carBtAddress ?: return
        if (device == null || !device.address.equals(car, ignoreCase = true)) return

        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                try {
                    TrackingService.start(ctx, "bt")
                } catch (e: Exception) {
                    // Android 12+ puede bloquear el inicio en segundo plano: pedimos un toque.
                    notifyDetected(ctx, "Toca para empezar a registrar el viaje")
                }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                if (prefs.openTripId == null) return
                try {
                    ctx.startService(Intent(ctx, TrackingService::class.java).setAction(TrackingService.ACTION_STOP_DELAYED))
                } catch (e: Exception) {
                    // El servicio ya no corría: cerramos el viaje cuando se abra la app.
                }
            }
        }
    }

    companion object {
        fun notifyDetected(ctx: Context, text: String) {
            TrackingService.createChannels(ctx)
            val start = PendingIntent.getForegroundService(
                ctx, 10,
                Intent(ctx, TrackingService::class.java)
                    .setAction(TrackingService.ACTION_START)
                    .putExtra(TrackingService.EXTRA_SOURCE, "bt"),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = Notification.Builder(ctx, TrackingService.CHANNEL_ALERT)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("Estás en la Hunter")
                .setContentText(text)
                .setContentIntent(start)
                .setAutoCancel(true)
                .build()
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(TrackingService.NOTIF_DETECTED, n)
        }
    }
}
