package io.hapticlabs.xmlplayer

/**
 * An event with when it plays, in milliseconds since its part starts.
 */
internal data class PlacedEvent(val event: Event, val startMillis: Long, val durationMillis: Long) {
    val endMillis: Long get() = startMillis + durationMillis
}

/**
 * @param deviceDurationMillisOf How long a device-defined event lasts
 * @return How long the event lasts, in milliseconds
 */
internal fun Event.durationMillis(deviceDurationMillisOf: (DeviceDefinedEvent) -> Long): Long = when (this) {
    is DeviceDefinedEvent -> deviceDurationMillisOf(this)
    is StepEvent -> durationMillis
    is EnvelopeEvent -> points.sumOf { it.durationMillis }
}

/**
 * Places [events] in time, each by its [Start].
 *
 * @param deviceDurationMillisOf How long a device-defined event lasts, which sets when what
 * follows it plays
 * @return The events that play, in the order of [events]
 */
internal fun timelineOf(events: List<Event>, deviceDurationMillisOf: (DeviceDefinedEvent) -> Long): List<PlacedEvent> {
    val timeline = mutableListOf<PlacedEvent>()
    for (event in events) {
        val previous = timeline.lastOrNull()
        val startMillis = when (val start = event.start) {
            is Start.At -> start.millis
            is Start.AfterEnd -> (previous?.endMillis ?: 0) + start.pauseMillis
            is Start.AfterStart -> (previous?.startMillis ?: 0) + start.offsetMillis
        }
        val isDropped = event.start is Start.AfterStart && previous != null && startMillis < previous.endMillis
        if (!isDropped) {
            timeline += PlacedEvent(event, startMillis, event.durationMillis(deviceDurationMillisOf))
        }
    }
    return timeline
}

/**
 * @return When the last of the events ends, in milliseconds since their part starts
 */
internal fun endMillisOf(timeline: List<PlacedEvent>): Long = timeline.maxOfOrNull { it.endMillis } ?: 0
