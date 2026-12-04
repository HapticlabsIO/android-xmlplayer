package io.hapticlabs.xmlplayer

import io.hapticlabs.engine.HapticSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class XmlFormatTest {
    private val xml = """<vibration-effect><predefined-effect name="click" /></vibration-effect>"""

    private class TextSource(text: String) : HapticSource {
        override val bytes = text.toByteArray()

        override fun readSibling(relativePath: String) = throw IOException("No siblings")
    }

    @Test
    fun parsesFilesWithAndroidToo() {
        val vibrator = FakeVibrator()

        XmlFormat(vibrator).decode(TextSource(xml))

        assertEquals(listOf(xml), vibrator.filesParsedWithAndroid)
    }

    @Test
    fun failsFilesThatAndroidRejects() {
        val format = XmlFormat(FakeVibrator(androidRejects = true))

        assertThrows(IOException::class.java) { format.decode(TextSource(xml)) }
    }
}
