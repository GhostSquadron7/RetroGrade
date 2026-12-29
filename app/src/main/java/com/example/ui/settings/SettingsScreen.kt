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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.example.ui.system.immersiveSafeAreaPadding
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
import androidx.compose.material.icons.filled.CameraAlt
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.CameraHardwareStateStore
import com.example.camera.CameraZoomMode
import com.example.camera.LensDisplayMode
import com.example.camera.VolumeButtonAction
import com.example.data.local.SettingsRepository
import com.example.data.local.UserSettings
import com.example.data.model.PhotoFormat
import com.example.performance.PerformanceConfig
import com.example.performance.PerformanceManager
import com.example.performance.PerformanceProfileMode
import com.example.ui.components.SnaporaRainbowStripe
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.HeartRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MutedTaupe
import com.example.ui.theme.PlayfairDisplayFamily
import com.example.update.AppUpdateManager
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun SettingsScreen(
    settingsRepository: SettingsRepository,
    soundAndHaptics: SoundAndHapticsEngine,
    onBack: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenCameraDiagnostics: () -> Unit = {},
    onReplayOnboarding: () -> Unit,
    performanceManager: PerformanceManager? = null,
    hardwareStateStore: CameraHardwareStateStore? = null,
    updateManager: AppUpdateManager? = null
) {
    val settings by settingsRepository.settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())
    val perfConfig by (performanceManager?.config
        ?: remember { kotlinx.coroutines.flow.MutableStateFlow(PerformanceConfig()) })
        .collectAsStateWithLifecycle()
    val hardwareProfile by (hardwareStateStore?.hardwareProfile
        ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) })
        .collectAsStateWithLifecycle()
    val activePhysicalLens by (hardwareStateStore?.activeLens
        ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) })
        .collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .immersiveSafeAreaPadding(),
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
                    subtitle = "Automatically export prints to Pictures/RetroGrade",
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
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.setting_volume_button_action_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = settings.volumeButtonAction.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 8.dp),
                        modifier = Modifier.testTag("setting_volume_action_row")
                    ) {
                        items(
                            items = VolumeButtonAction.entries,
                            key = { it.name }
                        ) { action ->
                            FilterChip(
                                selected = settings.volumeButtonAction == action,
                                onClick = {
                                    soundAndHaptics.playButtonTap()
                                    scope.launch { settingsRepository.setVolumeButtonAction(action) }
                                },
                                label = { Text(action.displayName) },
                                modifier = Modifier.testTag(
                                    "setting_volume_action_${action.name.lowercase(Locale.US)}"
                                )
                            )
                        }
                    }
                }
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
                            val guardBadge = buildString {
                                if (perfConfig.isPowerSaveActive) append(" • Battery Saver")
                                if (perfConfig.thermalProtectionLevel != com.example.performance.ThermalProtectionLevel.NONE) {
                                    append(" • Thermal Guard")
                                }
                            }
                            Text(
                                text = "Active: ${perfConfig.effectiveProfile.displayName} • ${ramGb} GB RAM$guardBadge",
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

            // Camera Hardware Diagnostics & Optical Engine Section
            SettingsSectionCard(title = "CAMERA HARDWARE INFORMATION") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            soundAndHaptics.playButtonTap()
                            onOpenCameraDiagnostics()
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("settings_camera_diagnostics_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.camera_diagnostics_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val summaryLine = hardwareProfile?.let { prof ->
                            val rearVerified = prof.verifiedRearLenses.size
                            val activePart = activePhysicalLens?.let { " • Active: ${it.magnificationLabel}" } ?: ""
                            "${prof.highestHardwareLevelLabel} • $rearVerified verified rear lens${if (rearVerified == 1) "" else "es"}$activePart"
                        } ?: "Inspect Camera2 sensors, focal lengths, OIS/RAW & export report"
                        Text(
                            text = summaryLine,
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

                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = stringResource(R.string.setting_zoom_mode_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 8.dp)
                    ) {
                        items(
                            items = CameraZoomMode.entries,
                            key = { it.name }
                        ) { mode ->
                            FilterChip(
                                selected = settings.zoomMode == mode,
                                onClick = {
                                    soundAndHaptics.playButtonTap()
                                    hardwareStateStore?.updateZoomMode(mode)
                                    scope.launch { settingsRepository.setZoomMode(mode) }
                                },
                                label = { Text(mode.displayName) },
                                modifier = Modifier.testTag("setting_zoom_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = settings.zoomMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        text = "Optical Lens Selector Labels",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 8.dp)
                    ) {
                        item(key = "lens_mode_magnification") {
                            FilterChip(
                                selected = settings.lensDisplayMode == LensDisplayMode.MAGNIFICATION,
                                onClick = {
                                    soundAndHaptics.playButtonTap()
                                    scope.launch { settingsRepository.setLensDisplayMode(LensDisplayMode.MAGNIFICATION) }
                                },
                                label = { Text("Zoom Ratio (0.5× / 1× / 3×)") },
                                modifier = Modifier.testTag("setting_lens_mode_magnification")
                            )
                        }
                        item(key = "lens_mode_focal_mm") {
                            FilterChip(
                                selected = settings.lensDisplayMode == LensDisplayMode.FOCAL_LENGTH_MM,
                                onClick = {
                                    soundAndHaptics.playButtonTap()
                                    scope.launch { settingsRepository.setLensDisplayMode(LensDisplayMode.FOCAL_LENGTH_MM) }
                                },
                                label = { Text("Focal Length (24mm)") },
                                modifier = Modifier.testTag("setting_lens_mode_focal_mm")
                            )
                        }
                    }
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
                    },
                    onToggleEmulatorLensDemo = { enabled ->
                        soundAndHaptics.playButtonTap()
                        scope.launch { settingsRepository.setEmulatorLensDemoEnabled(enabled) }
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
                            text = "View the RetroGrade instant camera tour again",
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

            // Native GitHub In-App Updates Section (styled natively above version banner & developer credit)
            if (updateManager != null) {
                UpdatesSettingsSection(
                    updateManager = updateManager,
                    soundAndHaptics = soundAndHaptics
                )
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
                        text = "RetroGrade v${BuildConfig.VERSION_NAME}",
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

            // Handcrafted Developer Credit
            val sigPrefix = stringResource(R.string.settings_developer_signature_prefix)
            val sigHeart = stringResource(R.string.settings_developer_signature_heart)
            val sigMiddle = stringResource(R.string.settings_developer_signature_middle)
            val sigAuthor = stringResource(R.string.settings_developer_signature_author)
            val developerSignature = remember(sigPrefix, sigHeart, sigMiddle, sigAuthor) {
                buildAnnotatedString {
                    append(sigPrefix)
                    withStyle(SpanStyle(color = HeartRed)) {
                        append(sigHeart)
                    }
                    append(sigMiddle)
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(sigAuthor)
                    }
                }
            }
            Text(
                text = developerSignature,
                fontFamily = PlayfairDisplayFamily,
                fontWeight = FontWeight.Normal,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.2.sp,
                color = MutedTaupe,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 28.dp)
                    .navigationBarsPadding()
                    .testTag("settings_developer_signature")
            )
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
