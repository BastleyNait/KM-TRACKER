package pe.hunterkm.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReconcileTest {
    private val h = 3_600_000L
    private fun refuel(at: Long, odo: Int?, soles: Double = 50.0) =
        Refuel("r$at", "Chebas", at, soles, null, null, odo, null, false, at, false)
    private fun trip(at: Long, who: String, km: Double, discarded: Boolean = false) =
        Trip("t$at$who", who, at, at + h, km, "bt", discarded, null, null, at, false)

    @Test fun findsMissingKmBetweenReadings() {
        val refuels = listOf(refuel(0, 21262), refuel(100 * h, 21402, soles = 0.0))
        val trips = listOf(trip(5 * h, "Chebas", 20.0), trip(10 * h, "Hermano", 80.0), trip(12 * h, "Hermano", 5.0, discarded = true))
        val gaps = unownedKm(refuels, trips)
        assertEquals(1, gaps.size)
        assertEquals(140, gaps[0].odoKm)
        assertEquals(40.0, gaps[0].gapKm, 1e-9)

        val byUse = splitGap(gaps[0], listOf("Chebas", "Hermano"), ClaimMode.BY_USE)
        assertEquals(8.0, byUse["Chebas"]!!, 1e-9)
        assertEquals(32.0, byUse["Hermano"]!!, 1e-9)
        assertEquals(mapOf("Chebas" to 20.0, "Hermano" to 20.0), splitGap(gaps[0], listOf("Chebas", "Hermano"), ClaimMode.HALF))
        assertEquals(mapOf("Hermano" to 40.0), splitGap(gaps[0], listOf("Chebas", "Hermano"), ClaimMode.ONE, "Hermano"))
    }

    @Test fun claimedKmCloseTheGap() {
        val refuels = listOf(refuel(0, 1000), refuel(10 * h, 1050))
        val gap = unownedKm(refuels, listOf(trip(h, "Chebas", 30.0))).single()
        val claim = trip(gap.claimAtMs - h, "Hermano", gap.gapKm).copy(startedAt = gap.claimAtMs, endedAt = gap.claimAtMs)
        assertTrue(unownedKm(refuels, listOf(trip(h, "Chebas", 30.0), claim)).isEmpty())
    }

    @Test fun ignoresTyposAndSmallDifferences() {
        val refuels = listOf(refuel(0, 1000), refuel(h, 990), refuel(2 * h, 1001), refuel(3 * h, null))
        // 990 es un error de tipeo y se salta; 1000 → 1001 es solo 1 km, menos que el mínimo.
        assertTrue(unownedKm(refuels, emptyList()).isEmpty())
    }
}
