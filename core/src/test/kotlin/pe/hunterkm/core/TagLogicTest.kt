package pe.hunterkm.core

import kotlin.test.Test
import kotlin.test.assertEquals

class TagLogicTest {
    private val min = 60_000L

    @Test
    fun confirmsWhenTagAndCarSpeed() {
        val l = TagTripLogic()
        l.begin(0)
        assertEquals(TagTripLogic.Action.NONE, l.onSpeed(30_000, 1f)) // caminando
        l.onTagSeen(60_000)
        assertEquals(TagTripLogic.Action.CONFIRM, l.onSpeed(90_000, 8f))
        assertEquals(TagTripLogic.State.ACTIVE, l.state)
    }

    @Test
    fun abortsIfNeverDrives() {
        val l = TagTripLogic()
        l.begin(0)
        l.onTagSeen(3 * min)
        assertEquals(TagTripLogic.Action.NONE, l.tick(5 * min))
        assertEquals(TagTripLogic.Action.ABORT, l.tick(7 * min))
    }

    @Test
    fun doesNotConfirmIfTagWasOnlyBriefly() {
        // Pasaste al lado de un carro con etiqueta y luego subiste a un taxi.
        val l = TagTripLogic()
        l.begin(0)
        assertEquals(TagTripLogic.Action.NONE, l.onSpeed(3 * min, 10f))
        assertEquals(TagTripLogic.Action.ABORT, l.tick(7 * min))
    }

    @Test
    fun endsWhenTagLost() {
        val l = TagTripLogic()
        l.begin(0); l.onTagSeen(min); l.onSpeed(min, 10f)
        l.onTagSeen(20 * min)
        assertEquals(TagTripLogic.Action.NONE, l.tick(23 * min))
        assertEquals(TagTripLogic.Action.END, l.tick(25 * min))
    }

    @Test
    fun classifiesAdverts() {
        assertEquals(TagKind.GOOGLE, TagAdvert.classify(null, byteArrayOf(0x41, 1, 2)))
        assertEquals(TagKind.APPLE, TagAdvert.classify(byteArrayOf(0x12, 0x19, 0), null))
        assertEquals(null, TagAdvert.classify(byteArrayOf(0x10, 5), byteArrayOf(0x10)))
        assertEquals(-67, TagAdvert.thresholdFrom(-55))
        assertEquals(-55, TagAdvert.thresholdFrom(-30))
    }
}
