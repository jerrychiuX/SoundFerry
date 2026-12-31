package com.homepodplus.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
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
import com.homepodplus.app.AppSettings
import com.homepodplus.app.ThemeMode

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

val supportsDynamicColor: Boolean get() = Build.VERSION.SDK_INT >= 31

@Composable
fun AppTheme(dark: Boolean, dynamicColor: Boolean = true, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme: ColorScheme = when {
        dynamicColor && supportsDynamicColor ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            content = content
        )
    }
}
