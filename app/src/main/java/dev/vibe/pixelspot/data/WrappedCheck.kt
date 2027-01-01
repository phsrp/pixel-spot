package dev.vibe.pixelspot.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

data class Wrapped(val year: Int, val link: String)

/**
 * Spotify doesn't tell other apps when Wrapped is out, so Pixel Spot reads wrapped.json from its
 * own GitHub page. Set "available" there to true or false to show or hide the banner for everyone.
 * It also hides by itself after the "until" date, in case nobody remembers to turn it off.
 */
object WrappedCheck {
    private const val FILE = "https://raw.githubusercontent.com/phsrp/pixel-spot/main/wrapped.json"

    /** Null if Wrapped isn't out. Throws if the check fails. */
    suspend fun fetch(): Wrapped? = withContext(Dispatchers.IO) {
        val conn = URL(FILE).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            if (conn.responseCode == 404) return@withContext null
            if (conn.responseCode !in 200..299) error("GitHub error ${conn.responseCode}")
            parse(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(text: String): Wrapped? {
        val json = JSONObject(text)
        if (!json.optBoolean("available")) return null
        if (LocalDate.now().isAfter(LocalDate.parse(json.getString("until")))) return null
        val link = json.getString("link")
        val uri = Uri.parse(link)
        // Only ever opens Spotify, whatever the file says.
        if (uri.scheme != "https" || uri.host != "open.spotify.com") return null
        return Wrapped(json.getInt("year"), link)
    }
}
