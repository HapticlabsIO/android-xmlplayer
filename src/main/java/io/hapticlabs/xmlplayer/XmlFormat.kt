package io.hapticlabs.xmlplayer

import android.util.Log
import io.hapticlabs.engine.HapticContent
import io.hapticlabs.engine.HapticFormat
import io.hapticlabs.engine.HapticSource

/**
 * Android's vibration XML, as [VibrationXmlParser] reads it and [XmlTranscoder] turns it into
 * what the engine plays on the device of [vibrator]. Where Android parses it too, it plays as
 * Android does unless it's scaled or the device can't play all of it, and what Android rejects
 * doesn't play.
 */
internal class XmlFormat(private val vibrator: DeviceVibrator) : HapticFormat {
    private val transcoder = XmlTranscoder(vibrator)

    override val name = "vibration XML"

    override fun decode(source: HapticSource): HapticContent {
        val xml = VibrationXmlParser.parse(source.bytes)
        if (xml.mediaLinks.size > 1) {
            Log.w(TAG, "The file links ${xml.mediaLinks.size} media, playing only the first")
        }
        // Parsed even where it doesn't play, to reject what Android rejects
        val androidEffect = vibrator.parseWithAndroid(source.bytes)
        return transcoder.contentOf(xml, androidEffect?.takeIf { vibrator.playsAllOf(xml) })
    }

    private companion object {
        const val TAG = "XmlFormat"
    }
}
