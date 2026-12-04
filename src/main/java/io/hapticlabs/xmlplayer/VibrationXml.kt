package io.hapticlabs.xmlplayer

import java.io.IOException
import java.util.Locale

/**
 * Thrown for files that aren't vibration XML as `VibrationEffect.parseFromXml` accepts it, or that
 * hold what this player can't play.
 */
internal class VibrationXmlException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * A primitive of Android's compositions. Vibration XML names them in any case.
 */
internal enum class Primitive(
    /** How long Android estimates a device to play it, in milliseconds */
    val estimatedDurationMillis: Long
) {
    LOW_TICK(12),
    TICK(5),
    CLICK(12),
    SLOW_RISE(500),
    QUICK_RISE(150),
    QUICK_FALL(100),
    SPIN(150),
    THUD(300)
}

/**
 * An effect that Android predefines. Vibration XML names them in any case.
 */
internal enum class PredefinedEffect(
    /** How long Android estimates a device to play it, in milliseconds */
    val estimatedDurationMillis: Long
) {
    TICK(12),
    CLICK(12),
    HEAVY_CLICK(12),
    DOUBLE_CLICK(24)
}

/**
 * @return The constant that vibration XML names [name], in any case like Android reads it
 */
internal inline fun <reified T : Enum<T>> enumNamed(name: String): T? {
    val constantName = name.uppercase(Locale.ROOT)
    return enumValues<T>().find { it.name == constantName }
}

/**
 * When an event starts in its part.
 */
internal sealed interface Start {
    /** At [millis] since the part starts */
    data class At(val millis: Long) : Start

    /** [pauseMillis] after the event before it ends, or after the part starts */
    data class AfterEnd(val pauseMillis: Long = 0) : Start

    /**
     * [offsetMillis] after the event before it starts, or after the part starts. Like in Android's
     * compositions, the event is dropped if the one before it still plays then.
     */
    data class AfterStart(val offsetMillis: Long) : Start
}

/**
 * Something that vibrates, as vibration XML describes it.
 */
internal sealed interface Event {
    val start: Start
}

/**
 * An event that the device defines: how it vibrates, and for how long.
 */
internal sealed interface DeviceDefinedEvent : Event {
    val estimatedDurationMillis: Long
}

internal data class PredefinedEvent(val effect: PredefinedEffect, override val start: Start) : DeviceDefinedEvent {
    override val estimatedDurationMillis: Long get() = effect.estimatedDurationMillis
}

internal data class PrimitiveEvent(
    val primitive: Primitive,
    /** How strong it is, from 0 to 1 */
    val scale: Float,
    override val start: Start
) : DeviceDefinedEvent {
    override val estimatedDurationMillis: Long get() = primitive.estimatedDurationMillis
}

/**
 * Vibration at one amplitude, an entry of a waveform effect.
 */
internal data class StepEvent(
    /** From 0 to 1 */
    val amplitude: Float,
    val durationMillis: Long,
    override val start: Start
) : Event

/**
 * What the pitch of an envelope is given in.
 */
internal enum class PitchUnit {
    /** A frequency, more than 0 */
    HERTZ,

    /** From 0 to 1, which the device maps onto the frequencies it plays */
    SHARPNESS
}

/**
 * A point that an envelope reaches [durationMillis] after the point before it.
 */
internal data class EnvelopePoint(
    /** From 0 to 1 */
    val amplitude: Float,
    val pitch: Float,
    val durationMillis: Long
)

/**
 * Vibration fading from point to point, starting from an amplitude of 0.
 */
internal data class EnvelopeEvent(
    val pitchUnit: PitchUnit,
    /** The pitch the envelope starts at. Null for that of the first point */
    val initialPitch: Float?,
    /** At least one */
    val points: List<EnvelopePoint>,
    override val start: Start
) : Event

/**
 * Events that play one after another, such as all that plays once, or a cycle of what repeats.
 */
internal data class Part(
    val events: List<Event>,
    /** How long the part lasts, in milliseconds, where the file sets it. Null for as long as its events */
    val durationMillis: Long? = null
)

/**
 * What a vibration XML file describes.
 */
internal data class VibrationXml(
    /** What plays once */
    val once: Part,
    /** What plays over and over after [once]. Null if nothing does */
    val repeating: Part?,
    /** The links of the `hl_media` comments, in the order of the file */
    val mediaLinks: List<String>
)
