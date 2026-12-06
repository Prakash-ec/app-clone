package com.wavechord.app.ui.theme

import android.content.Context
import android.graphics.Bitmap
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
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object WaveChordPalette {
    val ObsidianCanvas = Color(0xFF0F0F0F)
    val SlateElevated = Color(0xFF181818)
    val GlassSurface = Color(0xFF272727)
    val HairlineBorder = Color(0xFF333333)
    val InkPrimary = Color(0xFFF1F1F1)
    val InkMuted = Color(0xFFAAAAAA)
    val YouTubeRed = Color(0xFFFF0033)
    val ResonanceCyan = Color(0xFF3EA6FF)
    val StudioAmber = Color(0xFFF59E0B)
    val EmeraldOpen = Color(0xFF2BA640)
    val CrimsonAlert = Color(0xFFFF4E45)
}

private val WaveChordColorScheme = darkColorScheme(
    primary = WaveChordPalette.ResonanceCyan,
    onPrimary = Color(0xFF0A1929),
    primaryContainer = Color(0xFF1C3A57),
    onPrimaryContainer = Color(0xFFD2E4FF),
    secondary = WaveChordPalette.YouTubeRed,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF4A141D),
    onSecondaryContainer = Color(0xFFFFDADF),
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
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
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
            val loader = SingletonImageLoader.get(context)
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
                    palette.getDominantColor(0xFF3EA6FF.toInt()),
                ),
            )
            Color(rgb)
        }.getOrNull()
    }
}
