# XmlPlayer

`xmlplayer` plays Android's vibration XML files, the format that [`VibrationEffect.parseFromXml`](https://developer.android.com/reference/android/os/VibrationEffect#parseFromXml(java.io.InputStream)) reads: haptics, together with the audio of linked media such as videos. It builds on [`haptics-engine`](https://github.com/HapticlabsIO/android-haptics-engine), which plays, mixes, renders and caches what the files decode to.

It reads the files itself, so it also plays them on Android versions and devices without `parseFromXml`, down to API level 24. Where Android has `parseFromXml` (SDK 37.2), files play as Android plays what it reads from them on haptic support levels 1, 2 and 4, unless you pass a level below the device's, as long as a playback isn't scaled or sought into and no other haptics play along. Once another playback starts along, the rest of it plays as described below. Files that Android's parser rejects don't play there. Files that the device can't play all of play as described below from the start, as Android would drop them whole: those with an envelope on a device without envelope effects, with a frequency in hertz outside of the device's range, or with a primitive the device doesn't support.

## Library installation

Add it to your app level `build.gradle.kts`' `dependencies`:

```kotlin
dependencies {
  implementation("io.hapticlabs:xmlplayer:0.1.3")
}
```

Your app needs to compile against API level 36 or later, with a `compileSdk` of 36 or more. Through `haptics-engine`, `xmlplayer` adds the `INTERNET` and `VIBRATE` permissions to your app, to stream media and to vibrate.

## What `xmlplayer` plays

Files with either root tag, `vibration-effect` or `hapticPattern`, as Android's parser accepts them: a file that Android rejects, such as one with an unknown attribute or with events that overlap, doesn't play here either.

| In `vibration-effect` | In `hapticPattern` | Plays as |
|---|---|---|
| `waveform-effect` | | Amplitude steps at the device's resonant frequency. `amplitude="default"` is the full amplitude |
| `waveform-envelope-effect` | `advancedEnvelope` | Amplitudes and frequencies fading from control point to control point, starting silent |
| `basic-envelope-effect` | `basicEnvelope` | The same, with the sharpness as the frequency |
| `primitive-effect` named `click`, `tick` or `low_tick` | `preset` | A pulse: one period at 155 Hz, 230 Hz or 80 Hz, with the `scale` as its amplitude. Haptic support levels 1, 2 and 4 play it as a short burst, or as that primitive with `play`'s `accuratePulses` |
| `primitive-effect` of another name | | The device's own effect, see [below](#the-devices-own-effects) |
| `predefined-effect` | | The device's own effect |
| `repeating` in a `waveform-effect`, `repeating-effect` | `hapticEffect` with `repetitions="-1"` | [Repeats](#what-repeats) until the playback is aborted |

Frequencies play as [the engine's](https://github.com/HapticlabsIO/android-haptics-engine#playing-a-format), from 0 for the lowest the device plays to 1 for the highest, as sharpness is. Frequencies in hertz, the resonant one included, map onto that range: as far as the device tells it (Android 16 and later), otherwise 80 Hz to 230 Hz, as `frequencyRange` reports it. Those outside of it play at its closer end.

What follows another effect starts where that one ends, after its `delayMs`, or at its `startTimeMs` or `startTimeMillis`. Where that depends on how long a primitive lasts, it's as long as the device plays it, where it tells (Android 12 and later), otherwise as long as Android estimates.

Not supported: `vendor-effect`, and `vibration-select` as the root tag.

How the haptics then play depends on the haptic support level: the device's `hapticsCapabilities.hapticSupportLevel`, unless you pass another one to `preload` and `play`, as [the engine](https://github.com/HapticlabsIO/android-haptics-engine#how-haptics-play) plays them:

| Level | Haptics | Media audio |
|---|---|---|
| 0 | None, as there is no vibrator | Played alone |
| 1 | Turned on while the mixed amplitude isn't 0 | Played alongside |
| 2 | Amplitude steps following the mixed amplitude | Played alongside |
| 3 | An OGG with the haptics and the media audio | In the OGG |
| 4 | Envelope effects following the mixed amplitude and frequency, or the haptics engine of the OS on the devices that have one | Played alongside |

### The device's own effects

The primitives `slow_rise`, `quick_rise`, `quick_fall`, `spin` and `thud`, and the predefined effects `tick`, `click`, `heavy_click` and `double_click`, play as the device defines them, on levels 1, 2 and 4. Level 3 doesn't play them, as they can't be rendered into an OGG.

- While one plays, the rest of the haptics pauses. A pulse or effect that starts during it interrupts it.
- `amplitudeScale` multiplies the `scale` of primitives, up to 1. Predefined effects keep their strength unless it is 0.
- `frequencyOffset` leaves them as they are. `durationScale` moves when they start, but not how long they last.
- Primitives the device doesn't support play as short amplitude steps. Predefined effects need Android 10.

### What repeats

The `repeating` part of a `waveform-effect` or `repeating-effect`, or a `hapticEffect` with `repetitions="-1"`, plays again and again once what's before it has played, on every level.

- The playback doesn't complete by itself: its `completionCallback` is invoked once it's aborted, and `getMetadata` reports `Duration.INFINITE`.
- A cycle lasts as long as its effects, or as the `durationMillis` of its `hapticEffect`.
- The scales apply to each cycle, and `seekMillis` may seek into a later cycle.
- Linked media plays once.

### Media

Android's format has no media, so `xmlplayer` reads a link from a comment, which Android's parser skips:

```xml
<!-- hl_media: https://example.com/video.mp4?hl_volume=0.5 -->
<vibration-effect>
  <waveform-effect>
    <waveform-entry amplitude="255" durationMs="100" />
  </waveform-effect>
</vibration-effect>
```

The comment can be anywhere in the file. Only the first one plays. Its link is one of:

- an http(s) URL, such as `https://example.com/video.mp4`
- a file URI, such as `file:///sdcard/Movies/video.mp4`
- an absolute path in the filesystem, such as `/sdcard/Movies/video.mp4`
- a path relative to the XML file's directory, such as `video.mp4` or `../media/video.mp4`. For an XML file in the assets, it's a path in the assets, otherwise in the filesystem

The media's first audio track plays along with the haptics. It plays at the volume in the `hl_volume` query parameter of an http(s) URL or a file URI, a number from 0 for silence to 1 for the media's own volume, which is the default. These are the links and volumes of [the engine's media](https://github.com/HapticlabsIO/android-haptics-engine#media).

XML comments can't contain `--`, so write a `-` of such a link as `%2D`. Media in the assets is read in place, which works for assets stored uncompressed, as media formats such as mp4, mp3, ogg and wav are by default.

## Public Member Functions

Get the `XmlPlayer` with `XmlPlayer.getInstance(context)` and call all functions from the main thread. It is a `HapticPlayer` of `haptics-engine`, so its functions behave as [the engine's README](https://github.com/HapticlabsIO/android-haptics-engine#hapticplayer) describes them, including caching and how playbacks mix. The haptics of vibration XML files mix with those of the app's other players.

```kotlin
val xmlPlayer = XmlPlayer.getInstance(context)
xmlPlayer.preload("haptics/buzz.xml")
val abort = xmlPlayer.play("haptics/buzz.xml", amplitudeScale = 0.5) { /* completed or aborted */ }
```

| Function | Does |
|---|---|
| `play(path, hapticSupportLevel, seekMillis, amplitudeScale, frequencyOffset, durationScale, accuratePulses, audioVolume, startCallback, completionCallback)` | Plays a file from the assets or the filesystem, and returns what aborts the playback |
| `preload(path, hapticSupportLevel, loadedCallback)` | Loads a file for low-latency playback and keeps it in memory |
| `unload(path, hapticSupportLevel)`, `unloadAll()` | Unloads preloaded files. `unloadAll` leaves the files of other players loaded |
| `clearCache()` | Deletes the rendered OGGs and extracted media audio, those of other players too |
| `getMetadata(path, metadataCallback)` | Gets the linked media, the duration and whether the media has audio and video, or `null` for a file that can't be read or isn't valid |
| `hapticsCapabilities` | The haptic capabilities of the device, including its `hapticSupportLevel` |
| `frequencyRange` | The frequencies in hertz that frequencies of 0 and of 1 play at, and conversions from and to hertz |

## Video views

`xmlplayer` plays the audio of linked media, not its video. [`io.hapticlabs:haptics-engine-video`](https://github.com/HapticlabsIO/android-haptics-engine#video-views) shows the video in sync with a playback, driven by `play`'s `startCallback`.

## Development

- To build against a checkout of [android-haptics-engine](https://github.com/HapticlabsIO/android-haptics-engine) instead of the published `haptics-engine`, for changes not released yet, pass its path, as in `./gradlew -PhapticsEngineDir=../android-haptics-engine assembleRelease`, or set the property in `~/.gradle/gradle.properties`. While that checkout pins a `hapticlabsplayer-core` version that isn't released yet, also pass `-PhapticlabsAndroidPackageDir=` with a checkout of [HapticlabsAndroidPackage](https://github.com/HapticlabsIO/android-example) and its submodules. Gradle doesn't allow different plugin versions in one build, so change the Android Gradle plugin and Kotlin versions in `gradle/libs.versions.toml` together with the engine's.
- `./gradlew testDebugUnitTest` runs the unit tests. They cover parsing and validating both kinds of files, the timeline of their effects, and what they play as.
- `./gradlew connectedDebugAndroidTest` runs the instrumentation tests on a device or emulator. They play each kind of effect on every haptic support level, with media and on repeat, so the device vibrates and plays a tone. Where the device has `VibrationEffect.parseFromXml`, they also check that Android reads the files they play.
- [The CI workflow](.github/workflows/ci.yml) builds, lints, runs the unit tests, compiles the instrumentation tests and stages the publication for each pull request to `main`.
- [android-xmlplayer-example](https://github.com/HapticlabsIO/android-xmlplayer-example) is the example app.

## Releasing

A new `version` in [gradle.properties](gradle.properties) on `main` gets released by [the release workflow](.github/workflows/release.yml): it deploys the library to Maven Central with JReleaser, then tags the commit and creates a GitHub release. A deploy that fails leaves no tag, so running the workflow manually on `main` retries it. A version on Maven Central can't be removed or replaced. The deploy needs these secrets, the same as `haptics-engine`'s:

| Secret | Content |
|---|---|
| `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD` | Maven Central Portal user token for the `io.hapticlabs` namespace |
| `GPG_PUBLIC_KEY`, `GPG_SECRET_KEY`, `GPG_PASSPHRASE` | Armored key pair and passphrase to sign the artifacts with |
