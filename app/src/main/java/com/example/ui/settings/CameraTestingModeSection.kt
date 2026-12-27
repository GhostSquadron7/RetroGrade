package com.example.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.camera.CameraDeviceDescriptor
import com.example.camera.CameraHardwareInspector
import com.example.data.local.UserSettings
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.TerracottaCoral

/**
 * Development-only Camera Testing Mode panel for testing RetroGrade with a laptop webcam
 * passed through the Android Emulator. Strictly omitted in non-debug release builds.
 */
@Composable
fun CameraTestingModeSection(
    settings: UserSettings,
    onToggleTestingMode: (Boolean) -> Unit,
    onSelectCameraId: (String) -> Unit,
    onResetToNormalCamera: () -> Unit,
    onToggleEmulatorLensDemo: (Boolean) -> Unit = {}
) {
    if (!BuildConfig.DEBUG) return

    val context = LocalContext.current
    val isEmulator = remember { CameraHardwareInspector.isRunningOnEmulator() }
    var scanNonce by remember { mutableIntStateOf(0) }
    var hasCameraPermission by remember { mutableStateOf(false) }
    var detectedCameras by remember { mutableStateOf<List<CameraDeviceDescriptor>>(emptyList()) }

    LaunchedEffect(settings.cameraTestingModeEnabled, scanNonce) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        hasCameraPermission = granted
        detectedCameras = if (settings.cameraTestingModeEnabled && granted) {
            CameraHardwareInspector.inspectCamera2DevicesIfPermitted(
                context = context,
                isEmulator = isEmulator
            )
        } else {
            emptyList()
        }
    }

    val activeResolvedCamera = remember(detectedCameras, settings.selectedTestCameraId, settings.cameraTestingModeEnabled) {
        CameraHardwareInspector.resolveTargetCamera(
            available = detectedCameras,
            preferredCameraId = settings.selectedTestCameraId,
            preferredLensFacing = androidx.camera.core.CameraSelector.LENS_FACING_BACK,
            testingModeEnabled = settings.cameraTestingModeEnabled
        )
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.testTag("settings_camera_testing_section")
    ) {
        Text(
            text = "DEVELOPER • CAMERA TESTING MODE",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            color = TerracottaCoral,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Master toggle row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleTestingMode(!settings.cameraTestingModeEnabled) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("setting_camera_testing_toggle"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.BugReport,
                        contentDescription = null,
                        tint = TerracottaCoral,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Camera Testing Mode",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Inspect & pick Android Emulator webcam inputs locally (debug builds only)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.cameraTestingModeEnabled,
                        onCheckedChange = onToggleTestingMode
                    )
                }

                // Developer-only Emulator Lens Selector Demo toggle (never shown on physical phones or release builds)
                if (isEmulator) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleEmulatorLensDemo(!settings.emulatorLensDemoEnabled) }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("setting_emulator_lens_demo_toggle"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = null,
                            tint = MustardGold,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Simulated Lens Preview – Emulator Only",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Preview 0.5×–10× lens selector UI on emulator (disabled on real phones & release builds)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = settings.emulatorLensDemoEnabled,
                            onCheckedChange = onToggleEmulatorLensDemo
                        )
                    }
                }

                if (settings.cameraTestingModeEnabled) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Detected Cameras (${detectedCameras.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (activeResolvedCamera?.isEmulatorWebcam == true || isEmulator) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(MustardGold.copy(alpha = 0.22f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                            .testTag("settings_emulator_webcam_badge")
                                    ) {
                                        Text(
                                            text = "EMULATOR WEBCAM",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = { scanNonce++ },
                                modifier = Modifier.testTag("setting_camera_testing_refresh")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Rescan camera devices",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        when {
                            !hasCameraPermission -> {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ErrorOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Grant Camera permission on the camera screen before scanning available camera hardware.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            detectedCameras.isEmpty() -> {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("setting_camera_testing_empty_error")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ErrorOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = CameraHardwareInspector.buildNoCameraErrorMessage(
                                                isEmulator = isEmulator,
                                                isDebug = true
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }

                            else -> {
                                detectedCameras.forEach { device ->
                                    val isActive = activeResolvedCamera?.cameraId == device.cameraId
                                    Surface(
                                        onClick = { onSelectCameraId(device.cameraId) },
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                        },
                                        border = BorderStroke(
                                            width = if (isActive) 1.5.dp else 1.dp,
                                            color = if (isActive) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            }
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("setting_test_camera_${device.cameraId}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Videocam,
                                                contentDescription = null,
                                                tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = device.displayLabel,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    if (isActive) {
                                                        Text(
                                                            text = "ACTIVE",
                                                            fontFamily = JetBrainsMonoFamily,
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = BotanicalSage
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = "${device.capabilitiesSummary} • ${device.hardwareLevelLabel}",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    fontSize = 10.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            if (isActive) {
                                                Icon(
                                                    imageVector = Icons.Default.CheckCircle,
                                                    contentDescription = "Active camera",
                                                    tint = BotanicalSage,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(2.dp))
                        OutlinedButton(
                            onClick = onResetToNormalCamera,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("setting_camera_testing_reset")
                        ) {
                            Icon(
                                imageVector = Icons.Default.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Switch Back to Normal Device Camera")
                        }
                    }
                }
            }
        }
    }
}
