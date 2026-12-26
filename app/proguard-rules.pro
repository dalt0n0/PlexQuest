# kotlinx.serialization, OkHttp, Coil, Media3 and Compose all ship their own rules.
# OkHttp probes for these optional TLS providers, which PlexQuest does not include.
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# The optional TrueHD and DTS decoder is found by name; see ExtraDecoders.
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-dontwarn androidx.media3.decoder.ffmpeg.**
