package com.example.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.audio.SoundAndHapticsEngine
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.TerracottaCoral
import com.example.update.AppUpdateManager
import com.example.update.GitHubReleaseInfo
import com.example.update.UpdateConstants
import com.example.update.UpdateStatus
import com.example.update.UpdateUiState
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Native GitHub In-App Update section styled directly with RetroGrade's original Settings
 * card language, typography, spacing, and TerracottaCoral accent.
 */
@Composable
fun UpdatesSettingsSection(
    updateManager: AppUpdateManager,
    soundAndHaptics: SoundAndHapticsEngine,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by updateManager.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(updateManager) {
        updateManager.hydrateIfNeeded()
    }

    // Automatically recheck Android's "Install unknown apps" permission when returning from Settings
    DisposableEffect(lifecycleOwner, updateManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                updateManager.recheckInstallPermissionOnResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    UpdatesSettingsCardContent(
        uiState = uiState,
        onCheckForUpdates = {
            soundAndHaptics.playButtonTap()
            updateManager.checkForUpdatesManually()
        },
        onDownloadAndInstall = { release ->
            soundAndHaptics.playButtonTap()
            updateManager.downloadAndInstallUpdate(release)
        },
        onCancelDownload = {
            soundAndHaptics.playButtonTap()
            updateManager.cancelDownload()
        },
        onOpenInstallPermissionSettings = {
            soundAndHaptics.playButtonTap()
            runCatching {
                context.startActivity(updateManager.createInstallPermissionSettingsIntent())
            }
        },
        onInstallVerifiedNow = {
            soundAndHaptics.playButtonTap()
            updateManager.installVerifiedApkNow()
        },
        onToggleAutoCheck = { enabled ->
            soundAndHaptics.playButtonTap()
            updateManager.setAutoCheckEnabled(enabled)
        },
        onViewGitHubReleases = {
            soundAndHaptics.playButtonTap()
            val url = uiState.latestRelease?.htmlUrl ?: UpdateConstants.RELEASES_URL
            updateManager.createReleasesBrowserIntent(url)?.let { intent ->
                runCatching { context.startActivity(intent) }
            }
        },
        modifier = modifier
    )
}

@Composable
internal fun UpdatesSettingsCardContent(
    uiState: UpdateUiState,
    onCheckForUpdates: () -> Unit,
    onDownloadAndInstall: (GitHubReleaseInfo?) -> Unit,
    onCancelDownload: () -> Unit,
    onOpenInstallPermissionSettings: () -> Unit,
    onInstallVerifiedNow: () -> Unit,
    onToggleAutoCheck: (Boolean) -> Unit,
    onViewGitHubReleases: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val status = uiState.status
    val release = uiState.latestRelease

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_updates_section")
    ) {
        Text(
            text = stringResource(R.string.updates_section_header),
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // 1. Version Summary & Status Header
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when (status) {
                                is UpdateStatus.UpdateAvailable,
                                is UpdateStatus.ReadyToInstall -> Icons.Default.NewReleases
                                is UpdateStatus.UpToDate -> Icons.Default.CheckCircle
                                is UpdateStatus.Error -> Icons.Default.ErrorOutline
                                else -> Icons.Default.SystemUpdate
                            },
                            contentDescription = null,
                            tint = when (status) {
                                is UpdateStatus.UpToDate -> BotanicalSage
                                is UpdateStatus.Error -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.updates_check_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = buildStatusHeadline(status),
                                style = MaterialTheme.typography.bodySmall,
                                color = when (status) {
                                    is UpdateStatus.UpToDate -> BotanicalSage
                                    is UpdateStatus.UpdateAvailable,
                                    is UpdateStatus.ReadyToInstall -> TerracottaCoral
                                    is UpdateStatus.Error -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = if (status is UpdateStatus.UpdateAvailable || status is UpdateStatus.UpToDate) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Normal
                                },
                                modifier = Modifier.testTag("settings_update_status_text")
                            )
                        }
                    }

                    // Post-restart verified upgrade note (if recently upgraded in place)
                    if (!uiState.verifiedJustUpdatedBanner.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = BotanicalSage.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, BotanicalSage.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = uiState.verifiedJustUpdatedBanner,
                                style = MaterialTheme.typography.labelMedium,
                                color = BotanicalSage,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    // Version & check metadata rows
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        UpdateInfoMetaRow(
                            label = stringResource(R.string.updates_installed_version),
                            value = "v${uiState.installedVersion.versionName} (${uiState.installedVersion.versionCode})",
                            testTag = "settings_update_installed_version"
                        )
                        if (release != null) {
                            val latestBuildSuffix = release.versionCode?.let { " ($it)" } ?: ""
                            UpdateInfoMetaRow(
                                label = stringResource(R.string.updates_latest_version),
                                value = "v${release.versionName}$latestBuildSuffix",
                                testTag = "settings_update_latest_version"
                            )
                        }
                        UpdateInfoMetaRow(
                            label = stringResource(R.string.updates_last_checked),
                            value = formatLastCheckedTime(uiState.lastCheckedAtMs),
                            testTag = "settings_update_last_checked"
                        )
                        if (release != null && release.publishedAtIso.isNotBlank()) {
                            UpdateInfoMetaRow(
                                label = stringResource(R.string.updates_release_date),
                                value = formatIsoReleaseDate(release.publishedAtIso),
                                testTag = "settings_update_release_date"
                            )
                        }
                        if (release != null && release.effectiveApkSizeBytes > 0L) {
                            UpdateInfoMetaRow(
                                label = stringResource(R.string.updates_apk_size),
                                value = Formatter.formatFileSize(context, release.effectiveApkSizeBytes),
                                testTag = "settings_update_apk_size"
                            )
                        }
                    }

                    // Release notes ("What's New") shown cleanly when available
                    val cleanedNotes = remember(release?.releaseNotes) {
                        formatReleaseNotesForDisplay(release?.releaseNotes)
                    }
                    if (release != null && cleanedNotes.isNotBlank() &&
                        (status is UpdateStatus.UpdateAvailable ||
                            status is UpdateStatus.Downloading ||
                            status is UpdateStatus.Verifying ||
                            status is UpdateStatus.PermissionRequired ||
                            status is UpdateStatus.ReadyToInstall ||
                            status is UpdateStatus.Installing)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_update_whats_new_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.updates_whats_new),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = cleanedNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }

                    // Active Download Progress / Verification / Permission / Action Buttons
                    when (status) {
                        is UpdateStatus.Downloading -> {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_update_download_progress")
                            ) {
                                val downloadedLabel = Formatter.formatFileSize(context, status.downloadedBytes)
                                val totalLabel = if (status.totalBytes > 0L) {
                                    Formatter.formatFileSize(context, status.totalBytes)
                                } else {
                                    "…"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.updates_downloading_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "$downloadedLabel / $totalLabel",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (status.progressFraction >= 0f) {
                                    LinearProgressIndicator(
                                        progress = { status.progressFraction },
                                        color = TerracottaCoral,
                                        trackColor = MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        color = TerracottaCoral,
                                        trackColor = MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                OutlinedButton(
                                    onClick = onCancelDownload,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_update_cancel_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.updates_cancel_download))
                                }
                            }
                        }

                        is UpdateStatus.Verifying -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .testTag("settings_update_verifying_row")
                            ) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = TerracottaCoral,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.updates_verifying_apk),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        is UpdateStatus.PermissionRequired -> {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = TerracottaCoral.copy(alpha = 0.08f),
                                border = BorderStroke(1.dp, TerracottaCoral.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_update_permission_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Security,
                                            contentDescription = null,
                                            tint = TerracottaCoral,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.updates_permission_title),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.updates_permission_rationale),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Button(
                                        onClick = onOpenInstallPermissionSettings,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = TerracottaCoral,
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_update_open_permission_button")
                                    ) {
                                        Text(stringResource(R.string.updates_permission_open_settings))
                                    }
                                }
                            }
                        }

                        is UpdateStatus.ReadyToInstall -> {
                            Button(
                                onClick = onInstallVerifiedNow,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TerracottaCoral,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_update_install_now_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.InstallMobile,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.updates_install_verified_button))
                            }
                        }

                        is UpdateStatus.Installing -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(vertical = 4.dp)
                            ) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = TerracottaCoral,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.updates_launching_installer),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        is UpdateStatus.UpdateAvailable -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onDownloadAndInstall(status.release) },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = TerracottaCoral,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_update_download_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.updates_download_install_button))
                                }

                                OutlinedButton(
                                    onClick = onCheckForUpdates,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_check_updates_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.updates_check_button))
                                }
                            }
                        }

                        is UpdateStatus.Error -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (status.isSigningMismatch) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = TerracottaCoral.copy(alpha = 0.08f),
                                        border = BorderStroke(1.dp, TerracottaCoral.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("settings_update_signing_mismatch_card")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Security,
                                                    contentDescription = null,
                                                    tint = TerracottaCoral,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = stringResource(R.string.updates_signing_mismatch_title),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Text(
                                                text = stringResource(R.string.updates_signing_mismatch_guidance),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                lineHeight = 18.sp
                                            )
                                            Button(
                                                onClick = onViewGitHubReleases,
                                                shape = RoundedCornerShape(14.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = TerracottaCoral,
                                                    contentColor = Color.White
                                                ),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("settings_update_open_release_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(stringResource(R.string.updates_open_github_release_button))
                                            }
                                        }
                                    }
                                } else if (status.canRetryDownload && status.release != null) {
                                    Button(
                                        onClick = { onDownloadAndInstall(status.release) },
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = TerracottaCoral,
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_update_retry_download_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(stringResource(R.string.updates_retry_download))
                                    }
                                }
                                OutlinedButton(
                                    onClick = onCheckForUpdates,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_check_updates_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.updates_check_button))
                                }
                            }
                        }

                        UpdateStatus.Checking -> {
                            OutlinedButton(
                                onClick = {},
                                enabled = false,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_check_updates_button")
                            ) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = TerracottaCoral,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.updates_checking_button))
                            }
                        }

                        UpdateStatus.Idle,
                        is UpdateStatus.UpToDate -> {
                            Button(
                                onClick = onCheckForUpdates,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TerracottaCoral,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_check_updates_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.updates_check_button))
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // 2. Optional Automatic Update Checking toggle (OFF by default)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleAutoCheck(!uiState.autoCheckEnabled) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("setting_auto_check_updates_toggle"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.updates_auto_check_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.updates_auto_check_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = uiState.autoCheckEnabled,
                        onCheckedChange = onToggleAutoCheck
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // 3. View GitHub Releases row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onViewGitHubReleases)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("settings_view_github_releases_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.updates_view_github_releases),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "github.com/${UpdateConstants.REPO_OWNER}/${UpdateConstants.REPO_NAME}/releases",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateInfoMetaRow(
    label: String,
    value: String,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun buildStatusHeadline(status: UpdateStatus): String = when (status) {
    UpdateStatus.Idle -> stringResource(R.string.updates_status_idle)
    UpdateStatus.Checking -> stringResource(R.string.updates_status_checking)
    is UpdateStatus.UpToDate -> stringResource(R.string.updates_status_up_to_date)
    is UpdateStatus.UpdateAvailable -> stringResource(
        R.string.updates_status_available_fmt,
        status.release.versionName
    )
    is UpdateStatus.Downloading -> stringResource(R.string.updates_status_downloading)
    is UpdateStatus.Verifying -> stringResource(R.string.updates_verifying_apk)
    is UpdateStatus.PermissionRequired -> stringResource(R.string.updates_status_permission_needed)
    is UpdateStatus.ReadyToInstall -> stringResource(R.string.updates_status_ready_to_install)
    is UpdateStatus.Installing -> stringResource(R.string.updates_launching_installer)
    is UpdateStatus.Error -> status.message
}

private fun formatLastCheckedTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Not checked yet"
    return runCatching {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault())
            .format(Date(timestampMs))
    }.getOrDefault("Recently")
}

private fun formatIsoReleaseDate(iso: String): String {
    val patterns = listOf("yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd")
    for (pattern in patterns) {
        val parsed = runCatching {
            SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(iso)
        }.getOrNull()
        if (parsed != null) {
            return DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(parsed)
        }
    }
    return iso.take(10)
}

private fun formatReleaseNotesForDisplay(rawNotes: String?): String {
    if (rawNotes.isNullOrBlank()) return ""
    return rawNotes
        .lineSequence()
        .map { line ->
            line.trim()
                .removePrefix("### ")
                .removePrefix("## ")
                .removePrefix("# ")
                .replace("**", "")
                .replace("`", "")
        }
        .filter { it.isNotBlank() && !it.startsWith("<!--") }
        .take(12)
        .joinToString("\n")
}
