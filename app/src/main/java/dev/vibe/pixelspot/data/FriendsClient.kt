// Sign-in flow, feed address and feed format ported from mystify-core, part of Mystify
// (github.com/Angelydapeely56/Mystify, MIT licence). See THIRD_PARTY_NOTICES.md.
package dev.vibe.pixelspot.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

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
    val isPlaying: Boolean = false,
) {
    /** The older feed only says when a song was last reported, so "now" means the last 5 minutes there. */
    fun isListeningNow(now: Long = System.currentTimeMillis()): Boolean = isPlaying || now - playedAt < 5 * 60_000
}

/** What the user has to approve on Spotify's website. */
data class FriendsSignIn(val code: String, val url: String, internal val deviceCode: String, internal val intervalMs: Long, internal val expiresAt: Long)

/**
 * Reads Spotify's Friend Activity. Spotify has no official way for apps to do this, so it uses
 * Mystify's approach: signing in as Spotify's desktop app to read Spotify's private feed. It's off unless the user turns it on, and its
 * login is kept apart from the official one that the rest of the app uses.
 */
class FriendsClient(private val prefs: Prefs, private val api: SpotifyApi) {

    private companion object {
        /** The id of Spotify's own desktop app, as used by Mystify: Spotify calls this sign-in "Spotify for Desktop". */
        const val CLIENT_ID = "65b708073fc0480ea92a077233ca87bd"
        const val SCOPES = "user-read-private user-follow-read"
        const val LIVE_FEED = "https://spclient.wg.spotify.com/listening-activity/v1/feed"
        const val OLD_FEED = "https://spclient.wg.spotify.com/presence-view/v1/buddylist"
        const val PROFILE = "https://spclient.wg.spotify.com/user-profile-view/v3/profile/"
        const val TAG = "PixelSpotFriends"
    }

    private val profiles = ConcurrentHashMap<String, Pair<String, String?>>()
    private val tracks = ConcurrentHashMap<String, TrackItem>()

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
        val token = token()
        return liveFriends(token).ifEmpty { oldFriends(token) }
    }

    /** The newer feed only holds links, so names, pictures and songs are looked up separately. */
    private suspend fun liveFriends(token: String): List<Friend> {
        val answer = call(LIVE_FEED) {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
            outputStream.use { it.write("""{"unused":true,"resultLimit":50}""".toByteArray()) }
        }
        val entries = if (answer.code == 200) JSONObject(answer.text).optJSONArray("entities") else null
        Log.i(TAG, "live feed ${answer.code}, ${entries?.length() ?: 0} entries")
        if (entries == null) return emptyList()

        return coroutineScope {
            (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
                .mapNotNull { it.optJSONObject("userEntity") ?: it.optJSONObject("followEntity") }
                .map { entity -> async { entity.toLiveFriend(token) } }
                .awaitAll()
        }.filterNotNull().sortedByDescending { it.playedAt }.distinctBy { it.id }
    }

    private suspend fun JSONObject.toLiveFriend(token: String): Friend? {
        val user = optString("uri").takeIf { it.startsWith("spotify:user:") } ?: return null
        val activity = optJSONObject("activity") ?: return null
        val trackUri = activity.optString("entityUri").takeIf { it.startsWith("spotify:track:") } ?: return null
        val track = tracks[trackUri] ?: runCatching { api.track(trackUri.substringAfterLast(':')) }.getOrNull()?.also { tracks[trackUri] = it }
        val (name, image) = profiles[user] ?: profile(user.substringAfterLast(':'), token).also { profiles[user] = it }
        val time = activity.opt("timestamp")
        return Friend(
            id = user,
            name = name,
            imageUrl = image,
            trackUri = trackUri,
            trackName = track?.name ?: "A song",
            artist = track?.artists.orEmpty(),
            from = track?.album.orEmpty(),
            playedAt = (time as? Number)?.toLong() ?: runCatching { Instant.parse(time as String).toEpochMilli() }.getOrDefault(0),
            isPlaying = activity.optBoolean("isPlaying"),
        )
    }

    private suspend fun profile(id: String, token: String): Pair<String, String?> {
        val answer = runCatching {
            call(PROFILE + id) { setRequestProperty("Authorization", "Bearer $token") }
        }.getOrNull()
        val j = answer?.takeIf { it.code == 200 }?.let { runCatching { JSONObject(it.text) }.getOrNull() }
        if (j == null) Log.i(TAG, "profile ${answer?.code}")
        return (j?.optString("name")?.takeIf { it.isNotBlank() } ?: id) to j?.optString("image_url")?.takeIf { it.startsWith("https://") }
    }

    private suspend fun oldFriends(token: String): List<Friend> {
        val answer = call(OLD_FEED) { setRequestProperty("Authorization", "Bearer $token") }
        if (answer.code == 401 || answer.code == 403) error("Spotify turned down the friends list (${answer.code}).")
        if (answer.code != 200) error("The friends list isn't available right now (${answer.code}).")
        val items = JSONObject(answer.text).optJSONArray("friends") ?: return emptyList()
        Log.i(TAG, "old feed ${answer.code}, ${items.length()} entries")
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
