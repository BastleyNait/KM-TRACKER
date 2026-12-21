package pe.hunterkm.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

val LIMA: ZoneId = ZoneId.of("America/Lima")

/** Semana de lunes 00:00 a lunes 00:00 (hora de Lima). */
data class Week(val start: LocalDate) {
    val startMs: Long get() = start.atStartOfDay(LIMA).toInstant().toEpochMilli()
    val endMs: Long get() = start.plusDays(7).atStartOfDay(LIMA).toInstant().toEpochMilli()
    fun contains(ms: Long) = ms in startMs until endMs
    fun prev() = Week(start.minusWeeks(1))
    fun next() = Week(start.plusWeeks(1))

    companion object {
        fun of(ms: Long): Week {
            val d = Instant.ofEpochMilli(ms).atZone(LIMA).toLocalDate()
            return Week(d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
        }
    }
}

data class CostPerKm(val solesPerKm: Double, val basedOn: String)

/**
 * Costo por km.
 * 1) Si hay recargas con autonomía antes y después: soles / km de autonomía ganados
 *    (usa las últimas [maxRefuels] recargas con lectura, para seguir el precio actual).
 * 2) Si no, el valor manual de ajustes.
 */
fun costPerKm(refuels: List<Refuel>, manual: Double, maxRefuels: Int = 6): CostPerKm {
    val usable = refuels
        .filter { !it.deleted && it.autonomyGained != null && it.soles > 0 }
        .sortedByDescending { it.at }
        .take(maxRefuels)
    if (usable.isEmpty()) return CostPerKm(manual, "valor manual")
    val soles = usable.sumOf { it.soles }
    val km = usable.sumOf { it.autonomyGained!! }.toDouble()
    return CostPerKm(soles / km, "${usable.size} recarga(s) con autonomía")
}

data class DriverLine(
    val driver: String,
    val km: Double,
    val trips: Int,
    /** km * costo por km. */
    val used: Double,
    /** Soles que puso en recargas esa semana. */
    val paid: Double,
) {
    /** Positivo: puso de más. Negativo: le falta poner. */
    val balance: Double get() = paid - used
}

data class WeekSummary(
    val week: Week,
    val cost: CostPerKm,
    val lines: List<DriverLine>,
    val totalKm: Double,
    val totalPaid: Double,
    /** Cuánto debería poner cada uno la próxima semana si el total se reparte por km. */
    val suggestedNext: Map<String, Int>,
    /** Pago para quedar a mano esta semana (de -> a, soles), igualando los saldos. */
    val settle: Transfer?,
)

data class Transfer(val from: String, val to: String, val soles: Double)

fun summarize(
    week: Week,
    drivers: List<String>,
    trips: List<Trip>,
    refuels: List<Refuel>,
    manualCostPerKm: Double,
    weeklyBudgetPerPerson: Double = 50.0,
): WeekSummary {
    val cost = costPerKm(refuels, manualCostPerKm)
    val wTrips = trips.filter { !it.discarded && week.contains(it.startedAt) }
    val wRefuels = refuels.filter { !it.deleted && week.contains(it.at) }

    val names = (drivers + wTrips.map { it.driver } + wRefuels.map { it.payer }).distinct()
    val kmBy = names.associateWith { d -> wTrips.filter { it.driver == d }.sumOf { it.km } }
    val paidBy = names.associateWith { d -> wRefuels.filter { it.payer == d }.sumOf { it.soles } }
    val totalKm = kmBy.values.sum()
    val totalPaid = paidBy.values.sum()

    // Reparto por porcentaje de uso: lo que se echó esta semana se reparte según los km de cada uno.
    // El costo por km solo se usa si esa semana nadie echó combustible.
    fun used(d: String): Double = when {
        totalPaid > 0.0 && totalKm > 0.0 -> totalPaid * kmBy.getValue(d) / totalKm
        else -> kmBy.getValue(d) * cost.solesPerKm
    }
    val lines = names.map { d ->
        DriverLine(
            driver = d,
            km = kmBy.getValue(d),
            trips = wTrips.count { it.driver == d },
            used = used(d),
            paid = paidBy.getValue(d),
        )
    }

    // Presupuesto semanal total (por defecto 50 + 50) repartido según los km de esta semana.
    val budget = weeklyBudgetPerPerson * drivers.size.coerceAtLeast(1)
    val suggested = if (totalKm <= 0.0) {
        drivers.associateWith { weeklyBudgetPerPerson.roundToInt() }
    } else {
        roundToTotal(drivers.associateWith { d -> budget * (lines.firstOrNull { it.driver == d }?.km ?: 0.0) / totalKm }, budget.roundToInt())
    }

    // Para quedar a mano: igualar los saldos. Con el reparto por uso los saldos suman cero,
    // así que el que puso de menos le pasa al otro justo lo que le falta.
    val settle = run {
        val low = lines.minByOrNull { it.balance }
        val high = lines.maxByOrNull { it.balance }
        if (low == null || high == null || low.driver == high.driver) null
        else {
            val amount = (high.balance - low.balance) / 2
            if (amount < 0.5) null else Transfer(low.driver, high.driver, amount)
        }
    }
    return WeekSummary(week, cost, lines, totalKm, totalPaid, suggested, settle)
}

/** Redondea a soles enteros manteniendo la suma exacta (método del mayor residuo). */
fun roundToTotal(values: Map<String, Double>, total: Int): Map<String, Int> {
    val floors = values.mapValues { it.value.toInt() }
    var left = total - floors.values.sum()
    val order = values.entries.sortedByDescending { it.value - it.value.toInt() }.map { it.key }
    val out = floors.toMutableMap()
    var i = 0
    while (left > 0 && order.isNotEmpty()) {
        val k = order[i % order.size]
        out[k] = out.getValue(k) + 1
        left--; i++
    }
    return out
}

fun soles(v: Double): String = "S/ " + String.format(java.util.Locale.US, "%.2f", v)
fun kmText(v: Double): String = String.format(java.util.Locale.US, "%.1f km", v)
