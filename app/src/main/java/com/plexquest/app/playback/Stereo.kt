package com.plexquest.app.playback

/** How a 3D file packs its two pictures into one frame. A flat window only ever wants one of them. */
enum class Stereo(val label: String) {
    OFF("Not 3D"), SIDE_BY_SIDE("Side by side"), TOP_BOTTOM("Top and bottom");

    /** The shape of one eye's picture. Most files squash each eye to half size, which this undoes. */
    fun eye(aspect: Float): Float = when (this) {
        OFF -> aspect
        SIDE_BY_SIDE -> if (aspect > 2.6f) aspect / 2 else aspect
        TOP_BOTTOM -> if (aspect < 1.25f) aspect * 2 else aspect
    }

    companion object {
        /** Goes by file name, the only place this is recorded. "SBS" alone is also a TV channel, so it needs "3D" beside it. */
        fun detect(file: String?): Stereo {
            val words = file.orEmpty().substringAfterLast('/').substringAfterLast('\\').lowercase().split(Regex("[^a-z0-9]+")).toSet()
            val is3d = "3d" in words
            return when {
                "hsbs" in words || "fsbs" in words || is3d && "sbs" in words -> SIDE_BY_SIDE
                "htab" in words || "hou" in words && is3d || is3d && ("ou" in words || "tab" in words) -> TOP_BOTTOM
                else -> OFF
            }
        }
    }
}

/** Where the picture goes: a visible frame, and the video surface placed within it, possibly hanging over the edges. */
data class Frame(val width: Float, val height: Float, val surfaceWidth: Float, val surfaceHeight: Float, val x: Float, val y: Float) {
    companion object {
        fun of(width: Float, height: Float, aspect: Float, stereo: Stereo, fill: Boolean): Frame {
            val eye = stereo.eye(aspect)
            val eyeWidth = if (fill) maxOf(width, height * eye) else minOf(width, height * eye)
            val eyeHeight = eyeWidth / eye
            val w = if (fill) width else eyeWidth
            val h = if (fill) height else eyeHeight
            return Frame(
                w, h,
                if (stereo == Stereo.SIDE_BY_SIDE) eyeWidth * 2 else eyeWidth,
                if (stereo == Stereo.TOP_BOTTOM) eyeHeight * 2 else eyeHeight,
                (w - eyeWidth) / 2, (h - eyeHeight) / 2,
            )
        }
    }
}
