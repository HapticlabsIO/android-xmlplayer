package io.hapticlabs.xmlplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VibrationXmlParserTest {
    private fun parse(xml: String): VibrationXml = VibrationXmlParser.parse(xml.toByteArray())

    /** What [events] in a `vibration-effect` tag parse to */
    private fun parseEffect(events: String): VibrationXml = parse("<vibration-effect>$events</vibration-effect>")

    /** What `hapticEffect` tags in a `hapticPattern` tag parse to */
    private fun parsePattern(effects: String): VibrationXml = parse("""<hapticPattern version="2.0">$effects</hapticPattern>""")

    private fun playingOnce(vararg events: Event) = VibrationXml(Part(events.toList()), null, emptyList())

    private fun assertRejects(xml: String, expectedInMessage: String) {
        val exception = assertThrows(xml, VibrationXmlException::class.java) { parse(xml) }
        assertTrue("\"${exception.message}\" of $xml", exception.message.orEmpty().contains(expectedInMessage))
    }

    private fun assertRejectsEffect(events: String, expectedInMessage: String) =
        assertRejects("<vibration-effect>$events</vibration-effect>", expectedInMessage)

    private fun assertRejectsPattern(effects: String, expectedInMessage: String) =
        assertRejects("""<hapticPattern version="2.0">$effects</hapticPattern>""", expectedInMessage)

    @Test
    fun readsAPredefinedEffect() {
        assertEquals(
            playingOnce(PredefinedEvent(PredefinedEffect.CLICK, Start.AfterEnd())),
            parseEffect("""<predefined-effect name="click" />""")
        )
    }

    @Test
    fun readsNamesInAnyCaseAndStartTimes() {
        assertEquals(
            playingOnce(PredefinedEvent(PredefinedEffect.HEAVY_CLICK, Start.At(30))),
            parseEffect("""<predefined-effect name="Heavy_Click" startTimeMs="30" />""")
        )
    }

    @Test
    fun readsPrimitivesWithTheirDelays() {
        // What hab-to-android-xml writes for pulses
        val xml = parse(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <vibration-effect>
              <primitive-effect name="low_tick" scale="0.5" delayMs="20" />
              <primitive-effect name="click" scale="1" delayMs="40" delayType="relative_start_offset" />
              <primitive-effect name="thud" delayType="pause" />
            </vibration-effect>
            """.trimIndent()
        )

        assertEquals(
            playingOnce(
                PrimitiveEvent(Primitive.LOW_TICK, 0.5f, Start.AfterEnd(20)),
                PrimitiveEvent(Primitive.CLICK, 1f, Start.AfterStart(40)),
                PrimitiveEvent(Primitive.THUD, 1f, Start.AfterEnd(0))
            ),
            xml
        )
    }

    @Test
    fun readsAWaveformEffectAndWhatItRepeats() {
        val xml = parseEffect(
            """
            <waveform-effect>
              <waveform-entry amplitude="default" durationMs="10" />
              <waveform-entry amplitude="0" durationMs="20" startTimeMs="15" />
              <repeating>
                <waveform-entry amplitude="51" durationMs="30" />
              </repeating>
            </waveform-effect>
            """
        )

        assertEquals(
            VibrationXml(
                Part(listOf(StepEvent(1f, 10, Start.AfterEnd()), StepEvent(0f, 20, Start.At(15)))),
                Part(listOf(StepEvent(0.2f, 30, Start.AfterEnd()))),
                emptyList()
            ),
            xml
        )
    }

    @Test
    fun readsAWaveformEnvelopeEffect() {
        val xml = parseEffect(
            """
            <waveform-envelope-effect initialFrequencyHz="20.0" startTimeMs="5">
              <control-point amplitude="0.2" frequencyHz="80.0" durationMs="50" />
              <control-point amplitude="0.5" frequencyHz="150.0" durationMs="60" />
            </waveform-envelope-effect>
            """
        )

        assertEquals(
            playingOnce(
                EnvelopeEvent(
                    PitchUnit.HERTZ,
                    20f,
                    listOf(EnvelopePoint(0.2f, 80f, 50), EnvelopePoint(0.5f, 150f, 60)),
                    Start.At(5)
                )
            ),
            xml
        )
    }

    @Test
    fun readsABasicEnvelopeEffect() {
        val xml = parseEffect(
            """
            <basic-envelope-effect>
              <control-point intensity="0.2" sharpness="0.5" durationMs="50" />
              <control-point intensity="0.0" sharpness="1.0" durationMs="50" />
            </basic-envelope-effect>
            """
        )

        assertEquals(
            playingOnce(
                EnvelopeEvent(
                    PitchUnit.SHARPNESS,
                    null,
                    listOf(EnvelopePoint(0.2f, 0.5f, 50), EnvelopePoint(0f, 1f, 50)),
                    Start.AfterEnd()
                )
            ),
            xml
        )
    }

    @Test
    fun readsARepeatingEffectWithItsPreamble() {
        val xml = parseEffect(
            """
            <repeating-effect>
              <preamble>
                <primitive-effect name="click" />
              </preamble>
              <repeating>
                <waveform-entry amplitude="255" durationMs="25" />
                <waveform-entry amplitude="0" durationMs="30" />
              </repeating>
            </repeating-effect>
            """
        )

        assertEquals(
            VibrationXml(
                Part(listOf(PrimitiveEvent(Primitive.CLICK, 1f, Start.AfterEnd(0)))),
                Part(listOf(StepEvent(1f, 25, Start.AfterEnd()), StepEvent(0f, 30, Start.AfterEnd()))),
                emptyList()
            ),
            xml
        )
    }

    @Test
    fun readsARepeatingEffectWithoutAPreamble() {
        val xml = parseEffect("""<repeating-effect><repeating><predefined-effect name="tick" /></repeating></repeating-effect>""")

        assertEquals(
            VibrationXml(Part(emptyList()), Part(listOf(PredefinedEvent(PredefinedEffect.TICK, Start.AfterEnd()))), emptyList()),
            xml
        )
    }

    @Test
    fun readsTheEventsOfAHapticPattern() {
        val xml = parsePattern(
            """
            <hapticEffect durationMillis="5000">
              <event startTimeMillis="0">
                <preset presetEnum="LOW_TICK" scale="0.5" />
              </event>
              <event startTimeMillis="20">
                <basicEnvelope initialSharpness="0.3">
                  <controlPoint intensity="1" sharpness="0.6" durationMillis="40" />
                  <controlPoint intensity="0" sharpness="0.6" durationMillis="10" />
                </basicEnvelope>
              </event>
              <event startTimeMillis="100">
                <advancedEnvelope initialFrequency="120">
                  <controlPoint amplitude="0.7" frequencyHz="180" durationMillis="30" />
                </advancedEnvelope>
              </event>
            </hapticEffect>
            """
        )

        // Like Android, without the duration of an effect that plays once
        assertEquals(
            playingOnce(
                PrimitiveEvent(Primitive.LOW_TICK, 0.5f, Start.At(0)),
                EnvelopeEvent(PitchUnit.SHARPNESS, 0.3f, listOf(EnvelopePoint(1f, 0.6f, 40), EnvelopePoint(0f, 0.6f, 10)), Start.At(20)),
                EnvelopeEvent(PitchUnit.HERTZ, 120f, listOf(EnvelopePoint(0.7f, 180f, 30)), Start.At(100))
            ),
            xml
        )
    }

    @Test
    fun readsAHapticEffectThatRepeats() {
        val xml = parsePattern(
            """<hapticEffect repetitions="-1" durationMillis="200"><event startTimeMillis="10"><preset presetEnum="click" /></event></hapticEffect>"""
        )

        assertEquals(
            VibrationXml(Part(emptyList()), Part(listOf(PrimitiveEvent(Primitive.CLICK, 1f, Start.At(10))), 200), emptyList()),
            xml
        )
    }

    @Test
    fun readsAPreambleAndAHapticEffectThatRepeats() {
        val xml = parsePattern(
            """
            <hapticEffect repetitions="1" durationMillis="50"><event startTimeMillis="0"><preset presetEnum="TICK" /></event></hapticEffect>
            <hapticEffect repetitions="-1"><event startTimeMillis="0"><preset presetEnum="CLICK" /></event></hapticEffect>
            """
        )

        assertEquals(
            VibrationXml(
                Part(listOf(PrimitiveEvent(Primitive.TICK, 1f, Start.At(0))), 50),
                Part(listOf(PrimitiveEvent(Primitive.CLICK, 1f, Start.At(0)))),
                emptyList()
            ),
            xml
        )
    }

    @Test
    fun readsTheLinksOfMediaCommentsInOrder() {
        val xml = parse(
            """
            <!-- hl_media: https://example.com/a.mp4?hl_volume=0.5 -->
            <vibration-effect>
              <!-- Any other comment -->
              <!--hl_media:media/b.mp3-->
              <predefined-effect name="click" />
            </vibration-effect>
            <!-- hl_media: -->
            """.trimIndent()
        )

        assertEquals(listOf("https://example.com/a.mp4?hl_volume=0.5", "media/b.mp3"), xml.mediaLinks)
    }

    @Test
    fun skipsNamespaceDeclarationsAndProcessingInstructions() {
        val xml = parse(
            """<vibration-effect xmlns:tools="http://schemas.android.com/tools"><?note it?><predefined-effect name="click" /></vibration-effect>"""
        )

        assertEquals(playingOnce(PredefinedEvent(PredefinedEffect.CLICK, Start.AfterEnd())), xml)
    }

    @Test
    fun rejectsWhatIsNotAVibration() {
        assertRejects("<vibration-effect>", "Malformed XML")
        assertRejects("not XML", "Malformed XML")
        assertRejects("<vibration />", "Unexpected tag vibration")
        assertRejects(
            "<vibration-select><vibration-effect><predefined-effect name=\"click\" /></vibration-effect></vibration-select>",
            "vibration-select"
        )
        assertRejects(
            "<!DOCTYPE vibration-effect><vibration-effect><predefined-effect name=\"click\" /></vibration-effect>",
            "DOCTYPE"
        )
        assertRejects("<vibration-effect />", "empty")
        assertRejects("""<vibration-effect version="1"><predefined-effect name="click" /></vibration-effect>""", "Unexpected attribute version")
        assertRejectsEffect("""text<predefined-effect name="click" />""", "Unexpected content")
        assertRejectsEffect("""<unknown-effect />""", "Unexpected tag unknown-effect")
        assertRejectsEffect("""<vendor-effect>AAAA</vendor-effect>""", "vendor-effect isn't supported")
        assertRejectsEffect("""<waveform-entry amplitude="255" durationMs="10" />""", "Unexpected tag waveform-entry")
    }

    @Test
    fun rejectsInvalidPredefinedEffects() {
        assertRejectsEffect("""<predefined-effect />""", "Missing predefined effect name")
        assertRejectsEffect("""<predefined-effect name="pop" />""", "Unexpected predefined effect name pop")
        assertRejectsEffect("""<predefined-effect name="click" fallback="true" />""", "Unexpected attribute fallback")
        assertRejectsEffect("""<predefined-effect name="click" /><predefined-effect name="tick" />""", "Unexpected nested tag")
        assertRejectsEffect("""<predefined-effect name="click"><predefined-effect name="tick" /></predefined-effect>""", "Unexpected nested tag")
        assertRejectsEffect("""<predefined-effect name="click" startTimeMs="-1" />""", "startTimeMs = -1")
    }

    @Test
    fun rejectsInvalidPrimitives() {
        assertRejectsEffect("""<primitive-effect />""", "Missing primitive effect name")
        assertRejectsEffect("""<primitive-effect name="bump" />""", "Unexpected primitive effect name bump")
        assertRejectsEffect("""<primitive-effect name="click" scale="1.5" />""", "scale = 1.5")
        assertRejectsEffect("""<primitive-effect name="click" scale="NaN" />""", "scale = NaN")
        assertRejectsEffect("""<primitive-effect name="click" delayMs="-5" />""", "delayMs = -5")
        assertRejectsEffect("""<primitive-effect name="click" delayMs="1.5" />""", "delayMs = 1.5")
        assertRejectsEffect("""<primitive-effect name="click" delayType="overlap" />""", "Unexpected primitive delay type overlap")
        assertRejectsEffect("""<primitive-effect name="click" /><predefined-effect name="tick" />""", "expected primitive-effect")
    }

    @Test
    fun rejectsInvalidWaveformEffects() {
        assertRejectsEffect("""<waveform-effect />""", "total duration zero")
        assertRejectsEffect("""<waveform-effect><waveform-entry amplitude="255" durationMs="0" /></waveform-effect>""", "total duration zero")
        assertRejectsEffect("""<waveform-effect><waveform-entry amplitude="256" durationMs="10" /></waveform-effect>""", "amplitude = 256")
        assertRejectsEffect("""<waveform-effect><waveform-entry amplitude="255" /></waveform-effect>""", "Missing attribute durationMs")
        assertRejectsEffect("""<waveform-effect><waveform-entry durationMs="10" /></waveform-effect>""", "Missing attribute amplitude")
        assertRejectsEffect("""<waveform-effect><primitive-effect name="click" /></waveform-effect>""", "expected waveform-entry")
        assertRejectsEffect(
            """<waveform-effect><waveform-entry amplitude="255" durationMs="10" /><repeating /></waveform-effect>""",
            "Unexpected empty repeating tag"
        )
        assertRejectsEffect(
            """<waveform-effect><repeating><waveform-entry amplitude="255" durationMs="10" /></repeating><waveform-entry amplitude="255" durationMs="10" /></waveform-effect>""",
            "Unexpected nested tag waveform-entry"
        )
    }

    @Test
    fun rejectsInvalidEnvelopes() {
        assertRejectsEffect("""<waveform-envelope-effect />""", "at least one control point")
        assertRejectsEffect(
            """<waveform-envelope-effect><control-point amplitude="0.5" frequencyHz="0" durationMs="10" /></waveform-envelope-effect>""",
            "frequencyHz = 0"
        )
        assertRejectsEffect(
            """<waveform-envelope-effect><control-point amplitude="1.5" frequencyHz="100" durationMs="10" /></waveform-envelope-effect>""",
            "amplitude = 1.5"
        )
        assertRejectsEffect(
            """<waveform-envelope-effect><control-point amplitude="0.5" frequencyHz="100" durationMs="0" /></waveform-envelope-effect>""",
            "durationMs = 0"
        )
        assertRejectsEffect(
            """<waveform-envelope-effect><control-point amplitude="0.5" durationMs="10" /></waveform-envelope-effect>""",
            "Missing attribute frequencyHz"
        )
        assertRejectsEffect(
            """<waveform-envelope-effect><control-point intensity="0.5" sharpness="0.5" durationMs="10" /></waveform-envelope-effect>""",
            "Unexpected attribute"
        )
        assertRejectsEffect(
            """<basic-envelope-effect><control-point intensity="0.5" sharpness="0.5" durationMs="10" /></basic-envelope-effect>""",
            "must end at a zero intensity"
        )
        assertRejectsEffect(
            """<basic-envelope-effect initialSharpness="2"><control-point intensity="0" sharpness="0.5" durationMs="10" /></basic-envelope-effect>""",
            "initialSharpness = 2"
        )
    }

    @Test
    fun rejectsInvalidRepeatingEffects() {
        assertRejectsEffect("""<repeating-effect />""", "Missing repeating tag")
        assertRejectsEffect("""<repeating-effect><preamble><predefined-effect name="click" /></preamble></repeating-effect>""", "Missing repeating tag")
        assertRejectsEffect("""<repeating-effect><repeating /></repeating-effect>""", "empty repeating")
        assertRejectsEffect(
            """<repeating-effect><repeating><predefined-effect name="click" /></repeating><preamble><predefined-effect name="click" /></preamble></repeating-effect>""",
            "Unexpected nested tag preamble"
        )
        assertRejectsEffect(
            """<repeating-effect><repeating><waveform-entry amplitude="255" durationMs="0" /></repeating></repeating-effect>""",
            "total duration zero"
        )
        // What plays once and what repeats each hold one kind of effect
        assertRejectsEffect(
            """<repeating-effect><repeating><waveform-entry amplitude="255" durationMs="10" /><primitive-effect name="tick" /></repeating></repeating-effect>""",
            "expected waveform-entry"
        )
    }

    @Test
    fun rejectsInvalidHapticPatterns() {
        val clickEvent = """<event startTimeMillis="0"><preset presetEnum="CLICK" /></event>"""
        assertRejects("<hapticPattern><hapticEffect>$clickEvent</hapticEffect></hapticPattern>", "Missing version")
        assertRejects("""<hapticPattern version="1.0"><hapticEffect>$clickEvent</hapticEffect></hapticPattern>""", "Unsupported version: 1.0")
        assertRejectsPattern("", "Missing hapticEffect tag")
        assertRejectsPattern("<effect />", "Unexpected tag effect")
        assertRejectsPattern("<hapticEffect />", "at least one event")
        assertRejectsPattern("""<hapticEffect repetitions="2">$clickEvent</hapticEffect>""", "Unsupported repetitions: 2")
        assertRejectsPattern(
            """<hapticEffect repetitions="-1">$clickEvent</hapticEffect><hapticEffect repetitions="-1">$clickEvent</hapticEffect>""",
            "Unsupported repetitions: -1 in preamble"
        )
        assertRejectsPattern(
            "<hapticEffect>$clickEvent</hapticEffect><hapticEffect>$clickEvent</hapticEffect>",
            "Unsupported repetitions: 1 in repeating"
        )
        assertRejectsPattern(
            "<hapticEffect>$clickEvent</hapticEffect>".repeat(3),
            "Multiple hapticEffect tags"
        )
        assertRejectsPattern("""<hapticEffect><event><preset presetEnum="CLICK" /></event></hapticEffect>""", "Missing attribute startTimeMillis")
        assertRejectsPattern("""<hapticEffect><event startTimeMillis="0" /></hapticEffect>""", "Empty event tag")
        assertRejectsPattern(
            """<hapticEffect><event startTimeMillis="0"><preset presetEnum="CLICK" /><preset presetEnum="TICK" /></event></hapticEffect>""",
            "Multiple elements in event"
        )
        assertRejectsPattern("""<hapticEffect><event startTimeMillis="0"><preset /></event></hapticEffect>""", "Missing presetEnum")
        // A primitive, but not a preset
        assertRejectsPattern("""<hapticEffect><event startTimeMillis="0"><preset presetEnum="THUD" /></event></hapticEffect>""", "Unknown presetEnum: THUD")
        assertRejectsPattern("""<hapticEffect><event startTimeMillis="0"><waveform /></event></hapticEffect>""", "Unexpected tag waveform in event")
    }

    @Test
    fun rejectsEventsThatOverlapOnAndroidsTimeline() {
        val envelope = """<advancedEnvelope><controlPoint amplitude="0.5" frequencyHz="100" durationMillis="50" /></advancedEnvelope>"""
        assertRejectsPattern(
            """<hapticEffect><event startTimeMillis="0">$envelope</event><event startTimeMillis="49">$envelope</event></hapticEffect>""",
            "must not overlap"
        )
        assertRejectsPattern(
            """<hapticEffect><event startTimeMillis="60">$envelope</event><event startTimeMillis="0">$envelope</event></hapticEffect>""",
            "must not overlap"
        )
        // A preamble set to end before its events do
        assertRejectsPattern(
            """<hapticEffect durationMillis="40"><event startTimeMillis="0">$envelope</event></hapticEffect><hapticEffect repetitions="-1"><event startTimeMillis="0">$envelope</event></hapticEffect>""",
            "must not be less"
        )
    }

    @Test
    fun letsEventsFollowPresetsAfterAMillisecondLikeAndroid() {
        val xml = parsePattern(
            """<hapticEffect><event startTimeMillis="0"><preset presetEnum="CLICK" /></event><event startTimeMillis="1"><preset presetEnum="TICK" /></event></hapticEffect>"""
        )

        assertEquals(
            playingOnce(PrimitiveEvent(Primitive.CLICK, 1f, Start.At(0)), PrimitiveEvent(Primitive.TICK, 1f, Start.At(1))),
            xml
        )
    }

    @Test
    fun rejectsCyclesShorterThanAndroidEstimatesTheirEvents() {
        // A click is estimated to last 12 ms
        assertRejectsPattern(
            """<hapticEffect repetitions="-1" durationMillis="15"><event startTimeMillis="5"><preset presetEnum="CLICK" /></event></hapticEffect>""",
            "must be greater than or equal to the effect duration (17)"
        )
    }
}
