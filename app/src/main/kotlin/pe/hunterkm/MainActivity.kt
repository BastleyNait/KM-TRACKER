package pe.hunterkm

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.Toast
import pe.hunterkm.core.Refuel
import pe.hunterkm.core.ClaimMode
import pe.hunterkm.core.OdoGap
import pe.hunterkm.core.TagAdvert
import pe.hunterkm.core.splitGap
import pe.hunterkm.core.unownedKm
import pe.hunterkm.core.Trip
import pe.hunterkm.core.Week
import pe.hunterkm.core.kmText
import pe.hunterkm.core.soles
import pe.hunterkm.core.summarize
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var tabs: LinearLayout
    private var tab = 0
    private var week = Week.of(System.currentTimeMillis())
    private val handler = Handler(Looper.getMainLooper())
    private val onStoreChange: () -> Unit = { if (tab != 2) render() }
    private val ticker = object : Runnable {
        override fun run() {
            if (tab == 0 && prefs.openTripId != null) render()
            handler.postDelayed(this, 15_000)
        }
    }

    private val es = Locale("es", "PE")
    private val lima = TimeZone.getTimeZone("America/Lima")
    private fun fmt(p: String, ms: Long) = SimpleDateFormat(p, es).apply { timeZone = lima }.format(Date(ms))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Store.init(this)
        TrackingService.createChannels(this)

        val root = vbox { setBackgroundColor(C.BG) }
        tabs = hbox { setPadding(dp(12), dp(10), dp(12), dp(4)) }
        content = vbox(12)
        root.addView(tabs)
        root.addView(ScrollView(this).apply { addView(content) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        // Primera vez: ir directo a Ajustes.
        if (prefs.carBtAddress == null && Store.trips().isEmpty()) tab = 2
        render()
    }

    override fun onResume() {
        super.onResume()
        Store.addListener(onStoreChange)
        handler.post(ticker)
        if (prefs.syncConfigured) Sync.requestSoon(this)
        TagScanner.syncBackgroundScan(this)
        DriveNudge.sync(this)
        render()
    }

    override fun onPause() {
        Store.removeListener(onStoreChange)
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun render() {
        tabs.removeAllViews()
        listOf("Inicio", "Recargas", "Ajustes").forEachIndexed { i, name ->
            tabs.addView(button(name, primary = i == tab) { tab = i; render() })
        }
        content.removeAllViews()
        when (tab) {
            0 -> renderHome()
            1 -> renderRefuels()
            else -> renderSettings()
        }
    }

    // ---------------- Inicio ----------------

    private fun renderHome() {
        val open = prefs.openTripId?.let { Store.trip(it) }?.takeIf { it.isOpen }
        content.addView(card {
            if (open != null) {
                addView(title("En viaje: ${open.driver}"))
                addView(text("${kmText(open.km)} desde las ${fmt("HH:mm", open.startedAt)}", 16f))
                addView(hbox {
                    addView(button("Terminar viaje") { TrackingService.stop(this@MainActivity) })
                    addView(button("No manejo yo", primary = false) {
                        startService(Intent(this@MainActivity, TrackingService::class.java).setAction(TrackingService.ACTION_DISCARD))
                    })
                })
            } else {
                addView(title("Sin viaje en curso"))
                val ways = buildList {
                    if (prefs.autoDetect && prefs.tagEnabled && prefs.tagThreshold != null) add("al ver la etiqueta de la Hunter y arrancar")
                    if (prefs.autoDetect && prefs.carBtAddress != null) add("al conectarte al Bluetooth \"${prefs.carBtName ?: prefs.carBtAddress}\"")
                }
                val how = if (ways.isNotEmpty()) "Empieza solo " + ways.joinToString(" o ") + "."
                else "Configura la etiqueta o la radio en Ajustes para que empiece solo."
                addView(text(how, 14f, C.MUTED))
                if (prefs.tagEnabled && prefs.lastTagSeen > 0)
                    addView(text("Etiqueta vista por última vez: ${fmt("d MMM HH:mm", prefs.lastTagSeen)}", 12f, C.MUTED))
                addView(button("Iniciar viaje de ${prefs.myName}") { startManual() })
            }
        })

        // Pedir el odómetro solo cuando hace falta: hubo viajes y no hay lectura en 7 días.
        val now = System.currentTimeMillis()
        val lastReading = Store.refuels().filter { !it.deleted && it.odometer != null }.maxOfOrNull { it.at } ?: 0L
        val recentTrips = Store.trips().any { !it.discarded && it.startedAt > now - 7 * 86_400_000L }
        if (recentTrips && now - lastReading > 7 * 86_400_000L) {
            val reading = field("Ej. 21402", number = true)
            content.addView(card {
                addView(title("Anota el odómetro"))
                addView(text(if (lastReading == 0L) "Con esta lectura y la próxima, la app revisa que no falten km." else "Hace más de una semana que nadie lo anota. Es solo el número, sin foto.", 13f, C.MUTED))
                addView(labeled("Odómetro (km)", reading))
                addView(button("Guardar lectura") {
                    val odoKm = reading.int()
                    if (odoKm == null) { Toast.makeText(this@MainActivity, "Pon el número del odómetro", Toast.LENGTH_SHORT).show(); return@button }
                    val t = System.currentTimeMillis()
                    Store.putRefuel(Refuel(Store.newId(), prefs.myName, t, 0.0, null, null, odoKm, note = "lectura", updatedAt = t))
                    Sync.requestSoon(this@MainActivity)
                    render()
                })
            })
        }

        val gaps = unownedKm(Store.refuels(), Store.trips())
        if (gaps.isNotEmpty()) content.addView(card {
            addView(title("Km sin dueño"))
            addView(text("El odómetro avanzó más de lo que suman los viajes. Toca para decir de quién son.", 13f, C.MUTED))
            gaps.forEach { g ->
                val line = "Del ${fmt("d MMM", g.fromMs)} al ${fmt("d MMM", g.toMs)}: odómetro ${g.odoKm} km, viajes ${kmText(g.tripKm)} → " +
                    "${kmText(g.gapKm)} sin dueño"
                addView(text(line, 14f, C.BAD).apply {
                    setPadding(0, dp(8), 0, dp(8))
                    setOnClickListener { claimGap(g) }
                })
            }
        })

        val s = summarize(week, prefs.drivers, Store.trips(), Store.refuels(), prefs.manualCostPerKm, prefs.weeklyBudget)
        content.addView(card {
            addView(hbox {
                addView(button("◀", primary = false) { week = week.prev(); render() })
                addView(text("Semana del ${fmt("d MMM", week.startMs)}", 16f, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    gravity = Gravity.CENTER
                })
                addView(button("▶", primary = false) { week = week.next(); render() })
            })
            addView(row("", "Km", "Consumo", "Puso", "Saldo", header = true))
            s.lines.forEach { l ->
                addView(row(
                    l.driver, String.format(Locale.US, "%.1f", l.km), soles(l.used), soles(l.paid),
                    (if (l.balance >= 0) "+" else "−") + soles(abs(l.balance)),
                    colors = listOf(null, null, null, null, if (l.balance >= 0) C.GOOD else C.BAD),
                ))
            }
            addView(text("Costo por km: ${soles(s.cost.solesPerKm)} (${s.cost.basedOn})", 13f, C.MUTED))
            s.settle?.let { addView(text("Para quedar a mano: ${it.from} le pasa ${soles(it.soles)} a ${it.to}.", 15f, bold = true)) }
            if (s.totalKm > 0) {
                val sug = s.suggestedNext.entries.joinToString(" y ") { "${it.key} S/ ${it.value}" }
                addView(text("Si repiten estos km, de S/ ${(prefs.weeklyBudget * prefs.drivers.size).toInt()} le toca poner: $sug.", 14f, C.MUTED))
            }
        })

        val weekTrips = Store.trips().filter { week.contains(it.startedAt) && !it.isOpen }
        content.addView(card {
            addView(title("Viajes (${weekTrips.count { !it.discarded }})"))
            if (weekTrips.isEmpty()) addView(text("Todavía no hay viajes esta semana.", 14f, C.MUTED))
            weekTrips.forEach { t ->
                val line = "${fmt("EEE d, HH:mm", t.startedAt)}–${fmt("HH:mm", t.endedAt!!)} · ${t.driver} · ${kmText(t.km)}" +
                    (when (t.source) { "bt" -> " · BT"; "tag" -> " · etiqueta"; "claim" -> " · km sin dueño"; else -> "" }) + (if (t.discarded) " · descartado" else "") +
                    (if (!t.synced && prefs.syncConfigured) " · sin subir" else "")
                addView(text(line, 14f, if (t.discarded) C.MUTED else C.TEXT).apply {
                    setPadding(0, dp(8), 0, dp(8))
                    setOnClickListener { editTrip(t) }
                })
            }
            addView(text("Toca un viaje para corregir los km, cambiar quién manejó o descartarlo.", 12f, C.MUTED))
        })
    }

    private fun claimGap(g: OdoGap) {
        val drivers = prefs.drivers
        val byUse = drivers.joinToString(" / ") { d ->
            val total = g.tripKm
            if (total > 0) "${((g.byDriver[d] ?: 0.0) / total * 100).toInt()} %" else "50 %"
        }
        val options = drivers.map { "Los manejó $it" } + listOf("Mitad y mitad", "Según lo que manejó cada uno ($byUse)")
        AlertDialog.Builder(this)
            .setTitle("${kmText(g.gapKm)} sin dueño")
            .setItems(options.toTypedArray()) { _, i ->
                val split = when {
                    i < drivers.size -> splitGap(g, drivers, ClaimMode.ONE, drivers[i])
                    i == drivers.size -> splitGap(g, drivers, ClaimMode.HALF)
                    else -> splitGap(g, drivers, ClaimMode.BY_USE)
                }
                val now = System.currentTimeMillis()
                split.forEach { (who, km) ->
                    Store.putTrip(Trip(Store.newId(), who, g.claimAtMs, g.claimAtMs, km, "claim", updatedAt = now))
                }
                Sync.requestSoon(this)
                render()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun startManual() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Primero da permiso de ubicación en Ajustes", Toast.LENGTH_LONG).show()
            tab = 2; render(); return
        }
        TrackingService.start(this, "manual")
        handler.postDelayed({ render() }, 800)
    }

    private fun editTrip(t: Trip) {
        val km = field("Km", String.format(Locale.US, "%.1f", t.km), decimal = true)
        val drivers = prefs.drivers
        val who = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, drivers)
            setSelection(drivers.indexOf(t.driver).coerceAtLeast(0))
        }
        val box = vbox(16) { addView(labeled("Km recorridos", km)); addView(labeled("Manejó", who)) }
        AlertDialog.Builder(this)
            .setTitle("Viaje del ${fmt("EEE d MMM, HH:mm", t.startedAt)}")
            .setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                Store.putTrip(t.copy(km = km.dbl() ?: t.km, driver = drivers[who.selectedItemPosition], updatedAt = System.currentTimeMillis(), synced = false))
                Sync.requestSoon(this)
            }
            .setNeutralButton(if (t.discarded) "Contarlo de nuevo" else "Descartar") { _, _ ->
                Store.putTrip(t.copy(discarded = !t.discarded, updatedAt = System.currentTimeMillis(), synced = false))
                Sync.requestSoon(this)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------------- Recargas ----------------

    private fun renderRefuels() {
        val payer = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, prefs.drivers)
            setSelection(if (prefs.me == "B") 1 else 0)
        }
        val amount = field("50", String.format(Locale.US, "%.0f", prefs.weeklyBudget), decimal = true)
        val before = field("Ej. 259", number = true)
        val after = field("Ej. 386", number = true)
        val odo = field("Ej. 21262", number = true)
        content.addView(card {
            addView(title("Nueva recarga"))
            addView(labeled("¿Quién pagó?", payer))
            addView(labeled("Soles", amount))
            addView(labeled("Autonomía antes de echar (km)", before))
            addView(labeled("Autonomía después (km)", after))
            addView(labeled("Odómetro (para cuadrar los km)", odo))
            addView(text("Con la autonomía antes y después la app calcula el costo real por km.", 12f, C.MUTED))
            addView(button("Guardar recarga") {
                val s = amount.dbl()
                if (s == null || s <= 0) { Toast.makeText(this@MainActivity, "Pon el monto en soles", Toast.LENGTH_SHORT).show(); return@button }
                val now = System.currentTimeMillis()
                Store.putRefuel(Refuel(Store.newId(), prefs.drivers[payer.selectedItemPosition], now, s,
                    before.int(), after.int(), odo.int(), updatedAt = now))
                Sync.requestSoon(this@MainActivity)
                Toast.makeText(this@MainActivity, "Recarga guardada", Toast.LENGTH_SHORT).show()
                render()
            })
        })
        val reading = field("Ej. 21402", number = true)
        content.addView(card {
            addView(title("Solo anotar el odómetro"))
            addView(text("Anótalo cuando quieras (por ejemplo, cada domingo). Con dos lecturas la app compara el odómetro con los viajes y te muestra los km sin dueño.", 12f, C.MUTED))
            addView(labeled("Odómetro (km)", reading))
            addView(button("Guardar lectura", primary = false) {
                val odoKm = reading.int()
                if (odoKm == null) { Toast.makeText(this@MainActivity, "Pon el número del odómetro", Toast.LENGTH_SHORT).show(); return@button }
                val now = System.currentTimeMillis()
                Store.putRefuel(Refuel(Store.newId(), prefs.myName, now, 0.0, null, null, odoKm, note = "lectura", updatedAt = now))
                Sync.requestSoon(this@MainActivity)
                Toast.makeText(this@MainActivity, "Lectura guardada", Toast.LENGTH_SHORT).show()
                render()
            })
        })
        content.addView(card {
            addView(title("Historial"))
            val list = Store.refuels().filter { !it.deleted }
            if (list.isEmpty()) addView(text("Sin recargas todavía.", 14f, C.MUTED))
            list.forEach { r ->
                val gain = r.autonomyGained?.let { " · +$it km de autonomía (${soles(r.soles / it)}/km)" } ?: ""
                val odoText = r.odometer?.let { " · odómetro $it" } ?: ""
                val line = if (r.soles <= 0) "${fmt("EEE d MMM, HH:mm", r.at)} · lectura de odómetro: ${r.odometer ?: "?"} km (${r.payer})"
                    else "${fmt("EEE d MMM, HH:mm", r.at)} · ${r.payer} · ${soles(r.soles)}$gain$odoText"
                addView(text(line, 14f).apply {
                    setPadding(0, dp(8), 0, dp(8))
                    setOnClickListener {
                        AlertDialog.Builder(this@MainActivity).setMessage(if (r.soles <= 0) "¿Borrar esta lectura?" else "¿Borrar esta recarga?")
                            .setPositiveButton("Borrar") { _, _ ->
                                Store.putRefuel(r.copy(deleted = true, updatedAt = System.currentTimeMillis(), synced = false))
                                Sync.requestSoon(this@MainActivity)
                            }
                            .setNegativeButton("No", null).show()
                    }
                })
            }
        })
    }

    // ---------------- Ajustes ----------------

    private fun renderSettings() {
        val nameA = field("Nombre 1", prefs.driverA)
        val nameB = field("Nombre 2", prefs.driverB)
        val mine = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(RadioButton(this@MainActivity).apply { id = 1; text = "Conductor 1" })
            addView(RadioButton(this@MainActivity).apply { id = 2; text = "Conductor 2" })
            check(if (prefs.me == "B") 2 else 1)
        }
        content.addView(card {
            addView(title("Conductores"))
            addView(labeled("Conductor 1", nameA))
            addView(labeled("Conductor 2", nameB))
            addView(labeled("Este celular es de", mine))
        })

        val auto = Switch(this).apply { text = "Empezar y terminar viajes solo"; isChecked = prefs.autoDetect }
        val useTag = Switch(this).apply { text = "Detectar por la etiqueta (Xiaomi Tag)"; isChecked = prefs.tagEnabled }
        val nudge = Switch(this).apply { text = "Preguntarme \"¿Vas en el Chango?\" si voy en carro sin viaje"; isChecked = prefs.nudgeEnabled }
        content.addView(card {
            addView(title("Detectar la camioneta"))
            addView(text("Etiqueta de la Hunter", 15f, bold = true))
            val learned = prefs.tagThreshold?.let { "${prefs.tagKind?.label ?: "cualquier tipo"}, señal mínima $it dBm" } ?: "sin aprender"
            addView(text("Etiqueta aprendida: $learned", 14f))
            addView(text("Siéntate dentro de la Hunter con la etiqueta en su sitio y toca el botón. Escucho 15 segundos.", 12f, C.MUTED))
            addView(button("Aprender la etiqueta", primary = false) { learnTag() })
            addView(useTag)
            addView(text("Radio de la Hunter (opcional, más seguro)", 15f, bold = true))
            addView(text("Radio elegida: " + (prefs.carBtName ?: prefs.carBtAddress ?: "ninguna"), 15f))
            addView(text("Empareja tu celular con la radio de la Hunter primero (desde los ajustes de Bluetooth del celular).", 12f, C.MUTED))
            addView(button("Elegir radio de la Hunter", primary = false) { pickCarDevice() })
            addView(auto)
            addView(nudge)
            addView(text("El aviso usa la ubicación que el celular ya calcula para otras apps: no gasta batería, pero puede llegar unos minutos tarde.", 12f, C.MUTED))
        })

        content.addView(card {
            addView(title("Permisos"))
            permissionRows().forEach { (label, ok) ->
                addView(text((if (ok) "✓ " else "✗ ") + label, 14f, if (ok) C.GOOD else C.BAD))
            }
            addView(text("Para que funcione con la pantalla apagada, la ubicación tiene que estar en \"Permitir todo el tiempo\" y la batería sin restricción.", 12f, C.MUTED))
            addView(button("Dar permisos", primary = false) { askNextPermission() })
        })

        val cost = field("0.39", String.format(Locale.US, "%.2f", prefs.manualCostPerKm), decimal = true)
        val budget = field("50", String.format(Locale.US, "%.0f", prefs.weeklyBudget), decimal = true)
        val factor = field("1.00", String.format(Locale.US, "%.2f", prefs.gpsFactor), decimal = true)
        content.addView(card {
            addView(title("Cálculo"))
            addView(labeled("Costo por km de respaldo (S/)", cost))
            addView(labeled("Lo que pone cada uno por semana (S/)", budget))
            addView(labeled("Corrección GPS vs odómetro", factor))
            addView(text("Si en un viaje el GPS marca 10 km y el odómetro 10.5, pon 1.05.", 12f, C.MUTED))
        })

        val url = field("https://xxxx.appsync-api.us-east-1.amazonaws.com/graphql", prefs.apiUrl)
        val code = field("Código secreto de la camioneta", prefs.carCode)
        val status = when {
            prefs.lastSyncError != null && prefs.syncConfigured -> "Último error: ${prefs.lastSyncError}"
            prefs.lastSync > 0 -> "Última sincronización: ${fmt("d MMM HH:mm", prefs.lastSync)}"
            else -> "Sin configurar: los datos solo quedan en este celular."
        }
        content.addView(card {
            addView(title("Compartir con tu hermano (AWS Amplify)"))
            addView(labeled("URL de la API (data.url de amplify_outputs.json)", url))
            addView(labeled("Código de la camioneta (el secreto CAR_CODE, igual en ambos celulares)", code))
            addView(text(status, 12f, C.MUTED))
        })

        content.addView(button("Guardar ajustes") {
            prefs.driverA = nameA.text.toString().ifBlank { "Conductor 1" }
            prefs.driverB = nameB.text.toString().ifBlank { "Conductor 2" }
            prefs.me = if (mine.checkedRadioButtonId == 2) "B" else "A"
            prefs.autoDetect = auto.isChecked
            prefs.tagEnabled = useTag.isChecked
            prefs.nudgeEnabled = nudge.isChecked
            DriveNudge.sync(this)
            TagScanner.syncBackgroundScan(this)?.let { if (prefs.tagEnabled) Toast.makeText(this, "Etiqueta: $it", Toast.LENGTH_LONG).show() }
            cost.dbl()?.let { prefs.manualCostPerKm = it }
            budget.dbl()?.let { prefs.weeklyBudget = it }
            factor.dbl()?.takeIf { it in 0.8..1.3 }?.let { prefs.gpsFactor = it }
            prefs.apiUrl = url.text.toString()
            prefs.carCode = code.text.toString()
            Toast.makeText(this, "Guardado", Toast.LENGTH_SHORT).show()
            if (prefs.syncConfigured) Sync.requestSoon(this) { err ->
                Toast.makeText(this, err?.let { "Error al sincronizar: $it" } ?: "Sincronizado", Toast.LENGTH_LONG).show()
                render()
            }
            render()
        }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
    }

    @SuppressLint("MissingPermission")
    private fun pickCarDevice() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT)
            return
        }
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val devices = adapter?.bondedDevices?.toList().orEmpty()
        if (devices.isEmpty()) {
            Toast.makeText(this, "No hay equipos emparejados. Empareja la radio de la Hunter primero.", Toast.LENGTH_LONG).show()
            return
        }
        val names = devices.map { (it.name ?: "Sin nombre") + "  (" + it.address + ")" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("¿Cuál es la radio de la Hunter?")
            .setItems(names) { _, i ->
                prefs.carBtAddress = devices[i].address
                prefs.carBtName = devices[i].name
                render()
            }.show()
    }

    private fun learnTag() {
        if (!TagScanner.canScan(this)) {
            Toast.makeText(this, "Primero da los permisos de ubicación y Bluetooth", Toast.LENGTH_LONG).show()
            askNextPermission(); return
        }
        val wait = AlertDialog.Builder(this).setMessage("Buscando etiquetas cerca… (15 s)").setCancelable(false).show()
        TagScanner.learn(this) { r ->
            wait.dismiss()
            if (r == null) {
                Toast.makeText(this, "No pude escanear: revisa que el Bluetooth esté prendido", Toast.LENGTH_LONG).show()
                return@learn
            }
            val kind = r.kind
            if (kind == null) {
                AlertDialog.Builder(this).setTitle("No encontré etiquetas")
                    .setMessage("Revisa que estés dentro de la Hunter y que la etiqueta esté registrada en Find Hub (Google) o Find My (Apple). Si la etiqueta está junto a tu celular, Android a veces la oculta: prueba con el celular de tu hermano.")
                    .setPositiveButton("OK", null).show()
                return@learn
            }
            val threshold = TagAdvert.thresholdFrom(r.strongest)
            val others = r.countByKind.keys.filter { it != kind }
            AlertDialog.Builder(this).setTitle("Encontré una etiqueta ${kind.label}")
                .setMessage("Señal más fuerte: ${r.strongest} dBm. Contaré viajes cuando una etiqueta de este tipo esté con señal de $threshold dBm o más y el carro se mueva." +
                    (if (others.isNotEmpty()) "\n\nTambién vi: ${others.joinToString { it.label }}." else ""))
                .setPositiveButton("Usar esta") { _, _ ->
                    prefs.tagKind = kind
                    prefs.tagThreshold = threshold
                    prefs.tagEnabled = true
                    TagScanner.syncBackgroundScan(this)
                    render()
                }
                .setNegativeButton("Cancelar", null).show()
        }
    }

    // ---------------- Permisos ----------------

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private fun batteryFree() = (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    private fun permissionRows(): List<Pair<String, Boolean>> = buildList {
        add("Ubicación precisa" to granted(Manifest.permission.ACCESS_FINE_LOCATION))
        if (Build.VERSION.SDK_INT >= 29) add("Ubicación todo el tiempo" to granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
        if (Build.VERSION.SDK_INT >= 31) add("Bluetooth (dispositivos cercanos)" to (granted(Manifest.permission.BLUETOOTH_CONNECT) && granted(Manifest.permission.BLUETOOTH_SCAN)))
        if (Build.VERSION.SDK_INT >= 33) add("Notificaciones" to granted(Manifest.permission.POST_NOTIFICATIONS))
        add("Batería sin restricción" to batteryFree())
    }

    /** Pide los permisos de uno en uno, en el orden que Android exige. */
    @SuppressLint("BatteryLife")
    private fun askNextPermission() {
        when {
            !granted(Manifest.permission.ACCESS_FINE_LOCATION) ->
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQ_PERMS)
            Build.VERSION.SDK_INT >= 31 && (!granted(Manifest.permission.BLUETOOTH_CONNECT) || !granted(Manifest.permission.BLUETOOTH_SCAN)) ->
                requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN), REQ_PERMS)
            Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS) ->
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_PERMS)
            Build.VERSION.SDK_INT >= 29 && !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) -> {
                Toast.makeText(this, "Elige \"Permitir todo el tiempo\"", Toast.LENGTH_LONG).show()
                requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), REQ_PERMS)
            }
            !batteryFree() -> startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
            )
            else -> Toast.makeText(this, "Todo listo", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_BT && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) pickCarDevice()
        else if (requestCode == REQ_PERMS && grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            render(); askNextPermission()
        } else render()
    }

    companion object {
        const val REQ_PERMS = 1
        const val REQ_BT = 2
    }
}
