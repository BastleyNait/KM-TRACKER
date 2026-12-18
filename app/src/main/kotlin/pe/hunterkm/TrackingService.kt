package pe.hunterkm

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import pe.hunterkm.core.GpsOdometer
import pe.hunterkm.core.Trip
import pe.hunterkm.core.kmText

/**
 * Servicio en primer plano que mide la distancia con el GPS mientras dura el viaje.
 * Lo arranca el Bluetooth de la camioneta (CarBluetoothReceiver) o el botón manual.
 */
class TrackingService : Service(), LocationListener {

    private lateinit var prefs: Prefs
    private val odo = GpsOdometer()
    private var tripId: String? = null
    private var lastSaveMs = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var pendingStop: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        Store.init(this)
        createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android reinició el servicio sin intent: solo seguimos si había un viaje abierto.
        if (intent == null && prefs.openTripId == null) { stopSelf(); return START_NOT_STICKY }
        when (intent?.action) {
            ACTION_STOP -> { finishTrip(discard = false); return START_NOT_STICKY }
            ACTION_DISCARD -> { finishTrip(discard = true); return START_NOT_STICKY }
            ACTION_STOP_DELAYED -> { scheduleStop(); return START_STICKY }
            else -> startTrip(intent?.getStringExtra(EXTRA_SOURCE) ?: "manual")
        }
        return START_STICKY
    }

    private fun startTrip(source: String) {
        // Si el Bluetooth se reconectó a los pocos minutos (p. ej. apagaste y prendiste), seguimos el mismo viaje.
        pendingStop?.let { handler.removeCallbacks(it); pendingStop = null }
        try {
            val n = buildNotification()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_TRIP, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIF_TRIP, n)
            }
        } catch (e: Exception) {
            // Android no dejó usar el GPS en segundo plano (falta "Permitir todo el tiempo").
            CarBluetoothReceiver.notifyDetected(this, "Toca para iniciar el viaje (faltan permisos para hacerlo solo)")
            stopSelf()
            return
        }
        if (tripId == null) {
            val open = prefs.openTripId?.let { Store.trip(it) }
            if (open != null && open.isOpen) {
                tripId = open.id
                odo.restore(prefs.openTripMeters)
            } else {
                val t = Trip(
                    id = Store.newId(), driver = prefs.myName, startedAt = System.currentTimeMillis(),
                    endedAt = null, km = 0.0, source = source, updatedAt = System.currentTimeMillis(),
                )
                Store.putTrip(t)
                tripId = t.id
                prefs.openTripId = t.id
                prefs.openTripMeters = 0.0
            }
        }
        nm().notify(NOTIF_TRIP, buildNotification())
        nm().cancel(NOTIF_DETECTED)
        requestLocation()
    }

    @SuppressLint("MissingPermission")
    private fun requestLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lm.removeUpdates(this)
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, this, Looper.getMainLooper())
    }

    override fun onLocationChanged(loc: Location) {
        val id = tripId ?: return
        val used = odo.add(
            loc.latitude, loc.longitude,
            if (loc.hasAccuracy()) loc.accuracy else 99f,
            loc.time,
            if (loc.hasSpeed()) loc.speed else null,
        )
        val now = System.currentTimeMillis()
        if (used && now - lastSaveMs > 15_000) {
            lastSaveMs = now
            prefs.openTripMeters = odo.meters
            Store.trip(id)?.let { Store.putTrip(it.copy(km = currentKm(), updatedAt = now)) }
            nm().notify(NOTIF_TRIP, buildNotification())
        }
    }

    // Requeridos en Android 9 y anteriores
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun currentKm() = odo.meters / 1000.0 * prefs.gpsFactor

    /** Al desconectarse el Bluetooth esperamos 3 min antes de cerrar el viaje. */
    private fun scheduleStop() {
        if (tripId == null) { stopSelf(); return }
        pendingStop?.let { handler.removeCallbacks(it) }
        val r = Runnable { finishTrip(discard = false) }
        pendingStop = r
        handler.postDelayed(r, STOP_GRACE_MS)
        nm().notify(NOTIF_TRIP, buildNotification(ending = true))
    }

    private fun finishTrip(discard: Boolean) {
        pendingStop?.let { handler.removeCallbacks(it) }; pendingStop = null
        (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(this)
        val id = tripId ?: prefs.openTripId
        if (id != null) {
            Store.trip(id)?.let { t ->
                val km = if (tripId != null) currentKm() else prefs.openTripMeters / 1000.0 * prefs.gpsFactor
                val now = System.currentTimeMillis()
                if (km < MIN_TRIP_KM && !discard) {
                    // Viajes de menos de 300 m (mover el carro en la cochera) se marcan descartados.
                    Store.putTrip(t.copy(endedAt = now, km = km, discarded = true, updatedAt = now))
                } else {
                    Store.putTrip(t.copy(endedAt = now, km = km, discarded = discard, updatedAt = now))
                }
            }
        }
        tripId = null
        prefs.openTripId = null
        prefs.openTripMeters = 0.0
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        Sync.requestSoon(this)
    }

    override fun onDestroy() {
        // Si Android mata el servicio, el viaje queda abierto y se retoma al volver a arrancar.
        if (tripId != null) prefs.openTripMeters = odo.meters
        (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(this)
        super.onDestroy()
    }

    private fun nm() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun buildNotification(ending: Boolean = false): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val discard = PendingIntent.getService(
            this, 2, Intent(this, TrackingService::class.java).setAction(ACTION_DISCARD),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (ending) "Cerrando viaje en 3 min…" else "Viaje de ${prefs.myName} en la Hunter"
        return Notification.Builder(this, CHANNEL_TRIP)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(title)
            .setContentText(kmText(currentKm()) + " registrados")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Terminar", stop).build())
            .addAction(Notification.Action.Builder(null, "No manejo yo", discard).build())
            .build()
    }

    companion object {
        const val CHANNEL_TRIP = "trip"
        const val CHANNEL_ALERT = "alert"
        const val NOTIF_TRIP = 1
        const val NOTIF_DETECTED = 2
        const val ACTION_START = "pe.hunterkm.START"
        const val ACTION_STOP = "pe.hunterkm.STOP"
        const val ACTION_STOP_DELAYED = "pe.hunterkm.STOP_DELAYED"
        const val ACTION_DISCARD = "pe.hunterkm.DISCARD"
        const val EXTRA_SOURCE = "source"
        const val MIN_TRIP_KM = 0.3
        const val STOP_GRACE_MS = 3 * 60_000L

        fun createChannels(ctx: Context) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CHANNEL_TRIP, "Viaje en curso", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ALERT, "Camioneta detectada", NotificationManager.IMPORTANCE_HIGH))
        }

        fun start(ctx: Context, source: String) {
            val i = Intent(ctx, TrackingService::class.java).setAction(ACTION_START).putExtra(EXTRA_SOURCE, source)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, TrackingService::class.java).setAction(ACTION_STOP))
        }
    }
}
