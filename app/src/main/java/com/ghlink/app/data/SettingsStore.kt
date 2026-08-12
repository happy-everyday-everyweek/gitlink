package com.ghlink.app.data

import android.content.Context
import android.content.SharedPreferences
import com.ghlink.app.core.Mirror
import com.ghlink.app.core.Mirrors

enum class ThemePreset(val id: String, val label: String) {
    MONO("mono", "黑白"),
    MIDNIGHT("midnight", "极夜蓝"),
    EMERALD("emerald", "翡翠绿"),
    CORAL("coral", "珊瑚橘"),
    VIOLET("violet", "紫罗兰"),
    GOLD("gold", "香槟金")
}

data class Settings(
    val themePreset: ThemePreset = ThemePreset.MONO,
    val darkMode: String = "system",   // system | dark | light
    val autoDetectClipboard: Boolean = true,
    val autoStartDownload: Boolean = true,
    val switchEnabled: Boolean = true,
    val slowThresholdKBps: Int = 60,
    val switchCooldownSec: Int = 8,
    val mirrors: List<Mirror> = Mirrors.DEFAULT,
    val saveDirUri: String = "",
    val saveDirName: String = "",
    val multiConnection: Boolean = false   // 分块并行下载加速（默认关闭）
)

class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("gitlink_settings", Context.MODE_PRIVATE)

    fun load(): Settings {
        val preset = ThemePreset.entries.firstOrNull {
            it.id == prefs.getString(KEY_THEME, ThemePreset.MONO.id)
        } ?: ThemePreset.MONO
        return Settings(
            themePreset = preset,
            darkMode = prefs.getString(KEY_DARK, "system") ?: "system",
            autoDetectClipboard = prefs.getBoolean(KEY_AUTO_DETECT, true),
            autoStartDownload = prefs.getBoolean(KEY_AUTO_START, true),
            switchEnabled = prefs.getBoolean(KEY_SWITCH, true),
            slowThresholdKBps = prefs.getInt(KEY_THRESHOLD, 60),
            switchCooldownSec = prefs.getInt(KEY_COOLDOWN, 8),
            mirrors = Mirrors.fromJson(prefs.getString(KEY_MIRRORS, "") ?: ""),
            saveDirUri = prefs.getString(KEY_SAVE_DIR_URI, "") ?: "",
            saveDirName = prefs.getString(KEY_SAVE_DIR_NAME, "") ?: "",
            multiConnection = prefs.getBoolean(KEY_MULTI, false)
        )
    }

    fun save(s: Settings) {
        prefs.edit()
            .putString(KEY_THEME, s.themePreset.id)
            .putString(KEY_DARK, s.darkMode)
            .putBoolean(KEY_AUTO_DETECT, s.autoDetectClipboard)
            .putBoolean(KEY_AUTO_START, s.autoStartDownload)
            .putBoolean(KEY_SWITCH, s.switchEnabled)
            .putInt(KEY_THRESHOLD, s.slowThresholdKBps)
            .putInt(KEY_COOLDOWN, s.switchCooldownSec)
            .putString(KEY_MIRRORS, Mirrors.toJson(s.mirrors))
            .putString(KEY_SAVE_DIR_URI, s.saveDirUri)
            .putString(KEY_SAVE_DIR_NAME, s.saveDirName)
            .putBoolean(KEY_MULTI, s.multiConnection)
            .apply()
    }

    private companion object {
        const val KEY_THEME = "theme"
        const val KEY_DARK = "dark"
        const val KEY_AUTO_DETECT = "auto_detect"
        const val KEY_AUTO_START = "auto_start"
        const val KEY_SWITCH = "switch"
        const val KEY_THRESHOLD = "threshold"
        const val KEY_COOLDOWN = "cooldown"
        const val KEY_MIRRORS = "mirrors"
        const val KEY_SAVE_DIR_URI = "save_dir_uri"
        const val KEY_SAVE_DIR_NAME = "save_dir_name"
        const val KEY_MULTI = "multi_connection"
    }
}