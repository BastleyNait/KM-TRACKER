package pe.hunterkm

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import pe.hunterkm.core.Refuel
import pe.hunterkm.core.Trip
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Base de datos local en un archivo JSON (son pocos registros por semana).
 * Funciona sin internet; la sincronización con Supabase es opcional.
 */
object Store {
    private lateinit var file: File
    private val trips = LinkedHashMap<String, Trip>()
    private val refuels = LinkedHashMap<String, Refuel>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var loaded = false

    @Synchronized
    fun init(ctx: Context) {
        if (loaded) return
        file = File(ctx.filesDir, "hunter-km.json")
        if (file.exists()) {
            runCatching {
                val root = JSONObject(file.readText())
                root.optJSONArray("trips")?.let { a ->
                    for (i in 0 until a.length()) tripFromJson(a.getJSONObject(i)).let { trips[it.id] = it }
                }
                root.optJSONArray("refuels")?.let { a ->
                    for (i in 0 until a.length()) refuelFromJson(a.getJSONObject(i)).let { refuels[it.id] = it }
                }
            }
        }
        loaded = true
    }

    fun newId(): String = UUID.randomUUID().toString()

    @Synchronized fun trips(): List<Trip> = trips.values.sortedByDescending { it.startedAt }
    @Synchronized fun refuels(): List<Refuel> = refuels.values.sortedByDescending { it.at }
    @Synchronized fun trip(id: String): Trip? = trips[id]

    fun putTrip(t: Trip) { synchronized(this) { trips[t.id] = t; save() }; notifyChanged() }
    fun putRefuel(r: Refuel) { synchronized(this) { refuels[r.id] = r; save() }; notifyChanged() }

    /** Registros pendientes de subir. */
    @Synchronized fun dirtyTrips() = trips.values.filter { !it.synced && !it.isOpen }
    @Synchronized fun dirtyRefuels() = refuels.values.filter { !it.synced }

    /** Aplica lo que vino del servidor: gana la versión con updatedAt más reciente. */
    fun mergeRemote(remoteTrips: List<Trip>, remoteRefuels: List<Refuel>, pushedTrips: Map<String, Long>, pushedRefuels: Map<String, Long>) {
        synchronized(this) {
            for ((id, ts) in pushedTrips) trips[id]?.let { if (it.updatedAt == ts) trips[id] = it.copy(synced = true) }
            for ((id, ts) in pushedRefuels) refuels[id]?.let { if (it.updatedAt == ts) refuels[id] = it.copy(synced = true) }
            for (r in remoteTrips) {
                val l = trips[r.id]
                if (l == null || (l.synced && r.updatedAt >= l.updatedAt) || r.updatedAt > l.updatedAt) trips[r.id] = r.copy(synced = true)
            }
            for (r in remoteRefuels) {
                val l = refuels[r.id]
                if (l == null || (l.synced && r.updatedAt >= l.updatedAt) || r.updatedAt > l.updatedAt) refuels[r.id] = r.copy(synced = true)
            }
            save()
        }
        notifyChanged()
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun notifyChanged() { main.post { listeners.forEach { it() } } }

    private fun save() {
        val root = JSONObject()
            .put("trips", JSONArray().apply { trips.values.forEach { put(tripToJson(it)) } })
            .put("refuels", JSONArray().apply { refuels.values.forEach { put(refuelToJson(it)) } })
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file)
    }

    // ---- JSON (mismo formato de columnas que Supabase) ----

    fun tripToJson(t: Trip, forServer: Boolean = false): JSONObject = JSONObject()
        .put("id", t.id).put("driver", t.driver)
        .put("started_at", t.startedAt).put("ended_at", t.endedAt ?: JSONObject.NULL)
        .put("km", t.km).put("source", t.source).put("discarded", t.discarded)
        .put("odo_start", t.odoStart ?: JSONObject.NULL).put("odo_end", t.odoEnd ?: JSONObject.NULL)
        .put("updated_at", t.updatedAt)
        .apply { if (!forServer) put("synced", t.synced) }

    fun tripFromJson(o: JSONObject) = Trip(
        id = o.getString("id"), driver = o.getString("driver"),
        startedAt = o.getLong("started_at"), endedAt = o.optLongOrNull("ended_at"),
        km = o.optDouble("km", 0.0), source = o.optString("source", "manual"),
        discarded = o.optBoolean("discarded", false),
        odoStart = o.optIntOrNull("odo_start"), odoEnd = o.optIntOrNull("odo_end"),
        updatedAt = o.optLong("updated_at", 0), synced = o.optBoolean("synced", false),
    )

    fun refuelToJson(r: Refuel, forServer: Boolean = false): JSONObject = JSONObject()
        .put("id", r.id).put("payer", r.payer).put("at", r.at).put("soles", r.soles)
        .put("autonomy_before", r.autonomyBefore ?: JSONObject.NULL)
        .put("autonomy_after", r.autonomyAfter ?: JSONObject.NULL)
        .put("odometer", r.odometer ?: JSONObject.NULL)
        .put("note", r.note ?: JSONObject.NULL)
        .put("deleted", r.deleted).put("updated_at", r.updatedAt)
        .apply { if (!forServer) put("synced", r.synced) }

    fun refuelFromJson(o: JSONObject) = Refuel(
        id = o.getString("id"), payer = o.getString("payer"), at = o.getLong("at"),
        soles = o.optDouble("soles", 0.0),
        autonomyBefore = o.optIntOrNull("autonomy_before"), autonomyAfter = o.optIntOrNull("autonomy_after"),
        odometer = o.optIntOrNull("odometer"),
        note = if (o.isNull("note")) null else o.optString("note"),
        deleted = o.optBoolean("deleted", false),
        updatedAt = o.optLong("updated_at", 0), synced = o.optBoolean("synced", false),
    )

    private fun JSONObject.optLongOrNull(k: String): Long? = if (!has(k) || isNull(k)) null else getLong(k)
    private fun JSONObject.optIntOrNull(k: String): Int? = if (!has(k) || isNull(k)) null else getInt(k)
}
