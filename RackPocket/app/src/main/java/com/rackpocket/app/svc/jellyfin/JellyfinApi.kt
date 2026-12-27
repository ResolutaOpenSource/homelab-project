package com.rackpocket.app.svc.jellyfin

import com.rackpocket.app.core.model.Endpoint
import com.rackpocket.app.core.model.Profile
import com.rackpocket.app.core.net.ApiClient
import com.rackpocket.app.core.net.ApiException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// JSON shapes (Jellyfin uses PascalCase keys). Every field has a default so that
// missing or null values never break decoding.
// ---------------------------------------------------------------------------------------------

@Serializable
data class JfAuthResult(
    @SerialName("AccessToken") val accessToken: String = "",
    @SerialName("User") val user: JfUser = JfUser(),
)

@Serializable
data class JfUser(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Policy") val policy: JfPolicy = JfPolicy(),
)

@Serializable
data class JfPolicy(@SerialName("IsAdministrator") val isAdministrator: Boolean = false)

@Serializable
data class JfUserData(
    @SerialName("Played") val played: Boolean = false,
    @SerialName("PlayedPercentage") val playedPercentage: Double = 0.0,
    @SerialName("UnplayedItemCount") val unplayedItemCount: Int = 0,
)

/** One library entry of any type: movie, series, season, episode, album, library folder… */
@Serializable
data class JfItem(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: String = "",
    @SerialName("CollectionType") val collectionType: String = "",
    @SerialName("SeriesName") val seriesName: String = "",
    @SerialName("SeriesId") val seriesId: String = "",
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryImageTag: String = "",
    @SerialName("AlbumArtist") val albumArtist: String = "",
    @SerialName("IndexNumber") val indexNumber: Int = -1,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int = -1,
    @SerialName("ProductionYear") val productionYear: Int = 0,
    @SerialName("RunTimeTicks") val runTimeTicks: Long = 0,
    @SerialName("CommunityRating") val communityRating: Double = 0.0,
    @SerialName("OfficialRating") val officialRating: String = "",
    @SerialName("Overview") val overview: String = "",
    @SerialName("Genres") val genres: List<String> = emptyList(),
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("BackdropImageTags") val backdropImageTags: List<String> = emptyList(),
    @SerialName("ParentBackdropItemId") val parentBackdropItemId: String = "",
    @SerialName("ParentBackdropImageTags") val parentBackdropImageTags: List<String> = emptyList(),
    @SerialName("UserData") val userData: JfUserData? = null,
) {
    val isEpisode: Boolean get() = type == "Episode"
    val isSeries: Boolean get() = type == "Series"

    /** "S02E05", "E05" or null when the numbers are unknown. */
    val episodeCode: String?
        get() = when {
            !isEpisode || indexNumber < 0 -> null
            parentIndexNumber >= 0 -> String.format(Locale.ROOT, "S%02dE%02d", parentIndexNumber, indexNumber)
            else -> String.format(Locale.ROOT, "E%02d", indexNumber)
        }
}

@Serializable
data class JfItemPage(
    @SerialName("Items") val items: List<JfItem> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int = 0,
)

@Serializable
data class JfPlayState(
    @SerialName("PositionTicks") val positionTicks: Long = 0,
    @SerialName("IsPaused") val isPaused: Boolean = false,
    @SerialName("PlayMethod") val playMethod: String = "",
)

@Serializable
data class JfTranscodingInfo(@SerialName("IsVideoDirect") val isVideoDirect: Boolean = false)

@Serializable
data class JfSession(
    @SerialName("Id") val id: String = "",
    @SerialName("UserName") val userName: String = "",
    @SerialName("Client") val client: String = "",
    @SerialName("DeviceName") val deviceName: String = "",
    @SerialName("NowPlayingItem") val nowPlayingItem: JfItem? = null,
    @SerialName("PlayState") val playState: JfPlayState = JfPlayState(),
    @SerialName("TranscodingInfo") val transcodingInfo: JfTranscodingInfo? = null,
) {
    /** The server omits PlayMethod on some clients; transcoding details then tell the story. */
    val isTranscoding: Boolean
        get() = if (playState.playMethod.isNotEmpty()) playState.playMethod == "Transcode" else transcodingInfo != null
}

@Serializable
data class JfCounts(
    @SerialName("MovieCount") val movies: Int = 0,
    @SerialName("SeriesCount") val series: Int = 0,
    @SerialName("EpisodeCount") val episodes: Int = 0,
    @SerialName("SongCount") val songs: Int = 0,
    @SerialName("AlbumCount") val albums: Int = 0,
)

@Serializable
data class JfSystemInfo(
    @SerialName("ServerName") val serverName: String = "",
    @SerialName("Version") val version: String = "",
    @SerialName("OperatingSystem") val operatingSystem: String = "",
    @SerialName("OperatingSystemDisplayName") val operatingSystemDisplayName: String = "",
) {
    val os: String get() = operatingSystemDisplayName.ifBlank { operatingSystem }
}

// ---------------------------------------------------------------------------------------------
// Client
// ---------------------------------------------------------------------------------------------

/** Talks to one Jellyfin server on behalf of one signed-in user. */
class JellyfinApi(profile: Profile) {
    val userId: String = profile.credentials[KEY_USER_ID].orEmpty()
    val userName: String = profile.credentials[KEY_USER_NAME].orEmpty()
    val isAdmin: Boolean = profile.credentials[KEY_ADMIN] == "true"

    private val client = ApiClient(
        profile.endpoint,
        mapOf(
            "Authorization" to authHeader(profile.credentials[KEY_DEVICE_ID].orEmpty(), profile.credentials[KEY_TOKEN]),
            "Accept" to "application/json",
        ),
    )

    /** Every session the server knows; needs an administrator. */
    suspend fun sessions(): List<JfSession> = client.get("Sessions")

    /** Sessions with something playing, or null when this user may not list sessions. */
    suspend fun nowPlayingOrNull(): List<JfSession>? {
        if (!isAdmin) return null
        return try {
            sessions().filter { it.nowPlayingItem != null }
        } catch (e: ApiException) {
            if (e.status == 401 || e.status == 403) null else throw e
        }
    }

    suspend fun counts(): JfCounts = client.get("Items/Counts", mapOf("userId" to userId))

    suspend fun views(): List<JfItem> = client.get<JfItemPage>("Users/$userId/Views").items

    suspend fun latest(limit: Int = 16): List<JfItem> = client.get(
        "Users/$userId/Items/Latest",
        mapOf("Limit" to limit.toString(), "Fields" to "ProductionYear", "EnableImageTypes" to "Primary"),
    )

    /** One page of a library's content, sorted by name. */
    suspend fun libraryItems(view: JfItem, search: String, start: Int, limit: Int): JfItemPage {
        val types = typesFor(view.collectionType)
        return client.get(
            "Users/$userId/Items",
            mapOf(
                "ParentId" to view.id,
                // Playlists and unknown folders are listed as they are; the rest is flattened.
                "Recursive" to (types != null).toString(),
                "IncludeItemTypes" to types,
                "SortBy" to "SortName",
                "SortOrder" to "Ascending",
                "StartIndex" to start.toString(),
                "Limit" to limit.toString(),
                "Fields" to "Overview,Genres,CommunityRating,ProductionYear",
                "EnableImageTypes" to "Primary,Backdrop",
                "SearchTerm" to search.trim().ifEmpty { null },
            ),
        )
    }

    suspend fun item(id: String): JfItem =
        client.get("Users/$userId/Items/$id", mapOf("Fields" to "Overview,Genres"))

    suspend fun seasons(seriesId: String): List<JfItem> =
        client.get<JfItemPage>("Shows/$seriesId/Seasons", mapOf("userId" to userId)).items

    suspend fun episodes(seriesId: String, seasonId: String): List<JfItem> = client.get<JfItemPage>(
        "Shows/$seriesId/Episodes",
        mapOf("seasonId" to seasonId, "userId" to userId, "Fields" to "Overview"),
    ).items

    /** Full details for administrators, the public subset for everybody else. */
    suspend fun systemInfo(): JfSystemInfo {
        if (isAdmin) {
            try {
                return client.get("System/Info")
            } catch (e: ApiException) {
                if (e.status != 401 && e.status != 403) throw e
            }
        }
        return client.get("System/Info/Public")
    }

    suspend fun scanLibraries() = client.fire("POST", "Library/Refresh")

    /** Poster URL, or null when the item has no primary image. Episodes borrow their series' poster. */
    fun posterUrl(item: JfItem, maxHeight: Int = 480): String? {
        if (item.isEpisode && item.seriesId.isNotEmpty() && item.seriesPrimaryImageTag.isNotEmpty()) {
            return imageUrl(item.seriesId, "Primary", item.seriesPrimaryImageTag, "maxHeight", maxHeight)
        }
        val tag = item.imageTags["Primary"] ?: return null
        return imageUrl(item.id, "Primary", tag, "maxHeight", maxHeight)
    }

    /** The item's own primary image (for episodes that is a still frame). */
    fun stillUrl(item: JfItem, maxWidth: Int = 400): String? {
        val tag = item.imageTags["Primary"] ?: return null
        return imageUrl(item.id, "Primary", tag, "maxWidth", maxWidth)
    }

    fun backdropUrl(item: JfItem, maxWidth: Int = 1280): String? {
        item.backdropImageTags.firstOrNull()?.let { return imageUrl(item.id, "Backdrop", it, "maxWidth", maxWidth) }
        val parentTag = item.parentBackdropImageTags.firstOrNull()
        if (parentTag != null && item.parentBackdropItemId.isNotEmpty()) {
            return imageUrl(item.parentBackdropItemId, "Backdrop", parentTag, "maxWidth", maxWidth)
        }
        return null
    }

    // Images are served without credentials, so the token never ends up in a URL.
    private fun imageUrl(itemId: String, kind: String, tag: String, sizeKey: String, size: Int): String =
        client.url("Items/$itemId/Images/$kind", mapOf(sizeKey to size.toString(), "quality" to "90", "tag" to tag))

    companion object {
        const val KEY_USERNAME = "username"
        const val KEY_PASSWORD = "password"
        const val KEY_TOKEN = "token"
        const val KEY_USER_ID = "userId"
        const val KEY_USER_NAME = "userName"
        const val KEY_DEVICE_ID = "deviceId"
        const val KEY_ADMIN = "admin"

        private const val CLIENT_VERSION = "0.1.0"

        fun authHeader(deviceId: String, token: String?): String = buildString {
            append("MediaBrowser Client=\"RackPocket\", Device=\"Android\", DeviceId=\"")
            append(deviceId)
            append("\", Version=\"").append(CLIENT_VERSION).append('"')
            if (!token.isNullOrEmpty()) append(", Token=\"").append(token).append('"')
        }

        suspend fun authenticate(endpoint: Endpoint, deviceId: String, username: String, password: String): JfAuthResult {
            val body = buildJsonObject {
                put("Username", username)
                put("Pw", password)
            }.toString()
            return ApiClient(endpoint, mapOf("Authorization" to authHeader(deviceId, null)))
                .send("POST", "Users/AuthenticateByName", body)
        }

        /** Item types worth listing for each kind of library; null means "list the folder as it is". */
        private fun typesFor(collectionType: String): String? = when (collectionType.lowercase()) {
            "movies" -> "Movie"
            "tvshows" -> "Series"
            "music" -> "MusicAlbum"
            "musicvideos" -> "MusicVideo"
            "books" -> "Book,AudioBook"
            "boxsets" -> "BoxSet"
            "homevideos", "photos" -> "Video,Photo"
            "playlists", "folders" -> null
            else -> "Movie,Series"
        }
    }
}
