package pe.hunterkm.core

/**
 * Un viaje registrado por el celular de un conductor.
 * Los tiempos van en milisegundos epoch (UTC).
 */
data class Trip(
    val id: String,
    val driver: String,
    val startedAt: Long,
    val endedAt: Long?,
    val km: Double,
    /** "bt" (radio), "tag" (etiqueta BLE), "manual", "nudge" (aviso "¿Vas en la Hunter?") o "claim" (km sin dueño reclamados). */
    val source: String,
    /** true si el que llevaba el celular no manejaba (iba de copiloto). */
    val discarded: Boolean = false,
    val odoStart: Int? = null,
    val odoEnd: Int? = null,
    val updatedAt: Long,
    val synced: Boolean = false,
) {
    val isOpen: Boolean get() = endedAt == null
}

/** Una recarga de combustible. */
data class Refuel(
    val id: String,
    val payer: String,
    val at: Long,
    val soles: Double,
    val autonomyBefore: Int? = null,
    val autonomyAfter: Int? = null,
    val odometer: Int? = null,
    val note: String? = null,
    val deleted: Boolean = false,
    val updatedAt: Long,
    val synced: Boolean = false,
) {
    /** Km de autonomía que agregó la recarga según el tablero, si hay ambas lecturas. */
    val autonomyGained: Int?
        get() = if (autonomyBefore != null && autonomyAfter != null && autonomyAfter > autonomyBefore)
            autonomyAfter - autonomyBefore else null
}
