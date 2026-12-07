package io.hapticlabs.xmlplayer

import io.hapticlabs.engine.DeviceEffect
import io.hapticlabs.engine.HapticPulse
import io.hapticlabs.engine.Layer
import io.hapticlabs.engine.Segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class XmlTranscoderTest {
    private val vibrator = FakeVibrator()

    private fun contentOf(xml: String, vibrator: DeviceVibrator = this.vibrator) =
        XmlTranscoder(vibrator).contentOf(VibrationXmlParser.parse(xml.toByteArray()), nativeEffect = null)

    private fun effect(events: String) = "<vibration-effect>$events</vibration-effect>"

    private val silentEnd = Segment(0, 0f, 0f, false)

    /** What tells device effects apart, short of the effects they create */
    private fun described(deviceEffects: List<DeviceEffect>) = deviceEffects.map { Triple(it.startMillis, it.durationMillis, it.amplitude) }

    @Test
    fun turnsWaveformEntriesIntoStepsAtTheResonantFrequency() {
        val content = contentOf(
            effect(
                """
                <waveform-effect>
                  <waveform-entry amplitude="default" durationMs="100" />
                  <waveform-entry amplitude="0" durationMs="50" />
                  <waveform-entry amplitude="51" durationMs="30" />
                  <waveform-entry amplitude="255" durationMs="0" />
                </waveform-effect>
                """
            )
        )

        assertEquals(
            listOf(
                Layer(
                    listOf(
                        Segment(100, 1f, 1f, false),
                        Segment(50, 0f, 0f, false),
                        Segment(30, 51 / 255f, 51 / 255f, false),
                        silentEnd
                    ),
                    // 170 Hz, in the device's 100 to 300 Hz
                    listOf(Segment(100, 0.35f, 0.35f, false), Segment(50, 0.35f, 0.35f, false), Segment(30, 0.35f, 0.35f, false))
                )
            ),
            content.layers
        )
        assertEquals(emptyList<DeviceEffect>(), content.deviceEffects)
        assertNull(content.loop)
    }

    @Test
    fun turnsEnvelopesIntoFadesFromSilence() {
        val content = contentOf(
            effect(
                """
                <waveform-envelope-effect initialFrequencyHz="150">
                  <control-point amplitude="0.2" frequencyHz="200" durationMs="50" />
                  <control-point amplitude="0.2" frequencyHz="250" durationMs="20" />
                  <control-point amplitude="1" frequencyHz="250" durationMs="10" />
                </waveform-envelope-effect>
                """
            )
        )

        // It ends where its last point is reached, though that's not silent
        assertEquals(
            listOf(
                Layer(
                    listOf(
                        Segment(50, 0f, 0.2f, true),
                        Segment(20, 0.2f, 0.2f, false),
                        Segment(10, 0.2f, 1f, true),
                        silentEnd
                    ),
                    listOf(Segment(50, 0.25f, 0.5f, true), Segment(20, 0.5f, 0.75f, true), Segment(10, 0.75f, 0.75f, false))
                )
            ),
            content.layers
        )
    }

    @Test
    fun startsEnvelopesAtTheirFirstFrequencyUnlessTheySetAnother() {
        val content = contentOf(
            effect("""<waveform-envelope-effect><control-point amplitude="1" frequencyHz="120" durationMs="10" /></waveform-envelope-effect>""")
        )

        assertEquals(listOf(Segment(10, 0.1f, 0.1f, false)), content.layers.single().frequency)
    }

    @Test
    fun forwardsSharpnessAsTheFrequency() {
        val content = contentOf(
            effect(
                """
                <basic-envelope-effect initialSharpness="0">
                  <control-point intensity="1" sharpness="0.5" durationMs="10" />
                  <control-point intensity="0" sharpness="1" durationMs="10" />
                </basic-envelope-effect>
                """
            )
        )

        assertEquals(
            listOf(Segment(10, 0f, 0.5f, true), Segment(10, 0.5f, 1f, true)),
            content.layers.single().frequency
        )
    }

    @Test
    fun clampsHertzToTheFrequencyRangeOfTheDevice() {
        val content = contentOf(
            effect(
                """
                <waveform-envelope-effect initialFrequencyHz="50">
                  <control-point amplitude="1" frequencyHz="120" durationMs="10" />
                  <control-point amplitude="1" frequencyHz="1000" durationMs="10" />
                </waveform-envelope-effect>
                """
            )
        )

        assertEquals(
            listOf(Segment(10, 0f, 0.1f, true), Segment(10, 0.1f, 1f, true)),
            content.layers.single().frequency
        )
    }

    @Test
    fun keepsSilentBetweenEventsHoldingTheFrequency() {
        val content = contentOf(
            """
            <hapticPattern version="2.0">
              <hapticEffect>
                <event startTimeMillis="10">
                  <advancedEnvelope><controlPoint amplitude="1" frequencyHz="150" durationMillis="10" /></advancedEnvelope>
                </event>
                <event startTimeMillis="50">
                  <advancedEnvelope><controlPoint amplitude="0.2" frequencyHz="200" durationMillis="10" /></advancedEnvelope>
                </event>
              </hapticEffect>
            </hapticPattern>
            """
        )

        assertEquals(
            listOf(
                Layer(
                    listOf(
                        Segment(10, 0f, 0f, false),
                        Segment(10, 0f, 1f, true),
                        Segment(30, 0f, 0f, false),
                        Segment(10, 0f, 0.2f, true),
                        silentEnd
                    ),
                    listOf(
                        Segment(10, 0.25f, 0.25f, false),
                        Segment(10, 0.25f, 0.25f, false),
                        Segment(30, 0.25f, 0.25f, false),
                        Segment(10, 0.5f, 0.5f, false)
                    )
                )
            ),
            content.layers
        )
    }

    @Test
    fun turnsShortPrimitivesIntoPulsesAtTheirDelays() {
        // What hab-to-android-xml writes for pulses at 20 ms, 60 ms and 107 ms
        val content = contentOf(
            effect(
                """
                <primitive-effect name="low_tick" scale="0.5" delayMs="20" />
                <primitive-effect name="click" scale="1" delayMs="40" delayType="relative_start_offset" />
                <primitive-effect name="tick" scale="0.25" delayMs="47" delayType="relative_start_offset" />
                """
            )
        )

        assertEquals(
            listOf(HapticPulse(20, 0.5f, 0f), HapticPulse(60, 1f, 0.5f), HapticPulse(107, 0.25f, 1f)),
            content.pulses
        )
        assertEquals(emptyList<Layer>(), content.layers)
        assertEquals(emptyList<DeviceEffect>(), content.deviceEffects)
    }

    @Test
    fun startsPulsesWhereTheDeviceEndsThePrimitivesBefore() {
        // On a device that plays a tick for 3 ms, shorter than its pulse, which the next cuts short
        val content = contentOf(
            effect("""<primitive-effect name="tick" /><primitive-effect name="tick" />"""),
            FakeVibrator(mapOf(Primitive.TICK to 3))
        )

        assertEquals(listOf(HapticPulse(0, 1f, 1f), HapticPulse(3, 1f, 1f)), content.pulses)
    }

    @Test
    fun turnsTheOtherPrimitivesIntoDeviceEffects() {
        val content = contentOf(
            effect("""<primitive-effect name="click" /><primitive-effect name="thud" scale="0.5" delayMs="10" /><primitive-effect name="spin" />""")
        )

        // After the click's 12 ms and a pause, then after the thud's 300 ms
        assertEquals(listOf(Triple(22L, 300L, 0.5f), Triple(322L, 150L, 1f)), described(content.deviceEffects))
        // The click is a pulse
        assertEquals(listOf(HapticPulse(0, 1f, 0.5f)), content.pulses)
    }

    @Test
    fun createsPrimitivesScaledUpToFullStrength() {
        val thud = contentOf(effect("""<primitive-effect name="thud" scale="0.5" />""")).deviceEffects.single()

        thud.createEffect(0.5f)
        thud.createEffect(4f)
        thud.createEffect(0f)

        assertEquals(listOf(Primitive.THUD to 0.25f, Primitive.THUD to 1f), vibrator.createdPrimitives)
    }

    @Test
    fun turnsPredefinedEffectsIntoDeviceEffectsOfTheirOwnStrength() {
        val doubleClick = contentOf(effect("""<predefined-effect name="double_click" startTimeMs="40" />""")).deviceEffects.single()

        doubleClick.createEffect(0.5f)
        doubleClick.createEffect(0f)

        assertEquals(listOf(Triple(40L, 24L, 1f)), described(listOf(doubleClick)))
        assertEquals(listOf(PredefinedEffect.DOUBLE_CLICK), vibrator.createdPredefinedEffects)
    }

    @Test
    fun letsPrimitivesWithoutStrengthTakeTheirTimeOnly() {
        val content = contentOf(
            effect("""<primitive-effect name="thud" scale="0" /><primitive-effect name="click" scale="0" /><primitive-effect name="spin" />""")
        )

        assertEquals(listOf(Triple(312L, 150L, 1f)), described(content.deviceEffects))
        assertEquals(emptyList<Layer>(), content.layers)
        assertEquals(emptyList<HapticPulse>(), content.pulses)
    }

    @Test
    fun repeatsCyclesAfterWhatPlaysOnce() {
        val content = contentOf(
            effect(
                """
                <repeating-effect>
                  <preamble><primitive-effect name="thud" /></preamble>
                  <repeating>
                    <waveform-entry amplitude="255" durationMs="25" />
                    <waveform-entry amplitude="0" durationMs="30" />
                  </repeating>
                </repeating-effect>
                """
            )
        )
        val loop = requireNotNull(content.loop)

        assertEquals(listOf(Triple(0L, 300L, 1f)), described(content.deviceEffects))
        assertEquals(emptyList<Layer>(), content.layers)
        assertEquals(300L, loop.startMillis)
        assertEquals(55L, loop.cycleMillis)
        assertEquals(
            listOf(Segment(25, 1f, 1f, false), Segment(30, 0f, 0f, false), silentEnd),
            loop.layers.single().amplitude
        )
        assertEquals(emptyList<DeviceEffect>(), loop.deviceEffects)
    }

    @Test
    fun repeatsTheEntriesOfAWaveformThatItSetsToRepeat() {
        val content = contentOf(
            effect(
                """
                <waveform-effect>
                  <waveform-entry amplitude="255" durationMs="10" />
                  <repeating><waveform-entry amplitude="128" durationMs="30" /></repeating>
                </waveform-effect>
                """
            )
        )
        val loop = requireNotNull(content.loop)

        assertEquals(10L, loop.startMillis)
        assertEquals(30L, loop.cycleMillis)
    }

    @Test
    fun repeatsCyclesAsLongAsTheFileSets() {
        val content = contentOf(
            """
            <hapticPattern version="2.0">
              <hapticEffect durationMillis="50"><event startTimeMillis="0"><preset presetEnum="TICK" /></event></hapticEffect>
              <hapticEffect repetitions="-1" durationMillis="200"><event startTimeMillis="10"><preset presetEnum="CLICK" /></event></hapticEffect>
            </hapticPattern>
            """
        )
        val loop = requireNotNull(content.loop)

        assertEquals(50L, loop.startMillis)
        assertEquals(200L, loop.cycleMillis)
        assertEquals(listOf(HapticPulse(10, 1f, 0.5f)), loop.pulses)
    }

    @Test
    fun repeatsCyclesAsLongAsTheDevicePlaysTheirEvents() {
        val content = contentOf(
            effect("""<repeating-effect><repeating><primitive-effect name="thud" delayMs="50" /></repeating></repeating-effect>"""),
            FakeVibrator(mapOf(Primitive.THUD to 400))
        )

        assertEquals(450L, requireNotNull(content.loop).cycleMillis)
    }

    @Test
    fun rejectsCyclesThatLastNoTime() {
        assertThrows(VibrationXmlException::class.java) {
            contentOf(
                effect(
                    """
                    <waveform-effect>
                      <waveform-entry amplitude="255" durationMs="10" />
                      <repeating><waveform-entry amplitude="255" durationMs="0" /></repeating>
                    </waveform-effect>
                    """
                )
            )
        }
    }

    @Test
    fun playsTheFirstMediaLinked() {
        val content = contentOf(
            """<!-- hl_media: a.mp4 --><vibration-effect><!-- hl_media: b.mp4 --><predefined-effect name="click" /></vibration-effect>"""
        )

        assertEquals(listOf("a.mp4"), content.media.map { it.link })
        assertEquals(emptyList<String>(), contentOf(effect("""<predefined-effect name="click" />""")).media.map { it.link })
    }
}
