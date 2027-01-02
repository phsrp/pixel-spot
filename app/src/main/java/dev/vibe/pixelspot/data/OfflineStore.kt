package dev.vibe.pixelspot.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Keeps your playlists and song lists (names and links, never music) on the phone, so they can
 * be browsed without internet. Spotify's own app plays the songs you've downloaded there.
 */
class OfflineStore(context: Context) {
    private val dir = File(context.filesDir, "offline")

    private fun fileFor(path: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(path.toByteArray())
        return File(dir, hash.joinToString("") { "%02x".format(it) } + ".json")
    }

    suspend fun save(path: String, json: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                dir.mkdirs()
                // Written next to the old copy and swapped in, so a crash can't leave half a file.
                val fresh = File.createTempFile("page", null, dir)
                fresh.writeText(json)
                if (!fresh.renameTo(fileFor(path))) fresh.delete()
            }
        }
    }

    /** The saved copy, unless it's older than [maxAge]. */
    suspend fun load(path: String, maxAge: Long = Long.MAX_VALUE): String? = withContext(Dispatchers.IO) {
        runCatching {
            fileFor(path).takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < maxAge }?.readText()
        }.getOrNull()
    }

    fun clear() {
        dir.deleteRecursively()
    }
}
