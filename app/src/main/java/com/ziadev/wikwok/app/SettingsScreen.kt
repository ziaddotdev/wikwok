package com.ziadev.wikwok.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ziadev.wikwok.R
import com.ziadev.wikwok.data.AppLanguage
import com.ziadev.wikwok.data.AppThemeMode
import com.ziadev.wikwok.data.UserSettings
import com.ziadev.wikwok.media.AudioCodecType
import com.ziadev.wikwok.media.WhatsAppStatus

/**
 * Settings, in the order a person needs them: how it looks, how it behaves, what WhatsApp
 * it talks to, and then the quiet facts, what leaves the device (nothing), and who made it.
 */
@Composable
fun SettingsScreen(
    settings: UserSettings,
    whatsAppStatus: WhatsAppStatus,
    activeCodec: AudioCodecType,
    onLanguageChange: (AppLanguage) -> Unit,
    onThemeChange: (AppThemeMode) -> Unit,
    onDefaultWhiteStrokeChange: (Boolean) -> Unit,
    onDefaultNormalizeChange: (Boolean) -> Unit,
    onSweepCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }

    Scaffold(modifier = modifier.fillMaxSize(), contentWindowInsets = WindowInsets(0)) { inner ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(start = Space.l, end = Space.l, top = Space.l, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                item {
                    SectionCard(title = stringResource(R.string.settings_language)) {
                        ChipRow {
                            FilterChip(
                                selected = settings.language == AppLanguage.SYSTEM,
                                onClick = { onLanguageChange(AppLanguage.SYSTEM) },
                                label = { Text(stringResource(R.string.settings_lang_system)) },
                            )
                            FilterChip(
                                selected = settings.language == AppLanguage.ENGLISH,
                                onClick = { onLanguageChange(AppLanguage.ENGLISH) },
                                label = { Text(stringResource(R.string.settings_lang_en)) },
                            )
                            FilterChip(
                                selected = settings.language == AppLanguage.ARABIC,
                                onClick = { onLanguageChange(AppLanguage.ARABIC) },
                                label = { Text(stringResource(R.string.settings_lang_ar)) },
                            )
                        }
                        Spacer(Modifier.height(Space.m))
                        Text(
                            text = stringResource(R.string.settings_theme),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(Space.s))
                        ChipRow {
                            FilterChip(
                                selected = settings.themeMode == AppThemeMode.SYSTEM,
                                onClick = { onThemeChange(AppThemeMode.SYSTEM) },
                                label = { Text(stringResource(R.string.settings_theme_system)) },
                            )
                            FilterChip(
                                selected = settings.themeMode == AppThemeMode.LIGHT,
                                onClick = { onThemeChange(AppThemeMode.LIGHT) },
                                label = { Text(stringResource(R.string.settings_theme_light)) },
                            )
                            FilterChip(
                                selected = settings.themeMode == AppThemeMode.DARK,
                                onClick = { onThemeChange(AppThemeMode.DARK) },
                                label = { Text(stringResource(R.string.settings_theme_dark)) },
                            )
                        }
                    }
                }

                item {
                    SectionCard(title = stringResource(R.string.settings_defaults)) {
                        ToggleRow(
                            label = stringResource(R.string.settings_default_stroke),
                            checked = settings.defaultWhiteStroke,
                            onCheckedChange = onDefaultWhiteStrokeChange,
                        )
                        ToggleRow(
                            label = stringResource(R.string.settings_default_normalize),
                            checked = settings.defaultNormalizeAudio,
                            onCheckedChange = onDefaultNormalizeChange,
                        )
                    }
                }

                item {
                    SectionCard(title = stringResource(R.string.settings_whatsapp_check)) {
                        Text(
                            text = when {
                                !whatsAppStatus.isInstalled -> stringResource(R.string.wa_status_missing)
                                whatsAppStatus.supportsSoundStickers -> stringResource(R.string.wa_status_ok)
                                else -> stringResource(
                                    R.string.wa_status_old,
                                    whatsAppStatus.versionName.orEmpty(),
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(Space.s))
                        DetailRow(
                            label = stringResource(R.string.settings_encoder_info),
                            value = stringResource(
                                when (activeCodec) {
                                    AudioCodecType.OPUS -> R.string.settings_encoder_opus
                                    AudioCodecType.M4A -> R.string.settings_encoder_m4a
                                },
                            ),
                        )
                    }
                }

                item {
                    SectionCard(title = stringResource(R.string.settings_storage)) {
                        Text(
                            text = stringResource(R.string.settings_privacy_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(Space.m))
                        WikwokOutlinedButton(
                            label = stringResource(R.string.settings_sweep_cache),
                            onClick = onSweepCache,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                item {
                    SectionCard(title = stringResource(R.string.app_name)) {
                        Text(
                            text = versionName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(Space.s))
                        Text(
                            text = "صنع بكل حب بواسطة زياد يحيى",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "Made with love by Ziad Yahya",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        content()
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
