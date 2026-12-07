package io.hapticlabs.xmlplayer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.hapticlabs.engine.HapticMetadata
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@RunWith(AndroidJUnit4::class)
class XmlPlayerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var player: XmlPlayer

    @Before
    fun setUp() {
        instrumentation.runOnMainSync { player = XmlPlayer.getInstance(instrumentation.targetContext) }
    }

    // What the app's player loaded outlives each test
    @After
    fun tearDown() {
        instrumentation.runOnMainSync { player.unloadAll() }
    }

    /**
     * @return The path of a file with [xml]
     */
    private fun xmlFile(xml: String): String = temporaryFolder.newFile().apply { writeText(xml.trimIndent()) }.absolutePath

    private fun play(path: String, hapticSupportLevel: Int?, completion: CountDownLatch): () -> Unit {
        lateinit var abortPlayback: () -> Unit
        instrumentation.runOnMainSync {
            abortPlayback = player.play(path, hapticSupportLevel) { completion.countDown() }
        }
        return abortPlayback
    }

    private fun metadataOf(path: String): HapticMetadata? {
        val callback = CountDownLatch(1)
        var metadata: HapticMetadata? = null
        instrumentation.runOnMainSync {
            player.getMetadata(path) {
                metadata = it
                callback.countDown()
            }
        }
        assertTrue(callback.await(5, TimeUnit.SECONDS))
        return metadata
    }

    /**
     * Writes a WAV file with a 440 Hz tone.
     */
    private fun writeTone(file: File, durationMillis: Int) {
        val sampleRate = 8000
        val sampleCount = sampleRate * durationMillis / 1000
        val dataSize = sampleCount * Short.SIZE_BYTES
        val wav = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray(Charsets.US_ASCII))
            .putInt(36 + dataSize)
            .put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
            .putInt(16)
            // PCM, mono
            .putShort(1)
            .putShort(1)
            .putInt(sampleRate)
            .putInt(sampleRate * Short.SIZE_BYTES)
            .putShort(Short.SIZE_BYTES.toShort())
            .putShort(Short.SIZE_BITS.toShort())
            .put("data".toByteArray(Charsets.US_ASCII))
            .putInt(dataSize)
        repeat(sampleCount) { wav.putShort((sin(2 * PI * 440 * it / sampleRate) * 8000).toInt().toShort()) }
        file.writeBytes(wav.array())
    }

    private val waveform = """
        <vibration-effect>
          <waveform-effect>
            <waveform-entry amplitude="255" durationMs="100" />
            <waveform-entry amplitude="0" durationMs="50" />
            <waveform-entry amplitude="128" durationMs="100" />
          </waveform-effect>
        </vibration-effect>
    """

    private val primitives = """
        <vibration-effect>
          <primitive-effect name="click" />
          <primitive-effect name="thud" scale="0.5" delayMs="50" />
          <primitive-effect name="tick" delayMs="20" delayType="relative_start_offset" />
        </vibration-effect>
    """

    private val predefined = """<vibration-effect><predefined-effect name="double_click" /></vibration-effect>"""

    private val hapticPattern = """
        <hapticPattern version="2.0">
          <hapticEffect>
            <event startTimeMillis="0">
              <preset presetEnum="LOW_TICK" scale="0.8" />
            </event>
            <event startTimeMillis="50">
              <basicEnvelope initialSharpness="0.2">
                <controlPoint intensity="1" sharpness="0.8" durationMillis="80" />
                <controlPoint intensity="0" sharpness="0.8" durationMillis="40" />
              </basicEnvelope>
            </event>
            <event startTimeMillis="200">
              <advancedEnvelope initialFrequency="100">
                <controlPoint amplitude="0.7" frequencyHz="180" durationMillis="60" />
                <controlPoint amplitude="0" frequencyHz="180" durationMillis="30" />
              </advancedEnvelope>
            </event>
          </hapticEffect>
        </hapticPattern>
    """

    private val repeating = """
        <vibration-effect>
          <repeating-effect>
            <preamble>
              <primitive-effect name="click" />
            </preamble>
            <repeating>
              <waveform-entry amplitude="255" durationMs="40" />
              <waveform-entry amplitude="0" durationMs="60" />
            </repeating>
          </repeating-effect>
        </vibration-effect>
    """

    private val deviceEffectsOnly =
        """<vibration-effect><primitive-effect name="thud" /><primitive-effect name="spin" /></vibration-effect>"""

    private val unknownEffect = "<vibration-effect><unknown-effect /></vibration-effect>"

    /**
     * @return Whether Android's own parser reads [xml]
     */
    private fun androidReads(xml: String): Boolean = try {
        SystemVibrator(instrumentation.targetContext).parseWithAndroid(xml.trimIndent().toByteArray()) != null
    } catch (e: IOException) {
        false
    }

    @Test
    fun playsWhatAndroidsParserReads() {
        assumeTrue("This Android version has no VibrationEffect.parseFromXml", hasAndroidsParser())

        for (xml in listOf(waveform, primitives, predefined, hapticPattern, repeating, deviceEffectsOnly)) {
            assertTrue(xml, androidReads(xml))
            // With a media comment as well, which Android skips
            assertTrue(xml, androidReads("<!-- hl_media: https://example.com/a.mp4?hl_volume=0.5 -->\n${xml.trimIndent()}"))
        }
        assertFalse(androidReads(unknownEffect))
    }

    @Test
    fun sharesOneInstance() {
        assertSame(player, XmlPlayer.getInstance(instrumentation.targetContext))
    }

    @Test
    fun getsHowLongAVibrationLasts() {
        assertEquals(
            HapticMetadata(emptyList(), 250.milliseconds, referencesAudio = false, referencesVideo = false),
            metadataOf(xmlFile(waveform))
        )
        assertEquals(290.milliseconds, metadataOf(xmlFile(hapticPattern))?.duration)
    }

    @Test
    fun getsThatWhatRepeatsNeverEnds() {
        assertEquals(Duration.INFINITE, metadataOf(xmlFile(repeating))?.duration)
    }

    @Test
    fun getsNoMetadataOfWhatIsNoVibrationXml() {
        assertNull(metadataOf(xmlFile(unknownEffect)))
    }

    @Test
    fun playsEachKindOfEffectOnEachHapticSupportLevel() {
        for (xml in listOf(waveform, primitives, predefined, hapticPattern)) {
            val path = xmlFile(xml)
            for (hapticSupportLevel in 1..4) {
                val completion = CountDownLatch(1)

                play(path, hapticSupportLevel, completion)

                assertTrue("Level $hapticSupportLevel of $xml", completion.await(10, TimeUnit.SECONDS))
            }
        }
    }

    @Test
    fun playsTheDevicesOwnEffectsForAsLongAsTheyLast() {
        // Without anything else to vibrate
        val path = xmlFile(deviceEffectsOnly)
        for (hapticSupportLevel in listOf(1, 2, 4)) {
            val completion = CountDownLatch(1)

            play(path, hapticSupportLevel, completion)

            // Not right away, as a file that fails to load does
            assertFalse("Level $hapticSupportLevel", completion.await(200, TimeUnit.MILLISECONDS))
            assertTrue("Level $hapticSupportLevel", completion.await(10, TimeUnit.SECONDS))
        }
    }

    @Test
    fun completesWhatIsNoVibrationXmlWithoutPlaying() {
        val completion = CountDownLatch(1)

        play(xmlFile("<vibration-effect />"), null, completion)

        assertTrue(completion.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun playsWhatRepeatsUntilAborted() {
        val path = xmlFile(repeating)
        for (hapticSupportLevel in 1..4) {
            val completion = CountDownLatch(1)

            val abortPlayback = play(path, hapticSupportLevel, completion)

            // Many cycles on
            assertFalse("Level $hapticSupportLevel", completion.await(2, TimeUnit.SECONDS))
            instrumentation.runOnMainSync { abortPlayback() }
            assertTrue("Level $hapticSupportLevel", completion.await(1, TimeUnit.SECONDS))
        }
    }

    @Test
    fun playsTheMediaLinkedInAComment() {
        val tone = File(temporaryFolder.root, "tone.wav")
        writeTone(tone, durationMillis = 1000)
        val path = xmlFile("<!-- hl_media: tone.wav -->\n${waveform.trimIndent()}")

        val metadata = checkNotNull(metadataOf(path))

        assertEquals(listOf(tone.absolutePath), metadata.mediaPaths)
        assertTrue(metadata.referencesAudio)
        assertFalse(metadata.referencesVideo)
        // The tone outlasts the vibration's 250 ms
        assertTrue("Duration ${metadata.duration}", metadata.duration in 950.milliseconds..1050.milliseconds)
        for (hapticSupportLevel in listOf(2, 3)) {
            val completion = CountDownLatch(1)

            play(path, hapticSupportLevel, completion)

            // Not before the tone ends
            assertFalse("Level $hapticSupportLevel", completion.await(700, TimeUnit.MILLISECONDS))
            assertTrue("Level $hapticSupportLevel", completion.await(10, TimeUnit.SECONDS))
        }
    }
}
