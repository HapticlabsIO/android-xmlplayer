package io.hapticlabs.xmlplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineTest {
    private fun click(start: Start) = PrimitiveEvent(Primitive.CLICK, 1f, start)

    private fun step(durationMillis: Long, start: Start = Start.AfterEnd()) = StepEvent(1f, durationMillis, start)

    /** Device-defined events last 10 ms */
    private fun timesOf(vararg events: Event): List<Pair<Long, Long>> =
        timelineOf(events.toList()) { 10 }.map { it.startMillis to it.endMillis }

    @Test
    fun playsEventsOneAfterAnotherByDefault() {
        val envelope = EnvelopeEvent(
            PitchUnit.HERTZ,
            null,
            listOf(EnvelopePoint(1f, 100f, 30), EnvelopePoint(0f, 100f, 20)),
            Start.AfterEnd()
        )

        assertEquals(listOf(0L to 40L, 40L to 90L, 90L to 100L), timesOf(step(40), envelope, click(Start.AfterEnd())))
    }

    @Test
    fun pausesAfterTheEventBefore() {
        assertEquals(listOf(5L to 15L, 35L to 45L), timesOf(click(Start.AfterEnd(5)), click(Start.AfterEnd(20))))
    }

    @Test
    fun offsetsFromTheStartOfTheEventBefore() {
        assertEquals(listOf(5L to 15L, 25L to 35L), timesOf(click(Start.AfterStart(5)), click(Start.AfterStart(20))))
    }

    @Test
    fun dropsEventsOffsetIntoTheEventBefore() {
        // The second would start 9 ms into the first's 10 ms. The third then follows the first
        assertEquals(
            listOf(0L to 10L, 10L to 20L),
            timesOf(click(Start.AfterEnd()), click(Start.AfterStart(9)), click(Start.AfterStart(10)))
        )
    }

    @Test
    fun startsEventsWhenTheySet() {
        assertEquals(listOf(100L to 110L, 300L to 350L, 350L to 360L), timesOf(click(Start.At(100)), step(50, Start.At(300)), click(Start.AfterEnd())))
    }

    @Test
    fun endsWhenTheLastEventEnds() {
        assertEquals(0L, endMillisOf(emptyList()))
        assertEquals(350L, endMillisOf(timelineOf(listOf(step(50, Start.At(300)), click(Start.At(100)))) { 10 }))
    }
}
