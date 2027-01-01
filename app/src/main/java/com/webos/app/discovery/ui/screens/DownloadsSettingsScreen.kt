@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.webos.app.discovery.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.webos.app.discovery.R
import com.webos.app.discovery.ui.LocalStoreLabels
import com.webos.app.discovery.data.model.DownloadedIpk
import com.webos.app.discovery.data.model.LgCountry
import com.webos.app.discovery.data.model.LgLanguage
import com.webos.app.discovery.ui.viewmodel.StoreUiState
import androidx.compose.ui.res.painterResource

@Composable
fun DownloadsSettingsScreen(
    uiState: StoreUiState,
    onBack: () -> Unit,
    onOpenWelcome: () -> Unit,
    onChangeCountry: (LgCountry) -> Unit,
    onChangeLanguage: (LgLanguage) -> Unit,
    onReloadLocales: () -> Unit,
    onToggleForceMedia: (Boolean) -> Unit
) {
    var showCountryDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }

    if (showCountryDialog) {
        LocalePickerDialog(
            title = stringResource(R.string.change_country_title),
            loading = uiState.lgLocalesLoading,
            error = uiState.lgLocalesError,
            onRetry = onReloadLocales,
            onDismiss = { showCountryDialog = false }
        ) {
            uiState.lgCountries.forEach { country ->
                LocalePickerRow(
                    label = stringResource(R.string.country_item_format, country.name, country.code),
                    selected = country.code.equals(uiState.deviceConfig.country, ignoreCase = true),
                    onClick = {
                        showCountryDialog = false
                        onChangeCountry(country)
                    }
                )
            }
        }
    }

    if (showLanguageDialog) {
        LocalePickerDialog(
            title = stringResource(R.string.change_language_title),
            loading = uiState.lgLocalesLoading,
            error = uiState.lgLocalesError,
            onRetry = onReloadLocales,
            onDismiss = { showLanguageDialog = false }
        ) {
            uiState.lgLanguages.forEach { language ->
                LocalePickerRow(
                    label = stringResource(R.string.language_item_format, language.name, language.localeTag),
                    selected = language.localeTag.equals(
                        uiState.deviceConfig.headers["X-Device-Language"],
                        ignoreCase = true
                    ),
                    onClick = {
                        showLanguageDialog = false
                        onChangeLanguage(language)
                    }
                )
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "header") {
            StoreHeader(
                title = stringResource(R.string.settings_title),
                subtitle = stringResource(R.string.settings_subtitle),
                onBack = onBack
            )
        }

        item(key = "store") {
            SettingsCard(
                title = stringResource(R.string.store_country_language),
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Text(
                    stringResource(
                        R.string.current_country_language,
                        uiState.deviceConfig.country.ifBlank { stringResource(R.string.na) },
                        uiState.deviceConfig.headers["X-Device-Language"]
                            ?: uiState.deviceConfig.headers["X-Device-Locale"]
                            ?: stringResource(R.string.na)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { showCountryDialog = true },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.change_country))
                    }
                    OutlinedButton(
                        onClick = { showLanguageDialog = true },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.change_language))
                    }
                }
                if (uiState.sessionStatusMessage != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = uiState.sessionStatusMessage ?: "",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        if (uiState.forceEnableMedia || uiState.mediaHiddenByApi) {
            item(key = "preferences") {
                SettingsCard(
                    title = stringResource(R.string.settings_preferences),
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    SettingsSwitchRow(
                        title = stringResource(R.string.force_enable_media),
                        description = stringResource(R.string.force_enable_media_desc),
                        checked = uiState.forceEnableMedia,
                        onCheckedChange = onToggleForceMedia
                    )
                }
            }
        }

        item(key = "files") {
            SettingsCard(
                title = stringResource(R.string.tv_data_title),
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Text(
                    stringResource(R.string.tv_data_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                FileStatusRow(
                    label = stringResource(R.string.welcome_file_device_json),
                    imported = uiState.hasDeviceConfig
                )
                Spacer(modifier = Modifier.height(8.dp))
                FileStatusRow(
                    label = stringResource(R.string.welcome_file_cmdline),
                    imported = uiState.hasCmdline
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onOpenWelcome,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.open_welcome_guide))
                }
            }
        }

        item(key = "downloads_header") {
            SectionHeader(
                title = stringResource(R.string.downloaded_ipk_files, uiState.downloadedFiles.size)
            )
        }

        if (uiState.downloadedFiles.isEmpty()) {
            item(key = "no_downloads") {
                Text(
                    text = stringResource(R.string.no_ipk_files),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        } else {
            items(uiState.downloadedFiles, key = { it.path }) { file ->
                DownloadedFileCard(file = file, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun FileStatusRow(
    label: String,
    imported: Boolean
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(if (imported) R.drawable.ic_outline_check_circle_24 else R.drawable.ic_outline_radio_button_unchecked_24),
            contentDescription = null,
            tint = if (imported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(if (imported) R.string.status_imported else R.string.status_not_imported),
            style = MaterialTheme.typography.labelMedium,
            color = if (imported) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LocalePickerDialog(
    title: String,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                when {
                    loading -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ContainedLoadingIndicator(modifier = Modifier.size(48.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(stringResource(R.string.loading_locales))
                        }
                    }
                    error != null -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(error, color = MaterialTheme.colorScheme.error)
                            Button(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                    else -> content()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(
                    LocalStoreLabels.current.sentence(
                        "close",
                        stringResource(R.string.close)
                    )
                )
            }
        }
    )
}

@Composable
private fun LocalePickerRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    androidx.compose.material3.Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(
                    painterResource(R.drawable.ic_outline_check_circle_24),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun DownloadedFileCard(
    file: DownloadedIpk,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = file.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.file_info_format, formatBytes(file.sizeBytes), file.path),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
