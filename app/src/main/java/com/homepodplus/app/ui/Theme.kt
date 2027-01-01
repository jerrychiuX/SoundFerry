package com.homepodplus.app.ui

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homepodplus.app.AppSettings
import com.homepodplus.app.ThemeMode
import com.homepodplus.app.UiStyle

/** Material 配色之外的状态色：绿色只表示"声音正在送出"。 */
@Immutable
data class StatusColors(val live: Color, val liveContainer: Color, val onLiveContainer: Color)

private val LightStatus = StatusColors(Color(0xFF1A7F3C), Color(0xFFCFF2D8), Color(0xFF0B3D1C))
private val DarkStatus = StatusColors(Color(0xFF6FDC8C), Color(0xFF14401F), Color(0xFFC4F5D0))

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

@Composable
fun isAppInDarkTheme(settings: AppSettings.State): Boolean = when (settings.themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** 换成 [mode] 后是不是深色；系统按时间自动切换时无法预知，返回 null。 */
fun willBeDark(context: Context, mode: ThemeMode): Boolean? = when (mode) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> when (context.getSystemService(UiModeManager::class.java)?.nightMode) {
        UiModeManager.MODE_NIGHT_NO -> false
        UiModeManager.MODE_NIGHT_YES -> true
        else -> null
    }
}

val supportsDynamicColor: Boolean get() = Build.VERSION.SDK_INT >= 31

@Composable
fun AppTheme(dark: Boolean, dynamicColor: Boolean = true, style: UiStyle = UiStyle.MATERIAL, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val glass = style == UiStyle.GLASS
    val scheme: ColorScheme = when {
        glass -> if (dark) GlassDarkScheme else GlassLightScheme
        dynamicColor && supportsDynamicColor ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    CompositionLocalProvider(
        LocalStatusColors provides if (dark) DarkStatus else LightStatus,
        LocalGlass provides if (!glass) null else if (dark) DarkGlass else LightGlass
    ) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            shapes = if (glass) GlassShapes else MaterialTheme.shapes,
            typography = if (glass) GlassTypography else MaterialTheme.typography,
            content = content
        )
    }
}

// 液态玻璃用 iOS 的系统配色，不随壁纸变化。蓝色略深，白字才够清楚
private val GlassLightScheme = lightColorScheme(
    primary = Color(0xFF0071E3),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E8FF),
    onPrimaryContainer = Color(0xFF00407F),
    secondaryContainer = Color(0xFFDCEBFB),
    onSecondaryContainer = Color(0xFF0A3A66),
    background = Color(0xFFF2F2F7),
    surface = Color(0xFFF2F2F7),
    onSurface = Color.Black,
    onSurfaceVariant = Color(0xFF636368),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2F2F7),
    surfaceContainer = Color(0xFFF2F2F7),
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE5E5EA),
    surfaceBright = Color.White,
    outline = Color(0xFF8E8E93),
    outlineVariant = Color(0xFFD1D1D6),
    error = Color(0xFFD70015),
    errorContainer = Color(0xFFFFE2E2),
    onErrorContainer = Color(0xFF8A0010)
)

private val GlassDarkScheme = darkColorScheme(
    primary = Color(0xFF2E9BFF),
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF0B3C6B),
    onPrimaryContainer = Color(0xFFD3E8FF),
    secondaryContainer = Color(0xFF12304D),
    onSecondaryContainer = Color(0xFFD3E8FF),
    background = Color.Black,
    surface = Color(0xFF1C1C1E),
    onSurface = Color.White,
    onSurfaceVariant = Color(0xFFAEAEB2),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF08080C),
    surfaceContainerHigh = Color(0xFF2C2C2E),
    surfaceContainerHighest = Color(0xFF3A3A3C),
    surfaceBright = Color(0xFF242428),
    outline = Color(0xFF8E8E93),
    outlineVariant = Color(0xFF38383A),
    error = Color(0xFFFF6961),
    errorContainer = Color(0xFF4A1512),
    onErrorContainer = Color(0xFFFFD9D6)
)

private val GlassShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp)
)

private val GlassTypography = Typography().run {
    fun TextStyle.ios(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
        copy(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = 0.sp)
    copy(
        headlineLarge = headlineLarge.ios(32, 40, FontWeight.Bold),
        headlineMedium = headlineMedium.ios(28, 34, FontWeight.Bold),
        headlineSmall = headlineSmall.ios(20, 25, FontWeight.SemiBold),
        titleLarge = titleLarge.ios(22, 28, FontWeight.Bold),
        titleMedium = titleMedium.ios(17, 22, FontWeight.SemiBold),
        titleSmall = titleSmall.ios(15, 20, FontWeight.SemiBold),
        bodyLarge = bodyLarge.ios(17, 22),
        bodyMedium = bodyMedium.ios(15, 20),
        bodySmall = bodySmall.ios(13, 18),
        labelLarge = labelLarge.ios(16, 21, FontWeight.SemiBold)
    )
}
