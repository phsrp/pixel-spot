package dev.vibe.pixelspot.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.vibe.pixelspot.data.ApiException
import dev.vibe.pixelspot.data.Prefs
import dev.vibe.pixelspot.data.SpotifyApi
import dev.vibe.pixelspot.data.SpotifyAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.URL

private const val TAG = "PixelSpotWeb"

/**
 * Plays music inside Pixel Spot with Spotify's official Web Playback SDK, which needs Premium
 * and an internet connection. One copy is shared by the app, its notification and the lock screen.
 */
class WebPlayer private constructor(private val app: Context) {

    companion object {
        /** Reserved by Google for pages that live inside an app, so it can never be a real site. */
        private const val PAGE = "https://appassets.androidplatform.net/web_player.html"
        private val PLAYER_HOSTS = setOf("appassets.androidplatform.net", "sdk.scdn.co")

        @SuppressLint("StaticFieldLeak") // only ever holds the application context
        private var instance: WebPlayer? = null

        fun get(context: Context): WebPlayer =
            instance ?: WebPlayer(context.applicationContext).also { instance = it }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val auth = SpotifyAuth(Prefs(app))
    private val api = SpotifyApi(auth)
    private var web: WebView? = null
    private var artUrl: String? = null
    private var artJob: Job? = null

    private val deviceId = MutableStateFlow<String?>(null)

    private val _status = MutableStateFlow<RemoteStatus>(RemoteStatus.Disconnected)
    val status: StateFlow<RemoteStatus> = _status.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _artwork = MutableStateFlow<Bitmap?>(null)
    val artwork: StateFlow<Bitmap?> = _artwork.asStateFlow()

    private val _isLiked = MutableStateFlow(false)
    val isLiked: StateFlow<Boolean> = _isLiked.asStateFlow()

    /** Things worth telling the user about, such as a song that wouldn't play. */
    private val _problems = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val problems: SharedFlow<String> = _problems.asSharedFlow()

    val isPlaying: Boolean get() = _nowPlaying.value?.isPaused == false

    // --- Connection ---

    fun connect() {
        if (web != null && _status.value !is RemoteStatus.Failed) return
        release()
        _status.value = RemoteStatus.Connecting
        web = createWebView().also { it.loadUrl(PAGE) }
    }

    fun release() {
        web?.run {
            stopLoading()
            loadUrl("about:blank")
            destroy()
        }
        web = null
        deviceId.value = null
        _nowPlaying.value = null
        _status.value = RemoteStatus.Disconnected
    }

    @SuppressLint("SetJavaScriptEnabled") // only runs our own page and Spotify's player
    private fun createWebView() = WebView(app).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        // Keep playing at full priority although this page is never shown.
        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        addJavascriptInterface(Bridge(this), "PixelSpot")

        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (request.url.toString() == PAGE) {
                    WebResourceResponse("text/html", "utf-8", app.assets.open("web_player.html"))
                } else null

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame // the page never needs to go anywhere else

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Log.w(TAG, "player process gone, crashed=${detail.didCrash()}")
                if (view === web) {
                    web = null
                    release()
                    _status.value = RemoteStatus.Failed("The player stopped unexpectedly.")
                }
                view.destroy()
                return true
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                // Spotify's songs are protected, so its player asks for Android's DRM support.
                val wanted = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                if (wanted.isNotEmpty() && request.origin.host in PLAYER_HOSTS) request.grant(wanted.toTypedArray())
                else request.deny()
            }
        }
    }

    /** What the page can tell the app. It arrives on a WebView thread and never carries secrets. */
    private inner class Bridge(private val owner: WebView) {
        private fun onMain(block: () -> Unit) {
            scope.launch(Dispatchers.Main) { if (owner === web) block() }
        }

        @JavascriptInterface
        fun needToken() = onMain {
            scope.launch {
                val token = auth.accessToken()
                if (token == null) _status.value = RemoteStatus.Failed("Couldn't log in to Spotify. Check your internet connection.")
                else if (owner === web) owner.evaluateJavascript("giveToken(${JSONObject.quote(token)})", null)
            }
        }

        @JavascriptInterface
        fun onReady(id: String) = onMain {
            Log.i(TAG, "ready")
            deviceId.value = id
            _status.value = RemoteStatus.Connected
        }

        @JavascriptInterface
        fun onNotReady() = onMain {
            Log.w(TAG, "not ready")
            deviceId.value = null
            _status.value = RemoteStatus.Connecting
        }

        @JavascriptInterface
        fun onState(json: String) = onMain { showState(json) }

        @JavascriptInterface
        fun onProblem(kind: String, message: String) = onMain {
            Log.w(TAG, "problem $kind: $message")
            when (kind) {
                "playback_error", "autoplay_failed" -> _problems.tryEmit("Spotify couldn't play that song here.")
                "account_error" -> _status.value = RemoteStatus.Failed("Playing in Pixel Spot needs Spotify Premium.")
                "authentication_error" -> _status.value =
                    RemoteStatus.Failed("Spotify needs you to log in again before Pixel Spot can play music.")
                "initialization_error" -> _status.value = RemoteStatus.Failed("This phone can't run Spotify's web player.")
                else -> _status.value = RemoteStatus.Failed("Couldn't reach Spotify's player.")
            }
        }
    }

    private fun showState(json: String) {
        if (json.isBlank()) {
            _nowPlaying.value = null // playback moved to another device, or ended
            return
        }
        val j = JSONObject(json)
        val previous = _nowPlaying.value
        val uri = j.getString("uri")
        _nowPlaying.value = NowPlaying(
            trackUri = uri,
            title = j.optString("name"),
            artist = j.optString("artists"),
            album = j.optString("album"),
            durationMs = j.optLong("duration"),
            positionMs = j.optLong("position"),
            positionAt = SystemClock.elapsedRealtime(),
            isPaused = j.optBoolean("paused"),
            isShuffling = j.optBoolean("shuffle"),
            repeatMode = when (j.optInt("repeat")) { 1 -> 2; 2 -> 1; else -> 0 }, // Spotify's web numbers differ
            canSeek = j.optBoolean("canSeek", true),
        )
        val images = j.optJSONArray("images")
        val biggest = (0 until (images?.length() ?: 0)).mapNotNull { images?.optJSONObject(it) }.maxByOrNull { it.optInt("width") }
        loadArtwork(biggest?.optString("url")?.takeIf { it.isNotBlank() })
        if (uri != previous?.trackUri) refreshLiked(uri)
        if (isPlaying) PlaybackService.start(app)
    }

    private fun loadArtwork(url: String?) {
        if (url == artUrl) return
        artUrl = url
        artJob?.cancel()
        artJob = scope.launch {
            val bitmap = url?.let {
                withContext(Dispatchers.IO) {
                    runCatching { URL(it).openStream().use(BitmapFactory::decodeStream) }.getOrNull()
                }
            }
            if (bitmap == null) artUrl = null // try again with the next update
            _artwork.value = bitmap
        }
    }

    private fun refreshLiked(uri: String) {
        scope.launch {
            val liked = runCatching { api.isSaved(uri) }.getOrDefault(false)
            if (_nowPlaying.value?.trackUri == uri) _isLiked.value = liked
        }
    }

    // --- Commands ---

    /** Runs [block] with this player's device id, waiting for the player to be ready first. */
    private fun onDevice(block: suspend (String) -> Unit) {
        scope.launch {
            connect()
            val id = withTimeoutOrNull(20_000) { deviceId.first { it != null } }
            if (id == null) {
                _problems.tryEmit((_status.value as? RemoteStatus.Failed)?.message ?: "Spotify's player isn't answering.")
                return@launch
            }
            try {
                try {
                    block(id)
                } catch (e: ApiException) {
                    if (e.code != 404) throw e
                    delay(1_500) // a new player can take a moment to show up in Spotify's device list
                    block(id)
                }
            } catch (e: Exception) {
                Log.w(TAG, "command failed: ${e.message}")
                _problems.tryEmit(e.message ?: "Spotify couldn't do that.")
            }
        }
    }

    fun play(uri: String) = onDevice { id ->
        if (uri.startsWith("spotify:track:") || uri.startsWith("spotify:episode:")) api.play(id, uris = listOf(uri))
        else api.play(id, contextUri = uri)
    }

    fun playSongs(uris: List<String>) = onDevice { id -> api.play(id, uris = uris.take(100)) }

    /**
     * Plays a playlist or album from [index]. [uris] is the song list as shown, used when Spotify
     * won't start from the playlist itself.
     */
    fun playInContext(contextUri: String, index: Int, trackUri: String?, uris: List<String>) = onDevice { id ->
        try {
            api.play(id, contextUri = contextUri, offsetUri = trackUri, offsetPosition = index.takeIf { trackUri == null && it > 0 })
        } catch (e: ApiException) {
            val rest = uris.drop(index).filter { it.startsWith("spotify:track:") }.take(100)
            if (e.code == 404 || rest.isEmpty()) throw e
            api.play(id, uris = rest)
        }
    }

    fun playShuffled(contextUri: String, uris: List<String>) = onDevice { id ->
        val start = uris.filter { it.startsWith("spotify:track:") }.randomOrNull()
        api.play(id, contextUri = contextUri, offsetUri = start)
        api.setShuffle(id, true)
    }

    fun queue(uri: String) = onDevice { api.addToQueue(it, uri) }

    private fun js(call: String) { web?.evaluateJavascript("player && player.$call", null) }

    fun togglePlay() = js("togglePlay()")
    fun resume() = js("resume()")
    fun pause() = js("pause()")
    fun next() = js("nextTrack()")
    fun previous() = js("previousTrack()")
    fun seekTo(ms: Long) = js("seek($ms)")

    fun toggleShuffle() {
        val on = _nowPlaying.value?.isShuffling != true
        onDevice { api.setShuffle(it, on) }
    }

    /** Off, then repeat all, then repeat one. */
    fun toggleRepeat() {
        val next = when (_nowPlaying.value?.repeatMode) { 2 -> "track"; 1 -> "off"; else -> "context" }
        onDevice { api.setRepeat(it, next) }
    }

    fun toggleLike() {
        val uri = _nowPlaying.value?.trackUri ?: return
        val liked = _isLiked.value
        _isLiked.value = !liked
        scope.launch {
            runCatching { api.setSaved(uri, !liked) }.onFailure {
                _isLiked.value = liked
                _problems.tryEmit("Couldn't change Liked Songs.")
            }
        }
    }
}
