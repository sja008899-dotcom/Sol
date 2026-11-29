package com.example.zirnevis.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.theme.StudioAmber
import com.example.zirnevis.media.VoskEnModelState
import com.example.zirnevis.model.OfflinePackState
import com.example.zirnevis.model.TranslationMode
import com.example.zirnevis.model.VoskModelProfile
import java.util.Locale

@Composable
fun SettingsScreen(viewModel: StudioViewModel) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val voskState by viewModel.voskModelState.collectAsStateWithLifecycle()
    val offlinePackState by viewModel.offlinePackState.collectAsStateWithLifecycle()
    val health by viewModel.deviceHealth.collectAsStateWithLifecycle()
    val style = prefs.styleConfig

    LaunchedEffect(Unit) {
        viewModel.refreshDeviceHealth()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
            }

            // Translation mode selector
            item {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Translate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = stringResource(R.string.translation_mode_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }

                        TranslationModeOptionRow(
                            selected = prefs.translationMode == TranslationMode.GEMINI_TEXT_ONLY,
                            title = stringResource(R.string.mode_gemini_title),
                            subtitle = stringResource(R.string.mode_gemini_sub),
                            onClick = { viewModel.setTranslationMode(TranslationMode.GEMINI_TEXT_ONLY) },
                            tag = "mode_gemini_option",
                        )

                        TranslationModeOptionRow(
                            selected = prefs.translationMode == TranslationMode.OFFLINE_ML_KIT,
                            title = stringResource(R.string.mode_mlkit_title),
                            subtitle = stringResource(R.string.mode_mlkit_sub),
                            onClick = { viewModel.setTranslationMode(TranslationMode.OFFLINE_ML_KIT) },
                            tag = "mode_mlkit_option",
                        )

                        when (val pack = offlinePackState) {
                            OfflinePackState.Ready -> {
                                Text(
                                    text = stringResource(R.string.offline_pack_ready),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }

                            OfflinePackState.Downloading -> {
                                Text(
                                    text = stringResource(R.string.offline_pack_downloading),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }

                            is OfflinePackState.Error -> {
                                Text(
                                    text = pack.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                OutlinedButton(
                                    onClick = { viewModel.downloadOfflinePersianPack() },
                                    modifier = Modifier.testTag("download_offline_pack_button"),
                                ) {
                                    Text(stringResource(R.string.offline_pack_download_btn))
                                }
                            }

                            OfflinePackState.NotDownloaded -> {
                                Text(
                                    text = stringResource(R.string.offline_pack_missing),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(
                                    onClick = { viewModel.downloadOfflinePersianPack() },
                                    modifier = Modifier.testTag("download_offline_pack_button"),
                                ) {
                                    Text(stringResource(R.string.offline_pack_download_btn))
                                }
                            }

                            OfflinePackState.Unknown -> Unit
                        }
                    }
                }
            }

            // Subtitle Style Preview & Controls
            item {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.subtitle_style_title),
                            style = MaterialTheme.typography.titleMedium,
                        )

                        // Live style preview
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF1E293B)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = style.backgroundAlpha))
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "این یک نمونه زیرنویس فارسی است",
                                    color = if (style.useAmberText) StudioAmber else Color.White,
                                    fontSize = style.fontSizeSp.sp,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.font_size_fmt, style.fontSizeSp.toInt()),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Slider(
                            value = style.fontSizeSp,
                            onValueChange = { viewModel.updateStyleConfig(style.copy(fontSizeSp = it)) },
                            valueRange = 14f..26f,
                        )

                        Text(
                            text = stringResource(R.string.bg_opacity_fmt, (style.backgroundAlpha * 100).toInt()),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Slider(
                            value = style.backgroundAlpha,
                            onValueChange = { viewModel.updateStyleConfig(style.copy(backgroundAlpha = it)) },
                            valueRange = 0f..0.95f,
                        )

                        SettingsSwitchRow(
                            label = "رنگ زرد سینمایی برای زیرنویس",
                            checked = style.useAmberText,
                            onCheckedChange = { viewModel.updateStyleConfig(style.copy(useAmberText = it)) },
                            tag = "switch_amber_text",
                        )

                        SettingsSwitchRow(
                            label = stringResource(R.string.show_english_label),
                            checked = style.showEnglishAlongside,
                            onCheckedChange = { viewModel.updateStyleConfig(style.copy(showEnglishAlongside = it)) },
                            tag = "switch_dual_lang",
                        )

                        SettingsSwitchRow(
                            label = "تم تاریک استودیویی",
                            checked = prefs.darkTheme,
                            onCheckedChange = { viewModel.setDarkTheme(it) },
                            tag = "switch_dark_theme",
                        )
                    }
                }
            }

            // Offline Speech Model Management
            item {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Text(
                                text = stringResource(R.string.model_card_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        TranslationModeOptionRow(
                            selected = prefs.speechModelProfile == VoskModelProfile.ACCURATE_LGRAPH,
                            title = stringResource(R.string.speech_profile_accurate_title),
                            subtitle = stringResource(R.string.speech_profile_accurate_sub),
                            onClick = { viewModel.setSpeechModelProfile(VoskModelProfile.ACCURATE_LGRAPH) },
                            tag = "speech_profile_accurate_option",
                        )

                        TranslationModeOptionRow(
                            selected = prefs.speechModelProfile == VoskModelProfile.FAST_SMALL,
                            title = stringResource(R.string.speech_profile_fast_title),
                            subtitle = stringResource(R.string.speech_profile_fast_sub),
                            onClick = { viewModel.setSpeechModelProfile(VoskModelProfile.FAST_SMALL) },
                            tag = "speech_profile_fast_option",
                        )

                        when (val s = voskState) {
                            is VoskEnModelState.Ready -> {
                                val profileTag = if (s.profile == VoskModelProfile.ACCURATE_LGRAPH) "نسخه دقیق" else "نسخه سبک"
                                Text(
                                    text = "${stringResource(R.string.model_ready)} • $profileTag • ${s.sizeMb} مگابایت",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                                OutlinedButton(
                                    onClick = { viewModel.deleteVoskEnglishModel() },
                                    modifier = Modifier.testTag("delete_vosk_model_button"),
                                ) {
                                    Text(stringResource(R.string.model_delete_btn))
                                }
                            }

                            is VoskEnModelState.Downloading -> {
                                Text(
                                    text = stringResource(R.string.model_downloading_fmt, s.progressPercent),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }

                            is VoskEnModelState.Error -> {
                                Text(
                                    text = s.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                OutlinedButton(
                                    onClick = { viewModel.downloadVoskEnglishModel() },
                                    modifier = Modifier.testTag("settings_download_vosk_button"),
                                ) {
                                    Text(stringResource(R.string.model_download_btn))
                                }
                            }

                            is VoskEnModelState.NotInstalled -> {
                                Text(
                                    text = stringResource(R.string.model_missing),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(
                                    onClick = { viewModel.downloadVoskEnglishModel() },
                                    modifier = Modifier.testTag("settings_download_vosk_button"),
                                ) {
                                    Text(stringResource(R.string.model_download_btn))
                                }
                            }
                        }
                    }
                }
            }

            // Samsung Galaxy A12 Hardware & One UI Core Guide
            item {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = stringResource(R.string.device_health_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Text(
                            text = "مدل گوشی: ${health.deviceModel} (${health.androidVersion})",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "رم آزاد: ${health.availableRamMb} MB از ${health.totalRamMb} MB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "فضای آزاد ذخیره‌سازی: %.1f GB",
                                health.freeStorageGb,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.samsung_a12_tip),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TranslationModeOptionRow(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp)
            .testTag(tag),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp)
            .testTag(tag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
