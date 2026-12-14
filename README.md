# Single App Cast — Android sender

Android app that shares **one app's screen** — or the whole screen on older
Android — to a Samsung TV running the Single App Cast Tizen receiver, over your
own LAN. No cloud, no accounts, no vendor service in the middle.

The phone is the signalling server. There is no computer and no NAS in the path:
the app opens a small signalling server on port 8080 of the phone itself, the TV
is pointed at that address once, and the media still goes peer-to-peer. A PC
server is still supported as a second, optional mode.

This folder is the Android Studio project and also a GitHub-ready repository
root. Open it directly in Android Studio (`File > Open`, pick this folder).

## What it does

- Runs the signalling server **on the phone**: the same HTTP API and WebSocket
  relay the small Node server in `../server` provides, so the TV needs no change
  at all. It starts with the app, keeps running while a cast is up, and can be
  stopped from the first screen.
- Shows the address the TV has to be pointed at (`192.168.x.x:8080`), and lists
  the TVs that connected to it with their room code, PIN and a QR that encodes
  address + room + PIN.
- Can also use an external server (the previous behaviour): mDNS
  (`_singleappcast._tcp`, `_googlecast._tcp`), SSDP, or a typed address.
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

No new dependency is needed for the embedded server: it is plain
`java.net.ServerSocket` plus the JSON library already in the build.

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

## Getting it running (phone as the server, the default)

1. Install the APK and open it on the phone. The first screen says
   **Your phone is the server** and shows an address such as
   `192.168.11.244:8080`. Both devices must be on the same Wi-Fi.
2. On the TV, open the Tizen receiver and type that address in its setup field,
   then **Connect**. This is the only time anything is typed on the TV; it is
   remembered.
3. The TV shows a room, a PIN and a QR. The same room appears on the phone under
   **TVs on this server** — tap it to see the PIN and the QR.
4. Tap **Cast to this TV**, then **Open the picker** and choose what to share in
   Android's own dialog. The TV starts playing.
5. To stop: **Stop**, then **End** on the phone. The server keeps running until
   you turn it off with **Stop the server**.

If the phone's address changes (new Wi-Fi, DHCP lease), use **Change** on the TV
to type the new one.

## Getting it running (external server, optional)

1. Start the signalling server on a computer on the same Wi-Fi:
   `cd ../server && npm install && npm start`
2. Turn the phone's own server off (first screen, **Stop the server**) so it does
   not answer on port 8080 and confuse the TV.
3. On the TV, type the computer's address instead of the phone's.
4. On the phone, tap **Other servers** and either wait for the TV to appear, or
   **Enter address** and type the computer's address.
5. Type the PIN, or tap **Scan the QR instead**, then **Open the picker**.

## Two modes, one protocol

| | Phone as server (default) | External server |
|---|---|---|
| Signalling | `HostServer` inside the app, port 8080 | `../server`, port 8080 |
| Where the TV is pointed | the phone's LAN address | the computer's LAN address |
| How the phone pairs | to itself over `127.0.0.1`, same `/api/pair` | over the LAN to the computer |
| Discovery | not needed | mDNS + SSDP + typed address |
| Media | unchanged (WebRTC, or H.264 over HTTP on 9090) | unchanged |

Both modes speak the identical envelope, endpoints, PIN rules and relay rules,
which is why the TV cannot tell them apart.

## Project layout

```
app/src/main/java/com/singleappcast/
  MainActivity.kt            Compose entry point, deep link from the QR
  SingleAppCastApp.kt        process-wide controller, embedded server, channel
  core/                      wire protocol, preferences
  host/                      the signalling server that runs on the phone:
                             auth (HMAC tokens, PIN), rooms and relay, and the
                             HTTP + WebSocket front on port 8080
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
- The embedded server only runs while the app's process is alive. Android keeps
  that process up during a cast because the capture runs in a foreground
  service; if you swipe the app away and nothing is casting, the TV has to wait
  for the app to come back.
- No TLS on the phone's server: the signalling is plain `ws://` on your own LAN,
  exactly like the Node server's default. The video is always DTLS-SRTP.

## Status

The source in this folder is complete and consistent, but it has **not been
compiled, signed or run on hardware here**. Building it and testing it on your
phone and TV happens on your machine; `../docs/INSTALL_AND_TEST.md` is the
script for that.

## Licence

See `LICENSE-NOTE.md`.
