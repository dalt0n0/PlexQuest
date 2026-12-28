package com.plexquest.app.playback

import com.plexquest.app.data.Quality
import com.plexquest.app.plex.ConnectionKind
import com.plexquest.app.plex.Media
import com.plexquest.app.plex.Part
import com.plexquest.app.plex.PlexApi
import com.plexquest.app.plex.Stream

/** What this headset's chips can decode. */
interface DecoderSupport {
    fun video(codec: String, width: Int, height: Int, bitDepth: Int): Boolean
    fun audio(codec: String): Boolean
}

enum class Delivery {
    /** The file as it is. */
    DIRECT,
    /** Original picture, converted sound: cheap for the server and lossless to look at. */
    CONVERT_AUDIO,
    /** The server re-encodes the picture. */
    CONVERT_ALL,
}

data class PlaybackPlan(
    val delivery: Delivery,
    val media: Media,
    val mediaIndex: Int,
    val part: Part,
    val audio: Stream?,
    val subtitle: Stream?,
    /** Set when the server must draw subtitles into the picture. */
    val burnSubtitle: Boolean = false,
    val quality: Quality = Quality.ORIGINAL,
    val reason: String? = null,
) {
    val summary: String
        get() {
            val picture = listOfNotNull(media.resolutionLabel, media.videoCodec?.uppercase(), "HDR".takeIf { part.video?.isHdr == true })
                .joinToString(" ")
            return when (delivery) {
                Delivery.DIRECT -> "Direct play, $picture"
                Delivery.CONVERT_AUDIO -> "Original picture, converted sound, $picture"
                Delivery.CONVERT_ALL -> "Converted by your server, ${PlaybackPlanner.converted(quality).label}"
            }
        }
}

class PlaybackPlanner(private val decoders: DecoderSupport) {

    data class Request(
        val media: List<Media>,
        val quality: Quality,
        val convertHdr: Boolean = false,
        val mediaId: String? = null,
        val audioId: String? = null,
        /** null keeps the server's choice, [NO_SUBTITLE] turns them off. */
        val subtitleId: String? = null,
        /** Set after direct play failed, to stop trying it. */
        val forceConvert: Boolean = false,
    )

    fun plan(request: Request): PlaybackPlan? {
        val options = request.media.withIndex()
            .filter { (_, m) -> m.parts.isNotEmpty() && (request.mediaId == null || m.id == request.mediaId) }
            .map { (i, m) -> planFor(request, m, i) }
        // With several versions of a film, prefer one that plays untouched, then the sharpest.
        return options.minWithOrNull(compareBy<PlaybackPlan> { it.delivery }.thenByDescending { it.media.height ?: 0 })
    }

    private fun planFor(r: Request, media: Media, index: Int): PlaybackPlan {
        val part = media.parts.first()
        val usual = part.audio.firstOrNull { it.selected } ?: part.audio.firstOrNull { it.isDefault } ?: part.audio.firstOrNull()
        val audio = part.audio.firstOrNull { it.id == r.audioId } ?: playableTwin(usual, part.audio) ?: usual
        val chosen = when (r.subtitleId) {
            NO_SUBTITLE -> null
            null -> part.subtitles.firstOrNull { it.selected }
            else -> part.subtitles.firstOrNull { it.id == r.subtitleId }
        }

        val pictureProblem = pictureProblem(r, media, part)
        val soundProblem = audio != null && !decoders.audio(audio.codec)
        val delivery = when {
            r.forceConvert || pictureProblem != null -> Delivery.CONVERT_ALL
            soundProblem || !canOpen(media, part) -> Delivery.CONVERT_AUDIO
            else -> Delivery.DIRECT
        }
        // Drawing subtitles into the picture is the heaviest job a server gets, so avoid it if the same words exist as text.
        val subtitle = if (chosen != null && r.subtitleId == null && delivery != Delivery.DIRECT && !canSideload(chosen)) {
            part.subtitles.firstOrNull { canSideload(it) && it.languageCode == chosen.languageCode && it.forced == chosen.forced } ?: chosen
        } else chosen
        // A converted stream carries no subtitle tracks: fetch text sidecars separately, burn in the rest.
        val burn = subtitle != null && delivery != Delivery.DIRECT && !canSideload(subtitle)
        return PlaybackPlan(
            // Drawing on the picture means re-encoding it.
            delivery = if (burn) Delivery.CONVERT_ALL else delivery,
            media = media, mediaIndex = index, part = part, audio = audio, subtitle = subtitle, burnSubtitle = burn,
            quality = r.quality,
            reason = pictureProblem ?: when {
                r.forceConvert -> "The original file wouldn't play here"
                audio != null && usual != null && r.audioId == null && audio.id != usual.id ->
                    "Using the ${audio.codec.uppercase()} track because the headset can't decode ${usual.codec.uppercase()}"
                soundProblem -> "The headset can't decode ${audio!!.codec.uppercase()} sound"
                else -> null
            },
        )
    }

    /** Discs usually carry a simpler copy of a TrueHD or DTS track, which spares the server any work. */
    private fun playableTwin(usual: Stream?, all: List<Stream>): Stream? {
        if (usual == null || decoders.audio(usual.codec)) return null
        fun extra(s: Stream) = listOfNotNull(s.title, s.displayTitle, s.extendedDisplayTitle).any { t -> EXTRAS.any { it in t.lowercase() } }
        return all.filter { decoders.audio(it.codec) && it.languageCode == usual.languageCode && extra(it) == extra(usual) }.maxByOrNull { it.channels ?: 0 }
    }

    private fun pictureProblem(r: Request, media: Media, part: Part): String? {
        val video = part.video
        val codec = (video?.codec ?: media.videoCodec ?: return "Unknown video format").lowercase()
        val height = media.height ?: 0
        return when {
            r.quality.kbps != null && ((media.bitrate ?: 0) > r.quality.kbps || height > r.quality.maxHeight * 11 / 10) ->
                "Over your quality limit"
            // Profile 5 has no ordinary HDR layer and shows as green and purple without a Dolby decoder.
            video?.dolbyVisionProfile == 5 -> "Dolby Vision profile 5 needs converting"
            r.convertHdr && video?.isHdr == true -> "Converting HDR to standard colour"
            !decoders.video(codec, media.width ?: 0, height, video?.bitDepth ?: 8) -> "The headset can't decode ${codec.uppercase()} video"
            else -> null
        }
    }

    private fun canOpen(media: Media, part: Part) = (part.container ?: media.container)?.lowercase() in CONTAINERS

    companion object {
        const val NO_SUBTITLE = "0"
        private val EXTRAS = listOf("comment", "descri", "isolated")
        private val CONTAINERS = setOf("mkv", "webm", "mp4", "m4v", "mov", "mpegts", "ts", "m2ts")
        private val SIDECARS = setOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt")

        fun canSideload(s: Stream) = s.isExternal && s.codec.lowercase() in SIDECARS

        /** Limits apply to connections that leave the house separately from local ones. */
        fun qualityFor(kind: ConnectionKind, home: Quality, away: Quality) = when (kind) {
            ConnectionKind.LOCAL -> home
            ConnectionKind.REMOTE -> away
            // Plex caps its relay at 2 Mbps, so asking for more only causes stalls.
            ConnectionKind.RELAY -> Quality.P480_2
        }

        /** Few home servers can re-encode 4K as fast as it plays, and a window rarely shows the difference. */
        fun converted(q: Quality) = if (q == Quality.ORIGINAL) Quality.P1080_20 else q

        fun transcodeUrl(api: PlexApi, ratingKey: String, plan: PlaybackPlan, session: String, fromMs: Long = 0): String {
            val keepPicture = plan.delivery == Delivery.CONVERT_AUDIO
            val q = converted(plan.quality)
            val height = q.maxHeight.coerceAtMost(2160)
            // fMP4 rather than MPEG-TS so that HEVC and AV1 originals can be passed through untouched.
            val profile = "add-transcode-target(type=videoProfile&context=streaming&protocol=hls&container=mp4" +
                "&videoCodec=${if (keepPicture) "h264,hevc,av1,vp9" else "h264"}&audioCodec=aac,opus,ac3,eac3&replace=true)" +
                "+add-limitation(scope=videoAudioCodec&scopeName=aac&type=upperBound&name=audio.channels&value=6)"
            return api.url(
                "video/:/transcode/universal/start.m3u8",
                "path" to "/library/metadata/$ratingKey",
                "mediaIndex" to plan.mediaIndex, "partIndex" to 0,
                "protocol" to "hls", "fastSeek" to 1, "copyts" to 1,
                // Start converting where the viewer will start watching, not at the beginning.
                "offset" to fromMs / 1000,
                "directPlay" to 0,
                "directStream" to if (keepPicture) 1 else 0,
                "directStreamAudio" to 0,
                "maxVideoBitrate" to if (keepPicture) null else q.kbps,
                "videoQuality" to if (keepPicture) null else 100,
                "videoResolution" to if (keepPicture) null else "${height * 16 / 9}x$height",
                "subtitles" to if (plan.burnSubtitle) "burn" else "none",
                "location" to if (api.server.kind == ConnectionKind.LOCAL) "lan" else "wan",
                "session" to session,
                "X-Plex-Session-Identifier" to session,
                "X-Plex-Client-Profile-Name" to "generic",
                "X-Plex-Client-Profile-Extra" to profile,
            ).toString()
        }
    }
}
