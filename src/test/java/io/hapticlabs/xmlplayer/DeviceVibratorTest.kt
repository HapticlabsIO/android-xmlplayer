package io.hapticlabs.xmlplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether the device plays all of a file as Android parses it, on [FakeVibrator]'s 100 to 300 Hz.
 */
class DeviceVibratorTest {
    private fun xmlOf(text: String): VibrationXml = VibrationXmlParser.parse(text.trimIndent().toByteArray())

    private fun envelopeFrom(initialFrequencyHz: Int, toFrequencyHz: Int) = xmlOf(
        """
        <vibration-effect>
          <waveform-envelope-effect initialFrequencyHz="$initialFrequencyHz">
            <control-point amplitude="1" frequencyHz="$toFrequencyHz" durationMs="100" />
            <control-point amplitude="0" frequencyHz="$toFrequencyHz" durationMs="50" />
          </waveform-envelope-effect>
        </vibration-effect>
        """
    )

    private val sharpnessEnvelope = xmlOf(
        """
        <vibration-effect>
          <basic-envelope-effect initialSharpness="0">
            <control-point intensity="1" sharpness="1" durationMs="100" />
            <control-point intensity="0" sharpness="0.5" durationMs="50" />
          </basic-envelope-effect>
        </vibration-effect>
        """
    )

    private val primitives = xmlOf(
        """<vibration-effect><primitive-effect name="click" /><primitive-effect name="thud" /></vibration-effect>"""
    )

    @Test
    fun playsEnvelopesWithinTheFrequencyRange() {
        assertTrue(FakeVibrator().playsAllOf(envelopeFrom(100, 300)))
    }

    // As envelope.xml of the example app, up to 250 Hz, on a device that plays up to 166.5 Hz
    @Test
    fun doesNotPlayEnvelopesAboveTheFrequencyRange() {
        assertFalse(FakeVibrator().playsAllOf(envelopeFrom(150, 310)))
    }

    @Test
    fun doesNotPlayEnvelopesStartingBelowTheFrequencyRange() {
        assertFalse(FakeVibrator().playsAllOf(envelopeFrom(90, 200)))
    }

    @Test
    fun playsSharpnessWhateverTheFrequencyRange() {
        assertTrue(FakeVibrator().playsAllOf(sharpnessEnvelope))
    }

    @Test
    fun doesNotPlayEnvelopesWithoutEnvelopeEffects() {
        val vibrator = FakeVibrator(supportsEnvelopeEffects = false)

        assertFalse(vibrator.playsAllOf(sharpnessEnvelope))
        assertFalse(vibrator.playsAllOf(envelopeFrom(100, 300)))
    }

    @Test
    fun playsWhatHasNoEnvelopeWithoutEnvelopeEffects() {
        assertTrue(FakeVibrator(supportsEnvelopeEffects = false).playsAllOf(primitives))
    }

    @Test
    fun doesNotPlayPrimitivesTheDeviceDoesNotSupport() {
        assertTrue(FakeVibrator().playsAllOf(primitives))
        assertFalse(FakeVibrator(unsupportedPrimitives = setOf(Primitive.THUD)).playsAllOf(primitives))
    }

    // As haptic-pattern.xml of the example app, whose presets Android drops along with the envelope
    @Test
    fun doesNotPlayAPatternWithAFrequencyOutsideOfTheRange() {
        val pattern = xmlOf(
            """
            <hapticPattern version="2.0">
              <hapticEffect>
                <event startTimeMillis="0">
                  <preset presetEnum="CLICK" />
                </event>
                <event startTimeMillis="100">
                  <advancedEnvelope initialFrequency="120">
                    <controlPoint amplitude="0.8" frequencyHz="320" durationMillis="50" />
                    <controlPoint amplitude="0" frequencyHz="320" durationMillis="50" />
                  </advancedEnvelope>
                </event>
              </hapticEffect>
            </hapticPattern>
            """
        )

        assertFalse(FakeVibrator().playsAllOf(pattern))
    }

    @Test
    fun checksWhatRepeatsToo() {
        val repeating = xmlOf(
            """
            <vibration-effect>
              <repeating-effect>
                <preamble>
                  <primitive-effect name="click" />
                </preamble>
                <repeating>
                  <waveform-envelope-effect initialFrequencyHz="150">
                    <control-point amplitude="1" frequencyHz="400" durationMs="100" />
                    <control-point amplitude="0" frequencyHz="150" durationMs="50" />
                  </waveform-envelope-effect>
                </repeating>
              </repeating-effect>
            </vibration-effect>
            """
        )

        assertFalse(FakeVibrator().playsAllOf(repeating))
    }
}
