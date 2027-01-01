// Sign-in flow, feed address and feed format ported from mystify-core, part of Mystify
// (github.com/Angelydapeely56/Mystify, MIT licence). See THIRD_PARTY_NOTICES.md.
package dev.vibe.pixelspot.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Friend(
    val id: String,
    val name: String,
    val imageUrl: String?,
    val trackUri: String,
    val trackName: String,
    val artist: String,
    /** The playlist or album they're playing from, if Spotify says. */
    val from: String,
    val playedAt: Long,
) {
    /** Spotify only gives the time the song was last reported, so "now" means the last 5 minutes. */
    fun isListeningNow(now: Long = System.currentTimeMillis()): Boolean = now - playedAt < 5 * 60_000
}

/** What the user has to approve on Spotify's website. */
data class FriendsSignIn(val code: String, val url: String, internal val deviceCode: String, internal val intervalMs: Long, internal val expiresAt: Long)

/**
 * Reads Spotify's Friend Activity. Spotify has no official way for apps to do this, so it uses
 * Mystify's approach: signing in as Spotify's desktop app to read Spotify's private feed. It's off unless the user turns it on, and its
 * login is kept apart from the official one that the rest of the app uses.
 */
class FriendsClient(private val prefs: Prefs) {

    private companion object {
        /** The id of Spotify's own desktop app, as used by Mystify: Spotify calls this sign-in "Spotify for Desktop". */
        const val CLIENT_ID = "65b708073fc0480ea92a077233ca87bd"
        const val SCOPES = "user-read-private user-follow-read"
        const val FEED = "https://spclient.wg.spotify.com/presence-view/v1/buddylist"
    }

    private class Answer(val code: Int, val text: String)

    val isSignedIn: Boolean get() = prefs.friendsRefreshToken != null

    fun signOut() = prefs.clearFriendsLogin()

    suspend fun startSignIn(): FriendsSignIn {
        val answer = post("https://accounts.spotify.com/oauth2/device/authorize", mapOf("client_id" to CLIENT_ID, "scope" to SCOPES))
        if (answer.code != 200) error("Spotify didn't allow the friends sign-in (${answer.code}).")
        val j = JSONObject(answer.text)
        return FriendsSignIn(
            code = j.optString("user_code"),
            url = j.optString("verification_uri_complete").ifBlank { j.optString("verification_uri", "https://spotify.com/pair") },
            deviceCode = j.getString("device_code"),
            intervalMs = j.optLong("interval", 5) * 1000,
            expiresAt = System.currentTimeMillis() + j.optLong("expires_in", 300) * 1000,
        )
    }

    /** Waits until the user has approved the code on Spotify's website. */
    suspend fun finishSignIn(signIn: FriendsSignIn) {
        var wait = signIn.intervalMs
        while (System.currentTimeMillis() < signIn.expiresAt) {
            delay(wait)
            val answer = try {
                post(
                    "https://accounts.spotify.com/api/token",
                    mapOf(
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                        "device_code" to signIn.deviceCode,
                        "client_id" to CLIENT_ID,
                    ),
                )
            } catch (e: IOException) {
                continue // the connection can drop while the browser is open; the code stays valid
            }
            if (answer.code == 200) return saveLogin(JSONObject(answer.text))
            when (runCatching { JSONObject(answer.text).optString("error") }.getOrNull()) {
                "authorization_pending" -> Unit
                "slow_down" -> wait += 5_000
                "access_denied" -> error("The friends sign-in was declined.")
                "expired_token" -> break
                else -> if (answer.code != 429 && answer.code < 500) error("The friends sign-in failed (${answer.code}).")
            }
        }
        error("The friends sign-in code ran out. Please try again.")
    }

    suspend fun friends(): List<Friend> {
        val answer = feed(token())
        if (answer.code == 401 || answer.code == 403) error("Spotify turned down the friends list (${answer.code}).")
        if (answer.code != 200) error("The friends list isn't available right now (${answer.code}).")
        val items = JSONObject(answer.text).optJSONArray("friends") ?: return emptyList()
        return (0 until items.length()).mapNotNull { items.optJSONObject(it)?.toFriend() }.sortedByDescending { it.playedAt }
    }

    private fun JSONObject.toFriend(): Friend? {
        val user = optJSONObject("user") ?: return null
        val track = optJSONObject("track") ?: return null
        val context = optJSONObject("context") ?: track.optJSONObject("context")
        return Friend(
            id = user.optString("uri"),
            name = user.optString("name").ifBlank { "Unknown" },
            imageUrl = user.optString("imageUrl").takeIf { it.startsWith("https://") },
            trackUri = track.optString("uri"),
            trackName = track.optString("name"),
            artist = track.optJSONObject("artist")?.optString("name").orEmpty(),
            from = context?.optString("name").orEmpty(),
            playedAt = optLong("timestamp"),
        )
    }

    private suspend fun token(): String {
        prefs.friendsToken?.takeIf { System.currentTimeMillis() < prefs.friendsTokenExpiry - 60_000 }?.let { return it }
        val refresh = prefs.friendsRefreshToken ?: error("Sign in to see your friends.")
        val answer = post(
            "https://accounts.spotify.com/api/token",
            mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to CLIENT_ID),
        )
        if (answer.code == 400) {
            signOut()
            error("The friends sign-in has ended. Please sign in again.")
        }
        if (answer.code != 200) error("Spotify isn't answering (${answer.code}).")
        saveLogin(JSONObject(answer.text))
        return prefs.friendsToken!!
    }

    private fun saveLogin(j: JSONObject) {
        prefs.friendsToken = j.getString("access_token")
        prefs.friendsTokenExpiry = System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000
        j.optString("refresh_token").takeIf { it.isNotBlank() }?.let { prefs.friendsRefreshToken = it }
    }

    private suspend fun feed(token: String): Answer = call(FEED) { setRequestProperty("Authorization", "Bearer $token") }

    private suspend fun post(url: String, form: Map<String, String>): Answer = call(url) {
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        val body = form.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        outputStream.use { it.write(body.toByteArray()) }
    }

    private suspend fun call(url: String, prepare: HttpURLConnection.() -> Unit): Answer = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "PixelSpot")
            conn.prepare()
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            Answer(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            conn.disconnect()
        }
    }
}
