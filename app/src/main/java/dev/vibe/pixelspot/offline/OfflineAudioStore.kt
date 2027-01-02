package dev.vibe.pixelspot.offline

import android.content.Context
import dev.vibe.pixelspot.data.TrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Spotify's download quality tiers, in the order its menus show them. */
enum class DownloadQuality(val code: Int, val label: String, val detail: String) {
    AUTOMATIC(0, "Automatic", "Adjusts your quality (excluding lossless) to suit your connection."),
    LOW(4, "Low", "24 kbps • 0.01 GB/hour"),
    NORMAL(3, "Normal", "96 kbps • 0.04 GB/hour"),
    HIGH(2, "High", "160 kbps • 0.07 GB/hour"),
    VERY_HIGH(5, "Very High", "320 kbps • 0.14 GB/hour"),
    LOSSLESS(1, "Lossless", "Up to 24-bit/44.1 kHz • FLAC");

    companion object {
        fun fromCode(code: Int): DownloadQuality = DownloadQuality.entries.firstOrNull { it.code == code } ?: HIGH
    }
}

/** One playlist or album kept on the phone. */
data class DownloadedPlaylist(
    val uri: String,
    val title: String,
    val imageUrl: String?,
    val quality: DownloadQuality,
    val tracks: List<String>,
    val updatedAt: Long,
)

data class DownloadOutcome(
    val done: Int,
    val failed: Int,
    val errors: List<String>,
    val cancelled: Boolean = false,
)

/**
 * Keeps downloaded playlists' audio files and a small manifest on the phone.
 * Audio files are named after the track URI, so the same song is only stored once
 * even when it is in several downloaded playlists.
 */
class OfflineAudioStore(private val context: Context) {
    companion object {
        @Volatile
        private var shared: OfflineAudioStore? = null

        /** One store for the whole app, so the background engine and the screen share it. */
        fun get(context: Context): OfflineAudioStore =
            shared ?: synchronized(this) {
                shared ?: OfflineAudioStore(context.applicationContext).also { shared = it }
            }
    }

    private val dir = File(context.filesDir, "offline_audio")
    private val audioDir = File(dir, "audio")
    private val manifestFile = File(dir, "manifest.json")
    private val lock = Mutex()

    private fun key(uri: String): String =
        MessageDigest.getInstance("SHA-1").digest(uri.toByteArray()).joinToString("") { "%02x".format(it) }

    fun audioFile(uri: String): File = File(audioDir, key(uri) + ".audio")

    private fun readManifest(): MutableMap<String, DownloadedPlaylist> {
        val out = mutableMapOf<String, DownloadedPlaylist>()
        val raw = runCatching { manifestFile.readText() }.getOrNull() ?: return out
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return out
        val playlists = json.optJSONObject("playlists") ?: return out
        for (uri in playlists.keys()) {
            val p = playlists.optJSONObject(uri) ?: continue
            val tracks = p.optJSONArray("tracks")?.let { arr ->
                (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
            }.orEmpty()
            val image = if (p.isNull("imageUrl")) null else p.optString("imageUrl").takeIf { it.isNotBlank() }
            out[uri] = DownloadedPlaylist(
                uri = uri,
                title = p.optString("title"),
                imageUrl = image,
                quality = DownloadQuality.fromCode(p.optInt("quality", DownloadQuality.HIGH.code)),
                tracks = tracks,
                updatedAt = p.optLong("updatedAt"),
            )
        }
        return out
    }

    private fun writeManifest(playlists: Map<String, DownloadedPlaylist>) {
        val json = JSONObject()
        val entries = JSONObject()
        for ((uri, p) in playlists) {
            entries.put(uri, JSONObject().apply {
                put("title", p.title)
                put("imageUrl", p.imageUrl ?: JSONObject.NULL)
                put("quality", p.quality.code)
                put("tracks", JSONArray(p.tracks))
                put("updatedAt", p.updatedAt)
            })
        }
        json.put("playlists", entries)
        json.put("version", 1)
        json.put("savedAt", System.currentTimeMillis())
        dir.mkdirs()
        val tmp = File(dir, "manifest.tmp")
        tmp.writeText(json.toString())
        Files.move(tmp.toPath(), manifestFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun downloadableUris(tracks: List<TrackItem>): List<String> =
        tracks.map { it.uri }
            .filter { it.startsWith("spotify:track:") || it.startsWith("spotify:episode:") }
            .distinct()

    private fun friendly(e: Throwable): String {
        val s = e.message ?: ""
        return when {
            s.contains("429") || s.contains("rate-limited") -> "Spotify is rate limiting downloads. Wait a minute and try again."
            s.contains("403") -> "Some songs can't be downloaded on this account. ($s)"
            s.contains("decrypted audio is not Ogg or FLAC") -> "The audio format changed. Try again later, or check for an app update."
            else -> "Couldn't download a song. Check your connection and try again."
        }
    }

    suspend fun info(uri: String): DownloadedPlaylist? = withContext(Dispatchers.IO) {
        lock.withLock { readManifest()[uri] }
    }

    suspend fun isDownloaded(uri: String): Boolean = info(uri) != null

    suspend fun downloadedUris(): Set<String> = withContext(Dispatchers.IO) {
        lock.withLock { readManifest().keys.toSet() }
    }

    /** Removes every downloaded list and its audio files (used on logout). */
    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.withLock { dir.deleteRecursively() }
    }

    private data class FetchOutcome(
        val done: Int,
        val failed: Int,
        val errors: List<String>,
        val saved: List<String>,
        val cancelled: Boolean,
    )

    private suspend fun fetchTracks(
        tracks: List<TrackItem>,
        quality: DownloadQuality,
        token: suspend () -> String?,
        deviceId: String,
        clientId: String,
        onProgress: (done: Int, total: Int, current: String) -> Unit,
        isCancelled: () -> Boolean,
    ): FetchOutcome = withContext(Dispatchers.IO) {
        OfflineAudio.prepare(context)
        val uris = downloadableUris(tracks)
        val total = uris.size
        var done = 0
        var failed = 0
        val errors = mutableListOf<String>()
        val saved = mutableListOf<String>()
        if (total == 0) return@withContext FetchOutcome(0, 0, listOf("No playable songs to download."), emptyList(), false)
        for ((index, trackUri) in uris.withIndex()) {
            if (isCancelled()) return@withContext FetchOutcome(done, failed, errors, saved, true)
            onProgress(index, total, trackUri)
            val file = audioFile(trackUri)
            if (file.exists() && file.length() > 64) {
                saved += trackUri
                done++
                continue
            }
            try {
                val access = token() ?: throw IllegalStateException("Not logged in")
                val bytes = OfflineAudio.fetchTrack(access, trackUri, quality.code, deviceId, clientId)
                    ?: throw IllegalStateException("The audio engine returned nothing.")
                if (bytes.size <= 4) throw IllegalStateException("The audio engine returned no audio.")
                val audio = bytes.copyOfRange(4, bytes.size)
                audioDir.mkdirs()
                val tmp = File(audioDir, file.name + ".part")
                tmp.writeBytes(audio)
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                saved += trackUri
                done++
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                failed++
                errors += friendly(e)
            }
        }
        onProgress(done, total, "")
        FetchOutcome(done, failed, errors, saved, false)
    }

    /** Downloads a whole list. Only the songs that aren't already on disk are fetched. */
    suspend fun download(
        uri: String,
        title: String,
        imageUrl: String?,
        tracks: List<TrackItem>,
        quality: DownloadQuality,
        token: suspend () -> String?,
        deviceId: String,
        clientId: String,
        onProgress: (done: Int, total: Int, current: String) -> Unit = { _, _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): DownloadOutcome {
        val outcome = fetchTracks(tracks, quality, token, deviceId, clientId, onProgress, isCancelled)
        withContext(Dispatchers.IO) {
            lock.withLock {
                val manifest = readManifest()
                manifest[uri] = DownloadedPlaylist(uri, title, imageUrl, quality, outcome.saved, System.currentTimeMillis())
                writeManifest(manifest)
            }
        }
        return DownloadOutcome(outcome.done, outcome.failed, outcome.errors, outcome.cancelled)
    }

    /** Removes a downloaded list and any audio no other downloaded list still uses. */
    suspend fun delete(uri: String): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            val manifest = readManifest()
            val removed = manifest.remove(uri) ?: return@withLock false
            writeManifest(manifest)
            val stillUsed = manifest.values.flatMap { it.tracks }.toSet()
            for (track in removed.tracks) {
                if (track !in stillUsed) audioFile(track).delete()
            }
            true
        }
    }

    /**
     * Brings a downloaded list up to date: fetches songs that were added and drops
     * songs that were removed. Songs already on disk are not fetched again.
     */
    suspend fun sync(
        uri: String,
        tracks: List<TrackItem>,
        token: suspend () -> String?,
        deviceId: String,
        clientId: String,
        onProgress: (done: Int, total: Int, current: String) -> Unit = { _, _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        val entry = info(uri) ?: return@withContext DownloadOutcome(0, 0, emptyList())
        val current = downloadableUris(tracks)
        val old = entry.tracks.toSet()
        val missing = current.filter { it !in old || !audioFile(it).exists() }
        val outcome = if (missing.isEmpty()) {
            DownloadOutcome(0, 0, emptyList())
        } else {
            val outcome = fetchTracks(
                tracks.filter { it.uri in missing },
                entry.quality,
                token,
                deviceId,
                clientId,
                onProgress,
                isCancelled,
            )
            DownloadOutcome(outcome.done, outcome.failed, outcome.errors, outcome.cancelled)
        }
        lock.withLock {
            val manifest = readManifest()
            val latest = manifest[uri] ?: return@withLock
            val kept = current.filter { audioFile(it).exists() }
            manifest[uri] = latest.copy(tracks = kept, updatedAt = System.currentTimeMillis())
            writeManifest(manifest)
            val used = manifest.values.flatMap { it.tracks }.toSet()
            for (track in old - kept.toSet()) {
                if (track !in used) audioFile(track).delete()
            }
        }
        outcome
    }
}
