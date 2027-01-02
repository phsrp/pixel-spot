package dev.vibe.pixelspot.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.size.Size
import dev.vibe.pixelspot.HomeData
import dev.vibe.pixelspot.data.HomeCard
import dev.vibe.pixelspot.data.Me
import dev.vibe.pixelspot.data.Shelf
import dev.vibe.pixelspot.data.Wrapped
import dev.vibe.pixelspot.pixelplay.presentation.components.SmartImage
import dev.vibe.pixelspot.pixelplay.ui.theme.GoogleSansRounded
import java.util.Calendar

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(me: Me?, data: HomeData, wrapped: Wrapped?, actions: ListActions, onRetry: () -> Unit, onSettings: () -> Unit) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .statusBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("New" to Shelf.NEW, "History" to Shelf.HISTORY, "Discover" to Shelf.DISCOVER).forEach { (label, id) ->
                    TopButton(label) { actions.openShelf(id) }
                }
            }
            Spacer(Modifier.width(8.dp))
            SmartImage(
                model = me?.imageUrl,
                contentDescription = "Your profile, opens Settings",
                shape = if (LocalGlass.current == null) MaterialShapes.Cookie9Sided.toShape() else CircleShape,
                targetSize = Size(140, 140),
                modifier = Modifier
                    .size(46.dp)
                    .clickable(onClick = onSettings),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BottomBarSpace)) {
            item {
                Text(
                    if (me != null) "$greeting, ${me.name.substringBefore(' ')}" else greeting,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    fontFamily = GoogleSansRounded,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 10.dp),
                )
            }
            if (wrapped != null) item { WrappedBanner(wrapped) }
            if (data.error != null) {
                item { Notice(data.error) }
                item { TextButton(onClick = onRetry, modifier = Modifier.padding(start = 12.dp)) { Text("Try again") } }
            }
            item { Shortcuts(data, actions) }
            items(data.shelves, key = { it.id }) { shelf ->
                Column {
                    ShelfTitle(shelf.title) { actions.openShelf(shelf.id) }
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(shelf.cards.take(20), key = { _, c -> c.key }) { i, _ -> HomeCardView(shelf, i, 160.dp, actions) }
                    }
                }
            }
            if (data.loading) item { Loading() }
        }
    }
}

@Composable
private fun TopButton(label: String, onClick: () -> Unit) {
    val shape = skinShape(100.dp) { buttonCorner }
    Surface(
        onClick = onClick,
        shape = shape,
        color = glassy(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.glassEdge(shape),
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            fontFamily = GoogleSansRounded,
        )
    }
}

@Composable
private fun ShelfTitle(title: String, onShowAll: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            fontFamily = GoogleSansRounded,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onShowAll) {
            Text("Show all", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun HomeCardView(shelf: Shelf, index: Int, width: Dp?, actions: ListActions) {
    val shape = skinShape(20.dp) { cover(width ?: 170.dp) }
    when (val card = shelf.cards[index]) {
        is HomeCard.Song -> ArtCard(card.track.name, card.track.artists, card.track.imageUrl, width, { actions.playFrom(shelf, index) }, shape)
        is HomeCard.Album -> ArtCard(card.album.name, card.album.artists, card.album.imageUrl, width, { actions.openAlbum(card.album) }, shape)
        is HomeCard.Playlist ->
            ArtCard(card.playlist.name, card.playlist.owner, card.playlist.imageUrl, width, { actions.openPlaylist(card.playlist) }, shape)
    }
}

/** Liked Songs and your first playlists, two in a row. */
@Composable
private fun Shortcuts(data: HomeData, actions: ListActions) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf(null) + data.playlists.take(5)).chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { p ->
                    val shape = skinShape(18.dp) { cardCorner }
                    Surface(
                        onClick = { if (p == null) actions.openLiked() else actions.openPlaylist(p) },
                        shape = shape,
                        color = glassy(c.surfaceContainerHigh),
                        contentColor = c.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .glassEdge(shape),
                    ) {
                        Row(Modifier.height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (p == null) Box(
                                Modifier
                                    .size(56.dp)
                                    .background(Brush.linearGradient(listOf(c.primary, c.tertiary))),
                                contentAlignment = Alignment.Center,
                            ) { Icon(skinIcon(Icons.Rounded.Favorite), null, tint = c.onPrimary) }
                            else SmartImage(p.imageUrl, null, shape = RoundedCornerShape(0.dp), targetSize = Size(160, 160), modifier = Modifier.size(56.dp))
                            Text(
                                p?.name ?: "Liked Songs",
                                Modifier.padding(horizontal = 10.dp),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = GoogleSansRounded,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** "Show all": everything in one row, and where the buttons at the top of Home lead. */
@Composable
fun ShelfScreen(shelf: Shelf?, loading: Boolean, actions: ListActions, onBack: () -> Unit) {
    val songs = shelf != null && shelf.cards.all { it is HomeCard.Song }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = BottomBarSpace),
        verticalArrangement = Arrangement.spacedBy(if (songs) 0.dp else 16.dp),
    ) {
        item(span = { GridItemSpan(2) }) {
            Column(Modifier.statusBarsPadding()) {
                FilledTonalIconButton(onClick = onBack, modifier = Modifier.padding(8.dp)) { Icon(skinIcon(Icons.AutoMirrored.Rounded.ArrowBack), "Back") }
                if (shelf != null) {
                    Text(
                        shelf.title,
                        Modifier.padding(horizontal = 20.dp),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GoogleSansRounded,
                    )
                    if (shelf.about.isNotBlank()) Text(
                        shelf.about,
                        Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        if (shelf == null || shelf.cards.isEmpty()) {
            item(span = { GridItemSpan(2) }) {
                if (loading) Loading() else Notice("Nothing here yet. Play some music and look again later.")
            }
        } else if (songs) {
            itemsIndexed(shelf.cards, key = { _, c -> c.key }, span = { _, _ -> GridItemSpan(2) }) { i, c ->
                val song = c as HomeCard.Song
                TrackRow(
                    song.track, song.track.uri == actions.currentUri, actions.isPlaying,
                    { actions.playFrom(shelf, i) }, { actions.queue(song.track) }, song.note,
                )
            }
        } else {
            itemsIndexed(shelf.cards, key = { _, c -> c.key }) { i, _ ->
                Box(Modifier.padding(horizontal = 10.dp)) { HomeCardView(shelf, i, null, actions) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WrappedBanner(wrapped: Wrapped) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(36.dp))
            .background(Brush.linearGradient(listOf(c.tertiary, c.primary)))
            .clickable { openWrapped(context, wrapped.link) },
    ) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 44.dp, y = (-44).dp)
                .size(190.dp)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(c.onPrimary.copy(alpha = 0.12f)),
        )
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${wrapped.year}", style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Black,
                fontFamily = GoogleSansRounded, color = c.onPrimary)
            Text("Your Spotify Wrapped is here", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                fontFamily = GoogleSansRounded, color = c.onPrimary)
            Spacer(Modifier.height(8.dp))
            Surface(shape = CircleShape, color = c.onPrimary, contentColor = c.primary) {
                Text("Open in Spotify", Modifier.padding(horizontal = 20.dp, vertical = 10.dp), fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
