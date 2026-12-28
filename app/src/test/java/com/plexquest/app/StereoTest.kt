package com.plexquest.app

import com.plexquest.app.playback.Frame
import com.plexquest.app.playback.Stereo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StereoTest {
    @Test fun `recognises 3d files by name and leaves the SBS channel alone`() {
        assertEquals(Stereo.SIDE_BY_SIDE, Stereo.detect("/films/Harbour Lights (2013) 3D.H-SBS.1080p.mkv"))
        assertEquals(Stereo.SIDE_BY_SIDE, Stereo.detect("D:\\films\\Salt.HSBS.mkv"))
        assertEquals(Stereo.TOP_BOTTOM, Stereo.detect("/films/Salt.3D.HOU.mkv"))
        assertEquals(Stereo.OFF, Stereo.detect("/tv/Tideline.S01E02.SBS.WEB.mkv"))
        assertEquals(Stereo.OFF, Stereo.detect("/3D SBS films/Salt.mkv"))
        assertEquals(Stereo.OFF, Stereo.detect(null))
    }

    @Test fun `whole picture leaves bars and never overflows`() {
        val f = Frame.of(1000f, 1000f, 2f, Stereo.OFF, fill = false)
        assertEquals(Frame(1000f, 500f, 1000f, 500f, 0f, 0f), f)
    }

    @Test fun `filling covers the window and crops evenly`() {
        val f = Frame.of(1000f, 1000f, 2f, Stereo.OFF, fill = true)
        assertEquals(Frame(1000f, 1000f, 2000f, 1000f, -500f, 0f), f)
    }

    @Test fun `3d shows the left or top eye only`() {
        val side = Frame.of(1600f, 900f, 16f / 9, Stereo.SIDE_BY_SIDE, fill = false)
        assertEquals(1600f, side.width, 1f); assertEquals(3200f, side.surfaceWidth, 1f); assertEquals(0f, side.x, .1f)
        val full = Frame.of(1600f, 900f, 32f / 9, Stereo.SIDE_BY_SIDE, fill = false)
        assertEquals(900f, full.height, 1f); assertEquals(3200f, full.surfaceWidth, 1f)
        val top = Frame.of(1600f, 900f, 16f / 9, Stereo.TOP_BOTTOM, fill = false)
        assertEquals(1800f, top.surfaceHeight, 1f); assertEquals(0f, top.y, .1f)
        assertTrue(Frame.of(500f, 900f, 16f / 9, Stereo.SIDE_BY_SIDE, fill = true).x < 0)
    }
}
