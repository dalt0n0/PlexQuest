package com.plexquest.app.ui

import android.text.Spanned
import android.text.style.StyleSpan
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.text.Cue

/**
 * Draws subtitles over the area the picture covers. The outline keeps them readable without a box,
 * which would glow against a dark scene.
 */
@Composable
fun Subtitles(modifier: Modifier = Modifier) {
    val graph = LocalGraph.current
    val cues by graph.player.cues.collectAsState()
    val settings by graph.prefs.settings.collectAsState()
    SubtitleCues(cues, settings.subtitleScale, modifier)
}

@Composable
fun SubtitleCues(cues: List<Cue>, scale: Float, modifier: Modifier = Modifier) = BoxWithConstraints(modifier) {
    val size = with(LocalDensity.current) { (maxHeight * .055f * scale).toSp() }
    val style = MaterialTheme.typography.titleLarge.copy(fontSize = size, lineHeight = size * 1.25f, textAlign = TextAlign.Center)
    val outline = with(LocalDensity.current) { size.toPx() * .16f }
    cues.filter { it.bitmap != null }.forEach { Picture(it, maxWidth, maxHeight) }
    val (top, bottom) = cues.filter { !it.text.isNullOrBlank() }.partition { it.lineType == Cue.LINE_TYPE_FRACTION && it.line != Cue.DIMEN_UNSET && it.line < .4f }
    listOf(top to Alignment.TopCenter, bottom to Alignment.BottomCenter).forEach { (group, edge) ->
        Column(Modifier.align(edge).fillMaxWidth(.86f).padding(vertical = maxHeight * .06f), horizontalAlignment = Alignment.CenterHorizontally) {
            group.forEach { cue ->
                val text = cue.text!!.styled()
                Box {
                    Text(text, color = Color(0xE6000000), style = style.copy(drawStyle = Stroke(outline, join = StrokeJoin.Round)))
                    Text(text, color = Tone.Cream, style = style)
                }
            }
        }
    }
}

/** Disc subtitles arrive as pictures with their place on the frame given as fractions. */
@Composable
private fun BoxScope.Picture(cue: Cue, width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp) {
    val bitmap = cue.bitmap ?: return
    val w = width * (if (cue.size == Cue.DIMEN_UNSET) .7f else cue.size)
    val h = w * (bitmap.height.toFloat() / bitmap.width)
    fun shift(anchor: Int) = when (anchor) { Cue.ANCHOR_TYPE_MIDDLE -> .5f; Cue.ANCHOR_TYPE_END -> 1f; else -> 0f }
    val x = if (cue.position == Cue.DIMEN_UNSET) (width - w) / 2 else width * cue.position - w * shift(cue.positionAnchor)
    val y = if (cue.line == Cue.DIMEN_UNSET) height * .92f - h else height * cue.line - h * shift(cue.lineAnchor)
    Image(bitmap.asImageBitmap(), null, Modifier.align(Alignment.TopStart).offset(x, y).width(w), contentScale = ContentScale.FillWidth)
}

private fun CharSequence.styled(): AnnotatedString = buildAnnotatedString {
    append(this@styled.toString())
    (this@styled as? Spanned)?.getSpans(0, length, StyleSpan::class.java)?.forEach { span ->
        val italic = span.style and android.graphics.Typeface.ITALIC != 0
        val bold = span.style and android.graphics.Typeface.BOLD != 0
        addStyle(
            SpanStyle(fontStyle = if (italic) FontStyle.Italic else null, fontWeight = if (bold) FontWeight.Bold else null),
            this@styled.getSpanStart(span), this@styled.getSpanEnd(span),
        )
    }
}
