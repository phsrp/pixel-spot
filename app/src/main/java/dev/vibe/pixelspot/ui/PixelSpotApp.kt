package dev.vibe.pixelspot.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.vibe.pixelspot.Detail
import dev.vibe.pixelspot.MainViewModel
import dev.vibe.pixelspot.R
import dev.vibe.pixelspot.Tab
import dev.vibe.pixelspot.data.HomeCard
import coil.size.Size
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.vibe.pixelspot.pixelplay.presentation.components.LocalMaterialTheme
import dev.vibe.pixelspot.pixelplay.presentation.components.MiniPlayerContentInternal
import dev.vibe.pixelspot.pixelplay.presentation.components.SmartImage
import dev.vibe.pixelspot.pixelplay.presentation.components.scoped.CustomNavigationBarItem
import dev.vibe.pixelspot.player.RemoteStatus
import kotlinx.coroutines.delay

@Composable
fun PixelSpotApp(vm: MainViewModel, onLogin: (String) -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val artwork by vm.player.artwork.collectAsStateWithLifecycle()
    val loggedIn by vm.loggedIn.collectAsStateWithLifecycle()

    PixelSpotTheme(settings, artwork) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (!loggedIn) {
                val error by vm.loginError.collectAsStateWithLifecycle()
                SetupScreen(vm.prefs.clientId, error, onLogin)
            } else {
                MainScaffold(vm, onLogin)
            }

            val update by vm.updater.state.collectAsStateWithLifecycle()
            UpdateDialog(update, onUpdate = vm::installUpdate, onLater = vm.updater::dismiss)
        }
    }
}

@Composable
private fun MainScaffold(vm: MainViewModel, onLogin: (String) -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val tab by vm.tab.collectAsStateWithLifecycle()
    val details by vm.details.collectAsStateWithLifecycle()
    val np by vm.player.nowPlaying.collectAsStateWithLifecycle()
    val artwork by vm.player.artwork.collectAsStateWithLifecycle()
    val liked by vm.player.isLiked.collectAsStateWithLifecycle()
    val status by vm.player.status.collectAsStateWithLifecycle()
    val me by vm.me.collectAsStateWithLifecycle()
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var addSheetOpen by rememberSaveable { mutableStateOf(false) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    val needsPlaylistPermission by vm.needsPlaylistPermission.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val needsPlayPermission by vm.needsPlayPermission.collectAsStateWithLifecycle()
    val inApp by vm.player.inApp.collectAsStateWithLifecycle()
    fun toast(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()

    // Get the player ready as soon as we're logged in (e.g. right after the login page).
    LaunchedEffect(Unit) { vm.connectPlayer(context) }
    LaunchedEffect(Unit) { vm.player.problems.collect { toast(it) } }

    val actions = ListActions(
        currentUri = np?.trackUri,
        isPlaying = np?.isPaused == false,
        playTrack = { vm.player.play(it.uri) },
        queue = { vm.player.queue(it.uri) },
        openPlaylist = { vm.open(Detail.Playlist(it)) },
        openAlbum = { vm.open(Detail.Album(it)) },
        openLiked = { vm.open(Detail.Liked) },
        playFrom = { shelf, i ->
            val songs = shelf.cards.drop(i).filterIsInstance<HomeCard.Song>().map { it.track.uri }.distinct()
            if (songs.first().startsWith("spotify:track:")) vm.player.playSongs(songs.filter { it.startsWith("spotify:track:") }, 0)
            else vm.player.play(songs.first())
        },
        openShelf = { vm.open(Detail.HomeShelf(it)) },
    )

    BackHandler(enabled = playerOpen || details.isNotEmpty() || tab != Tab.HOME) {
        if (playerOpen) playerOpen = false else vm.back()
    }

    // Re-read saved local-file artwork whenever a new picture gets saved.
    val artVersion by vm.player.localArt.version.collectAsStateWithLifecycle()
    val artLookup: (dev.vibe.pixelspot.data.TrackItem) -> Any? = remember(artVersion) {
        { t -> if (t.isLocal) vm.player.localArt.find(t.name) else null }
    }

    CompositionLocalProvider(LocalTrackArt provides artLookup) {
    // What the floating bars see through to in the glass themes.
    val backdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (LocalGlass.current != null) Modifier.layerBackdrop(backdrop) else Modifier)) {
        GlassBackground()
        AnimatedContent(
            targetState = details.lastOrNull() to tab,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "screen",
        ) { (detail, currentTab) ->
            if (detail is Detail.HomeShelf) {
                val home by vm.home.collectAsStateWithLifecycle()
                ShelfScreen(home.shelf(detail.id), home.loading, actions, onBack = { vm.back() })
            } else if (detail != null) {
                val c by vm.collection.collectAsStateWithLifecycle()
                c?.let { col ->
                    CollectionScreen(
                        c = col,
                        actions = actions,
                        onBack = { vm.back() },
                        onPlay = { i -> vm.playCollection(col, i) },
                        onShuffle = { vm.shuffleCollection(col) },
                        onLoadMore = { vm.loadMore() },
                        onDownload = {
                            vm.saveListForOffline()
                            if (openInSpotify(context, col.contextUri)) toast("Tap the download arrow in Spotify to keep this offline.")
                            else toast("Install the Spotify app to download music.")
                        },
                    )
                }
            } else when (currentTab) {
                Tab.HOME -> {
                    val home by vm.home.collectAsStateWithLifecycle()
                    val wrapped by vm.wrapped.collectAsStateWithLifecycle()
                    HomeScreen(me, home, wrapped, actions, onRetry = { vm.refreshHome() })
                }
                Tab.SEARCH -> {
                    val results by vm.search.collectAsStateWithLifecycle()
                    val searching by vm.searching.collectAsStateWithLifecycle()
                    SearchScreen(results, searching, vm::search, actions)
                }
                Tab.LIBRARY -> {
                    val lib by vm.library.collectAsStateWithLifecycle()
                    LibraryScreen(lib, actions, onMovePlaylist = vm::movePlaylist)
                }
                Tab.FRIENDS -> {
                    val friends by vm.friends.collectAsStateWithLifecycle()
                    FriendsScreen(
                        friends,
                        onSignIn = { vm.signInToFriends { openPage(context, it) } },
                        onRefresh = vm::refreshFriends,
                        onPlay = { if (it.trackUri.isNotBlank()) vm.player.play(it.trackUri) },
                    )
                }
                Tab.SETTINGS -> SettingsScreen(
                    settings = settings,
                    status = status,
                    userName = me?.name,
                    inApp = inApp,
                    needsPlayPermission = needsPlayPermission,
                    onAllowPlaying = { vm.prefs.clientId?.let(onLogin) },
                    onChange = vm::updateSettings,
                    onReconnect = { vm.reconnectPlayer(context) },
                    onFriendsOff = vm::signOutOfFriends,
                    onLogout = vm::logout,
                    appVersion = vm.updater.currentVersion,
                    onCheckForUpdates = {
                        vm.checkForUpdatesNow { msg ->
                            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }
        }

        // Mini player sitting on top of the floating navigation bar, PixelPlayer style.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            val current = np
            if (current != null) {
                FloatingBar(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.tertiary,
                    backdrop = backdrop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { playerOpen = true },
                ) {
                    MiniPlayerColors {
                    MiniPlayerContentInternal(
                        title = current.title,
                        artist = current.artist,
                        artModel = artwork,
                        isPlaying = !current.isPaused,
                        isCastConnecting = false,
                        isPreparingPlayback = false,
                        onPlayPause = vm.player::togglePlay,
                        isLiked = liked,
                        onLike = vm.player::toggleLike,
                        cornerRadiusAlb = 10.dp,
                        onNext = vm.player::next,
                        progress = { if (current.durationMs > 0) current.livePosition().toFloat() / current.durationMs else 0f },
                    )
                    }
                }
                Spacer(Modifier.height(8.dp))
            } else if (status !is RemoteStatus.Connected && status !is RemoteStatus.Disconnected) {
                StatusPill(status, onRetry = { vm.reconnectPlayer(context) })
                Spacer(Modifier.height(4.dp))
            } else if (settings.playInApp && needsPlayPermission) {
                Pill("New: Pixel Spot can play music itself. Tap to allow it on Spotify's login page.") { vm.prefs.clientId?.let(onLogin) }
                Spacer(Modifier.height(4.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
            FloatingBar(
                shape = RoundedCornerShape(36.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                backdrop = backdrop,
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NavItem(tab, Tab.HOME, "Home", R.drawable.rounded_home_24, R.drawable.round_home_24, vm::selectTab, details.isEmpty())
                    NavItem(tab, Tab.SEARCH, "Search", R.drawable.rounded_search_24, R.drawable.rounded_search_24, vm::selectTab, details.isEmpty())
                    NavItem(tab, Tab.LIBRARY, "Library", R.drawable.rounded_library_music_24, R.drawable.round_library_music_24, vm::selectTab, details.isEmpty())
                    if (settings.showFriends) {
                        NavItem(tab, Tab.FRIENDS, "Friends", R.drawable.rounded_person_24, R.drawable.rounded_person_24, vm::selectTab, details.isEmpty())
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            SettingsButton(me?.imageUrl, tab == Tab.SETTINGS && details.isEmpty(), backdrop) { vm.selectTab(Tab.SETTINGS) }
            }
        }

        AnimatedVisibility(
            visible = playerOpen && np != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            np?.let { current ->
                FullPlayer(
                    np = current,
                    artwork = artwork,
                    isLiked = liked,
                    wavy = settings.wavyProgress,
                    onCollapse = { playerOpen = false },
                    onPlayPause = vm.player::togglePlay,
                    onNext = vm.player::next,
                    onPrevious = vm.player::previous,
                    onSeek = vm.player::seekTo,
                    onShuffle = vm.player::toggleShuffle,
                    onRepeat = vm.player::toggleRepeat,
                    onLike = vm.player::toggleLike,
                    onAddToPlaylist = { addSheetOpen = true },
                    onOpenQueue = { queueOpen = true },
                )
            }
        }

        val current = np
        if (queueOpen && current != null) {
            val queue by vm.queue.collectAsStateWithLifecycle()
            // Also refreshes when the song changes; Spotify needs a moment to update the queue.
            LaunchedEffect(current.trackUri) {
                delay(if (queue.current == null) 0 else 800)
                vm.loadQueue()
            }
            QueueSheet(queue, isPlaying = !current.isPaused, onDismiss = { queueOpen = false })
        }
        if (addSheetOpen && current != null) {
            val editable = remember(addSheetOpen) { vm.editablePlaylists() }
            val contents by vm.playlistContents.collectAsStateWithLifecycle()
            LaunchedEffect(editable) { vm.loadPlaylistContents(editable) }
            AddToPlaylistSheet(
                songTitle = current.title,
                playlists = editable,
                contents = contents,
                trackUri = current.trackUri,
                needsPermission = needsPlaylistPermission,
                onAllow = { vm.prefs.clientId?.let(onLogin) },
                onPick = { p ->
                    addSheetOpen = false
                    vm.addToPlaylist(p, current.trackUri) { msg ->
                        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = { addSheetOpen = false },
            )
        }
    }
    }
}

/** Your Spotify picture, next to the navigation bar. */
@Composable
internal fun SettingsButton(picture: String?, selected: Boolean, backdrop: Backdrop, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    FloatingBar(
        shape = CircleShape,
        color = if (selected) c.primary else c.surfaceContainerHigh,
        backdrop = backdrop,
        modifier = Modifier.size(72.dp),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (selected) Modifier.background(c.primary) else Modifier)
                .clickable(onClickLabel = "Settings", onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (picture != null) SmartImage(picture, "Settings", shape = CircleShape, targetSize = Size(200, 200), modifier = Modifier.size(62.dp))
            else Icon(painterResource(R.drawable.rounded_settings_24), "Settings", tint = if (selected) c.onPrimary else c.onSurface)
        }
    }
}

/** PixelPlayer draws the mini player on its accent colour. On glass it needs light text instead. */
@Composable
internal fun MiniPlayerColors(content: @Composable () -> Unit) {
    val look = LocalGlass.current
    val scheme = LocalMaterialTheme.current
    CompositionLocalProvider(
        LocalMaterialTheme provides if (look == null) scheme else scheme.copy(onTertiary = scheme.onSurface, tertiary = scheme.surfaceContainerHigh),
        content = content,
    )
}

@Composable
internal fun androidx.compose.foundation.layout.RowScope.NavItem(
    current: Tab,
    tab: Tab,
    label: String,
    icon: Int,
    selectedIcon: Int,
    onSelect: (Tab) -> Unit,
    noDetailOpen: Boolean,
) {
    CustomNavigationBarItem(
        selected = current == tab && noDetailOpen,
        onClick = { onSelect(tab) },
        icon = { Icon(painterResource(icon), label) },
        selectedIcon = { Icon(painterResource(selectedIcon), label) },
        label = { Text(label) },
    )
}

@Composable
private fun StatusPill(status: RemoteStatus, onRetry: () -> Unit) {
    val text = when (status) {
        RemoteStatus.Connecting -> "Connecting to Spotify…"
        RemoteStatus.SpotifyNotInstalled -> "Install the Spotify app to play music"
        is RemoteStatus.Failed -> status.message + "  Tap to retry."
        else -> ""
    }
    Pill(text, onRetry.takeIf { status is RemoteStatus.Failed })
}

/** Opens a playlist, album or Liked Songs in the Spotify app. False if it isn't installed. */
internal fun openInSpotify(context: android.content.Context, uri: String?): Boolean {
    val target = when {
        uri == null -> "spotify:"
        uri.endsWith(":collection") -> "spotify:collection:tracks"
        else -> uri
    }
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(target))
        .setPackage("com.spotify.music")
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { context.startActivity(intent) }.isSuccess
}

/** Opens Wrapped in the Spotify app, or Spotify's Play Store page if it isn't installed. */
internal fun openWrapped(context: android.content.Context, link: String) {
    if (!openInSpotify(context, link)) openSpotifyInStore(context)
}

private fun openSpotifyInStore(context: android.content.Context) {
    fun view(page: String) = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(page))
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(view("market://details?id=com.spotify.music").setPackage("com.android.vending")) }
        .onFailure { openPage(context, android.net.Uri.parse("https://play.google.com/store/apps/details?id=com.spotify.music")) }
}

private fun openPage(context: android.content.Context, page: android.net.Uri) {
    runCatching { androidx.browser.customtabs.CustomTabsIntent.Builder().build().launchUrl(context, page) }
}

@Composable
private fun Pill(text: String, onClick: (() -> Unit)?) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = glassy(MaterialTheme.colorScheme.tertiaryContainer, 0.9f),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onClick != null) { onClick?.invoke() },
    ) {
        Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
