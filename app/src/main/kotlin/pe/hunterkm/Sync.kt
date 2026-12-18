package pe.hunterkm

import android.content.Context
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Sincroniza viajes y recargas con Supabase (REST / PostgREST).
 * Cada fila lleva car_code; las políticas RLS del archivo supabase/schema.sql
 * solo dejan leer y escribir las filas cuyo car_code coincide con el header x-car-code.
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

    private fun syncNow(ctx: Context) {
        val prefs = Prefs(ctx)
        if (!prefs.syncConfigured) throw IllegalStateException("Sincronización no configurada")
        Store.init(ctx)

        val dirtyTrips = Store.dirtyTrips()
        val dirtyRefuels = Store.dirtyRefuels()
        if (dirtyTrips.isNotEmpty()) {
            val body = JSONArray().apply {
                dirtyTrips.forEach { put(Store.tripToJson(it, forServer = true).put("car_code", prefs.carCode)) }
            }
            request(prefs, "POST", "trips?on_conflict=id", body.toString())
        }
        if (dirtyRefuels.isNotEmpty()) {
            val body = JSONArray().apply {
                dirtyRefuels.forEach { put(Store.refuelToJson(it, forServer = true).put("car_code", prefs.carCode)) }
            }
            request(prefs, "POST", "refuels?on_conflict=id", body.toString())
        }

        // Bajamos los últimos 120 días.
        val since = System.currentTimeMillis() - 120L * 86_400_000
        val tArr = JSONArray(request(prefs, "GET", "trips?select=*&started_at=gte.$since", null))
        val rArr = JSONArray(request(prefs, "GET", "refuels?select=*&at=gte.$since", null))
        Store.mergeRemote(
            remoteTrips = (0 until tArr.length()).map { Store.tripFromJson(tArr.getJSONObject(it)) },
            remoteRefuels = (0 until rArr.length()).map { Store.refuelFromJson(rArr.getJSONObject(it)) },
            pushedTrips = dirtyTrips.associate { it.id to it.updatedAt },
            pushedRefuels = dirtyRefuels.associate { it.id to it.updatedAt },
        )
    }

    private fun request(prefs: Prefs, method: String, path: String, body: String?): String {
        val c = URL("${prefs.supabaseUrl}/rest/v1/$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        c.setRequestProperty("apikey", prefs.supabaseKey)
        c.setRequestProperty("Authorization", "Bearer ${prefs.supabaseKey}")
        c.setRequestProperty("x-car-code", prefs.carCode)
        c.setRequestProperty("Accept", "application/json")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        if (code !in 200..299) throw RuntimeException("Supabase $code: ${text.take(200)}")
        return text
    }
}
