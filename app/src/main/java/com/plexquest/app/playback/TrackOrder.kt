package com.plexquest.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi

/**
 * The tracks of one type in the order the file has them. ExoPlayer lists them by the decoder that
 * will play them, so a TrueHD track on the bundled decoder comes after an AC3 track on the headset's
 * own, whichever the file has first. Group ids keep the file's numbering: "1", or "0:1" once
 * subtitle files are merged in.
 */
fun Tracks.inFileOrder(type: Int): List<Tracks.Group> =
    groups.filter { it.type == type }.sortedWith(
        Comparator { a, b ->
            val x = a.place()
            val y = b.place()
            (0 until minOf(x.size, y.size)).map { x[it].compareTo(y[it]) }.firstOrNull { it != 0 } ?: x.size.compareTo(y.size)
        },
    )

@OptIn(UnstableApi::class)
private fun Tracks.Group.place() = mediaTrackGroup.id.split(':').map { it.toIntOrNull() ?: Int.MAX_VALUE }
