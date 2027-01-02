package dev.vibe.pixelspot.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Me(val id: String, val name: String, val imageUrl: String?)

data class TrackItem(
    val id: String,
    val uri: String,
    val name: String,
    val artists: String,
    val album: String,
    val imageUrl: String?,
    val durationMs: Long,
    /** A song from someone's phone added to Spotify ("local files"); Spotify has no artwork for it. */
    val isLocal: Boolean = false,
)

data class PlaylistItem(
    val id: String,
    val uri: String,
    val name: String,
    val owner: String,
    val ownerId: String = "",
    val collaborative: Boolean = false,
    val imageUrl: String?,
    val trackCount: Int,
)

data class AlbumItem(
    val id: String,
    val uri: String,
    val name: String,
    val artists: String,
    val imageUrl: String?,
    val year: String,
    /** Like 2026-05-31, or only a year for some old ones. */
    val released: String = year,
)

data class ArtistItem(val id: String, val name: String)

/** A song and when it was liked. */
data class Liked(val track: TrackItem, val at: Long)

/** A song from Spotify's play history, and the album or playlist it was played from. */
data class Played(val track: TrackItem, val at: Long, val contextUri: String?, val album: AlbumItem?)

data class Page<T>(val items: List<T>, val total: Int, val hasMore: Boolean)

data class SearchResults(
    val tracks: List<TrackItem> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val playlists: List<PlaylistItem> = emptyList(),
)

data class QueueData(val current: TrackItem?, val items: List<TrackItem>)

class ApiException(val code: Int, message: String) : Exception(message)

/**
 * Spotify Web API calls, using the endpoint names after Spotify's February 2026 changes
 * (playlist "tracks" became "items", and the track inside each entry is under "item").
 *
 * With an [offline] store, library pages are kept on the phone and reused without internet.
 */
class SpotifyApi(private val auth: SpotifyAuth, private val offline: OfflineStore? = null) {

    suspend fun me(): Me {
        val j = get("/me")
        return Me(j.getString("id"), j.optString("display_name").ifBlank { j.getString("id") }, j.optJSONArray("images").firstImage())
    }

    suspend fun myPlaylists(offset: Int = 0): Page<PlaylistItem> {
        val j = get("/me/playlists?limit=50&offset=$offset")
        return j.page { it.toPlaylist() }
    }

    suspend fun playlist(id: String): PlaylistItem = get("/playlists/$id?fields=id,uri,name,owner(display_name,id),images,items(total),tracks(total)").toPlaylist()!!

    /** Only works for playlists you own or collaborate on (a 2026 Spotify rule). */
    suspend fun playlistTracks(id: String, offset: Int = 0): Page<TrackItem> {
        val j = get("/playlists/$id/items?limit=50&offset=$offset")
        return j.page { entry -> (entry.optJSONObject("item") ?: entry.optJSONObject("track"))?.toTrack() }
    }

    suspend fun likedSongs(offset: Int = 0): Page<TrackItem> {
        val j = get("/me/tracks?limit=50&offset=$offset")
        return j.page { it.optJSONObject("track")?.toTrack() }
    }

    suspend fun savedAlbums(offset: Int = 0): Page<AlbumItem> {
        val j = get("/me/albums?limit=50&offset=$offset")
        return j.page { it.optJSONObject("album")?.toAlbum() }
    }

    suspend fun album(id: String): Pair<AlbumItem, List<TrackItem>> {
        val j = get("/albums/$id")
        val album = j.toAlbum()!!
        val tracks = j.optJSONObject("tracks")?.optJSONArray("items").objects().mapNotNull { t ->
            t.toTrack(fallbackAlbum = album.name, fallbackImage = album.imageUrl)
        }
        return album to tracks
    }

    suspend fun track(id: String): TrackItem? = get("/tracks/$id", keep = false).toTrack()

    /** Every song link in a playlist you own or collaborate on (used to avoid adding duplicates). */
    suspend fun playlistUris(id: String): Set<String> {
        val uris = mutableSetOf<String>()
        var offset = 0
        do {
            val j = try {
                get("/playlists/$id/items?limit=50&offset=$offset&fields=items(item(uri),track(uri)),next", keep = false)
            } catch (e: ApiException) {
                if (e.code != 400) throw e
                get("/playlists/$id/items?limit=50&offset=$offset", keep = false) // in case Spotify rejects the field filter
            }
            j.optJSONArray("items").objects().forEach { entry ->
                (entry.optJSONObject("item") ?: entry.optJSONObject("track"))?.optString("uri")
                    ?.takeIf { it.isNotBlank() }?.let(uris::add)
            }
            offset += 50
        } while (!j.isNull("next") && j.has("next") && offset < 10_000)
        return uris
    }

    /** Adds a song to the end of a playlist you own or collaborate on. */
    suspend fun addToPlaylist(playlistId: String, trackUri: String) {
        send("POST", "/playlists/$playlistId/items", JSONObject().put("uris", JSONArray().put(trackUri)))
    }

    /** What's playing and what's next in the Spotify app. */
    suspend fun queue(): QueueData {
        val j = get("/me/player/queue", keep = false)
        return QueueData(
            current = j.optJSONObject("currently_playing")?.toTrack(),
            items = j.optJSONArray("queue").objects().mapNotNull { it.toTrack() },
        )
    }

    /** Your play history as Spotify has it: the last 50 songs, newest first. */
    suspend fun recentlyPlayed(): List<Played> =
        get("/me/player/recently-played?limit=50").optJSONArray("items").objects().mapNotNull { j ->
            val song = j.optJSONObject("track") ?: return@mapNotNull null
            Played(
                track = song.toTrack() ?: return@mapNotNull null,
                at = j.time("played_at"),
                contextUri = j.optJSONObject("context")?.optString("uri")?.takeIf { it.isNotBlank() },
                album = song.optJSONObject("album")?.toAlbum(),
            )
        }

    /** [range] is short_term (a month), medium_term (half a year) or long_term. */
    suspend fun topTracks(range: String): List<TrackItem> =
        get("/me/top/tracks?limit=50&time_range=$range").optJSONArray("items").objects().mapNotNull { it.toTrack() }

    suspend fun topArtists(range: String, freshFor: Long): List<ArtistItem> =
        get("/me/top/artists?limit=10&time_range=$range", freshFor = freshFor).optJSONArray("items").objects()
            .map { ArtistItem(it.optString("id"), it.optString("name")) }

    /** [kind] is album or single. A copy younger than [freshFor] is used as it is. */
    suspend fun artistAlbums(id: String, kind: String, freshFor: Long): List<AlbumItem> =
        get("/artists/$id/albums?include_groups=$kind&limit=10", freshFor = freshFor).optJSONArray("items").objects().mapNotNull { it.toAlbum() }

    /** Liked songs with the day they were liked, newest first. */
    suspend fun likedWithDates(offset: Int, freshFor: Long): Page<Liked> =
        get("/me/tracks?limit=50&offset=$offset", freshFor = freshFor)
            .page { j -> j.optJSONObject("track")?.toTrack()?.let { Liked(it, j.time("added_at")) } }

    /** Search returns at most 10 results per type since February 2026. */
    suspend fun search(query: String): SearchResults {
        val q = URLEncoder.encode(query, "UTF-8")
        val j = get("/search?q=$q&type=track,album,playlist&limit=10", keep = false)
        return SearchResults(
            tracks = j.optJSONObject("tracks")?.optJSONArray("items").objects().mapNotNull { it.toTrack() },
            albums = j.optJSONObject("albums")?.optJSONArray("items").objects().mapNotNull { it.toAlbum() },
            playlists = j.optJSONObject("playlists")?.optJSONArray("items").objects().mapNotNull { it.toPlaylist() },
        )
    }

    // --- Playing inside Pixel Spot ---

    /** Starts a playlist or album ([contextUri]) or a list of songs ([uris]) on a player. */
    suspend fun play(
        deviceId: String,
        contextUri: String? = null,
        uris: List<String>? = null,
        offsetUri: String? = null,
        offsetPosition: Int? = null,
    ) {
        val body = JSONObject()
        contextUri?.let { body.put("context_uri", it) }
        uris?.let { body.put("uris", JSONArray(it)) }
        when {
            offsetUri != null -> body.put("offset", JSONObject().put("uri", offsetUri))
            offsetPosition != null -> body.put("offset", JSONObject().put("position", offsetPosition))
        }
        send("PUT", "/me/player/play?device_id=$deviceId", body)
    }

    suspend fun setShuffle(deviceId: String, on: Boolean) { send("PUT", "/me/player/shuffle?state=$on&device_id=$deviceId") }

    /** [mode] is "off", "context" (the whole playlist) or "track". */
    suspend fun setRepeat(deviceId: String, mode: String) { send("PUT", "/me/player/repeat?state=$mode&device_id=$deviceId") }

    suspend fun addToQueue(deviceId: String, uri: String) {
        send("POST", "/me/player/queue?uri=${URLEncoder.encode(uri, "UTF-8")}&device_id=$deviceId")
    }

    suspend fun isSaved(uri: String): Boolean =
        JSONArray(send("GET", "/me/library/contains?uris=${URLEncoder.encode(uri, "UTF-8")}")).optBoolean(0)

    suspend fun setSaved(uri: String, saved: Boolean) {
        send(if (saved) "PUT" else "DELETE", "/me/library?uris=${URLEncoder.encode(uri, "UTF-8")}")
    }

    // --- JSON helpers ---

    private fun JSONObject.time(name: String): Long =
        runCatching { java.time.Instant.parse(optString(name)).toEpochMilli() }.getOrDefault(0)

    private fun <T> JSONObject.page(map: (JSONObject) -> T?): Page<T> {
        val items = optJSONArray("items").objects().mapNotNull(map)
        return Page(items, optInt("total", items.size), !isNull("next") && has("next"))
    }

    private fun JSONObject.toTrack(fallbackAlbum: String = "", fallbackImage: String? = null): TrackItem? {
        val uri = optString("uri").takeIf {
            it.startsWith("spotify:track:") || it.startsWith("spotify:episode:") || it.startsWith("spotify:local:")
        } ?: return null
        val albumObj = optJSONObject("album")
        return TrackItem(
            id = optString("id"),
            uri = uri,
            name = optString("name"),
            artists = optJSONArray("artists").objects().joinToString(", ") { it.optString("name") },
            album = albumObj?.optString("name") ?: fallbackAlbum,
            imageUrl = albumObj?.optJSONArray("images").firstImage() ?: optJSONArray("images").firstImage() ?: fallbackImage,
            durationMs = optLong("duration_ms"),
            isLocal = optBoolean("is_local") || uri.startsWith("spotify:local:"),
        )
    }

    private fun JSONObject.toPlaylist(): PlaylistItem? {
        val uri = optString("uri").takeIf { it.isNotBlank() } ?: return null
        val counts = optJSONObject("items") ?: optJSONObject("tracks")
        return PlaylistItem(
            id = optString("id"),
            uri = uri,
            name = optString("name"),
            owner = optJSONObject("owner")?.optString("display_name").orEmpty(),
            ownerId = optJSONObject("owner")?.optString("id").orEmpty(),
            collaborative = optBoolean("collaborative"),
            imageUrl = optJSONArray("images").firstImage(),
            trackCount = counts?.optInt("total") ?: 0,
        )
    }

    private fun JSONObject.toAlbum(): AlbumItem? {
        val uri = optString("uri").takeIf { it.isNotBlank() } ?: return null
        return AlbumItem(
            id = optString("id"),
            uri = uri,
            name = optString("name"),
            artists = optJSONArray("artists").objects().joinToString(", ") { it.optString("name") },
            imageUrl = optJSONArray("images").firstImage(),
            year = optString("release_date").take(4),
            released = optString("release_date"),
        )
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONArray?.firstImage(): String? =
        objects().firstOrNull()?.optString("url")?.takeIf { it.isNotBlank() }

    private suspend fun get(path: String, keep: Boolean = true, freshFor: Long = 0): JSONObject {
        val store = offline.takeIf { keep }
        if (freshFor > 0) store?.load(path, freshFor)?.let { return JSONObject(it) }
        val text = try {
            send("GET", path).also { store?.save(path, it) }
        } catch (e: IOException) {
            store?.load(path) ?: throw e
        }
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    /** Returns Spotify's answer as it came: player commands can answer with text that isn't JSON. */
    private suspend fun send(method: String, path: String, body: JSONObject? = null): String {
        val token = auth.accessToken() ?: throw ApiException(401, "Not logged in")
        return withContext(Dispatchers.IO) {
            val conn = URL("https://api.spotify.com/v1$path").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 15_000
                conn.readTimeout = 15_000
                conn.setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toString().toByteArray()) }
                } else if (method != "GET") {
                    conn.setRequestProperty("Content-Length", "0")
                }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val msg = runCatching { JSONObject(text).getJSONObject("error").optString("message") }.getOrNull()
                    throw ApiException(code, msg?.takeIf { it.isNotBlank() } ?: "Spotify error $code")
                }
                text
            } finally {
                conn.disconnect()
            }
        }
    }
}
