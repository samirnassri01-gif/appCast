# Dependencies

Every version here is pinned in `gradle/libs.versions.toml` and nothing is
declared that no source file uses. All of them are on Maven Central or
Google's Maven repository; no private repositories are needed.

## Build plugins

| Plugin | Version | Why |
|---|---|---|
| `com.android.application` (AGP) | 8.7.3 | Builds the APK; supports compileSdk 35 |
| `org.jetbrains.kotlin.android` | 2.0.21 | Kotlin compiler for Android |
| `org.jetbrains.kotlin.plugin.compose` | 2.0.21 | Compose compiler, required with Kotlin 2.x |

Gradle itself is 8.9 (`gradle/wrapper/gradle-wrapper.properties`), which is the
version AGP 8.7 requires. JDK 17.

## Runtime libraries

| Library | Version | Why it is in the app |
|---|---|---|
| `androidx.core:core-ktx` | 1.15.0 | `edit {}` preference helper, `ContextCompat`, `ServiceCompat.startForeground`, `startForegroundService` |
| `androidx.activity:activity-compose` | 1.9.3 | `ComponentActivity`, `setContent`, `rememberLauncherForActivityResult` (screen-capture consent, camera permission, notifications) |
| `androidx.compose:compose-bom` | 2024.10.01 | Aligns all Compose artifacts on one tested set of versions |
| `androidx.compose.ui:ui` | via BOM (1.7.4) | Compose runtime and layout |
| `androidx.compose.ui:ui-graphics` | via BOM | Colours, shapes, the brush used by the dark theme |
| `androidx.compose.ui:ui-tooling-preview` | via BOM | `@Preview` support |
| `androidx.compose.ui:ui-tooling` | via BOM (debug only) | Layout inspector for Compose |
| `androidx.compose.material3:material3` | via BOM (1.3.0) | Buttons, text fields, surfaces, typography |
| `androidx.lifecycle:lifecycle-runtime-ktx` | 2.8.7 | Lifecycle-aware coroutine scopes |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.8.7 | `collectAsStateWithLifecycle` in every screen |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | 2.8.7 | `viewModel()` inside Compose, `AndroidViewModel` |
| `androidx.camera:camera-core` | 1.4.0 | `Preview`, `ImageAnalysis` for the QR scanner |
| `androidx.camera:camera-camera2` | 1.4.0 | Camera2 backend behind CameraX |
| `androidx.camera:camera-lifecycle` | 1.4.0 | Binds the camera to the activity lifecycle |
| `androidx.camera:camera-view` | 1.4.0 | `PreviewView` host for the preview surface |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.9.0 | Discovery, pairing and reconnection coroutines on the main dispatcher |
| `com.squareup.okhttp3:okhttp` | 4.12.0 | The WebSocket signalling client and the small pairing HTTP client |
| `com.google.code.gson:gson` | 2.11.0 | JSON envelopes and the `/api/*` request/response models |
| `io.github.webrtc-sdk:android` | 125.6422.07 | Prebuilt WebRTC (libwebrtc M125): peer connection, H.264 encoder, DTLS-SRTP, data channels |
| `com.google.zxing:core` | 3.5.3 | Decodes the pairing QR the TV shows, so the PIN need not be typed |

Not included on purpose: no DI framework (one Application-scoped controller is
enough), no navigation library (six screens, one sealed class), no Retrofit
(three endpoints), no Firebase or analytics, no image loader.

## Notes

- `io.github.webrtc-sdk:android` is the maintained Maven Central build of
  libwebrtc. The capture code uses `SurfaceTextureHelper.createTextureBuffer`
  with a `float[]` transform matrix, which is the signature in recent
  milestones (roughly M110 and later). If you pin an older AAR, that one call
  takes a `android.graphics.Matrix` instead — change it in
  `ScreenShareCapturer.onTextureFrameAvailable`.
- `com.google.zxing:core` is the decoder only; the camera preview comes from
  CameraX.
- `gradle/wrapper/gradle-wrapper.jar` is the official Gradle 8.9 wrapper
  (Apache-2.0), committed so `./gradlew` works on a fresh clone.
