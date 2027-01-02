package dev.vibe.pixelspot.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dev.vibe.pixelspot.data.Prefs
import dev.vibe.pixelspot.data.SpotifyAuth
import dev.vibe.pixelspot.ui.openInSpotify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

fun Context.isOnline(): Boolean {
    val cm = getSystemService(ConnectivityManager::class.java)
    return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}

/**
 * The player the rest of the app talks to. Online, music plays inside Pixel Spot ([WebPlayer]).
 * Offline, for local files, or if the user prefers it, the Spotify app plays instead ([RemotePlayer]),
 * because only Spotify can open its own downloads and the phone's local files.
 *
 * @param followsPlayback for the lock screen: join whichever player is already playing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PixelPlayer(private val context: Context, private val followsPlayback: Boolean = false) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val auth = SpotifyAuth(Prefs(context))
    private val web = WebPlayer.get(context)
    private val remote = RemotePlayer(context)
    private var activity: Context? = null
    private var clientId: String? = null

    private val _inApp = MutableStateFlow(if (followsPlayback) web.nowPlaying.value != null else prefersInApp())
    /** True while music plays inside Pixel Spot, false while the Spotify app plays it. */
    val inApp: StateFlow<Boolean> = _inApp.asStateFlow()

    val localArt = remote.localArt
    val problems = web.problems
    val status = pick(web.status, remote.status)
    val nowPlaying = pick(web.nowPlaying, remote.nowPlaying)
    val artwork = pick(web.artwork, remote.artwork)
    val isLiked = pick(web.isLiked, remote.isLiked)

    private fun <T> pick(inApp: StateFlow<T>, spotify: StateFlow<T>): StateFlow<T> {
        val flow: Flow<T> = _inApp.flatMapLatest { if (it) inApp else spotify }
        return flow.stateIn(scope, SharingStarted.Eagerly, if (_inApp.value) inApp.value else spotify.value)
    }

    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            scope.launch(Dispatchers.Main) {
                delay(5_000) // ignore short gaps, like switching from Wi-Fi to mobile data
                if (!context.isOnline() && !web.isPlaying) useSpotify()
            }
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return
            scope.launch(Dispatchers.Main) {
                val spotifyBusy = remote.nowPlaying.value?.isPaused == false
                if (!_inApp.value && !spotifyBusy && activity != null && prefersInApp()) useInApp()
            }
        }
    }

    init {
        if (!followsPlayback) cm.registerDefaultNetworkCallback(network)
    }

    private fun prefersInApp(): Boolean =
        Prefs(context).settings.value.playInApp && auth.canPlayInApp && context.isOnline()

    // --- Connection ---

    fun connect(activity: Context, clientId: String) {
        this.activity = activity
        this.clientId = clientId
        when {
            web.nowPlaying.value != null -> useInApp()
            followsPlayback -> useSpotify()
            prefersInApp() && remote.nowPlaying.value?.isPaused != false -> useInApp()
            else -> useSpotify()
        }
    }

    /** Lets go of the Spotify app. Music playing inside Pixel Spot isn't affected. */
    fun disconnect() {
        activity = null
        remote.disconnect()
    }

    /** Starts over, for the Reconnect button and after changing where music plays. */
    fun reconnect(activity: Context, clientId: String) {
        remote.disconnect()
        if (!web.isPlaying || !prefersInApp()) web.release()
        connect(activity, clientId)
    }

    fun stop() {
        web.pause()
        web.release()
        remote.disconnect()
    }

    /** For a screen that's closing for good. */
    fun close() {
        disconnect()
        if (!followsPlayback) runCatching { cm.unregisterNetworkCallback(network) }
        scope.cancel()
    }

    private fun useInApp() {
        _inApp.value = true
        web.connect()
    }

    private fun useSpotify() {
        _inApp.value = false
        val a = activity ?: return
        clientId?.let { remote.connect(a, it) }
    }

    /**
     * Sends a "play this" to the right player, switching over first if needed. If Spotify can't be
     * controlled because the phone is offline, its [page] opens instead, so downloads are one tap away.
     */
    private fun start(uri: String?, page: String, inApp: WebPlayer.() -> Unit, spotify: RemotePlayer.() -> Unit) {
        val isLocal = uri?.startsWith("spotify:local:") == true
        if (prefersInApp() && !isLocal) {
            if (remote.nowPlaying.value?.isPaused == false) remote.pause()
            useInApp()
            web.inApp()
        } else {
            if (web.isPlaying) web.pause()
            val offline = !context.isOnline()
            if (offline && remote.status.value is RemoteStatus.Failed) {
                _inApp.value = false
                openInSpotify(context, page)
                return
            }
            useSpotify()
            scope.launch {
                withTimeoutOrNull(10_000) {
                    remote.status.first { it == RemoteStatus.Connected || (offline && it is RemoteStatus.Failed) }
                }
                if (remote.status.value == RemoteStatus.Connected) remote.spotify() else if (offline) openInSpotify(context, page)
            }
        }
    }

    // --- Commands ---

    fun play(uri: String) = start(uri, uri, { play(uri) }, { play(uri) })

    /** Plays songs that aren't a playlist. The Spotify app can only be given the first one. */
    fun playSongs(uris: List<String>, index: Int) {
        val uri = uris.getOrNull(index) ?: return
        start(uri, uri, { playSongs(uris.drop(index)) }, { play(uri) })
    }

    fun playInContext(contextUri: String, index: Int, trackUri: String?, uris: List<String>) =
        start(trackUri, contextUri, { playInContext(contextUri, index, trackUri, uris) }, { playInContext(contextUri, index, trackUri) })

    fun playShuffled(contextUri: String, uris: List<String>) =
        start(contextUri, contextUri, { playShuffled(contextUri, uris) }, { playShuffled(contextUri) })

    fun queue(uri: String) = if (_inApp.value) web.queue(uri) else remote.queue(uri)
    fun togglePlay() = if (_inApp.value) web.togglePlay() else remote.togglePlay()
    fun next() = if (_inApp.value) web.next() else remote.next()
    fun previous() = if (_inApp.value) web.previous() else remote.previous()
    fun seekTo(ms: Long) = if (_inApp.value) web.seekTo(ms) else remote.seekTo(ms)
    fun toggleShuffle() = if (_inApp.value) web.toggleShuffle() else remote.toggleShuffle()
    fun toggleRepeat() = if (_inApp.value) web.toggleRepeat() else remote.toggleRepeat()
    fun toggleLike() = if (_inApp.value) web.toggleLike() else remote.toggleLike()
}
