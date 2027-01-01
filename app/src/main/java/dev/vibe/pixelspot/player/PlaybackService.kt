package dev.vibe.pixelspot.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.vibe.pixelspot.MainActivity
import dev.vibe.pixelspot.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps [WebPlayer] running with the app closed or the screen off, and gives Android the media
 * controls for it: the notification, headphone buttons and the phone's island, which open Pixel Spot.
 */
class PlaybackService : Service() {

    companion object {
        private const val CHANNEL = "playback"
        private const val ID = 3
        private const val PAUSED_TIMEOUT_MS = 10 * 60_000L
        private const val ACTION_TOGGLE = "dev.vibe.pixelspot.TOGGLE"
        private const val ACTION_NEXT = "dev.vibe.pixelspot.NEXT"
        private const val ACTION_PREVIOUS = "dev.vibe.pixelspot.PREVIOUS"

        private var running = false

        fun start(context: Context) {
            if (running) return
            runCatching { ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java)) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: WebPlayer
    private lateinit var session: MediaSession
    private lateinit var wakeLock: PowerManager.WakeLock
    private var pausedTimeout: Job? = null

    /** Headphones unplugged: don't carry on through the speaker. */
    private val headphonesGone = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = player.pause()
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        player = WebPlayer.get(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Now playing", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Controls for music playing in Pixel Spot" }
        )
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PixelSpot:playback")
        session = MediaSession(this, "PixelSpot").apply {
            setSessionActivity(openApp())
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = player.resume()
                override fun onPause() = player.pause()
                override fun onSkipToNext() = player.next()
                override fun onSkipToPrevious() = player.previous()
                override fun onSeekTo(pos: Long) = player.seekTo(pos)
                override fun onStop() = player.pause()
            })
            isActive = true
        }
        show(player.nowPlaying.value, player.artwork.value)
        ContextCompat.registerReceiver(
            this, headphonesGone, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        scope.launch {
            combine(player.nowPlaying, player.artwork) { np, art -> np to art }.collect { (np, art) -> show(np, art) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> player.togglePlay()
            ACTION_NEXT -> player.next()
            ACTION_PREVIOUS -> player.previous()
        }
        return START_NOT_STICKY
    }

    private fun show(np: NowPlaying?, art: Bitmap?) {
        val playing = np?.isPaused == false
        if (playing && !wakeLock.isHeld) wakeLock.acquire()
        if (!playing && wakeLock.isHeld) wakeLock.release()

        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, np?.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, np?.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, np?.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, np?.durationMs ?: 0)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                .build()
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
                )
                .setState(
                    when { np == null -> PlaybackState.STATE_STOPPED; playing -> PlaybackState.STATE_PLAYING; else -> PlaybackState.STATE_PAUSED },
                    np?.livePosition() ?: 0,
                    if (playing) 1f else 0f,
                )
                .build()
        )
        ServiceCompat.startForeground(this, ID, notification(np, art), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)

        if (playing) {
            pausedTimeout?.cancel()
            pausedTimeout = null
        } else if (pausedTimeout == null) {
            // Don't sit in the background forever after the music stops.
            pausedTimeout = scope.launch {
                delay(PAUSED_TIMEOUT_MS)
                stopSelf()
            }
        }
    }

    private fun notification(np: NowPlaying?, art: Bitmap?): Notification {
        val playing = np?.isPaused == false
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(np?.title ?: getString(R.string.app_name))
            .setContentText(np?.artist)
            .setLargeIcon(art)
            .setContentIntent(openApp())
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .addAction(action(R.drawable.rounded_skip_previous_24, "Previous", ACTION_PREVIOUS))
            .addAction(
                if (playing) action(R.drawable.rounded_pause_24, "Pause", ACTION_TOGGLE)
                else action(R.drawable.rounded_play_arrow_24, "Play", ACTION_TOGGLE)
            )
            .addAction(action(R.drawable.rounded_skip_next_24, "Next", ACTION_NEXT))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun action(icon: Int, label: String, action: String): Notification.Action {
        val intent = Intent(this, PlaybackService::class.java).setAction(action)
        val pending = PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(this, icon), label, pending).build()
    }

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    /** Swiping the app away while paused closes the player; while playing, the music carries on. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.isPlaying) stopSelf()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        runCatching { unregisterReceiver(headphonesGone) }
        if (wakeLock.isHeld) wakeLock.release()
        session.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
