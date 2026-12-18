package pe.hunterkm

import android.content.Context
import android.content.SharedPreferences
import pe.hunterkm.core.TagKind

/** Ajustes de este celular. */
class Prefs(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("hunter-km", Context.MODE_PRIVATE)

    var driverA: String
        get() = p.getString("driverA", "Chebas")!!
        set(v) = p.edit().putString("driverA", v.trim()).apply()
    var driverB: String
        get() = p.getString("driverB", "Hermano")!!
        set(v) = p.edit().putString("driverB", v.trim()).apply()
    val drivers: List<String> get() = listOf(driverA, driverB)

    /** Quién usa este celular: "A" o "B". */
    var me: String
        get() = p.getString("me", "A")!!
        set(v) = p.edit().putString("me", v).apply()
    val myName: String get() = if (me == "B") driverB else driverA

    /** Dirección MAC del Bluetooth de la radio de la camioneta. */
    var carBtAddress: String?
        get() = p.getString("carBtAddress", null)
        set(v) = p.edit().putString("carBtAddress", v).apply()
    var carBtName: String?
        get() = p.getString("carBtName", null)
        set(v) = p.edit().putString("carBtName", v).apply()
    var autoDetect: Boolean
        get() = p.getBoolean("autoDetect", true)
        set(v) = p.edit().putBoolean("autoDetect", v).apply()

    // Etiqueta BLE (Xiaomi Tag / Find Hub / Find My)
    var tagEnabled: Boolean
        get() = p.getBoolean("tagEnabled", false)
        set(v) = p.edit().putBoolean("tagEnabled", v).apply()
    var tagKind: TagKind?
        get() = p.getString("tagKind", null)?.let { runCatching { TagKind.valueOf(it) }.getOrNull() }
        set(v) = p.edit().putString("tagKind", v?.name).apply()
    /** Señal mínima (dBm) para considerar que la etiqueta está "dentro del carro". */
    var tagThreshold: Int?
        get() = if (p.contains("tagThreshold")) p.getInt("tagThreshold", -70) else null
        set(v) { if (v == null) p.edit().remove("tagThreshold").apply() else p.edit().putInt("tagThreshold", v).apply() }
    var lastTagSeen: Long
        get() = p.getLong("lastTagSeen", 0)
        set(v) = p.edit().putLong("lastTagSeen", v).apply()
    var tagCooldownUntil: Long
        get() = p.getLong("tagCooldownUntil", 0)
        set(v) = p.edit().putLong("tagCooldownUntil", v).apply()
    /** true mientras TrackingService está corriendo (confirmando o con viaje). */
    var trackingActive: Boolean
        get() = p.getBoolean("trackingActive", false)
        set(v) = p.edit().putBoolean("trackingActive", v).apply()

    // Aviso "¿Vas en la Hunter?" cuando el celular va en carro sin viaje
    var nudgeEnabled: Boolean
        get() = p.getBoolean("nudgeEnabled", true)
        set(v) = p.edit().putBoolean("nudgeEnabled", v).apply()
    var nudgeCooldownUntil: Long
        get() = p.getLong("nudgeCooldownUntil", 0)
        set(v) = p.edit().putLong("nudgeCooldownUntil", v).apply()
    var lastFix: Triple<Double, Double, Long>?
        get() = if (!p.contains("fixT")) null else Triple(
            p.getString("fixLat", "0")!!.toDouble(), p.getString("fixLon", "0")!!.toDouble(), p.getLong("fixT", 0))
        set(v) {
            if (v == null) p.edit().remove("fixT").apply()
            else p.edit().putString("fixLat", v.first.toString()).putString("fixLon", v.second.toString()).putLong("fixT", v.third).apply()
        }

    /** Costo por km de respaldo (S/ 50 / 127 km según las fotos del 18/12). */
    var manualCostPerKm: Double
        get() = p.getFloat("manualCostPerKm", 0.39f).toDouble()
        set(v) = p.edit().putFloat("manualCostPerKm", v.toFloat()).apply()
    var weeklyBudget: Double
        get() = p.getFloat("weeklyBudget", 50f).toDouble()
        set(v) = p.edit().putFloat("weeklyBudget", v.toFloat()).apply()
    /** Corrección del GPS frente al odómetro (1.00 = sin corrección). */
    var gpsFactor: Double
        get() = p.getFloat("gpsFactor", 1.0f).toDouble()
        set(v) = p.edit().putFloat("gpsFactor", v.toFloat()).apply()

    // Supabase (opcional)
    var supabaseUrl: String
        get() = p.getString("supabaseUrl", "")!!
        set(v) = p.edit().putString("supabaseUrl", v.trim().trimEnd('/')).apply()
    var supabaseKey: String
        get() = p.getString("supabaseKey", "")!!
        set(v) = p.edit().putString("supabaseKey", v.trim()).apply()
    var carCode: String
        get() = p.getString("carCode", "")!!
        set(v) = p.edit().putString("carCode", v.trim()).apply()
    val syncConfigured: Boolean get() = supabaseUrl.startsWith("https://") && supabaseKey.isNotEmpty() && carCode.length >= 6
    var lastSync: Long
        get() = p.getLong("lastSync", 0)
        set(v) = p.edit().putLong("lastSync", v).apply()
    var lastSyncError: String?
        get() = p.getString("lastSyncError", null)
        set(v) = p.edit().putString("lastSyncError", v).apply()

    // Viaje en curso (para sobrevivir si Android reinicia el servicio)
    var openTripId: String?
        get() = p.getString("openTripId", null)
        set(v) = p.edit().putString("openTripId", v).apply()
    var openTripMeters: Double
        get() = p.getFloat("openTripMeters", 0f).toDouble()
        set(v) = p.edit().putFloat("openTripMeters", v.toFloat()).apply()
}
