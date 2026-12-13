# Single App Cast - release shrinking rules.

# Gson is used for the signalling envelopes; it reflects on these classes.
-keep class com.singleappcast.core.Envelope { *; }
-keep class com.singleappcast.core.Envelope$* { *; }
-keep class com.singleappcast.core.PairResponse { *; }
-keep class com.singleappcast.core.InfoResponse { *; }
-keep class com.singleappcast.core.InfoResponse$* { *; }
-keep class com.singleappcast.core.DeviceInfo { *; }
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.** { *; }
-dontwarn sun.misc.**

# WebRTC reaches into native code and JNI callbacks.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ZXing
-keep class com.google.zxing.** { *; }

# Compose / Kotlin metadata
-keepclassmembers class kotlin.Metadata { *; }
