package com.huimao.ghosttrack.ui.about

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * 语言设置：跟随系统 / 中文 / English。
 * 通过 AppCompatActivity + AppCompatDelegate.setApplicationLocales 在 Android 8–16 统一生效。
 */
object LanguageSetting {
    const val SYSTEM = "system"
    const val ZH = "zh"
    const val EN = "en"

    private const val PREFS = "settings"
    private const val KEY = "lang"

    fun current(context: Context): String {
        val activeLocales = AppCompatDelegate.getApplicationLocales()
        if (!activeLocales.isEmpty) {
            return when (activeLocales[0]?.language) {
                ZH -> ZH
                EN -> EN
                else -> SYSTEM
            }
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, SYSTEM) ?: SYSTEM
    }

    /** 兼容旧版本 SharedPreferences 存储：仅在应用 locale 尚未同步时补一次设置。 */
    fun syncLegacyIfNeeded(context: Context) {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, SYSTEM) ?: SYSTEM
        val currentLocales = AppCompatDelegate.getApplicationLocales()
        val desired = toLocaleList(saved)
        if (currentLocales.toLanguageTags() != desired.toLanguageTags()) {
            AppCompatDelegate.setApplicationLocales(desired)
        }
    }

    fun apply(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, value).apply()
        val desired = toLocaleList(value)
        if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != desired.toLanguageTags()) {
            AppCompatDelegate.setApplicationLocales(desired)
        }
    }

    private fun toLocaleList(value: String): LocaleListCompat = when (value) {
        ZH -> LocaleListCompat.forLanguageTags("zh")
        EN -> LocaleListCompat.forLanguageTags("en")
        else -> LocaleListCompat.getEmptyLocaleList()
    }
}
