package dev.vibe.pixelspot.offline

import android.content.Context
import dev.vibe.pixelspot.data.Prefs
import dev.vibe.pixelspot.data.SpotifyAuth
import dev.vibe.pixelspot.data.TrackItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs one download on an app-wide scope, so it keeps going when the popup is
 * hidden or the app goes to the background. [DownloadService] keeps the process
 * alive and shows the notification; the UI shows a progress pill.
 */
object DownloadEngine {
    data class Progress(
        val uri: String,
        val title: String,
        val done: Int,
        val total: Int,
        val running: Boolean,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()
    private var job: Job? = null

    fun start(
        context: Context,
        uri: String,
        title: String,
        imageUrl: String?,
        tracks: List<TrackItem>,
        quality: DownloadQuality,
        deviceId: String,
        clientId: String,
        onProgress: (done: Int, total: Int, current: String) -> Unit = { _, _, _ -> },
        onFinished: (DownloadOutcome) -> Unit,
    ) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        val store = OfflineAudioStore.get(app)
        val auth = SpotifyAuth(Prefs(app))
        _progress.value = Progress(uri, title, 0, tracks.size, true)
        job = scope.launch {
            try {
                val outcome = store.download(
                    uri = uri,
                    title = title,
                    imageUrl = imageUrl,
                    tracks = tracks,
                    quality = quality,
                    token = { auth.accessToken() },
                    deviceId = deviceId,
                    clientId = clientId,
                    onProgress = { done, total, current ->
                        _progress.update { it?.copy(done = done, total = total) }
                        onProgress(done, total, current)
                    },
                    isCancelled = { job?.isCancelled == true },
                )
                _progress.value = null
                withContext(Dispatchers.Main) { onFinished(outcome) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _progress.value = null
                withContext(Dispatchers.Main) {
                    onFinished(DownloadOutcome(0, 0, emptyList(), cancelled = true))
                }
                throw e
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _progress.value = null
    }
}
