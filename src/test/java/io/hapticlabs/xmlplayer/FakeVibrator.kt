package io.hapticlabs.xmlplayer

import android.os.VibrationEffect
import io.hapticlabs.engine.FrequencyRange
import java.io.IOException

/**
 * A device that resonates at 170 Hz, plays 100 to 300 Hz, and plays effects as long as Android
 * estimates, unless [primitiveDurationsMillis] tells otherwise. Records the effects created and the
 * files parsed with Android, whose parser it doesn't have.
 *
 * @param androidRejects Whether Android rejects the files it parses, as if it had a parser
 * @param unsupportedPrimitives The primitives it doesn't play itself
 */
internal class FakeVibrator(
    private val primitiveDurationsMillis: Map<Primitive, Long> = emptyMap(),
    private val androidRejects: Boolean = false,
    override val supportsEnvelopeEffects: Boolean = true,
    private val unsupportedPrimitives: Set<Primitive> = emptySet()
) : DeviceVibrator {
    val createdPrimitives = mutableListOf<Pair<Primitive, Float>>()
    val createdPredefinedEffects = mutableListOf<PredefinedEffect>()
    val filesParsedWithAndroid = mutableListOf<String>()

    override val resonantFrequencyHz = 170.0
    override val frequencyRange = FrequencyRange(100.0, 300.0)

    override fun supports(primitive: Primitive): Boolean = primitive !in unsupportedPrimitives

    override fun durationMillisOf(primitive: Primitive): Long =
        primitiveDurationsMillis[primitive] ?: primitive.estimatedDurationMillis

    override fun durationMillisOf(effect: PredefinedEffect): Long = effect.estimatedDurationMillis

    override fun createPrimitive(primitive: Primitive, scale: Float): VibrationEffect? {
        createdPrimitives += primitive to scale
        return null
    }

    override fun createPredefined(effect: PredefinedEffect): VibrationEffect? {
        createdPredefinedEffects += effect
        return null
    }

    override fun parseWithAndroid(xml: ByteArray): VibrationEffect? {
        filesParsedWithAndroid += xml.toString(Charsets.UTF_8)
        if (androidRejects) {
            throw IOException("Rejected by Android")
        }
        return null
    }
}
