# Licence note

This repository does not ship a `LICENSE` file, so that the owner can pick one
without a placeholder being mistaken for a decision. Until a licence is added,
the default applies: all rights reserved.

## Third-party components

| Component | Licence | Where |
|---|---|---|
| Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`) | Apache-2.0 | Gradle project |
| AndroidX / Jetpack Compose | Apache-2.0 | Google Maven |
| Kotlin standard library and compiler | Apache-2.0 | JetBrains |
| OkHttp | Apache-2.0 | Square |
| Gson | Apache-2.0 | Google |
| ZXing core | Apache-2.0 | ZXing project |
| libwebrtc (`io.github.webrtc-sdk:android`) | BSD-3-Clause | WebRTC project, packaged as an AAR |

Dependencies are consumed as published artifacts; no third-party source is
vendored into this folder, apart from the Gradle wrapper files noted above.

## Suggested next step

If you want the project to be open source, add an `Apache-2.0` or `MIT`
`LICENSE` file at the root of this folder. Both are compatible with every
dependency listed here. Adding a copyright line with your name and the year is
enough; no source file needs a header for either licence to apply.
