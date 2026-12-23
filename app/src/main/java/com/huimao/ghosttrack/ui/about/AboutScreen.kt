package com.huimao.ghosttrack.ui.about

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.huimao.ghosttrack.R
import com.huimao.ghosttrack.ui.components.InfoRow
import com.huimao.ghosttrack.ui.components.SectionCard
import com.huimao.ghosttrack.ui.components.openUrl
import com.huimao.ghosttrack.ui.theme.ThemeMode

private const val URL_RELEASES = "https://github.com/huimao28/ghosttrack-android/releases"
private const val URL_REPO = "https://github.com/huimao28/ghosttrack-android"
private const val URL_HOMEPAGE = "https://huimaotech.com/"
private const val URL_ORIGINAL = "https://github.com/HunxByts/GhostTrack"

private val CREDITS = listOf(
    "Jetpack Compose · Material 3",
    "OkHttp",
    "kotlinx.serialization",
    "kotlinx.coroutines",
    "libphonenumber · carrier · geocoder",
    "AndroidX (Core / Activity / Lifecycle / AppCompat)",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var lang by remember { mutableStateOf(LanguageSetting.current(context)) }

    @Suppress("DEPRECATION")
    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0)?.versionName
        } catch (_: Exception) {
            null
        } ?: "?"
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.about_title)) }) },
        modifier = modifier,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(
                        text = "GhostTrack",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.version, versionName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.about_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SponsorSection()
            }

            item {
                val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                SectionCard(title = stringResource(R.string.about_appearance)) {
                    Text(
                        text = stringResource(R.string.about_theme_mode),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val themeOptions = listOf(
                            ThemeMode.SYSTEM to R.string.theme_system,
                            ThemeMode.LIGHT to R.string.theme_light,
                            ThemeMode.DARK to R.string.theme_dark,
                        )
                        themeOptions.forEach { (mode, labelRes) ->
                            FilterChip(
                                selected = themeMode == mode,
                                onClick = { onThemeModeChange(mode) },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = supported) {
                                onDynamicColorChange(!dynamicColor)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.about_dynamic_color),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(
                                    if (supported) R.string.about_dynamic_color_desc
                                    else R.string.about_dynamic_color_unavailable,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = supported && dynamicColor,
                            onCheckedChange = if (supported) onDynamicColorChange else null,
                        )
                    }
                }
            }

            item {
                SectionCard(title = stringResource(R.string.about_language)) {
                    val options = listOf(
                        LanguageSetting.SYSTEM to stringResource(R.string.lang_system),
                        LanguageSetting.ZH to stringResource(R.string.lang_zh),
                        LanguageSetting.EN to stringResource(R.string.lang_en),
                    )
                    options.forEach { (value, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    lang = value
                                    LanguageSetting.apply(context, value)
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = lang == value,
                                onClick = {
                                    lang = value
                                    LanguageSetting.apply(context, value)
                                },
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }

            item {
                SectionCard(title = stringResource(R.string.about_links)) {
                    LinkButton(
                        label = stringResource(R.string.about_check_update),
                        onClick = { context.openUrl(URL_RELEASES) },
                    )
                    LinkButton(
                        label = stringResource(R.string.about_repo),
                        onClick = { context.openUrl(URL_REPO) },
                    )
                    LinkButton(
                        label = stringResource(R.string.about_homepage),
                        onClick = { context.openUrl(URL_HOMEPAGE) },
                    )
                    LinkButton(
                        label = stringResource(R.string.about_original),
                        onClick = { context.openUrl(URL_ORIGINAL) },
                    )
                }
            }

            item {
                SectionCard(title = stringResource(R.string.about_license)) {
                    Text(
                        text = stringResource(R.string.about_license_text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                val apache = stringResource(R.string.about_apache)
                SectionCard(title = stringResource(R.string.about_credits)) {
                    CREDITS.forEach { name ->
                        InfoRow(name, apache)
                    }
                    InfoRow("Sherlock Project site rules", stringResource(R.string.about_mit))
                    InfoRow(
                        "Google Play Billing Library",
                        stringResource(R.string.about_billing_license),
                    )
                }
            }

            item {
                SectionCard(title = stringResource(R.string.about_sources)) {
                    Text(
                        text = stringResource(R.string.about_sources_text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun LinkButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
    }
}
