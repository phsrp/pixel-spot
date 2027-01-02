package dev.vibe.pixelspot.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import dev.vibe.pixelspot.data.NamedPalette
import kotlinx.coroutines.delay
import java.time.LocalTime

/**
 * The colours of one Mystify glass theme, taken from its `.css` files (MIT, see
 * THIRD_PARTY_NOTICES.md). All of them are dark, whatever the light/dark setting says.
 */
data class GlassLook(
    val top: Color, val bottom: Color, val glow: Color,
    val panel: Color, val raised: Color, val hover: Color,
    val text: Color, val muted: Color, val accent: Color,
    /** Puts the blurred cover of the current song behind everything. */
    val useCover: Boolean = false,
    /** Corner sizes. Without one, buttons have round ends and covers go by their size. */
    val panelCorner: Dp = 26.dp, val cardCorner: Dp = 12.dp, val buttonCorner: Dp = 100.dp, private val coverCorner: Dp? = null,
) {
    /** Mystify's rule: small covers get a part of the theme's corners. */
    fun cover(width: Dp): Dp =
        if (coverCorner != null) coverCorner * (width / 160.dp).coerceIn(0.25f, 1f) else (width * 0.05f).coerceIn(6.dp, 20.dp)
}

/** The pink of Mystify's heart. */
internal val MystifyPink = Color(0xFFFF83AC)

/** [normal], or the glass theme's own corner size. */
@Composable
internal fun skinCorner(normal: Dp, glass: GlassLook.() -> Dp): Dp = LocalGlass.current?.glass() ?: normal

@Composable
internal fun skinShape(normal: Dp, glass: GlassLook.() -> Dp) = RoundedCornerShape(skinCorner(normal, glass))

private val LiquidGlass = GlassLook(
    top = Color(0xFF6D55B8), bottom = Color(0xFF1B1A3A), glow = Color(0x40E7BEFF),
    panel = Color(0xFF1F1B33), raised = Color(0xFF2D2847), hover = Color(0xFF3D3660),
    text = Color(0xFFFFFFFF), muted = Color(0xFFCFC8E6), accent = Color(0xFFE7BEFF), useCover = true,
)
private val Aurora = GlassLook(
    top = Color(0xFF0F3D4A), bottom = Color(0xFF070D1F), glow = Color(0x5C3EF0B0),
    panel = Color(0xFF0D1F2B), raised = Color(0xFF15303F), hover = Color(0xFF1F4354),
    text = Color(0xFFEFFFFB), muted = Color(0xFFA9CFCE), accent = Color(0xFF5CF2C0),
    panelCorner = 30.dp, cardCorner = 18.dp, buttonCorner = 20.dp, coverCorner = 16.dp,
)
private val Bubblegum = GlassLook(
    top = Color(0xFF8C3A72), bottom = Color(0xFF2A1140), glow = Color(0x5CFF9AD1),
    panel = Color(0xFF35183F), raised = Color(0xFF4A2355), hover = Color(0xFF61306D),
    text = Color(0xFFFFF4FB), muted = Color(0xFFE6BFDC), accent = Color(0xFFFF9AD1),
    panelCorner = 40.dp, cardCorner = 26.dp, buttonCorner = 20.dp, coverCorner = 28.dp,
)
private val Dusk = GlassLook(
    top = Color(0xFF6B3550), bottom = Color(0xFF140F26), glow = Color(0x52FFA25C),
    panel = Color(0xFF241A33), raised = Color(0xFF352645), hover = Color(0xFF483457),
    text = Color(0xFFFFF3EA), muted = Color(0xFFDCBFC4), accent = Color(0xFFFFB27A),
    panelCorner = 18.dp, buttonCorner = 12.dp, coverCorner = 8.dp,
)

/** Daylight's sky: the hour, its top and bottom colours, and the accent. */
private class Sky(val hour: Float, val top: Color, val bottom: Color, val accent: Color)

private val DaylightSky = listOf(
    Sky(0f, Color(0xFF070B1F), Color(0xFF141A3A), Color(0xFFA9B8FF)),
    Sky(5f, Color(0xFF101638), Color(0xFF3A2A55), Color(0xFFC9B4FF)),
    Sky(7f, Color(0xFF27406F), Color(0xFFA5566A), Color(0xFFFFB48A)),
    Sky(10f, Color(0xFF1C4F86), Color(0xFF2F6F96), Color(0xFFFFD97A)),
    Sky(15f, Color(0xFF1A4A80), Color(0xFF33698A), Color(0xFFFFD08A)),
    Sky(18f, Color(0xFF33305F), Color(0xFFA04F4C), Color(0xFFFFB07A)),
    Sky(20f, Color(0xFF1A1C46), Color(0xFF59325F), Color(0xFFF3A6C8)),
    Sky(24f, Color(0xFF070B1F), Color(0xFF141A3A), Color(0xFFA9B8FF)),
)

private fun daylight(time: LocalTime): GlassLook {
    val hour = time.hour + time.minute / 60f
    val next = DaylightSky.indexOfFirst { it.hour > hour }
    val from = DaylightSky[next - 1]
    val to = DaylightSky[next]
    val t = (hour - from.hour) / (to.hour - from.hour)
    val accent = lerp(from.accent, to.accent, t)
    return GlassLook(
        top = lerp(from.top, to.top, t), bottom = lerp(from.bottom, to.bottom, t), glow = accent.copy(alpha = 0.25f),
        panel = Color(0xFF232D4D), raised = Color(0xFF303B5E), hover = Color(0xFF3D496F),
        text = Color(0xFFF6F4FF), muted = Color(0xFFC3C8E0), accent = accent,
        panelCorner = 24.dp, coverCorner = 14.dp,
    )
}

/** Null for the themes that aren't glass. */
fun NamedPalette.glassLook(time: LocalTime = LocalTime.now()): GlassLook? = when (this) {
    NamedPalette.LIQUID_GLASS -> LiquidGlass
    NamedPalette.AURORA -> Aurora
    NamedPalette.BUBBLEGUM -> Bubblegum
    NamedPalette.DAYLIGHT -> daylight(time)
    NamedPalette.DUSK -> Dusk
    else -> null
}

/** Keeps Daylight in step with the clock while the app is open. */
@Composable
internal fun rememberGlassLook(palette: NamedPalette?): GlassLook? {
    val look by produceState(palette?.glassLook(), palette) {
        value = palette?.glassLook()
        while (palette == NamedPalette.DAYLIGHT) {
            delay(60_000)
            value = palette.glassLook()
        }
    }
    return look
}

/** Solid colours, for menus and dialogs and as a base for the glass ones. */
internal fun GlassLook.toScheme(): ColorScheme {
    val ink = lerp(bottom, Color.Black, 0.5f)
    return darkColorScheme(
        primary = accent, onPrimary = ink, primaryContainer = hover, onPrimaryContainer = text, inversePrimary = hover,
        secondary = accent, onSecondary = ink, secondaryContainer = hover, onSecondaryContainer = text,
        tertiary = accent, onTertiary = ink, tertiaryContainer = raised, onTertiaryContainer = text,
        background = bottom, onBackground = text, surface = panel, onSurface = text,
        surfaceVariant = raised, onSurfaceVariant = muted, surfaceTint = accent,
        inverseSurface = text, inverseOnSurface = ink,
        outline = muted.copy(alpha = 0.6f), outlineVariant = muted.copy(alpha = 0.3f),
        surfaceBright = hover, surfaceDim = panel, surfaceContainerLowest = lerp(panel, Color.Black, 0.2f),
        surfaceContainerLow = panel, surfaceContainer = panel, surfaceContainerHigh = raised, surfaceContainerHighest = hover,
        primaryFixed = accent, primaryFixedDim = accent, onPrimaryFixed = ink,
        secondaryFixed = accent, secondaryFixedDim = accent, onSecondaryFixed = ink,
        tertiaryFixed = accent, tertiaryFixedDim = accent, onTertiaryFixed = ink,
    )
}

/** Set while one of the glass themes is on. */
internal val LocalGlass = compositionLocalOf<GlassLook?> { null }

/** The current song's cover, for the theme that shows it behind the glass. */
internal val LocalGlassCover = compositionLocalOf<Bitmap?> { null }

/** A card's colour: see-through in the glass themes, unchanged in the others. */
@Composable
internal fun glassy(color: Color, strength: Float = 0.42f): Color =
    if (LocalGlass.current == null) color else lerp(color, Color.White, 0.14f).copy(alpha = strength)

/** The thin edge that catches the light. Does nothing in the other themes. */
@Composable
internal fun Modifier.glassEdge(shape: Shape): Modifier =
    if (LocalGlass.current == null) this else border(1.dp, GlassEdge, shape)

private val GlassEdge = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.05f)))

/** What's behind the glass: the theme's sky, or the blurred cover. Draws nothing in the other themes. */
@Composable
internal fun GlassBackground(modifier: Modifier = Modifier) {
    val look = LocalGlass.current ?: return
    Box(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .drawBehind {
                drawRect(Brush.verticalGradient(listOf(look.top, look.bottom)))
                drawRect(Brush.radialGradient(listOf(look.glow, Color.Transparent), Offset(size.width * 0.8f, 0f), size.width * 1.1f))
            },
    ) {
        if (!look.useCover) return@Box
        Crossfade(LocalGlassCover.current, animationSpec = tween(900), label = "glassCover") { cover ->
            // Tiny first: cheap to keep around, and already blurry on phones that can't blur.
            val small = remember(cover) {
                cover?.takeIf { !it.isRecycled }?.let { runCatching { Bitmap.createScaledBitmap(it, 40, 40, true).asImageBitmap() }.getOrNull() }
            }
            if (small != null) {
                Box(Modifier.fillMaxSize()) {
                    Image(
                        small, null,
                        Modifier
                            .fillMaxSize()
                            .scale(1.3f)
                            .blur(40.dp),
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.High,
                    )
                    // Keeps white text readable over bright covers.
                    Box(
                        Modifier
                            .fillMaxSize()
                            .drawBehind {
                                drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.42f), Color.Black.copy(alpha = 0.68f))))
                            },
                    )
                }
            }
        }
    }
}

/**
 * A bar floating over the lists: the mini player and the navigation bar. In the glass themes it
 * blurs and bends what scrolls behind it, otherwise it's an ordinary coloured surface.
 */
@Composable
internal fun FloatingBar(
    shape: RoundedCornerShape,
    color: Color,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val look = LocalGlass.current
    if (look == null) {
        Surface(shape = shape, color = color, shadowElevation = 6.dp, modifier = modifier, content = content)
        return
    }
    // Android 11 and older can't blur, so the bar is nearly solid there.
    val tint = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, Color.Black, 0.45f)
        .copy(alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.68f else 0.94f) // dark enough to read over white covers
    Box(
        modifier
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    vibrancy()
                    blur(8.dp.toPx())
                    // Wider than 12 dp draws a stray line, because some of the corners are only 8 dp.
                    lens(8.dp.toPx(), 26.dp.toPx())
                },
                onDrawSurface = { drawRect(tint) },
            )
            .clip(shape),
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)
    }
}
