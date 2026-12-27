@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.plexquest.app.playback

import android.content.Context
import android.net.Uri
import android.util.Log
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
    /** Lined up by hand; survives starting something else. */
    val queue: List<PlexItem> = emptyList(),
    /** What is left of the playlist or season being played. */
    val rest: List<PlexItem> = emptyList(),
    /** The next episode of the same show, for when nothing else is lined up. */
    val following: PlexItem? = null,
    val stereo: Stereo = Stereo.OFF,
    val sleepAt: SleepTimer? = null,
    val error: String? = null,
    /** The server is falling behind because it has to draw subtitles into the picture. */
    val subtitlesTooSlow: Boolean = false,
) {
    val active get() = item != null
    val upcoming get() = queue + rest
    val nextUp: PlexItem? get() = queue.firstOrNull() ?: rest.firstOrNull() ?: following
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
    private var stalledFor = 0L
    private var interruptions = 0
    private var expectLoading = true
    private var loadJob: Job? = null
    private var startJob: Job? = null
    private var tickJob: Job? = null
    private var choices = Choices()
    private var stereo: Stereo? = null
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
        ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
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

    /** Plays [item], then anything lined up by hand, then [rest], then the next episode of the same show. */
    fun play(api: PlexApi, item: PlexItem, fromStart: Boolean = false, mediaId: String? = null, rest: List<PlexItem> = emptyList()) {
        finishCurrent()
        this.api = api
        stereo = null
        this.fromStart = fromStart
        choices = Choices(mediaId = mediaId)
        // The caller's copy is enough to dim the lights while the full record loads.
        _state.value = PlayerState(
            item = item, buffering = true, durationMs = item.duration ?: 0, queue = _state.value.queue, rest = rest,
            speed = _state.value.speed, sleepAt = _state.value.sleepAt,
        )
        _position.value = if (fromStart) 0 else item.viewOffset ?: 0
        loadJob = scope.launch {
            try {
                val full = api.item(item.ratingKey)
                _state.update { it.copy(item = full, durationMs = full.duration ?: 0) }
                start(full, if (fromStart) 0 else full.viewOffset ?: 0)
                if (full.type == "episode") {
                    val next = orNull { api.nextEpisode(full) }
                    _state.update { it.copy(following = next) }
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
                plan = plan, error = null, buffering = true, subtitlesTooSlow = false,
                stereo = stereo ?: Stereo.detect(plan.part.file),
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
            Log.i(TAG, "start ${plan.delivery} at ${fromMs / 1000}s: ${plan.part.container} ${plan.media.height}p ${plan.media.videoCodec}/${plan.audio?.codec}/${plan.subtitle?.codec}, ${api.server.kind}, ${plan.reason}; sound ${plan.part.audio.map { it.codec + "/" + it.languageCode }}, text ${plan.part.subtitles.count(PlaybackPlanner::canSideload)} of ${plan.part.subtitles.size}")
            stalledFor = 0
            interruptions = 0
            expectLoading = true
            exo.setMediaItem(mediaItem(api, item, plan, fromMs), fromMs)
            exo.playbackParameters = PlaybackParameters(_state.value.speed)
            exo.prepare()
            exo.play()
            startTicking()
        }
    }

    private fun mediaItem(api: PlexApi, item: PlexItem, plan: PlaybackPlan, fromMs: Long): MediaItem {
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
            builder.setUri(PlaybackPlanner.transcodeUrl(api, item.ratingKey, plan, session, fromMs))
                .setMimeType(MimeTypes.APPLICATION_M3U8).build()
        }
    }

    /** Ends playback and tells the server where the viewer got to. */
    /** The returned job ends once the server has been told where the viewer got to. */
    fun stop(): Job {
        val farewell = finishCurrent()
        val api = api
        _state.value = PlayerState(speed = _state.value.speed)
        _position.value = 0
        // Refresh the library only once the server knows the new position.
        return scope.launch { farewell?.join(); api?.forgetAll() }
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
        expectLoading = true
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
        if (_state.value.plan == null) return play(api ?: return, item, fromStart, choices.mediaId, _state.value.rest)
        choices = choices.copy(forceConvert = false)
        start(item, _position.value)
    }

    fun playNext() {
        val s = _state.value
        if (s.upcoming.isNotEmpty()) return playUpcoming(0)
        val next = s.following ?: return
        play(api ?: return, next, fromStart = next.isWatched)
    }

    // ── Up Next ─────────────────────────────────────────────────────────────

    fun lineUp(items: List<PlexItem>, first: Boolean) = _state.update {
        if (it.active) it.copy(queue = if (first) items + it.queue else it.queue + items) else it
    }

    /** Jumps to a title in [PlayerState.upcoming]. Skipping ahead in a playlist leaves the skipped part behind. */
    fun playUpcoming(at: Int) {
        val s = _state.value
        val item = s.upcoming.getOrNull(at) ?: return
        val inQueue = at < s.queue.size
        if (inQueue) _state.update { it.copy(queue = s.queue.without(at)) }
        play(api ?: return, item, fromStart = item.isWatched, rest = if (inQueue) s.rest else s.rest.drop(at - s.queue.size + 1))
    }

    fun removeUpcoming(at: Int) = _state.update {
        if (at < it.queue.size) it.copy(queue = it.queue.without(at)) else it.copy(rest = it.rest.without(at - it.queue.size))
    }

    fun moveToFront(at: Int) {
        val item = _state.value.upcoming.getOrNull(at) ?: return
        removeUpcoming(at)
        lineUp(listOf(item), first = true)
    }

    fun clearUpcoming() = _state.update { it.copy(queue = emptyList(), rest = emptyList()) }

    private fun <T> List<T>.without(at: Int) = filterIndexed { i, _ -> i != at }

    // ── Choices ─────────────────────────────────────────────────────────────

    fun setStereo(new: Stereo) {
        stereo = new
        _state.update { it.copy(stereo = new) }
    }

    /** Has the server fetch [found], waits for it to arrive, then switches to it. Throws [PlexException] with the reason if it can't. */
    suspend fun addSubtitle(found: Stream) {
        val api = api ?: return
        val item = _state.value.item ?: return
        val plan = _state.value.plan ?: return
        api.addSubtitle(item.ratingKey, found.key ?: return)
        val before = plan.part.subtitles.map { it.id }.toSet()
        repeat(12) {
            delay(1_000)
            val fresh = api.item(item.ratingKey)
            val new = fresh.media.flatMap { it.parts }.firstOrNull { it.id == plan.part.id }?.subtitles?.firstOrNull { it.id !in before }
            if (new != null) {
                // The viewer may have moved on to something else while the server was busy.
                if (_state.value.item?.ratingKey != item.ratingKey) return
                _state.update { it.copy(item = fresh) }
                choices = choices.copy(mediaId = plan.media.id, audioId = plan.audio?.id, subtitleId = new.id)
                scope.launch { orNull { api.selectStreams(plan.part.id, plan.audio?.id, new.id) } }
                start(fresh, _position.value)
                return
            }
        }
        throw PlexException("Your server didn't add those subtitles. Try another one.")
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
     * Plex lists streams in file order, so the nth audio stream is the nth audio track of the file.
     * Matching on language alone would confuse commentary with the main mix.
     */
    private fun applyTracks(tracks: Tracks) {
        val plan = _state.value.plan ?: return
        val params = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (plan.delivery == Delivery.DIRECT) {
            val at = plan.part.audio.indexOfFirst { it.id == plan.audio?.id }
            tracks.inFileOrder(C.TRACK_TYPE_AUDIO).getOrNull(at)?.let {
                params.addOverride(TrackSelectionOverride(it.mediaTrackGroup, 0))
            }
        }
        val text = tracks.inFileOrder(C.TRACK_TYPE_TEXT)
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
        tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }?.let {
            Log.i(TAG, "sound track in use: ${it.getTrackFormat(0).sampleMimeType}")
        }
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
                if (exo.playbackState == Player.STATE_BUFFERING) {
                    stalledFor += TICK_MS
                    if (stalledFor >= STALL_MS) { onStalled(); continue }
                } else stalledFor = 0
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

    /** Waiting forever looks like a crash, so try the other way of playing and then say what happened. */
    private fun onStalled() {
        stalledFor = 0
        Log.w(TAG, "stalled as ${_state.value.plan?.delivery}, buffered ${exo.totalBufferedDuration} ms")
        fallBack("Your server took too long to send this video")
    }

    private fun fallBack(message: String) {
        val item = _state.value.item ?: return
        if (_state.value.plan?.delivery != Delivery.CONVERT_ALL) {
            choices = choices.copy(forceConvert = true)
            start(item, _position.value)
        } else {
            exo.stop()
            _state.update { it.copy(buffering = false, error = message) }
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
            Log.i(TAG, "playing=$isPlaying at ${exo.currentPosition / 1000}s")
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
            when (playbackState) {
                Player.STATE_READY -> expectLoading = false
                Player.STATE_BUFFERING -> if (!expectLoading) {
                    interruptions++
                    Log.i(TAG, "interrupted $interruptions times")
                    if (interruptions >= 2 && _state.value.plan?.burnSubtitle == true) _state.update { it.copy(subtitlesTooSlow = true) }
                }
                Player.STATE_ENDED -> onEnded()
            }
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
            Log.w(TAG, "failed as ${_state.value.plan?.delivery}: ${error.errorCodeName}, ${error.cause?.javaClass?.simpleName}")
            fallBack("Playback stopped: ${describe(error)}")
        }
    }

    private fun onEnded() {
        val s = _state.value
        when {
            s.sleepAt == SleepTimer.EndOfVideo -> _state.update { it.copy(sleepAt = null) }
            s.upcoming.isNotEmpty() || s.following != null && prefs.settings.value.autoPlayNext -> playNext()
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
        private const val TAG = "PlexQuest"
        private const val TICK_MS = 250L
        private const val STALL_MS = 30_000L
        private const val REPORT_MS = 10_000L
        private const val SIDECAR = "sidecar:"
    }
}
