package pe.hunterkm.core

/**
 * Cuadre con el odómetro: entre dos lecturas del tablero, los km del odómetro deberían ser
 * casi iguales a la suma de los viajes registrados. La diferencia son "km sin dueño"
 * (un celular que no se conectó, un viaje sin la app, o el GPS midiendo un poco menos).
 */
data class OdoGap(
    val fromMs: Long,
    val toMs: Long,
    val odoFrom: Int,
    val odoTo: Int,
    /** Km registrados en viajes en ese periodo, por conductor. */
    val byDriver: Map<String, Double>,
) {
    val odoKm: Int get() = odoTo - odoFrom
    val tripKm: Double get() = byDriver.values.sum()
    val gapKm: Double get() = odoKm - tripKm
    /** Momento en que se anotan los km reclamados: justo antes de la segunda lectura. */
    val claimAtMs: Long get() = toMs - 1
}

/**
 * Lecturas de odómetro (de recargas o lecturas sueltas), ordenadas por fecha.
 * Una lectura menor que una anterior es un error de tipeo y se salta.
 */
fun odometerReadings(refuels: List<Refuel>): List<Pair<Long, Int>> {
    var max = Int.MIN_VALUE
    return refuels.filter { !it.deleted && it.odometer != null }
        .sortedBy { it.at }
        .map { it.at to it.odometer!! }
        .filter { (_, odo) -> (odo >= max).also { if (it) max = odo } }
}

/**
 * Periodos entre lecturas consecutivas con al menos [minGapKm] sin dueño.
 * Se ignoran pares donde el odómetro no avanza.
 */
fun unownedKm(refuels: List<Refuel>, trips: List<Trip>, minGapKm: Double = 2.0): List<OdoGap> {
    val readings = odometerReadings(refuels)
    val live = trips.filter { !it.discarded }
    return readings.zipWithNext().mapNotNull { (a, b) ->
        if (b.second == a.second) return@mapNotNull null
        val inside = live.filter { it.startedAt >= a.first && it.startedAt < b.first }
        val byDriver = inside.groupBy { it.driver }.mapValues { (_, ts) -> ts.sumOf { it.km } }
        OdoGap(a.first, b.first, a.second, b.second, byDriver).takeIf { it.gapKm >= minGapKm }
    }
}

enum class ClaimMode { ONE, HALF, BY_USE }

/**
 * Cómo repartir los km sin dueño.
 * - ONE: todos para [who].
 * - HALF: mitad y mitad.
 * - BY_USE: según lo que manejó cada uno en ese periodo (si nadie registró nada, mitad y mitad).
 */
fun splitGap(gap: OdoGap, drivers: List<String>, mode: ClaimMode, who: String? = null): Map<String, Double> {
    val g = gap.gapKm
    return when (mode) {
        ClaimMode.ONE -> mapOf(requireNotNull(who) to g)
        ClaimMode.HALF -> drivers.associateWith { g / drivers.size }
        ClaimMode.BY_USE -> {
            val total = drivers.sumOf { gap.byDriver[it] ?: 0.0 }
            if (total <= 0) drivers.associateWith { g / drivers.size }
            else drivers.associateWith { g * (gap.byDriver[it] ?: 0.0) / total }
        }
    }.filterValues { it > 0.0 }
}
