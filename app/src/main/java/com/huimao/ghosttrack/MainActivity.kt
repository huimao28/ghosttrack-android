package com.huimao.ghosttrack

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.huimao.ghosttrack.data.IncomingLookup
import com.huimao.ghosttrack.data.IntentTargetParser
import com.huimao.ghosttrack.ui.GhostTrackApp
import com.huimao.ghosttrack.ui.about.LanguageSetting
import com.huimao.ghosttrack.ui.theme.GhostTrackTheme
import com.huimao.ghosttrack.ui.theme.ThemeMode
import com.huimao.ghosttrack.ui.theme.ThemeSetting

class MainActivity : AppCompatActivity() {

    private var incomingLookup by mutableStateOf<IncomingLookup?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // 兼容旧版 SharedPreferences 语言偏好；AppCompatActivity 在 Android 8–16 自动生效
        LanguageSetting.syncLegacyIfNeeded(this)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            incomingLookup = extractIncomingLookup(intent)
        }
        enableEdgeToEdge()
        setContent {
            var dynamicColor by remember {
                mutableStateOf(ThemeSetting.dynamicColorEnabled(this))
            }
            var themeMode by remember {
                mutableStateOf(ThemeSetting.themeMode(this))
            }
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            LaunchedEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            GhostTrackTheme(
                darkTheme = darkTheme,
                dynamicColor = dynamicColor,
            ) {
                GhostTrackApp(
                    dynamicColor = dynamicColor,
                    onDynamicColorChange = { enabled ->
                        ThemeSetting.setDynamicColorEnabled(this, enabled)
                        dynamicColor = enabled
                    },
                    themeMode = themeMode,
                    onThemeModeChange = { mode ->
                        ThemeSetting.setThemeMode(this, mode)
                        themeMode = mode
                    },
                    incomingLookup = incomingLookup,
                    onConsumeIncomingLookup = { incomingLookup = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIncomingLookup(intent)?.let { incomingLookup = it }
    }

    private fun extractIncomingLookup(intent: Intent?): IncomingLookup? {
        if (intent == null) return null
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }
        return IntentTargetParser.parse(text)
    }
}
