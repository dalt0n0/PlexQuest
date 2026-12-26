package com.plexquest.app.plex

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.jsonPrimitive

val PlexJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    isLenient = true
}

/** Plex sends booleans as true, 1 or "1" depending on the endpoint and server version. */
object FlexBoolean : KSerializer<Boolean> {
    override val descriptor = PrimitiveSerialDescriptor("FlexBoolean", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Boolean) = encoder.encodeBoolean(value)
    override fun deserialize(decoder: Decoder): Boolean {
        val raw = (decoder as? JsonDecoder)?.decodeJsonElement()?.jsonPrimitive?.content ?: return decoder.decodeBoolean()
        return raw == "1" || raw.equals("true", ignoreCase = true)
    }
}

/** Likewise ids and keys arrive as either numbers or strings. */
object FlexString : KSerializer<String> {
    override val descriptor = PrimitiveSerialDescriptor("FlexString", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
    override fun deserialize(decoder: Decoder): String =
        (decoder as? JsonDecoder)?.decodeJsonElement()?.jsonPrimitive?.content ?: decoder.decodeString()
}

// ── Media server ────────────────────────────────────────────────────────────

@Serializable
data class ContainerEnvelope(@SerialName("MediaContainer") val container: MediaContainer = MediaContainer())

@Serializable
data class MediaContainer(
    val size: Int = 0,
    val totalSize: Int? = null,
    val offset: Int = 0,
    val machineIdentifier: String? = null,
    val friendlyName: String? = null,
    val version: String? = null,
    @SerialName("Directory") val directories: List<Directory> = emptyList(),
    @SerialName("Metadata") val metadata: List<PlexItem> = emptyList(),
    @SerialName("Hub") val hubs: List<Hub> = emptyList(),
    @SerialName("Stream") val streams: List<Stream> = emptyList(),
)

@Serializable
data class Directory(
    @Serializable(FlexString::class) val key: String = "",
    val title: String = "",
    val type: String = "",
    val size: Int = 0,
    val fastKey: String? = null,
)

@Serializable
data class Hub(
    val title: String = "",
    val type: String = "",
    val hubIdentifier: String = "",
    val key: String? = null,
    @Serializable(FlexBoolean::class) val more: Boolean = false,
    @SerialName("Metadata") val metadata: List<PlexItem> = emptyList(),
)

@Serializable
data class PlexItem(
    @Serializable(FlexString::class) val ratingKey: String = "",
    val key: String = "",
    /** The same on every server, and on plex.tv. */
    val guid: String? = null,
    @Serializable(FlexString::class) val librarySectionID: String? = null,
    val librarySectionTitle: String? = null,
    val type: String = "",
    val subtype: String? = null,
    val title: String = "",
    val tagline: String? = null,
    val summary: String? = null,
    val year: Int? = null,
    val thumb: String? = null,
    val art: String? = null,
    val composite: String? = null,
    val duration: Long? = null,
    val viewOffset: Long? = null,
    val viewCount: Int? = null,
    val leafCount: Int? = null,
    val viewedLeafCount: Int? = null,
    val childCount: Int? = null,
    val index: Int? = null,
    val parentIndex: Int? = null,
    val parentTitle: String? = null,
    @Serializable(FlexString::class) val parentRatingKey: String? = null,
    val parentThumb: String? = null,
    val grandparentTitle: String? = null,
    @Serializable(FlexString::class) val grandparentRatingKey: String? = null,
    val grandparentThumb: String? = null,
    val grandparentArt: String? = null,
    val contentRating: String? = null,
    val rating: Double? = null,
    val audienceRating: Double? = null,
    val studio: String? = null,
    val originallyAvailableAt: String? = null,
    @SerialName("Media") val media: List<Media> = emptyList(),
    @SerialName("Genre") val genres: List<Tag> = emptyList(),
    @SerialName("Director") val directors: List<Tag> = emptyList(),
    @SerialName("Role") val roles: List<Role> = emptyList(),
    @SerialName("Chapter") val chapters: List<Chapter> = emptyList(),
    @SerialName("Marker") val markers: List<Marker> = emptyList(),
    @SerialName("UltraBlurColors") val blurColors: BlurColors? = null,
    @SerialName("Image") val images: List<Image> = emptyList(),
    @SerialName("OnDeck") val onDeck: OnDeck? = null,
    @SerialName("Extras") val extras: OnDeck? = null,
) {
    /** Home videos and unmatched files have no plex.tv entry to put on a watchlist. */
    val canWatchlist get() = (type == "movie" || type == "show") && guid.orEmpty().startsWith("plex://")
    val isPlayable get() = type == "movie" || type == "episode" || type == "clip"
    val isWatched: Boolean
        get() = if (type == "show" || type == "season") (leafCount ?: 0) > 0 && viewedLeafCount == leafCount
        else (viewCount ?: 0) > 0 && (viewOffset ?: 0) == 0L
    val unwatchedLeaves: Int get() = ((leafCount ?: 0) - (viewedLeafCount ?: 0)).coerceAtLeast(0)

    /** 0 when not started or finished; Plex clears viewOffset once something is watched. */
    val progress: Float
        get() {
            val d = duration ?: return 0f
            return if (d <= 0) 0f else ((viewOffset ?: 0L).toFloat() / d).coerceIn(0f, 1f)
        }
    val remainingMs: Long get() = ((duration ?: 0) - (viewOffset ?: 0)).coerceAtLeast(0)
    val posterPath get() = when (type) {
        "episode" -> grandparentThumb ?: parentThumb ?: thumb
        "season" -> thumb ?: parentThumb
        else -> thumb ?: composite
    }
    val backdropPath get() = art ?: grandparentArt ?: thumb
    val clearLogoPath get() = images.firstOrNull { it.type == "clearLogo" }?.url

    /** The name a viewer would recognise: the show for episodes and seasons. */
    val displayTitle get() = when (type) {
        "episode" -> grandparentTitle ?: title
        "season" -> parentTitle ?: title
        else -> title
    }
    val episodeCode: String?
        get() = if (type == "episode" && index != null) "S${parentIndex ?: 0} E$index" else null
}

@Serializable data class OnDeck(@SerialName("Metadata") val metadata: List<PlexItem> = emptyList())
@Serializable
data class Tag(@Serializable(FlexString::class) val id: String = "", val tag: String = "", val thumb: String? = null)
@Serializable
data class Role(
    @Serializable(FlexString::class) val id: String = "",
    val tag: String = "",
    val role: String? = null,
    val thumb: String? = null,
)

/** Everything on the server that credits one person. */
data class Credits(val films: List<PlexItem>, val shows: List<PlexItem>, val guest: List<PlexItem>)
/** A watchlist title, and the server's own copy when it has one. */
data class Wanted(val item: PlexItem, val here: PlexItem?)
@Serializable data class Image(val type: String = "", val url: String = "")

@Serializable
data class BlurColors(
    val topLeft: String = "",
    val topRight: String = "",
    val bottomLeft: String = "",
    val bottomRight: String = "",
)

@Serializable
data class Chapter(
    val tag: String = "",
    val index: Int = 0,
    val startTimeOffset: Long = 0,
    val endTimeOffset: Long = 0,
    val thumb: String? = null,
)

@Serializable
data class Marker(
    val type: String = "",
    val startTimeOffset: Long = 0,
    val endTimeOffset: Long = 0,
    @SerialName("final") @Serializable(FlexBoolean::class) val isFinal: Boolean = false,
)

@Serializable
data class Media(
    @Serializable(FlexString::class) val id: String = "",
    val videoResolution: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val bitrate: Int? = null,
    val container: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val audioChannels: Int? = null,
    val title: String? = null,
    @SerialName("Part") val parts: List<Part> = emptyList(),
) {
    val resolutionLabel: String
        get() = when (val r = videoResolution?.lowercase()) {
            null, "" -> height?.let { "${it}p" } ?: "Video"
            "4k", "8k", "sd" -> r.uppercase()
            else -> if (r.all(Char::isDigit)) "${r}p" else r.uppercase()
        }
}

@Serializable
data class Part(
    @Serializable(FlexString::class) val id: String = "",
    val key: String = "",
    val file: String? = null,
    val size: Long? = null,
    val container: String? = null,
    /** "sd" when the server has generated scrubbing thumbnails. */
    val indexes: String? = null,
    @SerialName("Stream") val streams: List<Stream> = emptyList(),
) {
    val video get() = streams.firstOrNull { it.streamType == Stream.VIDEO }
    val audio get() = streams.filter { it.streamType == Stream.AUDIO }
    val subtitles get() = streams.filter { it.streamType == Stream.SUBTITLE }
}

@Serializable
data class Stream(
    @Serializable(FlexString::class) val id: String = "",
    val streamType: Int = 0,
    val codec: String = "",
    val index: Int? = null,
    val language: String? = null,
    val languageTag: String? = null,
    val languageCode: String? = null,
    val title: String? = null,
    val displayTitle: String? = null,
    val extendedDisplayTitle: String? = null,
    /** Present only for sidecar files the server can hand over separately. */
    val key: String? = null,
    /** Where a subtitle search found it. */
    val providerTitle: String? = null,
    @Serializable(FlexBoolean::class) val hearingImpaired: Boolean = false,
    val channels: Int? = null,
    val bitDepth: Int? = null,
    val profile: String? = null,
    val colorTrc: String? = null,
    @SerialName("DOVIPresent") @Serializable(FlexBoolean::class) val dolbyVision: Boolean = false,
    @SerialName("DOVIProfile") val dolbyVisionProfile: Int? = null,
    @Serializable(FlexBoolean::class) val selected: Boolean = false,
    @SerialName("default") @Serializable(FlexBoolean::class) val isDefault: Boolean = false,
    @Serializable(FlexBoolean::class) val forced: Boolean = false,
) {
    val isExternal get() = !key.isNullOrEmpty()
    val label get() = extendedDisplayTitle ?: displayTitle ?: language ?: "Unknown"
    val isHdr get() = colorTrc == "smpte2084" || colorTrc == "arib-std-b67" || dolbyVision

    companion object {
        const val VIDEO = 1
        const val AUDIO = 2
        const val SUBTITLE = 3
    }
}

// ── plex.tv ─────────────────────────────────────────────────────────────────

@Serializable
data class Pin(val id: Long = 0, val code: String = "", val authToken: String? = null, val expiresIn: Long = 900)

@Serializable
data class HomeUsers(val users: List<HomeUser> = emptyList())

@Serializable
data class HomeUser(
    val uuid: String = "",
    val title: String = "",
    val thumb: String? = null,
    @SerialName("protected") @Serializable(FlexBoolean::class) val isProtected: Boolean = false,
    @Serializable(FlexBoolean::class) val restricted: Boolean = false,
    val authToken: String? = null,
)

@Serializable
data class Resource(
    val name: String = "",
    val clientIdentifier: String = "",
    val provides: String = "",
    val accessToken: String? = null,
    @Serializable(FlexBoolean::class) val owned: Boolean = false,
    @Serializable(FlexBoolean::class) val presence: Boolean = false,
    val connections: List<Connection> = emptyList(),
) {
    val isServer get() = provides.split(',').any { it.trim() == "server" }
}

@Serializable
data class Connection(
    val uri: String = "",
    val address: String = "",
    val port: Int = 32400,
    val protocol: String = "",
    @Serializable(FlexBoolean::class) val local: Boolean = false,
    @Serializable(FlexBoolean::class) val relay: Boolean = false,
)

enum class ConnectionKind { LOCAL, REMOTE, RELAY }

/** A server we have actually reached, and the address that answered. */
@Serializable
data class PlexServer(
    val id: String,
    val name: String,
    val baseUrl: String,
    val token: String,
    val kind: ConnectionKind = ConnectionKind.LOCAL,
)
