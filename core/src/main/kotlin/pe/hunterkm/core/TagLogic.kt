package pe.hunterkm.core

/**
 * Decide cuándo un viaje detectado por la etiqueta BLE (Xiaomi Tag en Find Hub / Find My)
 * empieza y termina.
 *
 * Problema: esas etiquetas cambian su dirección e identificador cada ~15 min por privacidad,
 * así que el celular no puede saber con certeza que es *tu* etiqueta. Por eso pedimos dos cosas
 * a la vez antes de contar un viaje:
 *  1. una etiqueta del mismo tipo, muy cerca (señal fuerte), visible de forma sostenida, y
 *  2. que el celular se mueva a velocidad de carro (GPS > 15 km/h).
 * Una etiqueta que viaja contigo a velocidad de carro durante minutos casi siempre está en el carro.
 */
class TagTripLogic(
    /** Tiempo máximo para confirmar (ver la etiqueta + moverse en carro). */
    val confirmWindowMs: Long = 6 * 60_000L,
    /** Velocidad mínima para considerar que vas en carro. */
    val vehicleSpeedMs: Float = 4.2f, // ~15 km/h
    /** La etiqueta debe haberse visto hace menos de esto para confirmar. */
    val tagFreshMs: Long = 2 * 60_000L,
    /** Si no se ve la etiqueta por este tiempo, el viaje termina. */
    val tagLostMs: Long = 4 * 60_000L,
) {
    enum class State { IDLE, PENDING, ACTIVE }
    enum class Action { NONE, CONFIRM, ABORT, END }

    var state: State = State.IDLE
        private set
    var pendingSince: Long = 0
        private set
    var lastTagSeen: Long = 0
        private set
    private var sawVehicleSpeed = false

    fun begin(now: Long) {
        state = State.PENDING
        pendingSince = now
        lastTagSeen = now
        sawVehicleSpeed = false
    }

    /** Para viajes iniciados por la radio o el botón: no hace falta confirmar. */
    fun forceActive(now: Long) {
        state = State.ACTIVE
        if (pendingSince == 0L) pendingSince = now
        lastTagSeen = now
    }

    fun onTagSeen(now: Long) { lastTagSeen = now }

    fun onSpeed(now: Long, speedMs: Float): Action {
        if (speedMs >= vehicleSpeedMs) sawVehicleSpeed = true
        return tick(now)
    }

    fun tick(now: Long): Action = when (state) {
        State.IDLE -> Action.NONE
        State.PENDING -> when {
            sawVehicleSpeed && now - lastTagSeen <= tagFreshMs -> { state = State.ACTIVE; Action.CONFIRM }
            now - pendingSince > confirmWindowMs -> { state = State.IDLE; Action.ABORT }
            else -> Action.NONE
        }
        State.ACTIVE -> if (now - lastTagSeen > tagLostMs) { state = State.IDLE; Action.END } else Action.NONE
    }
}

/** Tipos de etiqueta que se reconocen por su anuncio BLE. */
enum class TagKind(val label: String) {
    GOOGLE("Google Find Hub"),
    APPLE("Apple Find My"),
}

/**
 * Reconoce el anuncio BLE de una etiqueta de rastreo.
 * - Google Find Hub (FMDN): service data con UUID 0xFEAA y primer byte 0x40 o 0x41.
 * - Apple Find My: manufacturer data de Apple (0x004C) cuyo primer byte es 0x12 (offline finding).
 */
object TagAdvert {
    const val APPLE_COMPANY_ID = 0x004C
    const val FMDN_SERVICE_UUID = "0000FEAA-0000-1000-8000-00805F9B34FB"

    fun classify(appleManufacturerData: ByteArray?, fmdnServiceData: ByteArray?): TagKind? = when {
        fmdnServiceData != null && fmdnServiceData.isNotEmpty() &&
            (fmdnServiceData[0].toInt() and 0xFF) in 0x40..0x41 -> TagKind.GOOGLE
        appleManufacturerData != null && appleManufacturerData.isNotEmpty() &&
            (appleManufacturerData[0].toInt() and 0xFF) == 0x12 -> TagKind.APPLE
        else -> null
    }

    /** Umbral de señal a partir de la señal más fuerte medida dentro de la camioneta. */
    fun thresholdFrom(strongestRssi: Int): Int = (strongestRssi - 12).coerceIn(-85, -55)
}
