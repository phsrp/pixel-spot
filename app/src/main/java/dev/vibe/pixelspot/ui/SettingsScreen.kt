package dev.vibe.pixelspot.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.vibe.pixelspot.lock.LockScreenService
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.vibe.pixelspot.data.UiSettings
import dev.vibe.pixelspot.pixelplay.ui.theme.GoogleSansRounded
import dev.vibe.pixelspot.player.RemoteStatus

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    settings: UiSettings,
    status: RemoteStatus,
    userName: String?,
    inApp: Boolean,
    needsPlayPermission: Boolean,
    onAllowPlaying: () -> Unit,
    onChange: ((UiSettings) -> UiSettings) -> Unit,
    onReconnect: () -> Unit,
    onFriendsOff: () -> Unit,
    onLogout: () -> Unit,
    appVersion: String,
    onCheckForUpdates: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = BottomBarSpace),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, fontFamily = GoogleSansRounded,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp))

        AppearanceGroup(settings, onChange)
        ThemeGroup(settings, onChange)

        Group("Player") {
            SwitchRow(
                "Play music in Pixel Spot",
                "Off: the Spotify app plays it. Local files and offline music always play through Spotify",
                settings.playInApp,
            ) { v ->
                onChange { it.copy(playInApp = v) }
                onReconnect()
            }
            if (settings.playInApp && needsPlayPermission) {
                Text("Spotify needs your OK first. You'll see its login page once more.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onAllowPlaying) { Text("Allow playing music") }
            }
            SwitchRow("Wavy progress bar", "The seek bar waves while music plays", settings.wavyProgress) { v -> onChange { it.copy(wavyProgress = v) } }
            SwitchRow("Rounded font", "PixelPlayer's Google Sans Flex (rounded)", settings.roundedFont) { v -> onChange { it.copy(roundedFont = v) } }
        }

        LockScreenGroup(settings, onChange)

        Group("Friends") {
            SwitchRow("Friend activity", "Adds a tab that shows what your Spotify friends are playing", settings.showFriends) { v ->
                onChange { it.copy(showFriends = v) }
                if (!v) onFriendsOff()
            }
            Text(
                "Unofficial: Spotify doesn't offer this to apps, so Pixel Spot signs in as Spotify's desktop app. That breaks Spotify's terms. " +
                    "It could stop working at any time, " +
                    "and Spotify could restrict your account for using it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Group("Spotify") {
            val statusText = when (status) {
                RemoteStatus.Connected -> if (inApp) "Music plays in Pixel Spot" else "Connected to the Spotify app"
                RemoteStatus.Connecting -> "Connecting…"
                RemoteStatus.Disconnected -> "Not connected"
                RemoteStatus.SpotifyNotInstalled -> "The Spotify app isn't installed"
                is RemoteStatus.Failed -> status.message
            }
            if (userName != null) Text("Logged in as $userName", style = MaterialTheme.typography.bodyLarge)
            Text(statusText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onReconnect) { Text("Reconnect") }
                OutlinedButton(onClick = onLogout) { Text("Log out") }
            }
        }

        Group("Updates") {
            Text("Version $appVersion", style = MaterialTheme.typography.bodyLarge)
            Text("Checks automatically when the app opens and every 2 hours while it runs.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onCheckForUpdates) { Text("Check for updates") }
        }

        Group("About") {
            Text(
                "Pixel Spot plays music with Spotify's official web player, or through the Spotify app when you're offline. " +
                    "Lyrics, Spotify-made playlists' song lists and recommendations aren't available to apps like this one.\n\n" +
                    "Interface pieces adapted from PixelPlayer by theovilardo (MIT licence, version from before May 2026). " +
                    "Friend activity and the glass themes' colours come from Mystify (MIT licence).",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun LockScreenGroup(settings: UiSettings, onChange: ((UiSettings) -> UiSettings) -> Unit) {
    val context = LocalContext.current
    fun apply(change: (UiSettings) -> UiSettings) {
        onChange(change)
        LockScreenService.sync(context)
    }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        apply { it.copy(lockScreenPlayer = granted) }
    }
    // Android 14+ lets people switch off "full screen" notifications per app; we need them.
    val nm = context.getSystemService(NotificationManager::class.java)
    var fullScreenAllowed by remember { mutableStateOf(true) }
    var instantAllowed by remember { mutableStateOf(true) }
    var batteryUnrestricted by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        batteryUnrestricted = context.getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(context.packageName)
        fullScreenAllowed = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
        instantAllowed = Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }

    Group("Lock screen") {
        SwitchRow(
            "Lock screen player",
            "Replaces your lock screen with a simple black player and clock while music plays",
            settings.lockScreenPlayer,
        ) { on ->
            if (on && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                apply { it.copy(lockScreenPlayer = on) }
            }
        }
        if (settings.lockScreenPlayer) {
            SwitchRow(
                "Always on",
                "Also shows it when you turn the screen off, dimmed, until the music stops (uses more battery)",
                settings.lockScreenKeepOn,
            ) { v -> apply { it.copy(lockScreenKeepOn = v) } }
            if (!batteryUnrestricted) {
                Text(
                    "OxygenOS may stop the lock screen player in the background to save battery. Let Pixel Spot keep running so it keeps working.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                    runCatching { context.startActivity(intent) }
                }) { Text("Keep it running") }
            }
            if (!instantAllowed && !settings.lockScreenKeepOn) {
                Text(
                    "Optional: allow \"Display over other apps\" so the player is ready the moment you wake your phone, with no delay.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = {
                    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    runCatching { context.startActivity(intent) }
                }) { Text("Remove the delay") }
            }
            if (!fullScreenAllowed) {
                Text("Android is blocking this app from appearing over the lock screen.", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error)
                Button(onClick = {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
                    runCatching { context.startActivity(intent) }
                }) { Text("Allow it") }
            }
            Text(
                "A small \"Lock screen player is on\" notification stays while this is switched on. You can hide it by long-pressing it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun Group(title: String, content: @Composable () -> Unit) {
    Surface(shape = skinShape(28.dp) { panelCorner }, color = glassy(MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().glassEdge(skinShape(28.dp) { panelCorner })) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontFamily = GoogleSansRounded,
                color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) }, shape = skinShape(100.dp) { buttonCorner })
        }
    }
}

@Composable
internal fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
