package dev.vibe.pixelspot

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.vibe.pixelspot.data.AlbumItem
import dev.vibe.pixelspot.data.ApiException
import dev.vibe.pixelspot.data.Friend
import dev.vibe.pixelspot.data.FriendsClient
import dev.vibe.pixelspot.data.FriendsSignIn
import dev.vibe.pixelspot.data.HomeCard
import dev.vibe.pixelspot.data.HomeFeed
import dev.vibe.pixelspot.data.Me
import dev.vibe.pixelspot.data.OfflineStore
import dev.vibe.pixelspot.data.PlayLog
import dev.vibe.pixelspot.data.PlaylistItem
import dev.vibe.pixelspot.data.Prefs
import dev.vibe.pixelspot.data.SearchResults
import dev.vibe.pixelspot.data.Shelf
import dev.vibe.pixelspot.data.SpotifyApi
import dev.vibe.pixelspot.data.SpotifyAuth
import dev.vibe.pixelspot.data.TrackItem
import dev.vibe.pixelspot.data.UiSettings
import dev.vibe.pixelspot.offline.DownloadQuality
import dev.vibe.pixelspot.offline.DownloadOutcome
import dev.vibe.pixelspot.offline.DownloadEngine
import dev.vibe.pixelspot.offline.DownloadService
import dev.vibe.pixelspot.offline.OfflineAudioStore
import dev.vibe.pixelspot.player.PixelPlayer
import dev.vibe.pixelspot.update.AppUpdate
import dev.vibe.pixelspot.data.Wrapped
import dev.vibe.pixelspot.data.WrappedCheck
import dev.vibe.pixelspot.update.AppUpdater
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Screens you can open on top of the three main tabs. */
sealed interface Detail {
    data class Playlist(val item: PlaylistItem) : Detail
    data class Album(val item: AlbumItem) : Detail
    data object Liked : Detail

    /** Everything in one of the rows on Home. */
    data class HomeShelf(val id: String) : Detail
}

enum class Tab { HOME, SEARCH, LIBRARY, FRIENDS, SETTINGS }

/** A list of tracks plus where to play them from. */
data class Collection(
    val title: String,
    val subtitle: String,
    val imageUrl: String?,
    val contextUri: String?,
    val tracks: List<TrackItem> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = true,
    val canLoadMore: Boolean = false,
    /** Where the next page starts; not the number of songs shown, as some entries get skipped. */
    val nextOffset: Int = PAGE_SIZE,
    /** Shown instead of tracks, e.g. when Spotify won't reveal a playlist's songs. */
    val notice: String? = null,
)

data class HomeData(
    /** The rows, in the order they're shown. */
    val shelves: List<Shelf> = emptyList(),
    /** Opened with the buttons at the top, not rows of their own. */
    val history: Shelf? = null,
    val discover: Shelf? = null,
    val playlists: List<PlaylistItem> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
) {
    fun shelf(id: String): Shelf? = (shelves + listOfNotNull(history, discover)).find { it.id == id }
}

data class LibraryData(
    val playlists: List<PlaylistItem> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val likedCount: Int = 0,
    val loading: Boolean = true,
)

private const val PAGE_SIZE = 50
private val HOME_ORDER = listOf(Shelf.FORGOTTEN, Shelf.JUMP_BACK_IN, Shelf.NEW, Shelf.REPEAT, Shelf.PLAYLISTS)
private const val HOME_STALE_MS = 10 * 60 * 1000L
private const val UPDATE_INTERVAL_MS = 2 * 60 * 60 * 1000L

data class QueueState(
    val current: TrackItem? = null,
    val items: List<TrackItem> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

data class FriendsState(
    val signedIn: Boolean,
    /** The code to approve on Spotify's website, while signing in. */
    val code: String? = null,
    val friends: List<Friend> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/** What the download popup shows. */
data class DownloadState(
    val uri: String,
    val title: String,
    val imageUrl: String?,
    val selected: DownloadQuality = DownloadQuality.HIGH,
    val downloaded: Boolean = false,
    val savedQuality: DownloadQuality? = null,
    val savedTracks: Int = 0,
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val error: String? = null,
    val message: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val auth = SpotifyAuth(prefs)
    private val offline = OfflineStore(app)
    private val api = SpotifyApi(auth, offline)
    val player = PixelPlayer(app)
    val updater = AppUpdater(app)
    private val playLog = PlayLog(app)
    private val feed = HomeFeed(api, playLog)
    private val audioStore = OfflineAudioStore.get(app)
    private val _downloadedUris = MutableStateFlow<Set<String>>(emptySet())
    val downloadedUris: StateFlow<Set<String>> = _downloadedUris.asStateFlow()
    private val _download = MutableStateFlow<DownloadState?>(null)
    val download: StateFlow<DownloadState?> = _download.asStateFlow()
    private val _downloadFailure = MutableStateFlow<String?>(null)
    val downloadFailure: StateFlow<String?> = _downloadFailure.asStateFlow()
    val activeDownload: StateFlow<DownloadEngine.Progress?> = DownloadEngine.progress
    private var downloadJob: Job? = null
    private var syncJob: Job? = null
    private var homeJob: Job? = null
    private var homeLoadedAt = 0L

    val settings: StateFlow<UiSettings> = prefs.settings

    private val _loggedIn = MutableStateFlow(auth.isLoggedIn)
    val loggedIn = _loggedIn.asStateFlow()

    private val _loginError = MutableStateFlow<String?>(null)
    val loginError = _loginError.asStateFlow()

    private val _me = MutableStateFlow<Me?>(null)
    val me = _me.asStateFlow()

    private val _tab = MutableStateFlow(Tab.HOME)
    val tab = _tab.asStateFlow()

    private val _details = MutableStateFlow<List<Detail>>(emptyList())
    val details = _details.asStateFlow()

    private val _home = MutableStateFlow(HomeData())
    val home = _home.asStateFlow()

    /** Set only while Spotify Wrapped is out. */
    private val _wrapped = MutableStateFlow<Wrapped?>(null)
    val wrapped = _wrapped.asStateFlow()

    private val _library = MutableStateFlow(LibraryData())
    val library = _library.asStateFlow()

    private val _collection = MutableStateFlow<Collection?>(null)
    val collection = _collection.asStateFlow()

    private val _search = MutableStateFlow(SearchResults())
    val search = _search.asStateFlow()
    private val _searching = MutableStateFlow(false)
    val searching = _searching.asStateFlow()
    private val _queue = MutableStateFlow(QueueState())
    val queue = _queue.asStateFlow()
    private var searchJob: Job? = null
    private var collectionJob: Job? = null

    private var lastUpdateCheck = 0L

    init {
        if (auth.isLoggedIn) loadEverything()
        viewModelScope.launch { _downloadedUris.value = audioStore.downloadedUris() }
        viewModelScope.launch {
            DownloadEngine.progress.collect { p ->
                if (p != null && p.running) {
                    _download.update { cur ->
                        if (cur != null && cur.uri == p.uri) cur.copy(running = true, done = p.done, total = p.total)
                        else cur
                    }
                }
            }
        }
        // Keep downloaded lists in step with Spotify while the app is open.
        viewModelScope.launch {
            while (true) {
                delay(20 * 60 * 1000)
                if (auth.isLoggedIn) runCatching { syncAllDownloaded() }
            }
        }
        // A song counts as played after 30 seconds, like at Spotify.
        viewModelScope.launch {
            player.nowPlaying.map { np -> np?.trackUri?.takeIf { !np.isPaused } }.distinctUntilChanged().collectLatest { uri ->
                if (uri == null) return@collectLatest
                delay(30_000)
                playLog.add(mapOf(uri to System.currentTimeMillis()))
            }
        }
        // Checks when the app opens fresh, then every 2 hours for as long as it keeps running.
        viewModelScope.launch {
            while (true) {
                checkForUpdatesIfDue()
                delay(UPDATE_INTERVAL_MS)
            }
        }
    }

    // --- Login ---

    fun loginUri(clientId: String): Uri = auth.buildLoginUri(clientId.trim())

    fun handleRedirect(uri: Uri) {
        viewModelScope.launch {
            auth.handleRedirect(uri)
                .onSuccess {
                    _loginError.value = null
                    _needsPlaylistPermission.value = !auth.canEditPlaylists
                    _needsPlayPermission.value = !auth.canPlayInApp
                    _loggedIn.value = true
                    playerContext?.let(::reconnectPlayer)
                    loadEverything()
                }
                .onFailure { _loginError.value = it.message }
        }
    }

    fun logout() {
        player.stop()
        auth.logout()
        offline.clear()
        viewModelScope.launch {
            runCatching { dev.vibe.pixelspot.offline.OfflineAudio.reset() }
            audioStore.clear()
            _downloadedUris.value = emptySet()
            _download.value = null
        }
        homeJob?.cancel()
        viewModelScope.launch { playLog.clear() }
        signOutOfFriends()
        _loggedIn.value = false
        _home.value = HomeData()
        _library.value = LibraryData()
        _details.value = emptyList()
        _tab.value = Tab.HOME
    }

    /** True until the user has allowed Pixel Spot to play music itself. */
    private val _needsPlayPermission = MutableStateFlow(!auth.canPlayInApp)
    val needsPlayPermission = _needsPlayPermission.asStateFlow()

    /** The visible screen, kept only while it's visible. */
    private var playerContext: android.content.Context? = null

    fun connectPlayer(activity: android.content.Context) {
        playerContext = activity
        val id = prefs.clientId ?: return
        if (_loggedIn.value) player.connect(activity, id)
    }

    fun reconnectPlayer(activity: android.content.Context) {
        val id = prefs.clientId ?: return
        if (_loggedIn.value) player.reconnect(activity, id)
    }

    fun letGoOfPlayer() {
        playerContext = null
        player.disconnect()
    }

    private fun loadEverything() {
        viewModelScope.launch {
            runCatching { api.me() }.onSuccess { _me.value = it }
            // That call may have renewed the login, which also tells us what Spotify now allows.
            val needed = !auth.canPlayInApp
            if (_needsPlayPermission.value && !needed) playerContext?.let(::connectPlayer)
            _needsPlayPermission.value = needed
        }
        refreshHome()
        refreshLibrary()
    }

    fun refreshHome() {
        homeJob?.cancel()
        homeLoadedAt = System.currentTimeMillis()
        homeJob = viewModelScope.launch {
            _home.update { it.copy(loading = true, error = null) }
            try {
                val playlists = arranged(api.myPlaylists().items)
                val recent = orNull { api.recentlyPlayed() }.orEmpty()
                val top = orNull { api.topTracks("short_term") }.orEmpty()
                playLog.add(recent.associate { it.track.uri to it.at })

                val rows = mutableMapOf<String, Shelf>()
                fun show(vararg made: Shelf) {
                    made.forEach { rows[it.id] = it }
                    _home.update { h ->
                        // A row that hasn't been made again yet keeps what it showed.
                        h.copy(shelves = HOME_ORDER.mapNotNull { id -> rows[id] ?: h.shelf(id) }.filter { it.cards.isNotEmpty() })
                    }
                }
                _home.update { it.copy(playlists = playlists, history = feed.history(recent)) }
                show(
                    Shelf(Shelf.REPEAT, "On repeat lately", top.take(20).map { HomeCard.Song(it) }),
                    Shelf(Shelf.PLAYLISTS, "Your playlists", playlists.map { HomeCard.Playlist(it) }),
                )
                show(feed.jumpBackIn(recent, playlists))
                orNull { feed.forgotten(top + orNull { api.topTracks("medium_term") }.orEmpty()) }?.let { show(it) }
                val saved = orNull { api.savedAlbums().items }.orEmpty().map { it.uri }
                orNull { feed.fromArtists(saved.toSet() + recent.mapNotNull { it.album?.uri }) }?.let { (fresh, discover) ->
                    show(fresh)
                    _home.update { it.copy(discover = discover) }
                }
                _home.update { it.copy(loading = false) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _home.update { it.copy(loading = false, error = friendly(e)) }
            }
        }
    }

    private suspend fun <T> orNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            _library.update { it.copy(loading = true) }
            val playlists = mutableListOf<PlaylistItem>()
            runCatching {
                var offset = 0
                do {
                    val page = api.myPlaylists(offset)
                    playlists += page.items
                    offset += 50
                } while (page.hasMore && offset < 1000)
            }
            val albums = runCatching { api.savedAlbums().items }.getOrDefault(emptyList())
            val liked = runCatching { api.likedSongs().total }.getOrDefault(0)
            _library.value = LibraryData(arranged(playlists), albums, liked, loading = false)
            _playlistContents.value = emptyMap() // re-check playlists next time they're needed
            runCatching { syncAllDownloaded() }
        }
    }

    /** Applies the user's own order. Playlists they haven't placed yet stay on top, newest first. */
    private fun arranged(playlists: List<PlaylistItem>): List<PlaylistItem> {
        val order = prefs.playlistOrder
        if (order.isEmpty()) return playlists
        val position = order.withIndex().associate { (i, id) -> id to i }
        val (placed, unplaced) = playlists.partition { it.id in position }
        return unplaced + placed.sortedBy { position[it.id] }
    }

    /** Spotify has no way to reorder a library, so this order lives in the app. */
    fun movePlaylist(fromId: String, toId: String) {
        val list = _library.value.playlists.toMutableList()
        val from = list.indexOfFirst { it.id == fromId }
        val to = list.indexOfFirst { it.id == toId }
        if (from < 0 || to < 0) return
        list.add(to, list.removeAt(from))
        prefs.playlistOrder = list.map { it.id }
        _library.update { it.copy(playlists = list) }
        setHomePlaylists { arranged(it) }
    }

    private fun setHomePlaylists(change: (List<PlaylistItem>) -> List<PlaylistItem>) = _home.update { h ->
        val playlists = change(h.playlists)
        h.copy(
            playlists = playlists,
            shelves = h.shelves.map { s -> if (s.id == Shelf.PLAYLISTS) s.copy(cards = playlists.map { HomeCard.Playlist(it) }) else s },
        )
    }

    // --- Navigation ---

    fun selectTab(t: Tab) {
        _tab.value = t
        _details.value = emptyList()
        if (t == Tab.HOME && System.currentTimeMillis() - homeLoadedAt > HOME_STALE_MS) refreshHome()
    }

    fun open(detail: Detail) {
        _details.update { it + detail }
        loadCollection(detail)
        if (detail == Detail.HomeShelf(Shelf.HISTORY)) refreshHistory()
    }

    /** Asks Spotify again, so a song that just finished shows up. */
    private fun refreshHistory() {
        viewModelScope.launch {
            val recent = orNull { api.recentlyPlayed() } ?: return@launch
            playLog.add(recent.associate { it.track.uri to it.at })
            _home.update { it.copy(history = feed.history(recent)) }
        }
    }

    /** Returns false when there was nothing to go back from. */
    fun back(): Boolean {
        val stack = _details.value
        if (stack.isEmpty()) {
            if (_tab.value != Tab.HOME) { _tab.value = Tab.HOME; return true }
            return false
        }
        _details.value = stack.dropLast(1)
        stack.dropLast(1).lastOrNull()?.let { loadCollection(it) } ?: run { _collection.value = null }
        return true
    }

    private fun loadCollection(detail: Detail) {
        collectionJob?.cancel()
        collectionJob = viewModelScope.launch {
            when (detail) {
                is Detail.HomeShelf -> _collection.value = null // its songs are in [home]
                is Detail.Playlist -> {
                    val p = detail.item
                    _collection.value = Collection(p.name, "${p.owner} · ${p.trackCount} songs", p.imageUrl, p.uri, total = p.trackCount)
                    try {
                        val page = api.playlistTracks(p.id)
                        _collection.update { it?.copy(tracks = page.items, total = page.total, loading = false, canLoadMore = page.hasMore) }
                        syncDownloaded(detail)
                    } catch (e: ApiException) {
                        val notice = if (e.code == 403 || e.code == 404)
                            "Spotify only lets apps list the songs of playlists you made or collaborate on. You can still play this playlist."
                        else friendly(e)
                        _collection.update { it?.copy(loading = false, notice = notice) }
                    } catch (e: Exception) {
                        _collection.update { it?.copy(loading = false, notice = friendly(e)) }
                    }
                }
                is Detail.Album -> {
                    val a = detail.item
                    _collection.value = Collection(a.name, listOf(a.artists, a.year).filter { it.isNotBlank() }.joinToString(" · "), a.imageUrl, a.uri)
                    runCatching { api.album(a.id) }
                        .onSuccess { (_, tracks) ->
                            _collection.update { it?.copy(tracks = tracks, total = tracks.size, loading = false) }
                            syncDownloaded(detail)
                        }
                        .onFailure { e -> _collection.update { it?.copy(loading = false, notice = friendly(e)) } }
                }
                Detail.Liked -> {
                    val userId = _me.value?.id ?: runCatching { api.me() }.getOrNull()?.also { _me.value = it }?.id
                    _collection.value = Collection("Liked Songs", "", null, userId?.let { "spotify:user:$it:collection" })
                    runCatching { api.likedSongs() }
                        .onSuccess { page ->
                            _collection.update { it?.copy(tracks = page.items, total = page.total, subtitle = "${page.total} songs", loading = false, canLoadMore = page.hasMore) }
                            syncDownloaded(detail)
                        }
                        .onFailure { e -> _collection.update { it?.copy(loading = false, notice = friendly(e)) } }
                }
            }
        }
    }

    fun loadMore() {
        val c = _collection.value ?: return
        if (!c.canLoadMore || c.loading) return
        val detail = _details.value.lastOrNull() ?: return
        _collection.update { it?.copy(loading = true) }
        viewModelScope.launch {
            runCatching {
                when (detail) {
                    is Detail.Playlist -> api.playlistTracks(detail.item.id, c.nextOffset)
                    Detail.Liked -> api.likedSongs(c.nextOffset)
                    is Detail.Album, is Detail.HomeShelf -> null
                }
            }.onSuccess { page ->
                _collection.update { cur ->
                    cur?.copy(
                        tracks = cur.tracks + (page?.items ?: emptyList()),
                        loading = false,
                        canLoadMore = page?.hasMore == true,
                        nextOffset = cur.nextOffset + PAGE_SIZE,
                    )
                }
            }.onFailure { _collection.update { it?.copy(loading = false, canLoadMore = false) } }
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _search.value = SearchResults()
            _searching.value = false
            return
        }
        searchJob = viewModelScope.launch {
            delay(350) // wait until typing pauses
            _searching.value = true
            runCatching { api.search(query) }.onSuccess { _search.value = it }
            _searching.value = false
        }
    }

    // --- Playback ---

    fun playCollection(c: Collection, index: Int = 0) {
        val track = c.tracks.getOrNull(index)
        if (c.contextUri != null) player.playInContext(c.contextUri, index, track?.uri, c.tracks.map { it.uri })
        else track?.let { player.play(it.uri) }
    }

    fun shuffleCollection(c: Collection) {
        player.playShuffled(c.contextUri ?: return, c.tracks.map { it.uri })
    }

    // --- Downloads ---

    /** Opens the download popup for a list. */
    fun openDownload(c: Collection) {
        val uri = c.contextUri ?: return
        viewModelScope.launch {
            val info = audioStore.info(uri)
            val active = DownloadEngine.progress.value
            val running = active?.running == true && active.uri == uri
            _download.value = DownloadState(
                uri = uri,
                title = c.title,
                imageUrl = c.imageUrl,
                selected = info?.quality ?: DownloadQuality.fromCode(prefs.downloadQuality),
                downloaded = info != null,
                savedQuality = info?.quality,
                savedTracks = info?.tracks?.size ?: 0,
                running = running,
                done = if (running) active?.done ?: 0 else 0,
                total = if (running) active?.total ?: 0 else 0,
            )
        }
    }

    fun selectDownloadQuality(q: DownloadQuality) {
        prefs.downloadQuality = q.code
        _download.update { it?.copy(selected = q, error = null, message = null) }
    }

    fun closeDownloadDialog() {
        _download.value = null
    }

    /** Reopens the popup from the progress pill while a download runs. */
    fun openActiveDownloadDialog() {
        val active = DownloadEngine.progress.value ?: return
        viewModelScope.launch {
            val info = audioStore.info(active.uri)
            _download.value = DownloadState(
                uri = active.uri,
                title = active.title,
                imageUrl = info?.imageUrl,
                selected = info?.quality ?: DownloadQuality.fromCode(prefs.downloadQuality),
                downloaded = info != null,
                savedQuality = info?.quality,
                savedTracks = info?.tracks?.size ?: 0,
                running = active.running,
                done = active.done,
                total = active.total,
            )
        }
    }

    fun dismissDownloadFailure() {
        _downloadFailure.value = null
    }

    /** A theme-matched popup when an automatic update can't download its songs. */
    private fun reportDownloadFailure(outcome: DownloadOutcome) {
        if (outcome.failed <= 0) return
        _downloadFailure.value = if (outcome.done == 0) {
            "Downloads aren't working right now. Try again later. If it keeps happening, check for an app update."
        } else {
            "Some songs couldn't be downloaded. Try again later."
        }
    }

    fun startDownload() {
        val state = _download.value ?: return
        if (state.running) return
        if (DownloadEngine.progress.value?.running == true) {
            _download.update { it?.copy(error = "A download is already running. Tap the progress bar to see it.") }
            return
        }
        val detail = _details.value.lastOrNull()
        if (detail == null) {
            _download.update { it?.copy(error = "Open a playlist first.") }
            return
        }
        downloadJob = viewModelScope.launch {
            _download.update { it?.copy(running = true, done = 0, total = 0, error = null, message = null) }
            val tracks = runCatching { allTracks(detail) }.getOrNull()
            if (tracks == null) {
                _download.update { it?.copy(running = false, error = "Couldn't load the songs for this playlist.") }
                return@launch
            }
            DownloadEngine.start(
                context = getApplication(),
                uri = state.uri,
                title = state.title,
                imageUrl = state.imageUrl,
                tracks = tracks,
                quality = state.selected,
                deviceId = prefs.deviceId,
                clientId = prefs.clientId.orEmpty(),
                onProgress = { done, total, _ ->
                    _download.update { it?.copy(done = done, total = total) }
                },
                onFinished = { outcome -> finishDownload(state.uri, outcome) },
            )
            DownloadService.start(getApplication())
        }
    }

    /** Runs when the background engine finishes a manual download. */
    private fun finishDownload(uri: String, outcome: DownloadOutcome) {
        viewModelScope.launch {
            val info = audioStore.info(uri)
            _downloadedUris.value = audioStore.downloadedUris()
            val dialogOpen = _download.value != null
            _download.update { cur ->
                if (cur == null || cur.uri != uri) cur
                else cur.copy(
                    running = false,
                    done = outcome.done,
                    total = outcome.done + outcome.failed,
                    downloaded = info != null,
                    savedQuality = info?.quality,
                    savedTracks = info?.tracks?.size ?: 0,
                    message = when {
                        outcome.cancelled -> "Download cancelled."
                        outcome.failed > 0 ->
                            "${outcome.done} downloaded, ${outcome.failed} failed. ${outcome.errors.firstOrNull().orEmpty()}"
                        else -> "Downloaded ${outcome.done} songs."
                    },
                    error = if (outcome.failed > 0 && outcome.done == 0) outcome.errors.firstOrNull() else null,
                )
            }
            if (!dialogOpen) {
                if (outcome.failed > 0) {
                    reportDownloadFailure(outcome)
                } else if (outcome.done > 0 && !outcome.cancelled) {
                    android.widget.Toast.makeText(
                        getApplication<android.app.Application>(),
                        "Downloaded ${outcome.done} songs.",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        DownloadEngine.cancel()
        _download.update { it?.copy(running = false, message = "Download cancelled.") }
    }

    fun deleteDownload() {
        val state = _download.value ?: return
        if (state.running) return
        viewModelScope.launch {
            val removed = audioStore.delete(state.uri)
            _downloadedUris.value = audioStore.downloadedUris()
            _download.update {
                it?.copy(
                    downloaded = false,
                    savedQuality = null,
                    savedTracks = 0,
                    message = if (removed) "Download deleted." else "Nothing to delete.",
                )
            }
        }
    }

    private suspend fun allTracks(detail: Detail): List<TrackItem>? = when (detail) {
        is Detail.Playlist -> {
            val out = mutableListOf<TrackItem>()
            var offset = 0
            do {
                val page = api.playlistTracks(detail.item.id, offset)
                out += page.items
                offset += PAGE_SIZE
            } while (page.hasMore && offset < 10_000)
            out
        }
        Detail.Liked -> {
            val out = mutableListOf<TrackItem>()
            var offset = 0
            do {
                val page = api.likedSongs(offset)
                out += page.items
                offset += PAGE_SIZE
            } while (page.hasMore && offset < 10_000)
            out
        }
        is Detail.Album -> api.album(detail.item.id).second
        is Detail.HomeShelf -> _collection.value?.tracks
    }

    private fun contextUriOf(detail: Detail): String? = when (detail) {
        is Detail.Playlist -> detail.item.uri
        is Detail.Album -> detail.item.uri
        Detail.Liked -> _me.value?.id?.let { "spotify:user:$it:collection" }
        is Detail.HomeShelf -> _collection.value?.contextUri
    }

    /** Brings a downloaded list up to date when it is opened. */
    private fun syncDownloaded(detail: Detail) {
        val uri = contextUriOf(detail) ?: return
        if (uri !in _downloadedUris.value) return
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            val info = audioStore.info(uri) ?: return@launch
            val tracks = runCatching { allTracks(detail) }.getOrNull() ?: return@launch
            val outcome = runCatching {
                audioStore.sync(uri, tracks, { auth.accessToken() }, prefs.deviceId, prefs.clientId.orEmpty())
            }.getOrNull() ?: return@launch
            _downloadedUris.value = audioStore.downloadedUris()
            reportDownloadFailure(outcome)
            if (outcome.done > 0) {
                android.widget.Toast.makeText(
                    getApplication<android.app.Application>(),
                    "Added ${outcome.done} new song(s) to ${info.title}.",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    /** Checks every downloaded list for newly added or removed songs. */
    private suspend fun syncAllDownloaded() {
        for (uri in audioStore.downloadedUris()) {
            val info = audioStore.info(uri) ?: continue
            val tracks = runCatching { tracksForUri(uri) }.getOrNull() ?: continue
            val outcome = runCatching {
                audioStore.sync(uri, tracks, { auth.accessToken() }, prefs.deviceId, prefs.clientId.orEmpty())
            }.getOrNull() ?: continue
            reportDownloadFailure(outcome)
            if (outcome.done > 0) {
                android.widget.Toast.makeText(
                    getApplication<android.app.Application>(),
                    "Added ${outcome.done} new song(s) to ${info.title}.",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
        _downloadedUris.value = audioStore.downloadedUris()
    }

    private suspend fun tracksForUri(uri: String): List<TrackItem>? = when {
        uri.startsWith("spotify:playlist:") -> {
            val id = uri.removePrefix("spotify:playlist:")
            val out = mutableListOf<TrackItem>()
            var offset = 0
            do {
                val page = api.playlistTracks(id, offset)
                out += page.items
                offset += PAGE_SIZE
            } while (page.hasMore && offset < 10_000)
            out
        }
        uri.startsWith("spotify:album:") -> api.album(uri.removePrefix("spotify:album:")).second
        uri.endsWith(":collection") -> {
            val out = mutableListOf<TrackItem>()
            var offset = 0
            do {
                val page = api.likedSongs(offset)
                out += page.items
                offset += PAGE_SIZE
            } while (page.hasMore && offset < 10_000)
            out
        }
        else -> null
    }

    // --- Friends ---

    private val friendsClient = FriendsClient(prefs, api)
    private val _friends = MutableStateFlow(FriendsState(friendsClient.isSignedIn))
    val friends = _friends.asStateFlow()
    private var friendsSignIn: FriendsSignIn? = null
    private var friendsJob: Job? = null

    /** Starts the friends sign-in, or reopens its page if one is already waiting. */
    fun signInToFriends(openPage: (Uri) -> Unit) {
        friendsSignIn?.takeIf { friendsJob?.isActive == true }?.let { return openPage(Uri.parse(it.url)) }
        friendsJob = viewModelScope.launch {
            try {
                val signIn = friendsClient.startSignIn().also { friendsSignIn = it }
                _friends.value = FriendsState(signedIn = false, code = signIn.code)
                openPage(Uri.parse(signIn.url))
                friendsClient.finishSignIn(signIn)
                _friends.value = FriendsState(signedIn = true, loading = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _friends.value = FriendsState(signedIn = false, error = friendly(e))
            }
        }
    }

    suspend fun refreshFriends() {
        _friends.update { it.copy(loading = true) }
        try {
            val list = friendsClient.friends()
            _friends.value = FriendsState(signedIn = true, friends = list)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _friends.update { it.copy(signedIn = friendsClient.isSignedIn, loading = false, error = friendly(e)) }
        }
    }

    fun signOutOfFriends() {
        friendsJob?.cancel()
        friendsSignIn = null
        friendsClient.signOut()
        _friends.value = FriendsState(signedIn = false)
    }

    // --- App updates ---

    /** Also called when the app comes back, because timers can stall while the phone sleeps. */
    fun checkForUpdatesIfDue() {
        if (System.currentTimeMillis() - lastUpdateCheck < UPDATE_INTERVAL_MS) return
        lastUpdateCheck = System.currentTimeMillis()
        viewModelScope.launch { runCatching { updater.check() } }
        viewModelScope.launch { runCatching { WrappedCheck.fetch() }.onSuccess { _wrapped.value = it } }
    }

    /** The Settings button: always checks, and says what it found. */
    fun checkForUpdatesNow(onResult: (String) -> Unit) {
        lastUpdateCheck = System.currentTimeMillis()
        viewModelScope.launch {
            runCatching { updater.check(ignoreDismissed = true) }
                .onSuccess { if (it == null) onResult("You're on the latest version.") }
                .onFailure { onResult(if (it is java.io.IOException) "Couldn't check for updates. Check your internet connection." else friendly(it)) }
        }
    }

    fun installUpdate(update: AppUpdate) {
        viewModelScope.launch { updater.downloadAndInstall(update) }
    }

    // --- Add to playlist ---

    /** True when Spotify hasn't given this app permission to change playlists yet. */
    private val _needsPlaylistPermission = MutableStateFlow(!auth.canEditPlaylists)
    val needsPlaylistPermission = _needsPlaylistPermission.asStateFlow()

    /** Spotify only lets apps change playlists you made or collaborate on. */
    fun editablePlaylists(): List<PlaylistItem> {
        val myId = _me.value?.id
        return _library.value.playlists.filter { (myId != null && it.ownerId == myId) || it.collaborative }
    }

    /** Song links in each of your playlists, filled in as the add-to-playlist sheet needs them. */
    private val _playlistContents = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val playlistContents = _playlistContents.asStateFlow()

    /** Looks up which playlists already contain songs (only ones not checked yet this session). */
    fun loadPlaylistContents(playlists: List<PlaylistItem>) {
        playlists.filter { it.id !in _playlistContents.value }.forEach { p ->
            viewModelScope.launch {
                runCatching { api.playlistUris(p.id) }
                    .onSuccess { uris -> _playlistContents.update { it + (p.id to uris) } }
            }
        }
    }

    fun addToPlaylist(playlist: PlaylistItem, trackUri: String, onResult: (String) -> Unit) {
        if (trackUri.startsWith("spotify:local:")) {
            onResult("Spotify doesn't let apps add local files to playlists.")
            return
        }
        if (_playlistContents.value[playlist.id]?.contains(trackUri) == true) {
            onResult("Already in ${playlist.name}")
            return
        }
        // Count it as added straight away, so a second tap can't add it twice.
        _playlistContents.update { it + (playlist.id to (it[playlist.id].orEmpty() + trackUri)) }
        viewModelScope.launch {
            try {
                api.addToPlaylist(playlist.id, trackUri)
                val bump = { p: PlaylistItem -> if (p.id == playlist.id) p.copy(trackCount = p.trackCount + 1) else p }
                _library.update { it.copy(playlists = it.playlists.map(bump)) }
                setHomePlaylists { it.map(bump) }
                onResult("Added to ${playlist.name}")
            } catch (e: ApiException) {
                _playlistContents.update { it + (playlist.id to (it[playlist.id].orEmpty() - trackUri)) }
                if (e.code == 401 || e.code == 403) {
                    _needsPlaylistPermission.value = true
                    onResult("Spotify needs your OK to edit playlists first.")
                } else onResult(friendly(e))
            } catch (e: Exception) {
                _playlistContents.update { it + (playlist.id to (it[playlist.id].orEmpty() - trackUri)) }
                onResult(friendly(e))
            }
        }
    }

    fun loadQueue() {
        viewModelScope.launch {
            _queue.update { it.copy(loading = true, error = null) }
            runCatching { api.queue() }
                .onSuccess { q -> _queue.value = QueueState(q.current, q.items) }
                .onFailure { e -> _queue.update { it.copy(loading = false, error = friendly(e)) } }
        }
    }

    fun updateSettings(change: (UiSettings) -> UiSettings) = prefs.update(change)

    private fun friendly(e: Throwable): String = when {
        e is ApiException && e.code == 403 ->
            "Spotify said no (403). Make sure your Spotify account is added under \"User Management\" in the developer dashboard."
        e is ApiException && e.code == 429 -> "Spotify says we're asking too often. Wait a minute and try again."
        e is java.io.IOException -> "No internet connection."
        else -> e.message ?: "Something went wrong."
    }

    override fun onCleared() {
        player.close()
    }
}
