package dev.vibe.pixelspot.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.vibe.pixelspot.R

/** Mystify's icons for the glass themes, from its rust-glass library (MIT, see THIRD_PARTY_NOTICES.md). */
private object MystifyIcons {
    private class Part(val path: String, val stroke: Float)

    private fun fill(path: String) = Part(path, 0f)
    private fun line(path: String) = Part(path, 1.9f)
    private fun bold(path: String) = Part(path, 2.5f)

    private fun icon(name: String, vararg parts: Part) = lazy(LazyThreadSafetyMode.NONE) {
        val ink = SolidColor(Color.Black) // replaced by the tint
        ImageVector.Builder("Mystify.$name", 24.dp, 24.dp, 24f, 24f).apply {
            for (p in parts) {
                if (p.stroke == 0f) addPath(addPathNodes(p.path), fill = ink)
                else addPath(
                    addPathNodes(p.path), stroke = ink, strokeLineWidth = p.stroke,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
    }

    val ArrowsOut by icon(
        "ArrowsOut",
        line("M13 4 H20 V11 M20 4 L14 10 M11 20 H4 V13 M4 20 L10 14"),
    )
    val Backward by icon(
        "Backward",
        fill("M21.5 6.2 C21.5 5.2 20.4 4.7 19.6 5.2 L12.4 10.9 C11.7 11.5 11.7 12.5 12.4 13.1 L19.6 18.8 C20.4 19.3 21.5 18.8 21.5 17.8 Z"),
        fill("M11.5 6.2 C11.5 5.2 10.4 4.7 9.6 5.2 L2.4 10.9 C1.7 11.5 1.7 12.5 2.4 13.1 L9.6 18.8 C10.4 19.3 11.5 18.8 11.5 17.8 Z"),
    )
    val CheckCircle by icon(
        "CheckCircle",
        fill("M21.8 12 A9.8 9.8 0 1 1 2.2 12 A9.8 9.8 0 1 1 21.8 12 Z M17.76 8.95 L16.61 7.80 L10.49 13.92 L7.39 10.82 L6.24 11.97 L10.49 16.22 Z"),
    )
    val ChevronDown by icon(
        "ChevronDown",
        line("M5 9 L12 16 L19 9"),
    )
    val ChevronLeft by icon(
        "ChevronLeft",
        line("M15 5 L8 12 L15 19"),
    )
    val Download by icon(
        "Download",
        line("M12 4 L12 15.5 M7.5 11.5 L12 16 L16.5 11.5 M4.5 20 L19.5 20"),
    )
    val Forward by icon(
        "Forward",
        fill("M2.5 6.2 C2.5 5.2 3.6 4.7 4.4 5.2 L11.6 10.9 C12.3 11.5 12.3 12.5 11.6 13.1 L4.4 18.8 C3.6 19.3 2.5 18.8 2.5 17.8 Z"),
        fill("M12.5 6.2 C12.5 5.2 13.6 4.7 14.4 5.2 L21.6 10.9 C22.3 11.5 22.3 12.5 21.6 13.1 L14.4 18.8 C13.6 19.3 12.5 18.8 12.5 17.8 Z"),
    )
    val Gear by icon(
        "Gear",
        line("M15.2 12 A3.2 3.2 0 1 1 8.8 12 A3.2 3.2 0 1 1 15.2 12 Z M10.2 4.2 L10.6 2.8 L13.4 2.8 L13.8 4.2 L16 5.1 L17.3 4.4 L19.3 6.4 L18.6 7.7 L19.5 9.9 L21 10.3 L21 13.4 L19.5 13.8 L18.6 16 L19.3 17.3 L17.3 19.3 L16 18.6 L13.8 19.5 L13.4 21 L10.6 21 L10.2 19.5 L8 18.6 L6.7 19.3 L4.7 17.3 L5.4 16 L4.5 13.8 L3 13.4 L3 10.6 L4.5 10.2 L5.4 8 L4.7 6.7 L6.7 4.7 L8 5.4 Z"),
    )
    val Heart by icon(
        "Heart",
        fill("M12 20.6 C11.6 20.6 11.2 20.4 10.8 20.1 C6 16.4 2.6 13 2.6 8.9 C2.6 5.8 4.9 3.6 7.7 3.6 C9.5 3.6 11 4.5 12 6.1 C13 4.5 14.5 3.6 16.3 3.6 C19.1 3.6 21.4 5.8 21.4 8.9 C21.4 13 18 16.4 13.2 20.1 C12.8 20.4 12.4 20.6 12 20.6 Z"),
    )
    val HeartOutline by icon(
        "HeartOutline",
        line("M12 19.74 C11.64 19.74 11.28 19.56 10.92 19.29 C6.6 15.96 3.54 12.9 3.54 9.21 C3.54 6.42 5.61 4.44 8.13 4.44 C9.75 4.44 11.1 5.25 12 6.69 C12.9 5.25 14.25 4.44 15.87 4.44 C18.39 4.44 20.46 6.42 20.46 9.21 C20.46 12.9 17.4 15.96 13.08 19.29 C12.72 19.56 12.36 19.74 12 19.74 Z"),
    )
    val Home by icon(
        "Home",
        fill("M11 3.4 L4.2 9.2 C3.5 9.8 3.2 10.5 3.2 11.4 L3.2 18.6 C3.2 20 4.1 20.9 5.5 20.9 L9 20.9 L9 15.6 C9 14.8 9.6 14.2 10.4 14.2 L13.6 14.2 C14.4 14.2 15 14.8 15 15.6 L15 20.9 L18.5 20.9 C19.9 20.9 20.8 20 20.8 18.6 L20.8 11.4 C20.8 10.5 20.5 9.8 19.8 9.2 L13 3.4 C12.4 2.9 11.6 2.9 11 3.4 Z"),
    )
    val Library by icon(
        "Library",
        line("M4.5 4.5 L4.5 19.5 M8.5 4.5 L8.5 19.5 M12.5 5.5 L19.5 3.5 L19.5 18 L12.5 20.5 Z"),
    )
    val Music by icon(
        "Music",
        fill("M9 17.5 A3 3 0 1 1 3 17.5 A3 3 0 1 1 9 17.5 Z"),
        fill("M20 15.5 A3 3 0 1 1 14 15.5 A3 3 0 1 1 20 15.5 Z"),
        line("M8 17.5 L8 6 L19 3.8 L19 15.5"),
    )
    val MusicQueue by icon(
        "MusicQueue",
        line("M3 5 H20 M3 11 H12 M3 17 H9 M17 17 V10 L21 9"),
        fill("M18 17 C18 19.5 16 21 13.9 21 C12.2 21 11 20 11 18.5 C11 16.4 13.1 15 16 15 H18 Z"),
    )
    val Pause by icon(
        "Pause",
        fill("M7.2 4 L8.8 4 C9.6 4 10.2 4.6 10.2 5.4 L10.2 18.6 C10.2 19.4 9.6 20 8.8 20 L7.2 20 C6.4 20 5.8 19.4 5.8 18.6 L5.8 5.4 C5.8 4.6 6.4 4 7.2 4 Z"),
        fill("M15.2 4 L16.8 4 C17.6 4 18.2 4.6 18.2 5.4 L18.2 18.6 C18.2 19.4 17.6 20 16.8 20 L15.2 20 C14.4 20 13.8 19.4 13.8 18.6 L13.8 5.4 C13.8 4.6 14.4 4 15.2 4 Z"),
    )
    val Play by icon(
        "Play",
        fill("M7 4.9 C7 3.8 8.1 3.1 9.1 3.7 L20 10.6 C21 11.2 21 12.8 20 13.4 L9.1 20.3 C8.1 20.9 7 20.2 7 19.1 Z"),
    )
    val Plus by icon(
        "Plus",
        line("M12 5 L12 19 M5 12 L19 12"),
    )
    val Queue by icon(
        "Queue",
        line("M4 6 H16 M4 11 H16 M4 16 H10"),
        fill("M16 14.5 L21 17.5 L16 20.5 Z"),
    )
    val Repeat by icon(
        "Repeat",
        line("M3 12 V10 C3 7.5 4.8 5.5 7.5 5.5 H19.5 M16.5 2.5 L19.5 5.5 L16.5 8.5 M21 12 V14 C21 16.5 19.2 18.5 16.5 18.5 H4.5 M7.5 15.5 L4.5 18.5 L7.5 21.5"),
    )
    val RepeatOne by icon(
        "RepeatOne",
        line("M3 12 V10 C3 7.5 4.8 5.5 7.5 5.5 H19.5 M16.5 2.5 L19.5 5.5 L16.5 8.5 M21 12 V14 C21 16.5 19.2 18.5 16.5 18.5 H4.5 M7.5 15.5 L4.5 18.5 L7.5 21.5"),
        line("M10.5 10.5 L12.5 9 V15"),
    )
    val Search by icon(
        "Search",
        line("M17 10.5 A6.5 6.5 0 1 1 4 10.5 A6.5 6.5 0 1 1 17 10.5 Z M15.3 15.3 L20 20"),
    )
    val Shuffle by icon(
        "Shuffle",
        bold("M2.5 18 H4 C10.4 18 11.6 6 18 6 H21 M17.8 2.8 L21 6 L17.8 9.2 M2.5 6 H4 C6 6 7.3 7 8.7 8.5 M13.3 15.5 C14.7 17 16 18 18 18 H21 M17.8 14.8 L21 18 L17.8 21.2"),
    )
    val User by icon(
        "User",
        fill("M12 11.4 C14.4 11.4 16.2 9.5 16.2 7.1 C16.2 4.7 14.4 2.8 12 2.8 C9.6 2.8 7.8 4.7 7.8 7.1 C7.8 9.5 9.6 11.4 12 11.4 Z"),
        fill("M12 13.2 C7.4 13.2 3.9 16 3.9 19 C3.9 20.4 4.8 21.2 6.2 21.2 L17.8 21.2 C19.2 21.2 20.1 20.4 20.1 19 C20.1 16 16.6 13.2 12 13.2 Z"),
    )
}

private fun mystifyIcon(id: Int): ImageVector? = when (id) {
    R.drawable.rounded_home_24 -> MystifyIcons.Home
    R.drawable.round_home_24 -> MystifyIcons.Home
    R.drawable.rounded_search_24 -> MystifyIcons.Search
    R.drawable.rounded_library_music_24 -> MystifyIcons.Library
    R.drawable.round_library_music_24 -> MystifyIcons.Library
    R.drawable.rounded_person_24 -> MystifyIcons.User
    R.drawable.rounded_settings_24 -> MystifyIcons.Gear
    R.drawable.rounded_keyboard_arrow_down_24 -> MystifyIcons.ChevronDown
    R.drawable.rounded_queue_music_24 -> MystifyIcons.MusicQueue
    R.drawable.rounded_playlist_add_24 -> MystifyIcons.Plus
    R.drawable.rounded_playlist_play_24 -> MystifyIcons.Queue
    R.drawable.rounded_shuffle_24 -> MystifyIcons.Shuffle
    R.drawable.rounded_repeat_24 -> MystifyIcons.Repeat
    R.drawable.rounded_repeat_one_24 -> MystifyIcons.RepeatOne
    R.drawable.round_favorite_24 -> MystifyIcons.Heart
    R.drawable.rounded_favorite_24 -> MystifyIcons.HeartOutline
    R.drawable.ic_music_placeholder -> MystifyIcons.Music
    else -> null
}

private fun mystifyIcon(icon: ImageVector): ImageVector? = when (icon.name.substringAfterLast('.')) {
    "Search" -> MystifyIcons.Search
    "Favorite" -> MystifyIcons.Heart
    "ArrowBack" -> MystifyIcons.ChevronLeft
    "PlayArrow" -> MystifyIcons.Play
    "Pause" -> MystifyIcons.Pause
    "Shuffle" -> MystifyIcons.Shuffle
    "Download" -> MystifyIcons.Download
    "SkipPrevious" -> MystifyIcons.Backward
    "SkipNext" -> MystifyIcons.Forward
    "CheckCircle" -> MystifyIcons.CheckCircle
    "OpenInNew" -> MystifyIcons.ArrowsOut
    else -> null
}

/** The icon [id], or Mystify's version of it in the glass themes. */
@Composable
internal fun skinPainter(id: Int): Painter {
    val own = if (LocalGlass.current == null) null else mystifyIcon(id)
    return if (own == null) painterResource(id) else rememberVectorPainter(own)
}

/** [icon], or Mystify's version of it in the glass themes. */
@Composable
internal fun skinIcon(icon: ImageVector): ImageVector = if (LocalGlass.current == null) icon else mystifyIcon(icon) ?: icon
