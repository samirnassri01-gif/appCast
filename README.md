# Single App Cast — Android sender

Android app that shares **one app's screen** — or the whole screen on older
Android — to a Samsung TV running the Single App Cast Tizen receiver, over your
own LAN. No cloud, no accounts, no vendor service in the middle: a small
signalling server on your network pairs the two and the media goes
peer-to-peer.

This folder is the Android Studio project and also a GitHub-ready repository
root. Open it directly in Android Studio (`File > Open`, pick this folder).

## What it does

- Finds receivers on the LAN with mDNS (`_singleappcast._tcp` and
  `_googlecast._tcp`) and SSDP; manual IP entry as the last resort.
- Pairs with a 6-digit PIN, or by scanning the QR the TV shows. The PIN is
  traded for an HMAC-SHA256 session token, and the PIN rotates after every use.
- Captures with `MediaProjection` from a foreground service. On Android 14+ the
  system dialog offers **a single app**; on 13 and older only the whole screen.
- Sends H.264 WebRTC video plus, where the source app allows it, app audio.
- Shows real WebRTC stats: bitrate, packet loss, RTT, resolution, fps.
- Offers a real 720p / 1080p switch and a pause/resume/stop that talk to the TV.
- Falls back to H.264/MPEG-TS over HTTP when the TV cannot decode WebRTC video.

## Requirements

| Thing | Version |
|---|---|
| Android Studio | Ladybug (2024.2.1) or newer |
| JDK | 17 (Android Studio's bundled JBR is fine) |
| Gradle | 8.9 (wrapper included) |
| Android Gradle Plugin | 8.7.3 |
| Kotlin | 2.0.21 |
| compileSdk / targetSdk | 35 |
| minSdk | 29 (Android 10) |
| Device | a real phone or tablet. The emulator has no usable screen capture pipeline. |

## Build

```bash
./gradlew :app:assembleDebug          # debug APK
./gradlew :app:assembleRelease        # unsigned release APK
```

The APK lands in `app/build/outputs/apk/`. To install on a device over USB:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Signing a release build is covered in `../docs/BUILD_ANDROID.md`.

## Getting it running

1. Start the signalling server on a computer on the same Wi-Fi:
   `cd ../server && npm install && npm start`
2. Open the Tizen receiver on the TV (`../tizen`, see
   `../docs/BUILD_TIZEN.md`). It shows a PIN and a QR code.
3. Open this app, tap the TV in the list, type the PIN — or tap **Scan the QR
   instead**.
4. Tap **Open the picker**, choose what to share in Android's own dialog, and
   the TV starts playing.

## Project layout

```
app/src/main/java/com/singleappcast/
  MainActivity.kt            Compose entry point, deep link from the QR
  SingleAppCastApp.kt        process-wide controller + notification channel
  core/                      wire protocol, preferences
  discovery/                 mDNS, SSDP, merged device list
  net/                       pairing HTTP client, WebSocket signalling client
  cast/                      service, projection capture, WebRTC, audio,
                             MPEG-TS fallback encoder and HTTP server
  ui/                        Compose screens and view model
app/src/main/res/values{,-fr,-ar}/   English, French, Arabic strings
```

## What is deliberately limited

Read `../docs/LIMITATIONS.md` for the full list. The short version:

- Android exposes no API for an app to choose which app is captured. The system
  picker decides, and "a single app" only exists on Android 14+.
- App audio capture is allowed only if the source app allows it. DRM and
  protected surfaces never are.
- Tizen WebRTC support varies by TV model and year, which is why the fallback
  path exists.

## Status

The source in this folder is complete and consistent, but it has **not been
compiled, signed or run on hardware here**. Building it and testing it on your
phone and TV happens on your machine; `../docs/INSTALL_AND_TEST.md` is the
script for that.

## Licence

See `LICENSE-NOTE.md`.
