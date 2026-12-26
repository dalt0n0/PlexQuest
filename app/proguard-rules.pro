# kotlinx.serialization, OkHttp, Coil, Media3 and Compose all ship their own rules.
# OkHttp probes for these optional TLS providers, which PlexQuest does not include.
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
