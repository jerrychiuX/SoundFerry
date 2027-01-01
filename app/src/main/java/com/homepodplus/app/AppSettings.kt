package com.homepodplus.app

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** 界面风格：Material 3 Expressive，或 iOS 那样的液态玻璃。 */
enum class UiStyle { MATERIAL, GLASS }

/** 与投送无关的应用偏好。 */
object AppSettings {
    data class State(
        val themeMode: ThemeMode = ThemeMode.SYSTEM,
        val uiStyle: UiStyle = UiStyle.MATERIAL,
        val dynamicColor: Boolean = true,
        val autoCheckUpdate: Boolean = true,
        /** 在音箱上显示歌曲信息；还需要用户授予通知使用权。 */
        val songInfo: Boolean = false,
        /** 实验功能：投送到 HomePod 时开启遥控中转，让 iPhone 能调音量。依赖 [songInfo]。 */
        val homePodVolume: Boolean = false,
        /** 首次设置引导已完成或已跳过。 */
        val setupDone: Boolean = false,
        /** 已经解释过为什么要共享屏幕。 */
        val shareExplained: Boolean = false
    )

    private const val PREFS = "app_settings"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_STYLE = "ui_style"
    private const val KEY_DYNAMIC = "dynamic_color"
    private const val KEY_AUTO_UPDATE = "auto_check_update"
    private const val KEY_SONG_INFO = "song_info"
    private const val KEY_HOMEPOD_VOLUME = "homepod_volume"
    private const val KEY_SETUP_DONE = "setup_done"
    private const val KEY_SHARE_EXPLAINED = "share_explained"

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context) {
        val p = prefs(context)
        _state.value = State(
            themeMode = ThemeMode.entries.firstOrNull { it.name == p.getString(KEY_THEME, null) } ?: ThemeMode.SYSTEM,
            uiStyle = UiStyle.entries.firstOrNull { it.name == p.getString(KEY_STYLE, null) } ?: UiStyle.MATERIAL,
            dynamicColor = p.getBoolean(KEY_DYNAMIC, true),
            autoCheckUpdate = p.getBoolean(KEY_AUTO_UPDATE, true),
            songInfo = p.getBoolean(KEY_SONG_INFO, false),
            homePodVolume = p.getBoolean(KEY_HOMEPOD_VOLUME, false),
            setupDone = p.getBoolean(KEY_SETUP_DONE, false),
            shareExplained = p.getBoolean(KEY_SHARE_EXPLAINED, false)
        )
    }

    fun setThemeMode(context: Context, mode: ThemeMode) {
        prefs(context).edit().putString(KEY_THEME, mode.name).apply()
        _state.update { it.copy(themeMode = mode) }
        // 让启动画面和窗口背景也跟随应用内的选择
        if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
                when (mode) {
                    ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                    ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                    ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
                }
            )
        }
    }

    fun setUiStyle(context: Context, style: UiStyle) {
        prefs(context).edit().putString(KEY_STYLE, style.name).apply()
        _state.update { it.copy(uiStyle = style) }
    }

    fun setDynamicColor(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_DYNAMIC, on).apply()
        _state.update { it.copy(dynamicColor = on) }
    }

    fun setAutoCheckUpdate(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_UPDATE, on).apply()
        _state.update { it.copy(autoCheckUpdate = on) }
    }

    fun setSongInfo(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_SONG_INFO, on).apply()
        _state.update { it.copy(songInfo = on) }
    }

    fun setHomePodVolume(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_HOMEPOD_VOLUME, on).apply()
        _state.update { it.copy(homePodVolume = on) }
    }

    fun finishSetup(context: Context) {
        prefs(context).edit().putBoolean(KEY_SETUP_DONE, true).apply()
        _state.update { it.copy(setupDone = true) }
    }

    fun setShareExplained(context: Context) {
        prefs(context).edit().putBoolean(KEY_SHARE_EXPLAINED, true).apply()
        _state.update { it.copy(shareExplained = true) }
    }
}
