package com.wavechord.app.ui.theme

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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

object YouTubePalette {
    val Background = Color(0xFF0F0F0F)
    val Surface = Color(0xFF1A1A1A)
    var Elevation1 = Color(0xFF272727)
    var Elevation2 = Color(0xFF2D2D2D)
    val Border = Color(0xFF333333)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFAAAAAA)
    val TextDisabled = Color(0xFF717171)
    val YouTubeRed = Color(0xFFFF0000)
    val YouTubeRedPressed = Color(0xFFCC0000)
    val AccentBlue = Color(0xFF3EA6FF)
    val AccentGreen = Color(0xFF2BA640)
    val WarningAmber = Color(0xFFF59E0B)
    val ErrorRed = Color(0xFFFF4E45)
    var LinkBlue = Color(0xFF1E88E5)
}

// Backward compatibility aliases
object WaveChordPalette {
    val ObsidianCanvas = YouTubePalette.Background
    val SlateElevated = YouTubePalette.Surface
    val GlassSurface = YouTubePalette.Elevation1
    val HairlineBorder = YouTubePalette.Border
    val InkPrimary = YouTubePalette.TextPrimary
    val InkMuted = YouTubePalette.TextSecondary
    val YouTubeRed = YouTubePalette.YouTubeRed
    val YouTubeRedPressed = YouTubePalette.YouTubeRedPressed
    val ResonanceCyan = YouTubePalette.AccentBlue
    val StudioAmber = YouTubePalette.WarningAmber
    val EmeraldOpen = YouTubePalette.AccentGreen
    val CrimsonAlert = YouTubePalette.ErrorRed

    // Direct YouTube palette mirrors used by media UI surfaces
    val Background = YouTubePalette.Background
    val Surface = YouTubePalette.Surface
    val Elevation1 = YouTubePalette.Elevation1
    val Elevation2 = YouTubePalette.Elevation2
    val Border = YouTubePalette.Border
    val TextPrimary = YouTubePalette.TextPrimary
    val TextSecondary = YouTubePalette.TextSecondary
    val TextDisabled = YouTubePalette.TextDisabled
    val AccentBlue = YouTubePalette.AccentBlue
    val AccentGreen = YouTubePalette.AccentGreen
    val WarningAmber = YouTubePalette.WarningAmber
    val ErrorRed = YouTubePalette.ErrorRed
    val LinkBlue = YouTubePalette.LinkBlue
}

private val YouTubeColorScheme = darkColorScheme(
    primary = YouTubePalette.YouTubeRed,
    onPrimary = Color.White,
    primaryContainer = YouTubePalette.YouTubeRedPressed,
    onPrimaryContainer = Color.White,
    secondary = YouTubePalette.AccentBlue,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1E3A5F),
    onSecondaryContainer = Color(0xFFD2E4FF),
    tertiary = YouTubePalette.AccentGreen,
    onTertiary = Color.White,
    background = YouTubePalette.Background,
    onBackground = YouTubePalette.TextPrimary,
    surface = YouTubePalette.Surface,
    onSurface = YouTubePalette.TextPrimary,
    surfaceVariant = YouTubePalette.Elevation1,
    onSurfaceVariant = YouTubePalette.TextSecondary,
    outline = YouTubePalette.Border,
    outlineVariant = YouTubePalette.Border.copy(alpha = 0.5f),
    error = YouTubePalette.ErrorRed,
    onError = Color.White,
    errorContainer = Color(0xFF6B0000),
    onErrorContainer = Color(0xFFFFDADF),
)

private val YouTubeTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.8).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.4).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
)

@Composable
fun WaveChordTheme(
    dynamicAccent: Color? = null,
    content: @Composable () -> Unit,
) {
    val scheme = if (dynamicAccent != null) {
        YouTubeColorScheme.copy(primary = dynamicAccent)
    } else {
        YouTubeColorScheme
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = YouTubeTypography,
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
                    palette.getDominantColor(YouTubePalette.AccentBlue.toArgb()),
                ),
            )
            Color(rgb)
        }.getOrNull()
    }
}