package pe.hunterkm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import pe.hunterkm.core.Refuel
import pe.hunterkm.core.Trip
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Sincroniza viajes y recargas con AWS Amplify (API GraphQL de AppSync).
 * Cada llamada lleva el código secreto de la camioneta en el header Authorization;
 * la función amplify/functions/car-code-auth lo compara con el secreto CAR_CODE.
 */
object Sync {
    private val exec = Executors.newSingleThreadExecutor()

    fun requestSoon(ctx: Context, done: ((String?) -> Unit)? = null) {
        val app = ctx.applicationContext
        exec.execute {
            val err = runCatching { syncNow(app) }.exceptionOrNull()?.let { it.message ?: it.toString() }
            val prefs = Prefs(app)
            prefs.lastSyncError = err
            if (err == null) prefs.lastSync = System.currentTimeMillis()
            done?.let { cb -> android.os.Handler(android.os.Looper.getMainLooper()).post { cb(err) } }
        }
    }

    private const val TRIP_FIELDS = "id driver startedAt endedAt km source discarded odoStart odoEnd changedAt"
    private const val REFUEL_FIELDS = "id payer at soles autonomyBefore autonomyAfter odometer note deleted changedAt"

    private fun syncNow(ctx: Context) {
        val prefs = Prefs(ctx)
        if (!prefs.syncConfigured) throw IllegalStateException("Sincronización no configurada")
        Store.init(ctx)

        val dirtyTrips = Store.dirtyTrips()
        val dirtyRefuels = Store.dirtyRefuels()
        dirtyTrips.forEach { upsert(prefs, "Trip", tripInput(it)) }
        dirtyRefuels.forEach { upsert(prefs, "Refuel", refuelInput(it)) }

        // Bajamos los últimos 120 días.
        val since = System.currentTimeMillis() - 120L * 86_400_000
        val trips = list(prefs, "listTrips", TRIP_FIELDS, JSONObject().put("startedAt", JSONObject().put("ge", since))).map(::tripFrom)
        val refuels = list(prefs, "listRefuels", REFUEL_FIELDS, JSONObject().put("at", JSONObject().put("ge", since))).map(::refuelFrom)
        Store.mergeRemote(
            remoteTrips = trips,
            remoteRefuels = refuels,
            pushedTrips = dirtyTrips.associate { it.id to it.updatedAt },
            pushedRefuels = dirtyRefuels.associate { it.id to it.updatedAt },
        )
    }

    /** Crea el registro; si ya existe, lo actualiza. */
    private fun upsert(prefs: Prefs, type: String, input: JSONObject) {
        val vars = JSONObject().put("input", input)
        val created = graphql(prefs, "mutation(\$input: Create${type}Input!) { create$type(input: \$input) { id } }", vars, allowConditionFail = true)
        if (created != null) return
        graphql(prefs, "mutation(\$input: Update${type}Input!) { update$type(input: \$input) { id } }", vars)
    }

    private fun list(prefs: Prefs, query: String, fields: String, filter: JSONObject): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var token: String? = null
        do {
            val vars = JSONObject().put("filter", filter).put("limit", 1000).put("nextToken", token ?: JSONObject.NULL)
            val data = graphql(prefs,
                "query(\$filter: Model${query.removePrefix("list").removeSuffix("s")}FilterInput, \$limit: Int, \$nextToken: String) " +
                    "{ $query(filter: \$filter, limit: \$limit, nextToken: \$nextToken) { items { $fields } nextToken } }", vars)!!
            val page = data.getJSONObject(query)
            val items = page.getJSONArray("items")
            for (i in 0 until items.length()) if (!items.isNull(i)) out.add(items.getJSONObject(i))
            token = if (page.isNull("nextToken")) null else page.getString("nextToken")
        } while (token != null)
        return out
    }

    /** Devuelve "data", o null si [allowConditionFail] y el registro ya existía. */
    private fun graphql(prefs: Prefs, query: String, variables: JSONObject, allowConditionFail: Boolean = false): JSONObject? {
        val c = URL(prefs.apiUrl).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Authorization", prefs.carCode)
        c.outputStream.use { it.write(JSONObject().put("query", query).put("variables", variables).toString().toByteArray()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        if (code == 401 || code == 403) throw RuntimeException("El código de la camioneta no coincide con el de Amplify")
        if (code !in 200..299) throw RuntimeException("Amplify $code: ${text.take(200)}")
        val body = JSONObject(text)
        val errors = body.optJSONArray("errors")
        if (errors != null && errors.length() > 0) {
            val e = errors.getJSONObject(0)
            if (allowConditionFail && e.optString("errorType").contains("ConditionalCheckFailed")) return null
            throw RuntimeException("Amplify: ${e.optString("message").take(200)}")
        }
        return body.optJSONObject("data")
    }

    // ---- Conversión entre la app y los campos de Amplify ----

    private fun JSONObject.putOrNull(k: String, v: Any?): JSONObject = put(k, v ?: JSONObject.NULL)
    private fun JSONObject.longOrNull(k: String): Long? = if (isNull(k)) null else getDouble(k).toLong()
    private fun JSONObject.intOrNull(k: String): Int? = if (isNull(k)) null else getInt(k)

    private fun tripInput(t: Trip) = JSONObject()
        .put("id", t.id).put("driver", t.driver).put("startedAt", t.startedAt).putOrNull("endedAt", t.endedAt)
        .put("km", t.km).put("source", t.source).put("discarded", t.discarded)
        .putOrNull("odoStart", t.odoStart).putOrNull("odoEnd", t.odoEnd).put("changedAt", t.updatedAt)

    private fun tripFrom(o: JSONObject) = Trip(
        id = o.getString("id"), driver = o.getString("driver"), startedAt = o.getDouble("startedAt").toLong(),
        endedAt = o.longOrNull("endedAt"), km = o.getDouble("km"), source = o.getString("source"),
        discarded = o.getBoolean("discarded"), odoStart = o.intOrNull("odoStart"), odoEnd = o.intOrNull("odoEnd"),
        updatedAt = o.getDouble("changedAt").toLong(), synced = true,
    )

    private fun refuelInput(r: Refuel) = JSONObject()
        .put("id", r.id).put("payer", r.payer).put("at", r.at).put("soles", r.soles)
        .putOrNull("autonomyBefore", r.autonomyBefore).putOrNull("autonomyAfter", r.autonomyAfter)
        .putOrNull("odometer", r.odometer).putOrNull("note", r.note).put("deleted", r.deleted).put("changedAt", r.updatedAt)

    private fun refuelFrom(o: JSONObject) = Refuel(
        id = o.getString("id"), payer = o.getString("payer"), at = o.getDouble("at").toLong(), soles = o.getDouble("soles"),
        autonomyBefore = o.intOrNull("autonomyBefore"), autonomyAfter = o.intOrNull("autonomyAfter"),
        odometer = o.intOrNull("odometer"), note = if (o.isNull("note")) null else o.getString("note"),
        deleted = o.getBoolean("deleted"), updatedAt = o.getDouble("changedAt").toLong(), synced = true,
    )
}
