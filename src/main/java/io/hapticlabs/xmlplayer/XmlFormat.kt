package io.hapticlabs.xmlplayer

import android.util.Log
import io.hapticlabs.engine.HapticContent
import io.hapticlabs.engine.HapticFormat
import io.hapticlabs.engine.HapticSource

/**
 * Android's vibration XML, as [VibrationXmlParser] reads it and [XmlTranscoder] turns it into
 * what the engine plays on the device of [vibrator]. Where Android parses it too, it plays as
 * Android does unless it's scaled, and what Android rejects doesn't play.
 */
internal class XmlFormat(private val vibrator: DeviceVibrator) : HapticFormat {
    private val transcoder = XmlTranscoder(vibrator)

    override val name = "vibration XML"

    override fun decode(source: HapticSource): HapticContent {
        val xml = VibrationXmlParser.parse(source.bytes)
        if (xml.mediaLinks.size > 1) {
            Log.w(TAG, "The file links ${xml.mediaLinks.size} media, playing only the first")
        }
        return transcoder.contentOf(xml, vibrator.parseWithAndroid(source.bytes))
    }

    private companion object {
        const val TAG = "XmlFormat"
    }
}
