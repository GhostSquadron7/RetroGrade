package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.SettingsRepository
import com.example.data.local.UserSettings
import com.example.data.model.PhotoFormat
import com.example.performance.PerformanceConfig
import com.example.performance.PerformanceManager
import com.example.performance.PerformanceProfileMode
import com.example.ui.components.SnaporaRainbowStripe
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun SettingsScreen(
    settingsRepository: SettingsRepository,
    soundAndHaptics: SoundAndHapticsEngine,
    onBack: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onReplayOnboarding: () -> Unit,
    performanceManager: PerformanceManager? = null
) {
    val settings by settingsRepository.settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())
    val perfConfig by (performanceManager?.config
        ?: remember { kotlinx.coroutines.flow.MutableStateFlow(PerformanceConfig()) })
        .collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    soundAndHaptics.playButtonTap()
                    onBack()
                },
                modifier = Modifier.testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back)
                )
            }
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Sound & Haptics Section
            SettingsSectionCard(title = "SOUND & HAPTICS") {
                SettingsToggleRow(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    title = "Camera & Print Sounds",
                    subtitle = "Mechanical shutter click, roller eject, and developing shimmer",
                    checked = settings.soundEnabled,
                    tag = "setting_sound_toggle",
                    onCheckedChange = { enabled ->
                        soundAndHaptics.soundEnabled = enabled
                        if (enabled) soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setSoundEnabled(enabled) }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Default.Vibration,
                    title = "Tactile Haptic Feedback",
                    subtitle = "Shutter snap and Polaroid ejection vibrations",
                    checked = settings.hapticsEnabled,
                    tag = "setting_haptics_toggle",
                    onCheckedChange = { enabled ->
                        soundAndHaptics.hapticsEnabled = enabled
                        if (enabled) soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setHapticsEnabled(enabled) }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Default.Vibration,
                    title = "Shake to Develop Faster",
                    subtitle = "Gently shake your phone to reveal Polaroid prints sooner",
                    checked = settings.shakeToDevelopEnabled,
                    tag = "setting_shake_toggle",
                    onCheckedChange = { enabled ->
                        soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setShakeToDevelopEnabled(enabled) }
                    }
                )
            }

            // Camera & Prints Section
            SettingsSectionCard(title = "CAMERA & PRINTS") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = "Default Print Format",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 8.dp)
                    ) {
                        items(
                            items = PhotoFormat.entries,
                            key = { it.name }
                        ) { format ->
                            FilterChip(
                                selected = settings.defaultFormat == format,
                                onClick = {
                                    soundAndHaptics.playButtonTap()
                                    scope.launch { settingsRepository.setDefaultFormat(format) }
                                },
                                label = { Text(format.shortLabel) }
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Default.CalendarToday,
                    title = "Retro Date Stamp",
                    subtitle = "Imprint subtle analog film date on new prints",
                    checked = settings.showDateStamp,
                    tag = "setting_datestamp_toggle",
                    onCheckedChange = { enabled ->
                        soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setShowDateStamp(enabled) }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Default.PhotoLibrary,
                    title = "Auto-Save to Android Gallery",
                    subtitle = "Automatically export prints to Pictures/Snapora",
                    checked = settings.autoSaveToDeviceGallery,
                    tag = "setting_autosave_toggle",
                    onCheckedChange = { enabled ->
                        soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setAutoSaveToDeviceGallery(enabled) }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Default.PhotoLibrary,
                    title = "Mirror Front Selfies",
                    subtitle = "Save front-camera photos mirrored just like the viewfinder",
                    checked = settings.mirrorFrontCamera,
                    tag = "setting_mirror_front_toggle",
                    onCheckedChange = { enabled ->
                        soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setMirrorFrontCamera(enabled) }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    icon = Icons.Default.DarkMode,
                    title = "Darkroom Theme",
                    subtitle = "Switch between warm vintage cream and darkroom charcoal",
                    checked = settings.darkThemeEnabled,
                    tag = "setting_dark_theme_toggle",
                    onCheckedChange = { enabled ->
                        soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setDarkThemeEnabled(enabled) }
                    }
                )
            }

            // Performance & Memory Section
            SettingsSectionCard(title = "PERFORMANCE & MEMORY") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Adaptive Performance Profile",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val ramGb = String.format(Locale.US, "%.1f", perfConfig.totalRamMb / 1024f)
                            Text(
                                text = "Active: ${perfConfig.effectiveProfile.displayName} • ${ramGb} GB RAM",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 8.dp)
                    ) {
                        items(
                            items = PerformanceProfileMode.entries,
                            key = { it.name }
                        ) { mode ->
                            FilterChip(
                                selected = settings.performanceMode == mode,
                                onClick = {
                                    soundAndHaptics.playButtonTap()
                                    performanceManager?.updateMode(mode)
                                    scope.launch { settingsRepository.setPerformanceMode(mode) }
                                },
                                label = { Text(mode.shortLabel) },
                                modifier = Modifier.testTag("setting_perf_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${settings.performanceMode.description}. Saved Polaroid prints always export at full resolution.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Development-Only Camera Testing Mode (completely omitted in production release builds)
            if (BuildConfig.DEBUG) {
                CameraTestingModeSection(
                    settings = settings,
                    onToggleTestingMode = { enabled ->
                        soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setCameraTestingModeEnabled(enabled) }
                    },
                    onSelectCameraId = { cameraId ->
                        soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setSelectedTestCameraId(cameraId) }
                    },
                    onResetToNormalCamera = {
                        soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setCameraTestingModeEnabled(false) }
                    }
                )
            }

            // Privacy & About Section
            SettingsSectionCard(title = "PRIVACY & ABOUT") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            soundAndHaptics.playButtonTap()
                            onOpenPrivacyPolicy()
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("settings_privacy_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = BotanicalSage,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.privacy_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Offline-only storage, zero accounts, zero tracking",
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            soundAndHaptics.playButtonTap()
                            onReplayOnboarding()
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("settings_replay_onboarding"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Replay,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Replay Intro Guide",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "View the Snapora instant camera tour again",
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

            // Free Forever Guarantee Banner
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SnaporaRainbowStripe(stripeWidth = 4.dp, stripeHeight = 20.dp, horizontal = true)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Snapora v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Completely Free Forever • No Ads • No Subscriptions • 100% Offline",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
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
                content()
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
