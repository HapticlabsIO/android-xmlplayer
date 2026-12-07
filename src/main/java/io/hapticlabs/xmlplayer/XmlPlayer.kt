package io.hapticlabs.xmlplayer

import android.content.Context
import io.hapticlabs.engine.HapticPlayer

/**
 * Plays Android's vibration XML files: a [HapticPlayer], which has the functions, of the XML that
 * [`VibrationEffect.parseFromXml`](https://developer.android.com/reference/android/os/VibrationEffect#parseFromXml(java.io.InputStream))
 * reads, with either root tag, `vibration-effect` or `hapticPattern`. It reads the files itself, so
 * it plays them on Android versions without `parseFromXml` too. Where Android has it, files play as
 * Android plays them on levels 1, 2 and 4 that aren't below the device's, while a playback is
 * unscaled, from the start and the only one playing, unless the device can't play all of them,
 * which Android would play nothing of. Files Android rejects don't play.
 *
 * Waveform and envelope effects play as amplitudes and frequencies on every haptic support level.
 * Sharpness plays as the engine's frequency, and frequencies in hertz map onto [frequencyRange]
 * like it. The click, tick and low tick primitives and presets play as pulses: on levels 1, 2 and
 * 4 as short bursts, or as these primitives if `play` is asked for accurate pulses, and as a period
 * of vibration in the OGGs of level 3. The other primitives and the
 * predefined effects play as the device plays them on levels 1, 2 and 4: `frequencyOffset` and
 * `durationScale` leave them as they are, and level 3 doesn't play them. Vendor effects aren't
 * supported.
 *
 * What repeats, in a `repeating` tag or a `hapticEffect` with `repetitions="-1"`, plays until the
 * playback is aborted.
 *
 * Media, such as a video's audio, is linked in a comment, which Android skips:
 * `<!-- hl_media: LINK -->`, where the link is an http(s) URL, a file URI, an absolute path in the
 * filesystem, or a path relative to the XML file's directory, in the assets or the filesystem. An
 * http(s) URL or a file URI sets the volume of the media's audio, from 0 to 1, in its `hl_volume`
 * query parameter, such as `https://example.com/a.mp4?hl_volume=0.5`. XML comments can't hold
 * `--`, so write a `-` of such a link as `%2D`.
 *
 * Get it with [getInstance] and call all functions from the main thread.
 */
class XmlPlayer private constructor(context: Context) : HapticPlayer(context, XmlFormat(SystemVibrator(context))) {
    companion object {
        private var instance: XmlPlayer? = null

        /**
         * Get the app's XmlPlayer, creating it on the first call. There's one, so that XML files
         * are loaded once for the whole app.
         *
         * @param context A `Context` of the app. The XmlPlayer keeps its application context, for
         * resource access and system services
         */
        @JvmStatic
        fun getInstance(context: Context): XmlPlayer =
            instance ?: XmlPlayer(context.applicationContext).also { instance = it }
    }
}
