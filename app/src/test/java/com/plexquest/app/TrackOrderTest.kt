package com.plexquest.app

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import com.plexquest.app.playback.inFileOrder
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TrackOrderTest {
    private fun group(id: String, mime: String) = Tracks.Group(
        TrackGroup(id, Format.Builder().setSampleMimeType(mime).build()),
        false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false),
    )

    private fun Tracks.sound() = inFileOrder(C.TRACK_TYPE_AUDIO).map { it.mediaTrackGroup.id }

    @Test fun `a track on the bundled decoder keeps its place in the file`() {
        val listed = Tracks(listOf(group("0", MimeTypes.VIDEO_H265), group("2", MimeTypes.AUDIO_AC3), group("1", MimeTypes.AUDIO_TRUEHD)))
        assertEquals(listOf("1", "2"), listed.sound())
    }

    @Test fun `numbers sort as numbers, also with subtitle files merged in`() {
        val listed = Tracks(listOf(group("0:10", MimeTypes.AUDIO_AC3), group("0:9", MimeTypes.AUDIO_DTS), group("0:2", MimeTypes.AUDIO_TRUEHD)))
        assertEquals(listOf("0:2", "0:9", "0:10"), listed.sound())
    }
}
