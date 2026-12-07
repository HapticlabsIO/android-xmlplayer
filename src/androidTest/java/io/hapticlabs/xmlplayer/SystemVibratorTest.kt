package io.hapticlabs.xmlplayer

import android.os.Build
import android.os.VibrationEffect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.hapticlabs.engine.HapticSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/**
 * @return Whether this Android version has `VibrationEffect.parseFromXml`, as it tells by itself
 * rather than by its version
 */
fun hasAndroidsParser(): Boolean = VibrationEffect::class.java.methods.any { it.name == "parseFromXml" }

@RunWith(AndroidJUnit4::class)
class SystemVibratorTest {
    private val vibrator = SystemVibrator(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test
    fun tellsTheResonantFrequency() {
        assertTrue("${vibrator.resonantFrequencyHz} Hz", vibrator.resonantFrequencyHz > 0)
    }

    @Test
    fun tellsHowLongEffectsLast() {
        Primitive.entries.forEach { assertTrue("$it", vibrator.durationMillisOf(it) > 0) }
        PredefinedEffect.entries.forEach { assertTrue("$it", vibrator.durationMillisOf(it) > 0) }
    }

    @Test
    fun createsTheEffectsOfTheDevice() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)

        Primitive.entries.forEach { assertNotNull("$it", vibrator.createPrimitive(it, 0.5f)) }
        PredefinedEffect.entries.forEach { assertNotNull("$it", vibrator.createPredefined(it)) }
    }

    @Test
    fun parsesWithAndroidWhereItHasAParser() {
        val click = """<vibration-effect><predefined-effect name="click" /></vibration-effect>""".toByteArray()

        assertEquals(hasAndroidsParser(), vibrator.parseWithAndroid(click) != null)
        if (hasAndroidsParser()) {
            assertThrows(IOException::class.java) {
                vibrator.parseWithAndroid("<vibration-effect><unknown-effect /></vibration-effect>".toByteArray())
            }
        }
    }

    // Android plays nothing of an effect with a frequency in hertz outside of the device's range
    @Test
    fun leavesOutWhatAndroidParsesWhereTheDeviceDoesNotPlayAllOfIt() {
        assumeTrue("This Android version has no VibrationEffect.parseFromXml", hasAndroidsParser())
        assumeTrue("The device has no envelope effects", vibrator.supportsEnvelopeEffects)
        val format = XmlFormat(vibrator)
        val range = vibrator.frequencyRange

        fun androidEffectOfEnvelopeTo(frequencyHz: Double) = format.decode(
            textSource(
                """
                <vibration-effect>
                  <waveform-envelope-effect initialFrequencyHz="${range.minHz}">
                    <control-point amplitude="1" frequencyHz="$frequencyHz" durationMs="100" />
                    <control-point amplitude="0" frequencyHz="$frequencyHz" durationMs="50" />
                  </waveform-envelope-effect>
                </vibration-effect>
                """.trimIndent()
            )
        ).nativeEffect

        assertNotNull(androidEffectOfEnvelopeTo(range.maxHz))
        assertNull(androidEffectOfEnvelopeTo(range.maxHz + 10))
    }

    private fun textSource(text: String) = object : HapticSource {
        override val bytes = text.toByteArray()

        override fun readSibling(relativePath: String) = throw IOException("No siblings")
    }
}
