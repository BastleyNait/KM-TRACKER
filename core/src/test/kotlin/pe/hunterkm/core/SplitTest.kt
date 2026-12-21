package pe.hunterkm.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SplitTest {
    private val week = Week(LocalDate.of(2026, 12, 14)) // lunes
    private fun at(day: Long, hour: Long) = week.startMs + day * 86_400_000 + hour * 3_600_000

    @Test
    fun costPerKmFromDashboard() {
        // Las fotos del 18/12: S/ 50 subieron la autonomía de 259 a 386 km.
        val r = Refuel("r1", "Chebas", at(3, 9), 50.0, 259, 386, 21261, updatedAt = 0)
        val c = costPerKm(listOf(r), manual = 0.5)
        assertEquals(50.0 / 127, c.solesPerKm, 1e-9)
    }

    @Test
    fun costFallsBackToManual() {
        val c = costPerKm(listOf(Refuel("r", "A", 0, 50.0, updatedAt = 0)), manual = 0.4)
        assertEquals(0.4, c.solesPerKm)
    }

    @Test
    fun weeklySplit() {
        val trips = listOf(
            Trip("t1", "Chebas", at(0, 8), at(0, 9), 20.0, "bt", updatedAt = 0),
            Trip("t2", "Hermano", at(1, 8), at(1, 9), 60.0, "bt", updatedAt = 0),
            Trip("t3", "Hermano", at(2, 8), at(2, 9), 20.0, "bt", updatedAt = 0),
            Trip("t4", "Hermano", at(2, 10), at(2, 11), 99.0, "bt", discarded = true, updatedAt = 0),
            Trip("t5", "Chebas", at(8, 8), at(8, 9), 500.0, "bt", updatedAt = 0), // otra semana
        )
        val refuels = listOf(
            Refuel("r1", "Chebas", at(0, 7), 50.0, 259, 386, updatedAt = 0),
            Refuel("r2", "Hermano", at(3, 7), 50.0, updatedAt = 0),
        )
        val s = summarize(week, listOf("Chebas", "Hermano"), trips, refuels, manualCostPerKm = 0.4)
        val a = s.lines.first { it.driver == "Chebas" }
        val b = s.lines.first { it.driver == "Hermano" }
        assertEquals(20.0, a.km)
        assertEquals(80.0, b.km)
        assertEquals(100.0, s.totalKm)
        // 80 % de S/ 100 para el hermano
        assertEquals(mapOf("Chebas" to 20, "Hermano" to 80), s.suggestedNext)
        // Los dos pusieron S/ 50, pero el hermano usó el 80 %: le tocan S/ 80 y a Chebas S/ 20.
        assertEquals(20.0, a.used, 1e-9)
        assertEquals(80.0, b.used, 1e-9)
        val t = assertNotNull(s.settle)
        assertEquals("Hermano", t.from)
        assertEquals("Chebas", t.to)
        assertEquals(30.0, t.soles, 1e-9)
    }

    @Test
    fun roundingKeepsTotal() {
        val r = roundToTotal(mapOf("A" to 33.4, "B" to 66.6), 100)
        assertEquals(100, r.values.sum())
        assertEquals(67, r["B"])
    }

    @Test
    fun gpsIgnoresJitterAndJumps() {
        val o = GpsOdometer()
        var t = 0L
        // parado con ruido
        repeat(20) { o.add(-16.4, -71.53 + (it % 2) * 0.00003, 8f, t, 0f); t += 3000 }
        assertEquals(0.0, o.meters)
        // avanza ~1.1 km hacia el norte en 60 puntos
        repeat(60) { i -> o.add(-16.4 + (i + 1) * 0.00017, -71.53, 6f, t, 10f); t += 3000 }
        assertTrue(o.meters in 1000.0..1200.0, "meters=${o.meters}")
        // salto imposible de 50 km en 3 s
        val before = o.meters
        o.add(-16.0, -71.53, 6f, t + 3000, 10f)
        assertEquals(before, o.meters)
    }
}
