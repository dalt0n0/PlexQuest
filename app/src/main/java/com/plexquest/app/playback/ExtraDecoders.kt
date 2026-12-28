package com.plexquest.app.playback

/**
 * The optional FFmpeg audio decoder (see scripts/build-audio-decoders.sh). Looked up by name so that
 * PlexQuest builds and runs without it; the server then converts TrueHD and DTS instead.
 */
object ExtraDecoders {
    private val supports by lazy {
        runCatching {
            val library = Class.forName("androidx.media3.decoder.ffmpeg.FfmpegLibrary")
            if (library.getMethod("isAvailable").invoke(null) == true) library.getMethod("supportsFormat", String::class.java) else null
        }.getOrNull()
    }

    fun audio(mime: String): Boolean = runCatching { supports?.invoke(null, mime) == true }.getOrDefault(false)
}
