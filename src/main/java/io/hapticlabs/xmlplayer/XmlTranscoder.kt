package io.hapticlabs.xmlplayer

import android.os.VibrationEffect
import io.hapticlabs.engine.DeviceEffect
import io.hapticlabs.engine.HapticContent
import io.hapticlabs.engine.HapticLoop
import io.hapticlabs.engine.HapticPulse
import io.hapticlabs.engine.Layer
import io.hapticlabs.engine.MediaClip
import io.hapticlabs.engine.Segment

/**
 * Turns vibration XML into what the engine plays.
 *
 * Waveform entries and envelopes become a layer of amplitudes and frequencies, those in hertz
 * mapped onto the device's frequency range like sharpness. The click, tick and low tick primitives
 * become pulses, which the engine plays as these primitives, and renders into OGGs. The other
 * primitives and the predefined effects become device effects, as only the device knows how they
 * vibrate.
 */
internal class XmlTranscoder(private val vibrator: DeviceVibrator) {
    /**
     * @param nativeEffect [xml] as Android parsed it, if it did, which plays it where nothing is
     * scaled
     * @throws VibrationXmlException if what repeats lasts no time
     */
    fun contentOf(xml: VibrationXml, nativeEffect: VibrationEffect?): HapticContent {
        val once = hapticsOf(xml.once)
        val loop = xml.repeating?.let { repeating ->
            val cycle = hapticsOf(repeating)
            if (cycle.durationMillis <= 0) {
                throw VibrationXmlException("Unable to determine duration for what repeats")
            }
            HapticLoop(once.durationMillis, cycle.durationMillis, cycle.layers, cycle.pulses, cycle.deviceEffects)
        }
        val media = xml.mediaLinks.take(1).map { MediaClip(it) }
        return HapticContent(once.layers, once.pulses, once.deviceEffects, media, loop, nativeEffect)
    }

    /**
     * The haptics of a part.
     */
    private class PartHaptics(
        val layers: List<Layer>,
        val pulses: List<HapticPulse>,
        val deviceEffects: List<DeviceEffect>,
        val durationMillis: Long
    )

    private fun hapticsOf(part: Part): PartHaptics {
        val timeline = timelineOf(part.events) { deviceDurationMillisOf(it) }
        val vibrations = VibrationLayerBuilder()
        val pulses = mutableListOf<HapticPulse>()
        val deviceEffects = mutableListOf<DeviceEffect>()
        for (placed in timeline) {
            when (val event = placed.event) {
                is StepEvent -> vibrations.add(placed.startMillis, listOf(stretchOf(event)))
                is EnvelopeEvent -> vibrations.add(placed.startMillis, stretchesOf(event))
                is PrimitiveEvent -> {
                    val pulseFrequency = PULSE_FREQUENCIES[event.primitive]
                    when {
                        // Nothing to feel, while what follows still waits for it
                        event.scale <= 0 -> {}
                        pulseFrequency != null -> pulses += HapticPulse(placed.startMillis, event.scale, pulseFrequency)
                        else -> deviceEffects += deviceEffectOf(event, placed)
                    }
                }

                is PredefinedEvent -> deviceEffects += deviceEffectOf(event, placed)
            }
        }
        return PartHaptics(
            listOfNotNull(vibrations.build()),
            pulses,
            deviceEffects,
            part.durationMillis ?: endMillisOf(timeline)
        )
    }

    private fun deviceDurationMillisOf(event: DeviceDefinedEvent): Long = when (event) {
        is PrimitiveEvent -> vibrator.durationMillisOf(event.primitive)
        is PredefinedEvent -> vibrator.durationMillisOf(event.effect)
    }

    private fun deviceEffectOf(event: PrimitiveEvent, placed: PlacedEvent) =
        DeviceEffect(placed.startMillis, placed.durationMillis, event.scale) { amplitudeScale ->
            val scale = (event.scale * amplitudeScale).coerceAtMost(1f)
            if (scale > 0) vibrator.createPrimitive(event.primitive, scale) else null
        }

    private fun deviceEffectOf(event: PredefinedEvent, placed: PlacedEvent) =
        DeviceEffect(placed.startMillis, placed.durationMillis) { amplitudeScale ->
            // Its strength is the device's to set
            if (amplitudeScale > 0) vibrator.createPredefined(event.effect) else null
        }

    private fun stretchOf(step: StepEvent): Stretch {
        val frequency = vibrator.frequencyRange.frequencyOf(vibrator.resonantFrequencyHz).toFloat()
        return Stretch(step.durationMillis, step.amplitude, step.amplitude, frequency, frequency)
    }

    /**
     * @return The fades of [envelope] from point to point, starting from an amplitude of 0 at its
     * initial pitch
     */
    private fun stretchesOf(envelope: EnvelopeEvent): List<Stretch> {
        var amplitude = 0f
        var frequency = frequencyOf(envelope.initialPitch ?: envelope.points.first().pitch, envelope.pitchUnit)
        return envelope.points.map { point ->
            val stretch = Stretch(
                point.durationMillis,
                amplitude,
                point.amplitude,
                frequency,
                frequencyOf(point.pitch, envelope.pitchUnit)
            )
            amplitude = stretch.endAmplitude
            frequency = stretch.endFrequency
            stretch
        }
    }

    /**
     * @return [pitch] as the engine's frequency, from 0 to 1. Hertz outside of the device's range
     * are at its closer end
     */
    private fun frequencyOf(pitch: Float, unit: PitchUnit): Float = when (unit) {
        PitchUnit.HERTZ -> vibrator.frequencyRange.frequencyOf(pitch.toDouble()).toFloat()
        // Spans the device's frequency range like the engine's frequency
        PitchUnit.SHARPNESS -> pitch
    }

    private companion object {
        /**
         * The frequency of the pulse that each of the primitives the engine plays pulses as becomes:
         * the lowest, middle and highest, within the frequencies the engine plays as that primitive.
         * A pulse lasts one period, of 80 Hz, 155 Hz and 230 Hz on every device, about as long as
         * devices play the primitive.
         */
        val PULSE_FREQUENCIES = mapOf(Primitive.LOW_TICK to 0f, Primitive.CLICK to 0.5f, Primitive.TICK to 1f)
    }
}

/**
 * Vibration changing linearly, or not at all, over [durationMillis]. Amplitudes and frequencies are
 * from 0 to 1, as the engine takes them.
 */
private class Stretch(
    val durationMillis: Long,
    val startAmplitude: Float,
    val endAmplitude: Float,
    val startFrequency: Float,
    val endFrequency: Float
)

/**
 * Builds a layer of vibrations that play one after another, silent in between.
 */
private class VibrationLayerBuilder {
    private val amplitude = mutableListOf<Segment>()
    private val frequency = mutableListOf<Segment>()

    /** When what's built so far ends, in milliseconds */
    private var endMillis = 0L

    /**
     * @param startMillis When [stretches] start playing back to back: no earlier than what was
     * added before ends
     */
    fun add(startMillis: Long, stretches: List<Stretch>) {
        val played = stretches.filter { it.durationMillis > 0 }
        val first = played.firstOrNull() ?: return
        val silenceMillis = startMillis - endMillis
        check(silenceMillis >= 0) { "Vibrations overlap: one starts at $startMillis ms, before $endMillis ms" }
        if (silenceMillis > 0) {
            // The frequency waits where it was, or where it starts
            val heldFrequency = frequency.lastOrNull()?.endValue ?: first.startFrequency
            amplitude += Segment(silenceMillis, 0f, 0f, false)
            frequency += Segment(silenceMillis, heldFrequency, heldFrequency, false)
        }
        for (stretch in played) {
            amplitude += Segment(stretch.durationMillis, stretch.startAmplitude, stretch.endAmplitude, stretch.startAmplitude != stretch.endAmplitude)
            frequency += Segment(
                stretch.durationMillis,
                stretch.startFrequency,
                stretch.endFrequency,
                stretch.startFrequency != stretch.endFrequency
            )
        }
        endMillis = startMillis + played.sumOf { it.durationMillis }
    }

    /**
     * @return The layer, or null if nothing was added
     */
    fun build(): Layer? {
        if (amplitude.isEmpty()) {
            return null
        }
        // A trajectory holds the value it ends on, so it ends silent
        return Layer(amplitude + Segment(0, 0f, 0f, false), frequency.toList())
    }
}
