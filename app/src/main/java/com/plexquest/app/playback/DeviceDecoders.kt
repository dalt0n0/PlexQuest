package com.plexquest.app.playback

import android.media.MediaCodecInfo
import android.media.MediaCodecList

/** Asks Android which formats this particular headset decodes, rather than keeping a list per model. */
class DeviceDecoders : DecoderSupport {
    private val decoders by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
    }

    private fun find(mime: String): List<MediaCodecInfo> =
        decoders.filter { d -> d.supportedTypes.any { it.equals(mime, ignoreCase = true) } }

    override fun video(codec: String, width: Int, height: Int, bitDepth: Int): Boolean {
        val mime = VIDEO[codec] ?: return false
        // Hardware H.264 decoders are 8-bit only, whatever they advertise.
        if (codec == "h264" && bitDepth > 8) return false
        return find(mime).any { info ->
            val caps = info.getCapabilitiesForType(mime).videoCapabilities ?: return@any false
            // Software decoders advertise 4K but can't keep up with it.
            val fastEnough = info.isHardwareAccelerated || width <= 1920
            fastEnough && (width == 0 || height == 0 || caps.isSizeSupported(width and 1.inv(), height and 1.inv()))
        }
    }

    override fun audio(codec: String): Boolean {
        val c = codec.lowercase()
        if (c.startsWith("pcm")) return true
        val mime = AUDIO[c] ?: return false
        return find(mime).isNotEmpty() || ExtraDecoders.audio(mime)
    }

    private companion object {
        val VIDEO = mapOf(
            "h264" to "video/avc", "hevc" to "video/hevc", "h265" to "video/hevc", "av1" to "video/av01",
            "vp9" to "video/x-vnd.on2.vp9", "vp8" to "video/x-vnd.on2.vp8", "mpeg4" to "video/mp4v-es",
        )
        val AUDIO = mapOf(
            "aac" to "audio/mp4a-latm", "mp3" to "audio/mpeg", "opus" to "audio/opus", "vorbis" to "audio/vorbis",
            "flac" to "audio/flac", "ac3" to "audio/ac3", "eac3" to "audio/eac3", "dca" to "audio/vnd.dts",
            "dts" to "audio/vnd.dts", "truehd" to "audio/true-hd",
        )
    }
}
