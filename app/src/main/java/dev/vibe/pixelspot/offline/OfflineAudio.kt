package dev.vibe.pixelspot.offline

import android.content.Context
import java.io.File

/**
 * Native offline-audio engine. It fetches one track's audio stream with the app's
 * Spotify login and returns `[format: u32 LE][audio]`. The library lives in jniLibs;
 * its source is kept outside this repository.
 */
object OfflineAudio {
    init {
        System.loadLibrary("offline_audio")
    }

    external fun initData(dir: String)

    external fun fetchTrack(token: String, trackUri: String, quality: Int, deviceId: String, clientId: String): ByteArray?

    /** Attribution for the engine's bundled audio tables. */
    external fun notice(): String

    /** Forgets cached account/token state after a sign-out. */
    external fun reset()

    @Volatile
    private var dataReady = false

    /** Copies the engine's data files out of the APK once, then points the engine at them. */
    fun prepare(context: Context) {
        if (dataReady) return
        synchronized(this) {
            if (dataReady) return
            val dir = File(context.filesDir, "offline_audio_data")
            val names = arrayOf(
                "audio_program.binz",
                "audio_memory.binz",
                "audio_tables.bin",
                "audio_imports.txt",
            )
            if (names.any { !File(dir, it).exists() }) {
                dir.mkdirs()
                for (name in names) {
                    context.assets.open("offline_audio/$name").use { input ->
                        File(dir, name).outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
            initData(dir.absolutePath)
            dataReady = true
        }
    }
}
