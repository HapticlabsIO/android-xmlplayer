package io.hapticlabs.xmlplayer

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import io.hapticlabs.hapticlabsplayer.core.HapticDevice
import io.hapticlabs.hapticlabsplayer.core.HapticPrimitive
import io.hapticlabs.hapticlabsplayer.core.getVibrator
import java.io.IOException

/**
 * What playing vibration XML depends on the device for.
 */
internal interface DeviceVibrator {
    /** The frequency that waveform effects, which set none, vibrate at, in hertz */
    val resonantFrequencyHz: Double

    /** The frequencies that a sharpness of 0 and of 1 map to, in hertz */
    val sharpnessFrequenciesHz: ClosedFloatingPointRange<Double>

    /**
     * @return How long the device plays [primitive], in milliseconds
     */
    fun durationMillisOf(primitive: Primitive): Long

    /**
     * @return How long the device plays [effect], in milliseconds
     */
    fun durationMillisOf(effect: PredefinedEffect): Long

    /**
     * @param scale How strong it is, from 0 to 1
     * @return The effect that plays [primitive], or null if the device can't play it
     */
    fun createPrimitive(primitive: Primitive, scale: Float): VibrationEffect?

    /**
     * @return The effect that plays [effect], or null if the device can't play it
     */
    fun createPredefined(effect: PredefinedEffect): VibrationEffect?

    /**
     * Blocks, so call it off the main thread.
     *
     * @return The effect that Android's own parser reads from [xml], or null if Android has none
     * @throws IOException if Android rejects [xml]
     */
    @Throws(IOException::class)
    fun parseWithAndroid(xml: ByteArray): VibrationEffect?
}

/**
 * The vibrator of the device the app runs on.
 */
internal class SystemVibrator(context: Context) : DeviceVibrator {
    private val device = HapticDevice(context)
    private val vibrator = getVibrator(context)

    override val resonantFrequencyHz: Double =
        device.capabilities.resonantFrequency.takeIf { it.isFinite() && it > 0 }?.toDouble() ?: DEFAULT_RESONANT_FREQUENCY_HZ

    override val sharpnessFrequenciesHz: ClosedFloatingPointRange<Double> = frequencyRangeHz() ?: DEFAULT_SHARPNESS_FREQUENCIES_HZ

    /**
     * @return The frequencies the device tells that it plays, or null if it doesn't tell
     */
    private fun frequencyRangeHz(): ClosedFloatingPointRange<Double>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            return null
        }
        val profile = device.capabilities.frequencyResponse ?: return null
        val range = profile.minFrequencyHz.toDouble()..profile.maxFrequencyHz.toDouble()
        return range.takeIf { it.start > 0 && it.start < it.endInclusive }
    }

    override fun durationMillisOf(primitive: Primitive): Long {
        // 0 for primitives the device doesn't support, which then play as a fallback that lasts as
        // long as Android estimates
        val deviceDurationMillis = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            vibrator.getPrimitiveDurations(compositionPrimitiveOf(primitive)).first().toLong()
        } else {
            0
        }
        return deviceDurationMillis.takeIf { it > 0 } ?: primitive.estimatedDurationMillis
    }

    // Devices don't tell
    override fun durationMillisOf(effect: PredefinedEffect): Long = effect.estimatedDurationMillis

    override fun createPrimitive(primitive: Primitive, scale: Float): VibrationEffect? =
        device.loadPrimitives(listOf(HapticPrimitive(hapticlabsplayerNameOf(primitive), scale, 0))).firstOrNull()?.effect

    override fun createPredefined(effect: PredefinedEffect): VibrationEffect? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            VibrationEffect.createPredefined(
                when (effect) {
                    PredefinedEffect.TICK -> VibrationEffect.EFFECT_TICK
                    PredefinedEffect.CLICK -> VibrationEffect.EFFECT_CLICK
                    PredefinedEffect.HEAVY_CLICK -> VibrationEffect.EFFECT_HEAVY_CLICK
                    PredefinedEffect.DOUBLE_CLICK -> VibrationEffect.EFFECT_DOUBLE_CLICK
                }
            )
        } else {
            null
        }

    override fun parseWithAndroid(xml: ByteArray): VibrationEffect? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2
        ) {
            VibrationEffect.parseFromXml(xml.inputStream())
        } else {
            null
        }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
    private fun compositionPrimitiveOf(primitive: Primitive): Int = when (primitive) {
        Primitive.LOW_TICK -> VibrationEffect.Composition.PRIMITIVE_LOW_TICK
        Primitive.TICK -> VibrationEffect.Composition.PRIMITIVE_TICK
        Primitive.CLICK -> VibrationEffect.Composition.PRIMITIVE_CLICK
        Primitive.SLOW_RISE -> VibrationEffect.Composition.PRIMITIVE_SLOW_RISE
        Primitive.QUICK_RISE -> VibrationEffect.Composition.PRIMITIVE_QUICK_RISE
        Primitive.QUICK_FALL -> VibrationEffect.Composition.PRIMITIVE_QUICK_FALL
        Primitive.SPIN -> VibrationEffect.Composition.PRIMITIVE_SPIN
        Primitive.THUD -> VibrationEffect.Composition.PRIMITIVE_THUD
    }

    /**
     * @return The name hapticlabsplayer-core plays [primitive] by, falling back to amplitude steps
     * where the device doesn't support it
     */
    private fun hapticlabsplayerNameOf(primitive: Primitive): String = when (primitive) {
        Primitive.LOW_TICK -> "lowTick"
        Primitive.TICK -> "tick"
        Primitive.CLICK -> "click"
        Primitive.SLOW_RISE -> "slowRise"
        Primitive.QUICK_RISE -> "quickRise"
        Primitive.QUICK_FALL -> "quickFall"
        Primitive.SPIN -> "spin"
        Primitive.THUD -> "thud"
    }

    private companion object {
        /** Typical of the actuators of phones, for devices that don't tell theirs */
        const val DEFAULT_RESONANT_FREQUENCY_HZ = 150.0

        /** Like hab-to-android-xml maps frequencies onto sharpness, for devices that don't tell theirs */
        val DEFAULT_SHARPNESS_FREQUENCIES_HZ = 80.0..230.0
    }
}
