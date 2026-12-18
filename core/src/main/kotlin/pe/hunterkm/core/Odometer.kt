package pe.hunterkm.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Distancia en metros entre dos coordenadas (haversine). */
fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * r * asin(sqrt(a))
}

/**
 * Suma distancia a partir de puntos GPS, filtrando ruido:
 * - descarta puntos con precisión peor que [maxAccuracyM]
 * - ignora "saltos" imposibles (más de [maxSpeedMs] m/s, ~200 km/h)
 * - con el carro parado ignora el temblor del GPS
 */
class GpsOdometer(
    private val maxAccuracyM: Float = 30f,
    private val maxSpeedMs: Double = 55.0,
) {
    var meters: Double = 0.0
        private set
    private var lastLat = 0.0
    private var lastLon = 0.0
    private var lastTime = 0L
    private var hasLast = false

    fun restore(meters: Double) { this.meters = meters }

    /** @return true si el punto se usó. */
    fun add(lat: Double, lon: Double, accuracyM: Float, timeMs: Long, speedMs: Float?): Boolean {
        if (accuracyM > maxAccuracyM) return false
        if (!hasLast) {
            lastLat = lat; lastLon = lon; lastTime = timeMs; hasLast = true
            return true
        }
        val d = haversineM(lastLat, lastLon, lat, lon)
        val dt = (timeMs - lastTime).coerceAtLeast(1) / 1000.0
        if (d / dt > maxSpeedMs) return false
        val parked = (speedMs != null && speedMs < 0.8f) && d < 15
        // movimiento menor que el error del GPS: esperar a acumular más
        if (parked || d < maxOf(5.0, accuracyM / 2.0)) return false
        meters += d
        lastLat = lat; lastLon = lon; lastTime = timeMs
        return true
    }
}
