package io.github.xhr666.openclashlink.ui.theme

import android.content.Context
import io.github.xhr666.openclashlink.data.AppStyle

enum class ThemePreference(val code: Int, val label: String) {
    SYSTEM(0, "跟随系统"),
    LIGHT(1, "亮色"),
    DARK(2, "暗色");

    companion object {
        fun fromCode(code: Int): ThemePreference = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

enum class AccentPalette(val id: String, val label: String, val lightHex: Long, val darkHex: Long) {
    COBALT("cobalt", "钴蓝信号", 0xFF2563EB, 0xFF60A5FA),
    EMERALD("emerald", "翠绿隧道", 0xFF059669, 0xFF34D399),
    INDIGO("indigo", "靛青脉冲", 0xFF4F46E5, 0xFF818CF8),
    AMBER("amber", "琥珀遥测", 0xFFD97706, 0xFFFBBF24),
    ROSE("rose", "绯红守卫", 0xFFE11D48, 0xFFFB7185);

    companion object {
        fun fromId(id: String?): AccentPalette = entries.firstOrNull { it.id == id } ?: COBALT
    }
}

enum class UiDensity(val id: String, val label: String) {
    COMFORTABLE("comfortable", "舒适"),
    COMPACT("compact", "紧凑");

    companion object {
        fun fromId(id: String?): UiDensity = entries.firstOrNull { it.id == id } ?: COMFORTABLE
    }
}

data class AppearanceSettings(
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val accent: AccentPalette = AccentPalette.COBALT,
    val density: UiDensity = UiDensity.COMFORTABLE,
    val largeFont: Boolean = false,
    val reduceMotion: Boolean = false,
    val defaultStyle: AppStyle = AppStyle.OPENCLASH
)

object AppPrefs {
    private const val PREFS = "openclash_link"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_ACCENT = "ui_accent"
    private const val KEY_DENSITY = "ui_density"
    private const val KEY_LARGE_FONT = "ui_large_font"
    private const val KEY_REDUCE_MOTION = "ui_reduce_motion"
    private const val KEY_STYLE = "ui_default_style"
    private const val KEY_NOTIFY = "notify_enabled"
    private const val KEY_UPDATE_CHANNEL = "update_channel"
    private const val KEY_UPDATE_AUTO_CHECK = "update_auto_check"

    fun loadAppearance(ctx: Context): AppearanceSettings {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AppearanceSettings(
            theme = ThemePreference.fromCode(p.getInt(KEY_THEME, 0)),
            accent = AccentPalette.fromId(p.getString(KEY_ACCENT, null)),
            density = UiDensity.fromId(p.getString(KEY_DENSITY, null)),
            largeFont = p.getBoolean(KEY_LARGE_FONT, false),
            reduceMotion = p.getBoolean(KEY_REDUCE_MOTION, false),
            defaultStyle = AppStyle.fromKey(p.getString(KEY_STYLE, null))
        )
    }

    fun saveAppearance(ctx: Context, s: AppearanceSettings) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_THEME, s.theme.code)
            .putString(KEY_ACCENT, s.accent.id)
            .putString(KEY_DENSITY, s.density.id)
            .putBoolean(KEY_LARGE_FONT, s.largeFont)
            .putBoolean(KEY_REDUCE_MOTION, s.reduceMotion)
            .putString(KEY_STYLE, s.defaultStyle.key)
            .apply()
    }

    fun isNotifyEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NOTIFY, false)

    fun setNotifyEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_NOTIFY, enabled)
            .apply()
    }

    fun defaultUpdateChannelForVersion(versionName: String): String {
        val v = versionName.lowercase()
        return if (v.contains("-alpha") || v.contains("-beta") || v.contains("-rc")) "prerelease" else "stable"
    }

    fun getUpdateChannel(ctx: Context): String {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = p.getString(KEY_UPDATE_CHANNEL, null)
        if (!saved.isNullOrBlank()) return saved
        val ver = runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
        }.getOrDefault("")
        return defaultUpdateChannelForVersion(ver)
    }

    fun setUpdateChannel(ctx: Context, channelKey: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_UPDATE_CHANNEL, channelKey)
            .apply()
    }

    fun isUpdateAutoCheck(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_UPDATE_AUTO_CHECK, true)

    fun setUpdateAutoCheck(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_UPDATE_AUTO_CHECK, enabled)
            .apply()
    }
}
