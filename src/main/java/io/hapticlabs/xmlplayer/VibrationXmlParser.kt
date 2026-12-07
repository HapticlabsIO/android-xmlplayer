package io.hapticlabs.xmlplayer

import org.w3c.dom.Comment
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.ProcessingInstruction
import org.w3c.dom.Text
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import java.io.ByteArrayInputStream
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Reads vibration XML: what
 * [`VibrationEffect.parseFromXml`](https://developer.android.com/reference/android/os/VibrationEffect#parseFromXml(java.io.InputStream))
 * accepts, with either of its root tags, `vibration-effect` and `hapticPattern`, checked like
 * Android checks it. So a file that's read here is one that Android reads too, except that a
 * `DOCTYPE` and `vendor-effect` are rejected here.
 *
 * Reads it without Android's parser, which only Android 17 and later have.
 */
internal object VibrationXmlParser {
    private const val MEDIA_COMMENT_PREFIX = "hl_media:"

    /** What an event lasts on the timeline Android checks, if the device defines its duration */
    private const val UNKNOWN_DURATION_MILLIS = 1L

    private val AMPLITUDE_RANGE = 0f..1f
    private val MILLIS_RANGE = 0L..Int.MAX_VALUE
    private val POSITIVE_MILLIS_RANGE = 1L..Int.MAX_VALUE
    private const val MAX_WAVEFORM_AMPLITUDE = 255L
    private const val DEFAULT_WAVEFORM_AMPLITUDE = "default"
    private const val REPEATS_FOREVER = -1L

    /**
     * How a dialect of vibration XML writes an envelope.
     */
    private class EnvelopeSyntax(
        val pitchUnit: PitchUnit,
        val initialPitchAttribute: String,
        /** Null where the tag around the envelope sets when it starts */
        val startAttribute: String?,
        val pointTag: String,
        val amplitudeAttribute: String,
        val pitchAttribute: String,
        val durationAttribute: String
    )

    private val WAVEFORM_ENVELOPE_EFFECT = EnvelopeSyntax(
        PitchUnit.HERTZ, "initialFrequencyHz", "startTimeMs", "control-point", "amplitude", "frequencyHz", "durationMs"
    )
    private val BASIC_ENVELOPE_EFFECT = EnvelopeSyntax(
        PitchUnit.SHARPNESS, "initialSharpness", "startTimeMs", "control-point", "intensity", "sharpness", "durationMs"
    )
    private val ADVANCED_ENVELOPE = EnvelopeSyntax(
        PitchUnit.HERTZ, "initialFrequency", null, "controlPoint", "amplitude", "frequencyHz", "durationMillis"
    )
    private val BASIC_ENVELOPE = EnvelopeSyntax(
        PitchUnit.SHARPNESS, "initialSharpness", null, "controlPoint", "intensity", "sharpness", "durationMillis"
    )

    /**
     * @param xml The bytes of the file
     * @throws VibrationXmlException if [xml] isn't vibration XML this player plays
     */
    fun parse(xml: ByteArray): VibrationXml {
        val document = try {
            newDocumentBuilder().parse(ByteArrayInputStream(xml))
        } catch (e: SAXException) {
            throw VibrationXmlException("Malformed XML: ${e.message}", e)
        }
        if (document.doctype != null) {
            fail("A DOCTYPE isn't supported")
        }
        val root = Tag(document.documentElement)
        val (once, repeating) = when (root.name) {
            "vibration-effect" -> vibrationEffectOf(root)
            "hapticPattern" -> hapticPatternOf(root)
            "vibration-select" -> fail("vibration-select holds several effects, which VibrationEffect.parseFromXml doesn't read either")
            else -> fail("Unexpected tag ${root.name} when parsing a vibration")
        }
        requireNoOverlap(once)
        repeating?.let { requireNoOverlap(it) }
        return VibrationXml(once, repeating, mediaLinksIn(document))
    }

    private fun newDocumentBuilder(): DocumentBuilder {
        val factory = DocumentBuilderFactory.newInstance()
        // Like Android's parser, so that xmlns declarations aren't taken for attributes
        factory.isNamespaceAware = true
        val builder = factory.newDocumentBuilder()
        // Nothing is read from outside of the file
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        // Rather than printing errors, as the default handler of some parsers does
        builder.setErrorHandler(object : ErrorHandler {
            override fun warning(exception: SAXParseException) {}

            override fun error(exception: SAXParseException): Unit = throw exception

            override fun fatalError(exception: SAXParseException): Unit = throw exception
        })
        return builder
    }

    /**
     * An XML tag, read like Android reads vibration XML: attributes are checked against those a tag
     * may have, and a tag holds nothing but tags.
     */
    private class Tag(private val element: Element) {
        val name: String = element.localName ?: element.tagName

        private val attributes: Map<String, String> = (0 until element.attributes.length)
            .map { element.attributes.item(it) }
            .filter { it.namespaceURI != XMLConstants.XMLNS_ATTRIBUTE_NS_URI }
            .associate { (it.localName ?: it.nodeName) to it.nodeValue }

        /**
         * The tags in the tag. Fails for text between them, like Android.
         */
        val children: List<Tag> by lazy {
            (0 until element.childNodes.length).map { element.childNodes.item(it) }.mapNotNull { child ->
                when {
                    child is Element -> Tag(child)
                    child is Comment || child is ProcessingInstruction -> null
                    child is Text && child.data.isBlank() -> null
                    else -> fail("Unexpected content in tag $name")
                }
            }
        }

        /**
         * Fails if the tag has attributes other than [names].
         */
        fun allowAttributes(vararg names: String) {
            attributes.keys.find { it !in names }?.let { fail("Unexpected attribute $it found in tag $name") }
        }

        /**
         * Fails if the tag holds tags.
         */
        fun requireNoChildren() {
            children.firstOrNull()?.let { fail("Unexpected nested tag ${it.name} found in tag $name") }
        }

        fun text(attribute: String): String? = attributes[attribute]

        /**
         * @return The whole number [attribute] holds, null without the attribute. Fails for
         * anything else, and for numbers outside of [range]
         */
        fun long(attribute: String, range: LongRange): Long? = text(attribute)?.let { raw ->
            raw.toLongOrNull()?.takeIf { it in range } ?: failValue(attribute, raw, "a whole number from ${range.first} to ${range.last}")
        }

        fun requiredLong(attribute: String, range: LongRange): Long = long(attribute, range) ?: failMissing(attribute)

        /**
         * @return The number [attribute] holds, null without the attribute. Fails for anything
         * else, and for numbers outside of [range]
         */
        fun float(attribute: String, range: ClosedFloatingPointRange<Float>): Float? = text(attribute)?.let { raw ->
            raw.toFloatOrNull()?.takeIf { it in range } ?: failValue(attribute, raw, "a number from ${range.start} to ${range.endInclusive}")
        }

        fun requiredFloat(attribute: String, range: ClosedFloatingPointRange<Float>): Float =
            float(attribute, range) ?: failMissing(attribute)

        /**
         * @return The pitch [attribute] holds in [unit], null without the attribute
         */
        fun pitch(attribute: String, unit: PitchUnit): Float? = when (unit) {
            PitchUnit.SHARPNESS -> float(attribute, 0f..1f)
            PitchUnit.HERTZ -> text(attribute)?.let { raw ->
                raw.toFloatOrNull()?.takeIf { it > 0 && it.isFinite() } ?: failValue(attribute, raw, "a frequency above 0")
            }
        }

        fun failMissing(attribute: String): Nothing = fail("Missing attribute $attribute in tag $name")

        private fun failValue(attribute: String, raw: String, expected: String): Nothing =
            fail("Unexpected $attribute = $raw in tag $name, expected $expected")
    }

    private fun fail(message: String): Nothing = throw VibrationXmlException(message)

    /**
     * @return The one tag of [tags]. Fails if there are more, naming the tag [parent] they're in
     */
    private fun only(tags: List<Tag>, parent: String): Tag {
        tags.getOrNull(1)?.let { fail("Unexpected nested tag ${it.name} found in tag $parent") }
        return tags.first()
    }

    /**
     * @return What plays once and what repeats, of a `vibration-effect` tag
     */
    private fun vibrationEffectOf(root: Tag): Pair<Part, Part?> {
        root.allowAttributes()
        val first = root.children.firstOrNull() ?: fail("Unsupported empty vibration tag")
        return when (first.name) {
            "waveform-effect" -> waveformEffectOf(only(root.children, root.name))
            "repeating-effect" -> repeatingEffectOf(only(root.children, root.name))
            "vendor-effect" -> fail("vendor-effect isn't supported: vendor effects need a permission only the device vendor's apps have")
            // They're entries of a waveform-effect
            "waveform-entry" -> fail("Unexpected tag ${first.name} in vibration tag ${root.name}")
            else -> Part(effectEventsOf(root)) to null
        }
    }

    /**
     * @return The events of the effect in [parent]: a predefined effect, primitives, waveform
     * entries or an envelope
     */
    private fun effectEventsOf(parent: Tag): List<Event> {
        val tags = parent.children
        val first = tags.firstOrNull() ?: fail("Unsupported empty ${parent.name} tag")
        return when (first.name) {
            "predefined-effect" -> listOf(predefinedEventOf(only(tags, parent.name)))
            "primitive-effect" -> tags.map { primitiveEventOf(it) }
            "waveform-entry" -> tags.map { stepEventOf(it) }.also { requireVibrationTime(it, first.name) }
            "waveform-envelope-effect" -> listOf(envelopeEventOf(only(tags, parent.name), WAVEFORM_ENVELOPE_EFFECT))
            "basic-envelope-effect" -> listOf(envelopeEventOf(only(tags, parent.name), BASIC_ENVELOPE_EFFECT))
            else -> fail("Unexpected tag ${first.name} in vibration tag ${parent.name}")
        }
    }

    /**
     * @return Since its part starts, if [tag] sets a start time in [attribute], else after the event
     * before it
     */
    private fun startOf(tag: Tag, attribute: String): Start =
        tag.long(attribute, MILLIS_RANGE)?.let { Start.At(it) } ?: Start.AfterEnd()

    private fun predefinedEventOf(tag: Tag): PredefinedEvent {
        tag.allowAttributes("name", "startTimeMs")
        val name = tag.text("name") ?: fail("Missing predefined effect name")
        val effect = enumNamed<PredefinedEffect>(name) ?: fail("Unexpected predefined effect name $name")
        tag.requireNoChildren()
        return PredefinedEvent(effect, startOf(tag, "startTimeMs"))
    }

    private fun primitiveEventOf(tag: Tag): PrimitiveEvent {
        if (tag.name != "primitive-effect") {
            fail("Unexpected start tag found ${tag.name}, expected primitive-effect")
        }
        tag.allowAttributes("name", "delayMs", "scale", "delayType")
        val name = tag.text("name") ?: fail("Missing primitive effect name")
        val primitive = enumNamed<Primitive>(name) ?: fail("Unexpected primitive effect name $name")
        val delayMillis = tag.long("delayMs", MILLIS_RANGE) ?: 0
        val start = when (val delayType = tag.text("delayType")?.lowercase()) {
            null, "pause" -> Start.AfterEnd(delayMillis)
            "relative_start_offset" -> Start.AfterStart(delayMillis)
            else -> fail("Unexpected primitive delay type $delayType")
        }
        tag.requireNoChildren()
        return PrimitiveEvent(primitive, tag.float("scale", AMPLITUDE_RANGE) ?: 1f, start)
    }

    private fun stepEventOf(tag: Tag): StepEvent {
        if (tag.name != "waveform-entry") {
            fail("Unexpected start tag found ${tag.name}, expected waveform-entry")
        }
        tag.allowAttributes("durationMs", "amplitude", "startTimeMs")
        // The device's default amplitude is its strongest, unless its maker set another
        val amplitude = if (tag.text("amplitude") == DEFAULT_WAVEFORM_AMPLITUDE) {
            MAX_WAVEFORM_AMPLITUDE
        } else {
            tag.requiredLong("amplitude", 0..MAX_WAVEFORM_AMPLITUDE)
        }
        val durationMillis = tag.requiredLong("durationMs", MILLIS_RANGE)
        tag.requireNoChildren()
        return StepEvent(amplitude.toFloat() / MAX_WAVEFORM_AMPLITUDE, durationMillis, startOf(tag, "startTimeMs"))
    }

    private fun requireVibrationTime(steps: List<StepEvent>, tagName: String) {
        if (steps.none { it.durationMillis > 0 }) {
            fail("Unexpected $tagName tag with total duration zero")
        }
    }

    /**
     * @param start When the envelope starts, where the tag around it sets that
     */
    private fun envelopeEventOf(tag: Tag, syntax: EnvelopeSyntax, start: Start? = null): EnvelopeEvent {
        tag.allowAttributes(*listOfNotNull(syntax.initialPitchAttribute, syntax.startAttribute).toTypedArray())
        val points = tag.children.map { point ->
            if (point.name != syntax.pointTag) {
                fail("Unexpected tag ${point.name} in ${tag.name}")
            }
            point.allowAttributes(syntax.durationAttribute, syntax.amplitudeAttribute, syntax.pitchAttribute)
            point.requireNoChildren()
            EnvelopePoint(
                point.requiredFloat(syntax.amplitudeAttribute, AMPLITUDE_RANGE),
                point.pitch(syntax.pitchAttribute, syntax.pitchUnit) ?: point.failMissing(syntax.pitchAttribute),
                point.requiredLong(syntax.durationAttribute, POSITIVE_MILLIS_RANGE)
            )
        }
        if (points.isEmpty()) {
            fail("Expected tag ${tag.name} to have at least one control point")
        }
        if (syntax.pitchUnit == PitchUnit.SHARPNESS && points.last().amplitude != 0f) {
            fail("Basic envelope effects must end at a zero intensity control point")
        }
        return EnvelopeEvent(
            syntax.pitchUnit,
            tag.pitch(syntax.initialPitchAttribute, syntax.pitchUnit),
            points,
            start ?: syntax.startAttribute?.let { startOf(tag, it) } ?: Start.AfterEnd()
        )
    }

    /**
     * @return The entries of a `waveform-effect` tag that play once, and those in its `repeating`
     * tag
     */
    private fun waveformEffectOf(tag: Tag): Pair<Part, Part?> {
        tag.allowAttributes()
        val entryTags = tag.children.takeWhile { it.name != "repeating" }
        val repeatingTag = tag.children.getOrNull(entryTags.size)
        tag.children.getOrNull(entryTags.size + 1)?.let { fail("Unexpected nested tag ${it.name} found in tag ${tag.name}") }

        val steps = entryTags.map { stepEventOf(it) }
        val repeatingSteps = repeatingTag?.let { repeating ->
            repeating.allowAttributes()
            repeating.children.map { stepEventOf(it) }.ifEmpty { fail("Unexpected empty repeating tag") }
        }
        requireVibrationTime(steps + repeatingSteps.orEmpty(), tag.name)
        return Part(steps) to repeatingSteps?.let { Part(it) }
    }

    /**
     * @return The effect in the `preamble` tag of a `repeating-effect` tag, and the one in its
     * `repeating` tag
     */
    private fun repeatingEffectOf(tag: Tag): Pair<Part, Part?> {
        tag.allowAttributes()
        val preambleTag = tag.children.firstOrNull()?.takeIf { it.name == "preamble" }
        val repeatingTag = tag.children.getOrNull(if (preambleTag == null) 0 else 1)
            ?: fail("Missing repeating tag in ${tag.name}")
        if (repeatingTag.name != "repeating") {
            fail("Unexpected start tag found ${repeatingTag.name}, expected repeating")
        }
        tag.children.getOrNull(if (preambleTag == null) 1 else 2)?.let {
            fail("Unexpected nested tag ${it.name} found in tag ${tag.name}")
        }
        val parts = listOfNotNull(preambleTag, repeatingTag).map {
            it.allowAttributes()
            Part(effectEventsOf(it))
        }
        return (if (preambleTag == null) Part(emptyList()) else parts.first()) to parts.last()
    }

    /**
     * What a `hapticEffect` tag holds.
     */
    private class HapticEffect(val events: List<Event>, val repetitions: Long, val durationMillis: Long?)

    /**
     * @return What plays once and what repeats, of a `hapticPattern` tag
     */
    private fun hapticPatternOf(root: Tag): Pair<Part, Part?> {
        root.allowAttributes("version")
        when (val version = root.text("version")) {
            null -> fail("Missing version attribute")
            "2.0" -> {}
            else -> fail("Unsupported version: $version")
        }
        val effects = root.children.map {
            if (it.name != "hapticEffect") {
                fail("Unexpected tag ${it.name}")
            }
            hapticEffectOf(it)
        }
        return when (effects.size) {
            0 -> fail("Missing hapticEffect tag")
            1 -> {
                val effect = effects.single()
                when (effect.repetitions) {
                    // Like Android, which ignores the duration of an effect that plays once
                    1L -> Part(effect.events) to null
                    REPEATS_FOREVER -> Part(emptyList()) to repeatingPartOf(effect)
                    else -> fail("Unsupported repetitions: ${effect.repetitions} in hapticEffect")
                }
            }

            2 -> {
                val (preamble, repeating) = effects
                if (preamble.repetitions != 1L) {
                    fail("Unsupported repetitions: ${preamble.repetitions} in preamble hapticEffect")
                }
                if (repeating.repetitions != REPEATS_FOREVER) {
                    fail("Unsupported repetitions: ${repeating.repetitions} in repeating hapticEffect")
                }
                Part(preamble.events, preamble.durationMillis) to repeatingPartOf(repeating)
            }

            else -> fail("Multiple hapticEffect tags are not supported unless it's a preamble and a repeating effect")
        }
    }

    /**
     * @return The cycle that [effect] repeats. Fails if it's set to last shorter than Android
     * estimates its events to
     */
    private fun repeatingPartOf(effect: HapticEffect): Part {
        val estimatedDurationMillis = endMillisOf(timelineOf(effect.events) { it.estimatedDurationMillis })
        if (effect.durationMillis != null && effect.durationMillis < estimatedDurationMillis) {
            fail("durationMillis (${effect.durationMillis}) must be greater than or equal to the effect duration ($estimatedDurationMillis)")
        }
        return Part(effect.events, effect.durationMillis)
    }

    private fun hapticEffectOf(tag: Tag): HapticEffect {
        tag.allowAttributes("repetitions", "durationMillis")
        val repetitions = tag.long("repetitions", REPEATS_FOREVER..Int.MAX_VALUE) ?: 1
        val durationMillis = tag.long("durationMillis", POSITIVE_MILLIS_RANGE)
        val events = tag.children.map {
            if (it.name != "event") {
                fail("Unexpected tag ${it.name} in hapticEffect")
            }
            eventOf(it)
        }
        if (events.isEmpty()) {
            fail("A hapticEffect must have at least one event")
        }
        return HapticEffect(events, repetitions, durationMillis)
    }

    private fun eventOf(tag: Tag): Event {
        tag.allowAttributes("startTimeMillis")
        val start = Start.At(tag.requiredLong("startTimeMillis", MILLIS_RANGE))
        val content = tag.children.firstOrNull() ?: fail("Empty event tag")
        if (tag.children.size > 1) {
            fail("Multiple elements in event tag not supported")
        }
        return when (content.name) {
            "basicEnvelope" -> envelopeEventOf(content, BASIC_ENVELOPE, start)
            "advancedEnvelope" -> envelopeEventOf(content, ADVANCED_ENVELOPE, start)
            "preset" -> presetEventOf(content, start)
            else -> fail("Unexpected tag ${content.name} in event")
        }
    }

    private fun presetEventOf(tag: Tag, start: Start): PrimitiveEvent {
        tag.allowAttributes("scale", "presetEnum")
        val name = tag.text("presetEnum") ?: fail("Missing presetEnum attribute")
        val preset = enumNamed<Primitive>(name)?.takeIf { it in PRESETS } ?: fail("Unknown presetEnum: $name")
        tag.requireNoChildren()
        return PrimitiveEvent(preset, tag.float("scale", AMPLITUDE_RANGE) ?: 1f, start)
    }

    /** The primitives that are presets of a `hapticPattern` */
    private val PRESETS = setOf(Primitive.CLICK, Primitive.TICK, Primitive.LOW_TICK)

    /**
     * Fails if an event of [part] that sets its start time starts before the event before it ended,
     * like Android's timelines, on which an event of a duration the device defines lasts a
     * millisecond.
     */
    private fun requireNoOverlap(part: Part) {
        val timeline = timelineOf(part.events) { UNKNOWN_DURATION_MILLIS }
        var endMillis = 0L
        for (placed in timeline) {
            if (placed.event.start is Start.At && placed.startMillis < endMillis) {
                fail("Vibration events must not overlap and be strictly increasing in time: ${placed.startMillis} < $endMillis")
            }
            endMillis = placed.endMillis
        }
        if (part.durationMillis != null && part.durationMillis < endMillis) {
            fail("durationMillis (${part.durationMillis}) must not be less than when its events end ($endMillis)")
        }
    }

    /**
     * @return The links of the comments in [node] that link media, `<!-- hl_media: LINK -->`, in
     * the order of the file
     */
    private fun mediaLinksIn(node: Node): List<String> =
        (0 until node.childNodes.length).map { node.childNodes.item(it) }.flatMap { child ->
            if (child is Comment) listOfNotNull(mediaLinkOf(child.data)) else mediaLinksIn(child)
        }

    private fun mediaLinkOf(comment: String): String? =
        comment.trim().takeIf { it.startsWith(MEDIA_COMMENT_PREFIX) }?.removePrefix(MEDIA_COMMENT_PREFIX)?.trim()?.takeIf { it.isNotEmpty() }
}
