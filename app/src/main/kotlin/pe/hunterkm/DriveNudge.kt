package pe.hunterkm

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import pe.hunterkm.core.haversineM

/**
 * Aviso "¿Vas en el Chango?": si el celular se mueve a velocidad de carro y no hay viaje
 * en curso, pregunta con una notificación.
 *
 * Usa el proveedor de ubicación PASIVO: no prende el GPS por su cuenta, solo recibe las
 * ubicaciones que el celular ya calcula para otras apps (Maps, Google, el clima…). Por eso no
 * gasta batería, pero tampoco es instantáneo: el aviso puede llegar unos minutos tarde o, en un
 * celular que casi no pide ubicación, no llegar.
 */
object DriveNudge {
    /** ~25 km/h: más rápido que caminar o ir en bici tranquilo. */
    const val CAR_SPEED_MS = 6.9f
    const val NOTIF_NUDGE = 3
    const val ACTION_NO = "pe.hunterkm.NUDGE_NO"

    private fun intent(ctx: Context): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(ctx, 30, Intent(ctx, DriveNudgeReceiver::class.java), flags)
    }

    private fun canRun(ctx: Context): Boolean {
        val fine = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val bg = Build.VERSION.SDK_INT < 29 ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine && bg
    }

    /** Activa o apaga la escucha según los ajustes. */
    @SuppressLint("MissingPermission")
    fun sync(ctx: Context) {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        runCatching { lm.removeUpdates(intent(ctx)) }
        if (!Prefs(ctx).nudgeEnabled || !canRun(ctx)) return
        runCatching { lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 60_000L, 50f, intent(ctx)) }
    }

    fun notify(ctx: Context) {
        TrackingService.createChannels(ctx)
        val yes = PendingIntent.getForegroundService(
            ctx, 31,
            Intent(ctx, TrackingService::class.java)
                .setAction(TrackingService.ACTION_START)
                .putExtra(TrackingService.EXTRA_SOURCE, "nudge"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val no = PendingIntent.getBroadcast(
            ctx, 32, Intent(ctx, DriveNudgeReceiver::class.java).setAction(ACTION_NO),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(ctx, TrackingService.CHANNEL_ALERT)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("¿Vas en el Chango?")
            .setContentText("Parece que vas en carro y no hay viaje registrado")
            .setContentIntent(yes)
            .setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, "Sí, manejo yo", yes).build())
            .addAction(Notification.Action.Builder(null, "No", no).build())
            .build()
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_NUDGE, n)
    }
}

class DriveNudgeReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = Prefs(ctx)
        val now = System.currentTimeMillis()
        if (intent.action == DriveNudge.ACTION_NO) {
            // "No": no volver a preguntar en 45 minutos (ese viaje no era en la Hunter).
            prefs.nudgeCooldownUntil = now + 45 * 60_000L
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(DriveNudge.NOTIF_NUDGE)
            return
        }
        val loc: Location = (if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED, Location::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED)) ?: return
        if (loc.hasAccuracy() && loc.accuracy > 100f) return

        // Velocidad: la que trae la ubicación o, si no trae, la calculada con la ubicación anterior.
        val prev = prefs.lastFix
        prefs.lastFix = Triple(loc.latitude, loc.longitude, now)
        val speed = when {
            loc.hasSpeed() && loc.speed > 0f -> loc.speed
            prev != null && now - prev.third in 20_000L..10 * 60_000L ->
                (haversineM(prev.first, prev.second, loc.latitude, loc.longitude) / ((now - prev.third) / 1000.0)).toFloat()
            else -> 0f
        }
        if (speed < DriveNudge.CAR_SPEED_MS) return
        if (prefs.trackingActive || prefs.openTripId != null || now < prefs.nudgeCooldownUntil) return
        prefs.nudgeCooldownUntil = now + 20 * 60_000L
        DriveNudge.notify(ctx)
    }
}
