# noisr

A very simple Android app that plays white, pink, brown and velvet noise, plus a few
ready-made presets, for sleeping, focusing or masking background sound. No accounts, no
ads, no tracking, no internet access.

It works like the presets of [29a.ch's Noise Generator](https://29a.ch/noise-generator/),
in an app that keeps playing with the screen off. It has no equalizer or brain wave
controls: each preset has its settings built in.

<p>
  <img src="docs/screenshots/main-0.1.0.png" alt="Main screen: the noises and presets, Pink playing, volume, a 30-minute sleep timer and fade in" width="270">
</p>

## Download

**[noisr-0.1.0.apk](https://github.com/jorgonzalez/noisr/raw/main/releases/noisr-0.1.0.apk)**
(Android 8.0 or newer). What's in each version: [CHANGELOG.md](CHANGELOG.md). All versions are
in [releases/](releases/). noisr will also be submitted to F-Droid.

SHA-256 of noisr-0.1.0.apk: `fa55eb883bd9f36b31de2010d4dc0fa575b80d23fed7502608ac50fdbe68b7d1`

## Install

1. Download the APK on the phone (Android 8.0 or newer), or copy it there.
2. Open it. Android asks to allow installing apps from that source (the browser or file
   manager): allow it, go back and tap **Install**.
3. Open **noisr** from the app drawer.

To update, install the newer APK the same way. Your settings are kept.

## What it does

- **Noises**: White, Pink, Brown (Brownian) and Velvet (dark velvet noise). Tap one to
  play it; tap it again to pause.
- **Presets**: Solar Wind (brown noise that swells and fades), Under Water (muffled pink
  noise), Focus (pink noise with a 40 Hz binaural beat) and Brain Massage (white noise with
  a 4 Hz binaural beat). The two with a binaural beat need headphones to work as meant.
- **Volume** slider, separate from the phone's volume.
- **Sleep timer**: off, 15, 30, 60 or 90 minutes. The sound fades out over the last 30
  seconds. The timer starts each time playback starts.
- **Fade in**: start softly over 3 seconds (can be turned off).
- Plays in the background, with a media notification and lock-screen controls. Headset
  buttons work. Pauses when headphones are unplugged or another app plays sound.
- Remembers the last sound, the volume, the timer and the fade-in setting.

The sound is made on the phone in real time (it never repeats), in stereo, with each ear
getting its own noise.

## How it works

- `NoiseEngine.kt` and `Dsp.kt` make the sound: noise generators, a low-pass filter moved
  by two slow LFOs, a 10-band equalizer, the binaural tones and a limiter.
- `Sound.kt` lists the noises and presets with their settings.
- `NoiseService.kt` plays it through an `AudioTrack` in a foreground media service.
- `Ui.kt` is the single screen (Jetpack Compose).

## Building and testing

Requirements: JDK 17 or 21 and the Android SDK (Android Studio installs both).
`./gradlew` finds Android Studio's JDK by itself.

```sh
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew :app:assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Every pull request runs both on GitHub Actions (`unittest` check).

## Credits

- Preset settings and the noise algorithms follow
  [Noise Generator](https://29a.ch/noise-generator/) by Jonas Wagner (29a.ch). noisr's
  code is its own, written in Kotlin.
- Pink noise uses Paul Kellet's filter. Velvet noise follows "Dark Velvet Noise"
  (Fagerström et al., DAFx 2020).

noisr is not affiliated with 29a.ch.

## License

GPL-3.0. See [LICENSE](LICENSE).
