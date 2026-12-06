package com.wavechord.app.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object WaveChordPalette {
    val ObsidianCanvas = Color(0xFF0A0D12)
    val SlateElevated = Color(0xFF121721)
    val GlassSurface = Color(0xFF1A2130)
    val HairlineBorder = Color(0xFF283247)
    val InkPrimary = Color(0xFFF2F4F8)
    val InkMuted = Color(0xFF9BA7BA)
    val ResonanceCyan = Color(0xFF38BDF8)
    val StudioAmber = Color(0xFFF59E0B)
    val EmeraldOpen = Color(0xFF34D399)
    val CrimsonAlert = Color(0xFFF87171)
}

private val WaveChordColorScheme = darkColorScheme(
    primary = WaveChordPalette.ResonanceCyan,
    onPrimary = Color(0xFF031926),
    primaryContainer = Color(0xFF0D324D),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = WaveChordPalette.StudioAmber,
    onSecondary = Color(0xFF261700),
    secondaryContainer = Color(0xFF3D2807),
    onSecondaryContainer = Color(0xFFFDE68A),
    tertiary = WaveChordPalette.EmeraldOpen,
    background = WaveChordPalette.ObsidianCanvas,
    onBackground = WaveChordPalette.InkPrimary,
    surface = WaveChordPalette.SlateElevated,
    onSurface = WaveChordPalette.InkPrimary,
    surfaceVariant = WaveChordPalette.GlassSurface,
    onSurfaceVariant = WaveChordPalette.InkMuted,
    outline = WaveChordPalette.HairlineBorder,
    error = WaveChordPalette.CrimsonAlert,
)

private val WaveChordTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.25).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

@Composable
fun WaveChordTheme(
    dynamicAccent: Color? = null,
    content: @Composable () -> Unit,
) {
    val scheme = if (dynamicAccent != null) {
        WaveChordColorScheme.copy(primary = dynamicAccent)
    } else {
        WaveChordColorScheme
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = WaveChordTypography,
        content = content,
    )
}

suspend fun extractPaletteAccentColor(context: Context, imageUrl: String?): Color? {
    if (imageUrl.isNullOrBlank()) return null
    return withContext(Dispatchers.IO) {
        runCatching {
            val loader = ImageLoader(context)
            val request = ImageRequest.Builder(context)
                .data(imageUrl)
                .allowHardware(false)
                .size(128)
                .build()
            val result = loader.execute(request) as? SuccessResult ?: return@runCatching null
            val bmp: Bitmap = result.image.toBitmap()
            val palette = Palette.from(bmp).generate()
            val rgb = palette.getVibrantColor(
                palette.getLightVibrantColor(
                    palette.getDominantColor(0xFF38BDF8.toInt()),
                ),
            )
            Color(rgb)
        }.getOrNull()
    }
}
