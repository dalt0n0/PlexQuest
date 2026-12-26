package com.plexquest.app

import com.plexquest.app.data.Quality
import com.plexquest.app.playback.DecoderSupport
import com.plexquest.app.playback.Delivery
import com.plexquest.app.playback.PlaybackPlanner
import com.plexquest.app.playback.PlaybackPlanner.Request
import com.plexquest.app.plex.ConnectionKind
import com.plexquest.app.plex.Media
import com.plexquest.app.plex.Part
import com.plexquest.app.plex.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPlannerTest {
    private val quest = object : DecoderSupport {
        override fun video(codec: String, width: Int, height: Int, bitDepth: Int) =
            codec == "hevc" || (codec == "h264" && bitDepth == 8)
        override fun audio(codec: String) = codec in setOf("aac", "flac", "opus")
    }
    private val planner = PlaybackPlanner(quest)

    private fun media(
        id: String = "1", video: String = "hevc", height: Int = 2160, container: String = "mkv", bitrate: Int = 30_000,
        audio: List<Stream> = listOf(Stream("a1", Stream.AUDIO, "aac")), subs: List<Stream> = emptyList(),
        picture: Stream = Stream("v", Stream.VIDEO, video),
    ) = Media(id, height = height, width = height * 16 / 9, bitrate = bitrate, container = container, videoCodec = video,
        parts = listOf(Part("p$id", "/library/parts/$id/file", container = container, streams = listOf(picture) + audio + subs)))

    private fun plan(vararg m: Media, change: Request.() -> Request = { this }) =
        planner.plan(Request(m.toList(), Quality.ORIGINAL).change())!!

    @Test fun `plays a supported file untouched`() = assertEquals(Delivery.DIRECT, plan(media()).delivery)

    @Test fun `keeps the picture when only the sound is unsupported`() {
        val p = plan(media(audio = listOf(Stream("a1", Stream.AUDIO, "truehd"))))
        assertEquals(Delivery.CONVERT_AUDIO, p.delivery)
        assertTrue(p.reason!!.contains("TRUEHD"))
    }

    @Test fun `switching to a playable track goes back to direct play`() {
        val m = media(audio = listOf(Stream("a1", Stream.AUDIO, "truehd", selected = true), Stream("a2", Stream.AUDIO, "aac")))
        assertEquals(Delivery.CONVERT_AUDIO, plan(m) { copy(audioId = "a1") }.delivery)
        assertEquals(Delivery.DIRECT, plan(m) { copy(audioId = "a2") }.delivery)
    }

    @Test fun `picks a playable copy of the same track over converting`() {
        fun audio(id: String, codec: String, lang: String, title: String? = null, ch: Int = 6) =
            Stream(id, Stream.AUDIO, codec, languageCode = lang, title = title, channels = ch, selected = codec == "truehd")
        val main = audio("1", "truehd", "eng", ch = 8)
        val p = plan(media(audio = listOf(main, audio("2", "aac", "eng", "Director's commentary"), audio("3", "aac", "fra"), audio("4", "aac", "eng", ch = 2), audio("5", "opus", "eng"))))
        assertEquals(Delivery.DIRECT, p.delivery)
        assertEquals("5", p.audio!!.id)
        val onlyExtras = plan(media(audio = listOf(main, audio("2", "aac", "eng", "Commentary"), audio("3", "aac", "fra"))))
        assertEquals("1", onlyExtras.audio!!.id)
        assertEquals(Delivery.CONVERT_AUDIO, onlyExtras.delivery)
    }

    @Test fun `uses text subtitles instead of burning in the same language`() {
        val pgs = Stream("s1", Stream.SUBTITLE, "pgs", languageCode = "eng", selected = true)
        val srt = Stream("s2", Stream.SUBTITLE, "srt", languageCode = "eng", key = "/s2")
        val m = media(audio = listOf(Stream("a", 2, "truehd")), subs = listOf(pgs, srt))
        assertEquals("s2", plan(m).subtitle!!.id)
        assertEquals(Delivery.CONVERT_AUDIO, plan(m).delivery)
        assertTrue(plan(m) { copy(subtitleId = "s1") }.burnSubtitle)
    }

    @Test fun `ten bit h264 is converted`() =
        assertEquals(Delivery.CONVERT_ALL, plan(media(video = "h264", picture = Stream("v", 1, "h264", bitDepth = 10))).delivery)

    @Test fun `repackages containers the player cannot open`() =
        assertEquals(Delivery.CONVERT_AUDIO, plan(media(container = "avi")).delivery)

    @Test fun `respects the quality limit`() {
        val p = plan(media()) { copy(quality = Quality.P1080_8) }
        assertEquals(Delivery.CONVERT_ALL, p.delivery)
        assertEquals(Quality.P1080_8, p.quality)
    }

    @Test fun `a file under the limit is not converted`() =
        assertEquals(Delivery.DIRECT, plan(media(height = 1080, bitrate = 6_000)) { copy(quality = Quality.P1080_8) }.delivery)

    @Test fun `prefers the version that plays untouched over a sharper one`() {
        val p = plan(media("1", video = "vc1"), media("2", height = 1080))
        assertEquals("2", p.media.id)
        assertEquals(1, p.mediaIndex)
        assertEquals("1", plan(media("1", video = "vc1"), media("2", height = 1080)) { copy(mediaId = "1") }.media.id)
    }

    @Test fun `image subtitles play directly but are burned in when converting`() {
        val pgs = Stream("s1", Stream.SUBTITLE, "pgs", selected = true)
        assertFalse(plan(media(subs = listOf(pgs))).burnSubtitle)
        val converted = plan(media(subs = listOf(pgs), audio = listOf(Stream("a", 2, "dca"))))
        assertTrue(converted.burnSubtitle)
        assertEquals("burning in means re-encoding", Delivery.CONVERT_ALL, converted.delivery)
    }

    @Test fun `text sidecars never need burning in`() {
        val srt = Stream("s1", Stream.SUBTITLE, "srt", key = "/library/streams/9", selected = true)
        val p = plan(media(subs = listOf(srt), audio = listOf(Stream("a", 2, "dca"))))
        assertFalse(p.burnSubtitle)
        assertEquals(Delivery.CONVERT_AUDIO, p.delivery)
    }

    @Test fun `subtitles can be turned off`() {
        val srt = Stream("s1", Stream.SUBTITLE, "srt", selected = true)
        assertNull(plan(media(subs = listOf(srt))) { copy(subtitleId = PlaybackPlanner.NO_SUBTITLE) }.subtitle)
    }

    @Test fun `dolby vision profile 5 is converted but profile 8 is not`() {
        fun dv(profile: Int) = media(picture = Stream("v", 1, "hevc", bitDepth = 10, dolbyVision = true, dolbyVisionProfile = profile))
        assertEquals(Delivery.CONVERT_ALL, plan(dv(5)).delivery)
        assertEquals(Delivery.DIRECT, plan(dv(8)).delivery)
        assertEquals(Delivery.CONVERT_ALL, plan(dv(8)) { copy(convertHdr = true) }.delivery)
    }

    @Test fun `nothing to play gives no plan`() = assertNull(planner.plan(Request(emptyList(), Quality.ORIGINAL)))

    @Test fun `relay connections are held to what plex allows`() {
        assertEquals(Quality.ORIGINAL, PlaybackPlanner.qualityFor(ConnectionKind.LOCAL, Quality.ORIGINAL, Quality.P720_4))
        assertEquals(Quality.P720_4, PlaybackPlanner.qualityFor(ConnectionKind.REMOTE, Quality.ORIGINAL, Quality.P720_4))
        assertEquals(Quality.P480_2, PlaybackPlanner.qualityFor(ConnectionKind.RELAY, Quality.ORIGINAL, Quality.ORIGINAL))
    }
}
