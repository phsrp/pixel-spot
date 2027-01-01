package dev.vibe.pixelspot.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.vibe.pixelspot.data.ColorSource
import dev.vibe.pixelspot.data.NamedPalette
import dev.vibe.pixelspot.data.ThemeMode
import dev.vibe.pixelspot.data.UiSettings
import dev.vibe.pixelspot.pixelplay.data.preferences.AlbumArtPaletteStyle

private val Accents = listOf(
    0xFF7C5CFF, 0xFF1DB954, 0xFFFF5C8A, 0xFFFF8A3D, 0xFF3DA9FF, 0xFFE5C33B, 0xFF00BFA5, 0xFFB0B0B0,
).map { Color(it) }

/** Light or dark, which most themes follow. */
@Composable
internal fun AppearanceGroup(settings: UiSettings, onChange: ((UiSettings) -> UiSettings) -> Unit) {
    Group("Light or dark") {
        ChipRow(ThemeMode.entries, settings.themeMode, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { m ->
            onChange { it.copy(themeMode = m) }
        }
        SwitchRow("Pure black (AMOLED)", "Black backgrounds in dark mode", settings.amoled) { v -> onChange { it.copy(amoled = v) } }
        if (settings.colorSource == ColorSource.THEME && settings.namedPalette.isGlass) {
            Hint("The Mystify glass themes are always dark, so these don't change them.")
        }
    }
}

/** Every theme as a small preview, sorted into three kinds. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeGroup(settings: UiSettings, onChange: ((UiSettings) -> UiSettings) -> Unit) {
    val dark = isDark(settings)
    val current = MaterialTheme.colorScheme
    val source = settings.colorSource

    Group("Theme") {
        Heading("Your colours", "From your music, your phone, or one you pick")
        Tiles(listOf(ColorSource.ALBUM_ART, ColorSource.WALLPAPER, ColorSource.ACCENT)) { s, modifier ->
            val accent = Color(settings.accent)
            val (label, colors) = when (s) {
                ColorSource.ALBUM_ART -> "Album art" to listOf(Color(0xFFFF5C8A), Color(0xFF7C5CFF), Color(0xFF3DA9FF))
                ColorSource.WALLPAPER -> "Wallpaper" to wallpaperColors(dark, current.primary)
                else -> "One colour" to listOf(accent, accent)
            }
            Tile(label, source == s, modifier, { onChange { it.copy(colorSource = s) } }) {
                Box(Modifier.matchParentSize().background(Brush.linearGradient(colors)))
            }
        }
        if (source == ColorSource.ACCENT) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Accents.forEach { color ->
                    val selected = color.toArgb() == settings.accent
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(color)
                            .then(if (selected) Modifier.border(3.dp, current.onSurface, CircleShape) else Modifier)
                            .clickable { onChange { it.copy(accent = color.toArgb()) } },
                    )
                }
            }
        }
        if (source == ColorSource.ALBUM_ART || source == ColorSource.ACCENT) {
            Text("Style", style = MaterialTheme.typography.labelLarge)
            ChipRow(AlbumArtPaletteStyle.entries, settings.paletteStyle, { it.label }) { s -> onChange { it.copy(paletteStyle = s) } }
        }

        fun pick(p: NamedPalette) = onChange { it.copy(colorSource = ColorSource.THEME, namedPalette = p) }
        fun isOn(p: NamedPalette) = source == ColorSource.THEME && settings.namedPalette == p

        Spacer(Modifier.height(6.dp))
        Heading("Colour themes", "Each has a light and a dark version")
        Tiles(NamedPalette.entries.filter { !it.isGlass }) { p, modifier ->
            val c = p.scheme(dark)
            Tile(p.label, isOn(p), modifier, { pick(p) }) {
                Preview(Modifier.matchParentSize().background(c.background), c.surfaceContainerHigh, c.onSurface, c.primary, c.secondary)
            }
        }

        Spacer(Modifier.height(6.dp))
        Heading("Mystify glass", "See-through cards and bars, with the looks from Mystify. Liquid Glass shows your album art behind them")
        Tiles(NamedPalette.entries.filter { it.isGlass }) { p, modifier ->
            val look = p.glassLook()!!
            Tile(p.label, isOn(p), modifier, { pick(p) }) {
                Preview(
                    Modifier.matchParentSize().background(Brush.verticalGradient(listOf(look.top, look.bottom))),
                    Color.White.copy(alpha = 0.2f), look.text, look.accent, look.muted,
                )
            }
        }
    }
}

@Composable
private fun wallpaperColors(dark: Boolean, fallback: Color): List<Color> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return listOf(fallback, fallback)
    val context = LocalContext.current
    val c = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    return listOf(c.primary, c.tertiary, c.secondaryContainer)
}

@Composable
private fun Heading(title: String, about: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Hint(about)
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Three to a row, all the same width. */
@Composable
private fun <T> Tiles(items: List<T>, tile: @Composable (T, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { tile(it, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Tile(
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    preview: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .clip(shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(shape)
                .border(if (selected) 3.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape),
            content = preview,
        )
        Text(
            label,
            Modifier.padding(vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.primary else colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/** A tiny screen: a card with a line of text, and two dots of colour. */
@Composable
private fun Preview(modifier: Modifier, card: Color, text: Color, first: Color, second: Color) {
    Column(modifier.padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(18.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(card),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .padding(start = 7.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(text.copy(alpha = 0.8f)),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(width = 26.dp, height = 14.dp).clip(CircleShape).background(first))
            Box(Modifier.size(14.dp).clip(CircleShape).background(second))
        }
    }
}
