package dev.vibe.pixelspot.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.vibe.pixelspot.DownloadState
import dev.vibe.pixelspot.offline.DownloadQuality
import dev.vibe.pixelspot.pixelplay.ui.theme.GoogleSansRounded

/**
 * Download popup. It is built from the app's current colours and shapes, so it follows
 * whichever theme (including the glass ones) is selected.
 */
@Composable
fun DownloadDialog(
    state: DownloadState,
    onQuality: (DownloadQuality) -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            val shape = skinShape(28.dp) { panelCorner }
            Surface(
                shape = shape,
                color = glassy(MaterialTheme.colorScheme.surfaceContainerHigh, 0.96f),
                modifier = Modifier
                    .fillMaxWidth()
                    .glassEdge(shape),
            ) {
                Column(
                    Modifier
                        .padding(20.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            skinIcon(Icons.Rounded.Download),
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Download",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            fontFamily = GoogleSansRounded,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        state.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(14.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DownloadQuality.entries.forEach { q ->
                            val selected = state.selected == q
                            val container =
                                if (selected) glassy(MaterialTheme.colorScheme.primaryContainer, 0.9f)
                                else glassy(MaterialTheme.colorScheme.surfaceContainerLow)
                            Surface(
                                shape = skinShape(18.dp) { cardCorner },
                                color = container,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !state.running) { onQuality(q) },
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            q.label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            q.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            skinIcon(Icons.Rounded.Check),
                                            "Selected",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    if (state.running) {
                        val progress = if (state.total > 0) state.done.toFloat() / state.total else 0f
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Downloading ${state.done} / ${state.total} songs…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        state.message?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        state.error?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.running) {
                            FilledTonalButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                                Text("Cancel")
                            }
                            TextButton(onClick = onClose) {
                                Text("Hide")
                            }
                        } else if (state.downloaded && state.selected == state.savedQuality) {
                            Button(
                                onClick = onDelete,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Delete download")
                            }
                        } else if (state.downloaded) {
                            Button(onClick = onDownload, modifier = Modifier.weight(1f)) {
                                Text("Download again")
                            }
                            FilledTonalButton(onClick = onDelete, modifier = Modifier.weight(1f)) {
                                Text("Delete")
                            }
                        } else {
                            Button(onClick = onDownload, modifier = Modifier.weight(1f)) {
                                Text("Download")
                            }
                        }
                    }
                    if (!state.running) {
                        TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) {
                            Text("Close")
                        }
                    }
                }
            }
        }
    }
}
