package dev.vibe.pixelspot.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * When each song was last played, kept on this phone only. Spotify tells apps about the last 50
 * plays, which isn't enough to know what hasn't been played for months.
 */
class PlayLog(context: Context) {
    private val file = File(context.filesDir, "plays.json")
    private val lock = Mutex()
    private var saved: MutableMap<String, Long>? = null

    private fun read(): MutableMap<String, Long> = saved ?: runCatching {
        val j = JSONObject(file.readText())
        j.keys().asSequence().associateWithTo(mutableMapOf()) { j.getLong(it) }
    }.getOrElse { mutableMapOf() }.also { saved = it }

    suspend fun add(plays: Map<String, Long>) = withContext(Dispatchers.IO) {
        lock.withLock {
            val all = read()
            val before = all.toMap()
            plays.forEach { (uri, at) -> if (at > (all[uri] ?: 0)) all[uri] = at }
            all.values.removeAll { it < System.currentTimeMillis() - KEEP_MS }
            if (all != before) runCatching {
                val fresh = File(file.path + ".new")
                fresh.writeText(JSONObject(all as Map<*, *>).toString())
                fresh.renameTo(file)
            }
        }
        Unit
    }

    suspend fun since(time: Long): Set<String> = withContext(Dispatchers.IO) {
        lock.withLock { read().filterValues { it >= time }.keys.toSet() }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.withLock { saved = mutableMapOf(); file.delete() }
        Unit
    }

    private companion object { const val KEEP_MS = 100L * 24 * 60 * 60 * 1000 }
}
