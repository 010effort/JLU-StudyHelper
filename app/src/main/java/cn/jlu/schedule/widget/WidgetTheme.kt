package cn.jlu.schedule.widget

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import cn.jlu.schedule.R
import cn.jlu.schedule.data.AppRepository

/** 桌面小组件深浅色：优先跟随应用内主题设置，其次跟随系统深色模式。 */
internal object WidgetTheme {
    fun isDark(context: Context): Boolean {
        val app = context.applicationContext as? Application
        val mode = app?.let { AppRepository.get(it).settings.value.themeMode } ?: "system"
        return when (mode) {
            "dark" -> true
            "light" -> false
            else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
    }

    fun backgroundRes(dark: Boolean): Int =
        if (dark) R.drawable.widget_bg_dark else R.drawable.widget_bg

    fun primaryText(dark: Boolean): Int = if (dark) 0xFFF1F3F4.toInt() else 0xFF1F2937.toInt()
    fun secondaryText(dark: Boolean): Int = if (dark) 0xFFAAB4C3.toInt() else 0xFF64748B.toInt()
    fun timeText(dark: Boolean): Int = if (dark) 0xFFB6C0CE.toInt() else 0xFF475569.toInt()
    fun accentText(dark: Boolean): Int = if (dark) 0xFF8AB4F8.toInt() else 0xFF1A73E8.toInt()
}