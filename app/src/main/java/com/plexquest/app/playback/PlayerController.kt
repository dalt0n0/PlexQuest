@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.plexquest.app.playback

import android.content.Context
import android.net.Uri
import android.view.Surface
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.plexquest.app.data.Prefs
import com.plexquest.app.data.SkipMode
import com.plexquest.app.plex.Chapter
import com.plexquest.app.plex.Marker
import com.plexquest.app.plex.PlexApi
import com.plexquest.app.plex.PlexException
import com.plexquest.app.plex.PlexHttp
import com.plexquest.app.plex.PlexItem
import com.plexquest.app.plex.Stream
import com.plexquest.app.plex.orNull
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerState(
    val item: PlexItem? = null,
    val plan: PlaybackPlan? = null,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val marker: Marker? = null,
    val nextUp: PlexItem? = null,
    val sleepAt: SleepTimer? = null,
    val error: String? = null,
) {
    val active get() = item != null
    val aspect get() = if (videoWidth > 0 && videoHeight > 0) videoWidth.toFloat() / videoHeight else 16f / 9f
    val chapters: List<Chapter> get() = item?.chapters.orEmpty()
}

sealed interface SleepTimer {
    data class At(val minutes: Int, val clockMs: Long) : SleepTimer
    data object EndOfVideo : SleepTimer
}

/**
 * The one player. It outlives the window, so sound can carry on while the window is hidden.
 *
 * Call from the main thread.
 */
class PlayerController(
    private val context: Context,
    private val http: PlexHttp,
    private val prefs: Prefs,
    private val scope: CoroutineScope,
    private val planner: PlaybackPlanner = PlaybackPlanner(DeviceDecoders()),
) {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()
    private val _cues = MutableStateFlow<List<Cue>>(emptyList())
    val cues: StateFlow<List<Cue>> = _cues.asStateFlow()

    private var api: PlexApi? = null
    private var session = ""
    private var loadJob: Job? = null
    private var startJob: Job? = null
    private var tickJob: Job? = null
    private var choices = Choices()
    private var queue: List<PlexItem> = emptyList()
    private var fromStart = false
    private val dismissedMarkers = mutableSetOf<Marker>()
    private var surface: Surface? = null

    private data class Choices(
        val mediaId: String? = null,
        val audioId: String? = null,
        val subtitleId: String? = null,
        val forceConvert: Boolean = false,
    )

    /** Also handed to the media session, which gives the headset's own media controls something to drive. */
    val exo: ExoPlayer by lazy {
        ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(http.client)))
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SEEK_BACK_MS)
            .setSeekForwardIncrementMs(SEEK_FORWARD_MS)
            .build()
            .also { p ->
                p.addListener(Listener())
                surface?.let(p::setVideoSurface)
                scope.launch {
                    prefs.settings.collect {
                        p.volume = it.volume
                        p.setAudioAttributes(MOVIE, /* handleAudioFocus = */ !it.shareSound)
                    }
                }
            }
    }

    // ── Starting and stopping ───────────────────────────────────────────────

    /** Plays [item], then whatever is in [queue]; an episode with no queue leads on to the next one. */
    fun play(api: PlexApi, item: PlexItem, fromStart: Boolean = false, mediaId: String? = null, queue: List<PlexItem> = emptyList()) {
        finishCurrent()
        this.api = api
        this.queue = queue.drop(1)
        this.fromStart = fromStart
        choices = Choices(mediaId = mediaId)
        // The caller's copy is enough to dim the lights while the full record loads.
        _state.value = PlayerState(
            item = item, buffering = true, durationMs = item.duration ?: 0, nextUp = queue.firstOrNull(),
            speed = _state.value.speed, sleepAt = _state.value.sleepAt,
        )
        _position.value = if (fromStart) 0 else item.viewOffset ?: 0
        loadJob = scope.launch {
            try {
                val full = api.item(item.ratingKey)
                _state.update { it.copy(item = full, durationMs = full.duration ?: 0) }
                start(full, if (fromStart) 0 else full.viewOffset ?: 0)
                if (queue.isEmpty() && full.type == "episode") {
                    val next = orNull { api.nextEpisode(full) }
                    _state.update { it.copy(nextUp = next) }
                }
            } catch (e: PlexException) {
                _state.update { it.copy(buffering = false, error = e.message) }
            }
        }
    }

    private fun start(item: PlexItem, fromMs: Long) {
        val api = api ?: return
        val settings = prefs.settings.value
        val plan = planner.plan(
            PlaybackPlanner.Request(
                media = item.media,
                quality = PlaybackPlanner.qualityFor(api.server.kind, settings.quality, settings.remoteQuality),
                convertHdr = settings.convertHdr,
                mediaId = choices.mediaId, audioId = choices.audioId, subtitleId = choices.subtitleId,
                forceConvert = choices.forceConvert,
            ),
        )
        if (plan == null) {
            _state.update { it.copy(buffering = false, error = "There's no video file for this title") }
            return
        }
        endTranscode()
        _state.update {
            it.copy(
                plan = plan, error = null, buffering = true,
                videoWidth = plan.media.width ?: 0, videoHeight = plan.media.height ?: 0,
            )
        }
        session = UUID.randomUUID().toString()

        startJob?.cancel()
        startJob = scope.launch {
            if (plan.delivery != Delivery.DIRECT) {
                // The transcoder reads its track choice from the server's saved selection.
                orNull { api.selectStreams(plan.part.id, plan.audio?.id, plan.subtitle?.id.takeIf { plan.burnSubtitle }) }
            }
            exo.setMediaItem(mediaItem(api, item, plan), fromMs)
            exo.playbackParameters = PlaybackParameters(_state.value.speed)
            exo.prepare()
            exo.play()
            startTicking()
        }
    }

    private fun mediaItem(api: PlexApi, item: PlexItem, plan: PlaybackPlan): MediaItem {
        val sidecars = plan.part.subtitles.filter(PlaybackPlanner::canSideload).map { s ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(api.url(s.key!!).toString()))
                .setId(SIDECAR + s.id)
                .setMimeType(
                    when (s.codec.lowercase()) {
                        "ass", "ssa" -> MimeTypes.TEXT_SSA
                        "vtt", "webvtt" -> MimeTypes.TEXT_VTT
                        else -> MimeTypes.APPLICATION_SUBRIP
                    },
                )
                .setLanguage(s.languageTag ?: s.languageCode)
                .build()
        }
        val builder = MediaItem.Builder().setMediaId(item.ratingKey)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).setArtist(item.grandparentTitle).build())
            .setSubtitleConfigurations(sidecars)
        return if (plan.delivery == Delivery.DIRECT) {
            builder.setUri(api.url(plan.part.key).toString()).build()
        } else {
            builder.setUri(PlaybackPlanner.transcodeUrl(api, item.ratingKey, plan, session))
                .setMimeType(MimeTypes.APPLICATION_M3U8).build()
        }
    }

    /** Ends playback and tells the server where the viewer got to. */
    fun stop() {
        val farewell = finishCurrent()
        val api = api
        _state.value = PlayerState(speed = _state.value.speed)
        _position.value = 0
        // Refresh the library only once the server knows the new position.
        scope.launch { farewell?.join(); api?.forgetAll() }
    }

    private fun finishCurrent(): Job? {
        var farewell: Job? = null
        loadJob?.cancel()
        startJob?.cancel()
        tickJob?.cancel()
        if (_state.value.active && _state.value.plan != null) {
            farewell = report("stopped")
            endTranscode()
            exo.stop()
            exo.clearMediaItems()
        }
        _cues.value = emptyList()
        dismissedMarkers.clear()
        return farewell
    }

    private fun endTranscode() {
        val old = session
        val api = api ?: return
        if (old.isNotEmpty() && _state.value.plan.let { it != null && it.delivery != Delivery.DIRECT }) {
            scope.launch { orNull { api.stopTranscode(old) } }
        }
        session = ""
    }

    // ── Transport ───────────────────────────────────────────────────────────

    fun toggle() = if (exo.isPlaying) pause() else resume()
    fun pause() { if (_state.value.active) exo.pause() }

    fun resume() {
        if (!_state.value.active) return
        if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
        exo.play()
    }

    fun seekTo(ms: Long) {
        val end = _state.value.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = ms.coerceIn(0, end)
        exo.seekTo(target)
        _position.value = target
        updateMarker(target)
    }

    fun seekBy(deltaMs: Long) = seekTo(_position.value + deltaMs)

    fun setSpeed(speed: Float) {
        exo.playbackParameters = PlaybackParameters(speed)
        _state.update { it.copy(speed = speed) }
    }

    fun retry() {
        val item = _state.value.item ?: return
        if (_state.value.plan == null) return play(api ?: return, item, fromStart, choices.mediaId, listOfNotNull(_state.value.nextUp) + queue)
        choices = choices.copy(forceConvert = false)
        start(item, _position.value)
    }

    fun playNext() {
        val next = _state.value.nextUp ?: return
        play(api ?: return, next, fromStart = next.isWatched, queue = queue)
    }

    fun skipMarker() {
        val marker = _state.value.marker ?: return
        dismissedMarkers += marker
        if (marker.type == "credits" && marker.isFinal && _state.value.nextUp != null) playNext()
        else seekTo(marker.endTimeOffset)
    }

    fun setSleepTimer(minutes: Int?) = _state.update {
        it.copy(sleepAt = minutes?.let { m -> SleepTimer.At(m, System.currentTimeMillis() + m * 60_000L) })
    }

    fun sleepAtEnd() = _state.update { it.copy(sleepAt = SleepTimer.EndOfVideo) }

    // ── Tracks and picture ──────────────────────────────────────────────────

    fun chooseAudio(stream: Stream) = rechoose(choices.copy(audioId = stream.id))
    fun chooseSubtitle(stream: Stream?) = rechoose(choices.copy(subtitleId = stream?.id ?: PlaybackPlanner.NO_SUBTITLE))
    fun chooseVersion(mediaId: String) = rechoose(Choices(mediaId = mediaId))

    /** Called when a quality preference changes mid-film. */
    fun replan() = rechoose(choices)

    private fun rechoose(new: Choices) {
        val current = _state.value
        val item = current.item ?: return
        val old = current.plan ?: return
        choices = new
        val settings = prefs.settings.value
        val api = api ?: return
        val plan = planner.plan(
            PlaybackPlanner.Request(
                item.media, PlaybackPlanner.qualityFor(api.server.kind, settings.quality, settings.remoteQuality),
                settings.convertHdr, new.mediaId ?: old.media.id, new.audioId ?: old.audio?.id,
                new.subtitleId ?: old.subtitle?.id ?: PlaybackPlanner.NO_SUBTITLE, new.forceConvert,
            ),
        ) ?: return
        scope.launch { orNull { api.selectStreams(plan.part.id, plan.audio?.id, plan.subtitle?.id) } }

        val sameFile = plan.media.id == old.media.id && plan.delivery == old.delivery && plan.quality == old.quality
        val onlyTracks = sameFile && !plan.burnSubtitle && !old.burnSubtitle &&
            (plan.delivery == Delivery.DIRECT || plan.audio?.id == old.audio?.id)
        choices = choices.copy(
            mediaId = plan.media.id, audioId = plan.audio?.id, subtitleId = plan.subtitle?.id ?: PlaybackPlanner.NO_SUBTITLE,
        )
        if (onlyTracks) {
            _state.update { it.copy(plan = plan) }
            applyTracks(exo.currentTracks)
        } else {
            start(item, _position.value)
        }
    }

    /**
     * Plex lists streams in file order and so does ExoPlayer, so the nth audio stream is the nth
     * audio track. Matching on language alone would confuse commentary with the main mix.
     */
    private fun applyTracks(tracks: Tracks) {
        val plan = _state.value.plan ?: return
        val params = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (plan.delivery == Delivery.DIRECT) {
            val at = plan.part.audio.indexOfFirst { it.id == plan.audio?.id }
            tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.getOrNull(at)?.let {
                params.addOverride(TrackSelectionOverride(it.mediaTrackGroup, 0))
            }
        }
        val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val wanted = plan.subtitle?.takeIf { !plan.burnSubtitle }?.let { s ->
            if (PlaybackPlanner.canSideload(s)) {
                text.firstOrNull { it.getTrackFormat(0).id.orEmpty().endsWith(SIDECAR + s.id) }
            } else {
                val at = plan.part.subtitles.filter { !it.isExternal }.indexOfFirst { it.id == s.id }
                text.filter { SIDECAR !in it.getTrackFormat(0).id.orEmpty() }.getOrNull(at)
            }
        }
        params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, wanted == null)
        if (wanted != null) params.addOverride(TrackSelectionOverride(wanted.mediaTrackGroup, 0))
        val built = params.build()
        if (built != exo.trackSelectionParameters) exo.trackSelectionParameters = built
    }

    // ── Surfaces ────────────────────────────────────────────────────────────

    fun attachSurface(new: Surface) {
        surface = new
        if (_state.value.active) exo.setVideoSurface(new)
    }

    /** Ignored when another screen has already taken over, whichever order the two events arrive in. */
    fun detachSurface(old: Surface?) {
        if (old == null || surface !== old) return
        surface = null
        if (_state.value.active) exo.clearVideoSurface(old)
    }

    // ── Clock ───────────────────────────────────────────────────────────────

    private fun startTicking() {
        surface?.let(exo::setVideoSurface)
        tickJob?.cancel()
        tickJob = scope.launch {
            var sinceReport = 0L
            while (isActive) {
                delay(TICK_MS)
                if (exo.playbackState == Player.STATE_IDLE) continue
                val now = exo.currentPosition
                _position.value = now
                updateMarker(now)
                checkSleepTimer()
                sinceReport += TICK_MS
                if (sinceReport >= REPORT_MS) {
                    sinceReport = 0
                    report(if (exo.isPlaying) "playing" else "paused")
                }
            }
        }
    }

    private fun updateMarker(at: Long) {
        val item = _state.value.item ?: return
        val mode = prefs.settings.value.skipIntros
        val marker = item.markers.firstOrNull {
            (it.type == "intro" || it.type == "credits") && it !in dismissedMarkers && at in it.startTimeOffset until it.endTimeOffset - 1_000
        }.takeIf { mode != SkipMode.OFF }
        if (marker != _state.value.marker) _state.update { it.copy(marker = marker) }
        if (marker != null && mode == SkipMode.AUTO && exo.isPlaying) skipMarker()
    }

    private fun checkSleepTimer() {
        val timer = _state.value.sleepAt as? SleepTimer.At ?: return
        if (System.currentTimeMillis() >= timer.clockMs) {
            pause()
            _state.update { it.copy(sleepAt = null) }
        }
    }

    private fun report(state: String): Job? {
        val api = api ?: return null
        val item = _state.value.item ?: return null
        val at = _position.value
        val length = _state.value.durationMs
        val id = session
        return scope.launch { orNull { api.reportTimeline(item, state, at, length, id) } }
    }

    private inner class Listener : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(playing = isPlaying) }
            if (_state.value.active && exo.playbackState == Player.STATE_READY) report(if (isPlaying) "playing" else "paused")
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update {
                it.copy(
                    buffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = exo.duration.takeIf { d -> d != C.TIME_UNSET && d > 0 } ?: it.durationMs,
                )
            }
            if (playbackState == Player.STATE_ENDED) onEnded()
        }

        override fun onVideoSizeChanged(size: VideoSize) {
            if (size.width > 0 && size.height > 0) {
                val width = (size.width * size.pixelWidthHeightRatio).toInt()
                _state.update { it.copy(videoWidth = width, videoHeight = size.height) }
            }
        }

        override fun onTracksChanged(tracks: Tracks) = applyTracks(tracks)
        override fun onCues(cueGroup: CueGroup) { _cues.value = cueGroup.cues }

        override fun onPlayerError(error: PlaybackException) {
            val item = _state.value.item ?: return
            if (_state.value.plan?.delivery != Delivery.CONVERT_ALL) {
                choices = choices.copy(forceConvert = true)
                start(item, _position.value)
            } else {
                _state.update { it.copy(buffering = false, error = "Playback stopped: ${describe(error)}") }
            }
        }
    }

    private fun onEnded() {
        val s = _state.value
        when {
            s.sleepAt == SleepTimer.EndOfVideo -> _state.update { it.copy(sleepAt = null) }
            s.nextUp != null && prefs.settings.value.autoPlayNext -> playNext()
            else -> stop()
        }
    }

    private fun describe(e: PlaybackException) = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "the connection to your server dropped"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "your server refused to convert this file"
        else -> "this file can't be played (${e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')})"
    }

    companion object {
        private val MOVIE = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        const val SEEK_BACK_MS = 10_000L
        const val SEEK_FORWARD_MS = 30_000L
        private const val TICK_MS = 250L
        private const val REPORT_MS = 10_000L
        private const val SIDECAR = "sidecar:"
    }
}
