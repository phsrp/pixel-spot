package dev.vibe.pixelspot.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.size.Size
import dev.vibe.pixelspot.FriendsState
import dev.vibe.pixelspot.data.Friend
import dev.vibe.pixelspot.pixelplay.presentation.components.SmartImage
import dev.vibe.pixelspot.pixelplay.presentation.components.subcomps.PlayingEqIcon
import dev.vibe.pixelspot.pixelplay.ui.theme.GoogleSansRounded
import kotlinx.coroutines.delay

@Composable
fun FriendsScreen(state: FriendsState, onSignIn: () -> Unit, onRefresh: suspend () -> Unit, onPlay: (Friend) -> Unit) {
    // Only asks Spotify while this screen is open.
    LaunchedEffect(state.signedIn) {
        while (state.signedIn) {
            onRefresh()
            delay(60_000)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BottomBarSpace)) {
        item { ScreenHeader("Friends") }
        state.error?.let { item { Notice(it) } }
        when {
            !state.signedIn -> item { SignInCard(state.code, onSignIn) }
            state.friends.isNotEmpty() -> items(state.friends, key = { it.id }) { FriendRow(it) { onPlay(it) } }
            state.loading -> item { Loading() }
            state.error == null -> item {
                Notice("Nobody to show yet. Friends appear here if you follow them on Spotify and they share their listening activity.")
            }
        }
    }
}

@Composable
private fun SignInCard(code: String?, onSignIn: () -> Unit) {
    var explaining by remember { mutableStateOf(false) }
    if (explaining) {
        DesktopWarning(
            onContinue = {
                explaining = false
                onSignIn()
            },
            onCancel = { explaining = false },
        )
    }
    Surface(
        shape = skinShape(28.dp) { cardCorner },
        color = glassy(MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .glassEdge(skinShape(28.dp) { cardCorner }),
    ) {
        Column(Modifier.padding(20.dp)) {
            if (code == null) {
                Text("This needs its own sign-in, separate from the one you already did.", style = MaterialTheme.typography.bodyLarge)
            } else {
                Text("Approve this code on Spotify's page:", style = MaterialTheme.typography.bodyLarge)
                Text(code, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, fontFamily = GoogleSansRounded)
                Text("\"Spotify for Desktop\" on that page means Pixel Spot. Come back here after approving it.", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.size(14.dp))
            Button(onClick = { if (code == null) explaining = true else onSignIn() }) { Text(if (code == null) "Sign in to see friends" else "Open the page again") }
        }
    }
}

/** Spotify's page names its own desktop app, so people need to know first that it's really this app. */
@Composable
private fun DesktopWarning(onContinue: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("\"Spotify for Desktop\" is Pixel Spot") },
        text = {
            Text(
                "Spotify will ask you to connect to \"Spotify for Desktop\". That's really Pixel Spot, not Spotify's computer app.\n\n" +
                    "Spotify doesn't offer your friends list to other apps, so Pixel Spot uses the desktop app's identity to read it. " +
                    "This breaks Spotify's terms, and Spotify could restrict your account for it.\n\n" +
                    "To undo it, turn off Friend activity in Settings. To cancel it on Spotify's side too, use \"Sign out everywhere\" " +
                    "on your Spotify account page.",
            )
        },
        confirmButton = { Button(onClick = onContinue) { Text("I understand") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FriendRow(friend: Friend, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = skinShape(22.dp) { cardCorner }
    Surface(
        shape = shape,
        color = glassy(colors.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(shape)
            .glassEdge(shape)
            .clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 13.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SmartImage(
                model = friend.imageUrl,
                contentDescription = null,
                shape = if (LocalGlass.current == null) MaterialShapes.Cookie9Sided.toShape() else CircleShape,
                targetSize = Size(150, 150),
                modifier = Modifier.size(54.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(friend.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, fontFamily = GoogleSansRounded,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(friend.trackName, friend.artist).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (friend.from.isNotBlank()) {
                    Text(friend.from, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(8.dp))
            if (friend.isListeningNow()) PlayingEqIcon(color = colors.tertiary, modifier = Modifier.size(width = 18.dp, height = 16.dp))
            else Text(ago(friend.playedAt), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

private fun ago(time: Long): String {
    val minutes = (System.currentTimeMillis() - time).coerceAtLeast(0) / 60_000
    return when {
        time <= 0 -> ""
        minutes < 60 -> "$minutes min"
        minutes < 24 * 60 -> "${minutes / 60} h"
        else -> "${minutes / (24 * 60)} d"
    }
}
