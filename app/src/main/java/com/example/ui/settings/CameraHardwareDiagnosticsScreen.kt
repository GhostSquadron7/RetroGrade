package com.example.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.example.ui.system.immersiveSafeAreaPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.ActiveZoomKind
import com.example.camera.CameraDiagnosticsReportBuilder
import com.example.camera.CameraFacingKind
import com.example.camera.CameraHardwareInspector
import com.example.camera.CameraHardwareStateStore
import com.example.camera.CameraSessionErrorRecord
import com.example.camera.CameraZoomMode
import com.example.camera.DeviceHardwareProfile
import com.example.camera.ExcludedCameraRecord
import com.example.camera.HybridZoomEngine
import com.example.camera.LensVerificationState
import com.example.camera.LensVerificationStatus
import com.example.camera.LogicalCameraMapping
import com.example.camera.PhysicalCameraLens
import com.example.camera.UniversalCameraDiscoveryEngine
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.TerracottaCoral
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Dedicated Camera Hardware Diagnostics screen exposing live, runtime-discovered Camera2
 * hardware metadata, physical-to-logical mappings, per-lens verification statuses, active
 * sensor telemetry, and one-tap Diagnostic Report export.
 */
@Composable
fun CameraHardwareDiagnosticsScreen(
    hardwareStateStore: CameraHardwareStateStore,
    soundAndHaptics: SoundAndHapticsEngine,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val liveProfile by hardwareStateStore.hardwareProfile.collectAsStateWithLifecycle()
    val activeLens by hardwareStateStore.activeLens.collectAsStateWithLifecycle()
    val verificationState by hardwareStateStore.verificationState.collectAsStateWithLifecycle()
    val sessionErrors by hardwareStateStore.sessionErrors.collectAsStateWithLifecycle()
    val zoomMode by hardwareStateStore.zoomMode.collectAsStateWithLifecycle()

    var scannedProfile by remember { mutableStateOf<DeviceHardwareProfile?>(null) }
    var hasCompletedScan by remember { mutableStateOf(false) }
    var rescanCounter by remember { mutableIntStateOf(0) }
    val isEmulator = remember { CameraHardwareInspector.isRunningOnEmulator() }

    LaunchedEffect(rescanCounter) {
        hasCompletedScan = false
        val fresh = withContext(Dispatchers.Default) {
            UniversalCameraDiscoveryEngine.discoverHardwareProfile(
                context = context,
                isEmulator = isEmulator
            )
        }
        scannedProfile = fresh
        if (fresh != null) {
            hardwareStateStore.updateProfile(fresh)
        }
        hasCompletedScan = true
    }

    val profile = scannedProfile ?: liveProfile

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .immersiveSafeAreaPadding()
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        soundAndHaptics.playButtonTap()
                        onBack()
                    },
                    modifier = Modifier.testTag("diagnostics_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.camera_diagnostics_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "CAMERA2 HARDWARE TELEMETRY",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = {
                        soundAndHaptics.playButtonTap()
                        rescanCounter++
                        scope.launch { snackbarHostState.showSnackbar("Rescanning Camera2 hardware…") }
                    },
                    modifier = Modifier.testTag("diagnostics_rescan_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.camera_diagnostics_rescan)
                    )
                }
            }

            if (profile == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (hasCompletedScan) {
                            "Camera permission is required to read Camera2 sensor hardware characteristics. Grant CAMERA access in the viewfinder and tap Rescan."
                        } else {
                            "Scanning Camera2 hardware capabilities…"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 680.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Export & Copy actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                soundAndHaptics.playButtonTap()
                                val intent = CameraDiagnosticsReportBuilder.createExportShareIntent(
                                    context = context,
                                    profile = profile,
                                    selectedLens = activeLens,
                                    verificationState = verificationState,
                                    sessionErrors = sessionErrors,
                                    zoomMode = zoomMode
                                )
                                if (intent != null) {
                                    runCatching {
                                        context.startActivity(
                                            Intent.createChooser(intent, "Export Camera Diagnostic Report")
                                        )
                                    }.onFailure {
                                        scope.launch { snackbarHostState.showSnackbar("Unable to open Share sheet.") }
                                    }
                                } else {
                                    scope.launch { snackbarHostState.showSnackbar("Failed to generate report file.") }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TerracottaCoral),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("diagnostics_export_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.camera_diagnostics_export),
                                color = Color.White,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                soundAndHaptics.playButtonTap()
                                val report = CameraDiagnosticsReportBuilder.buildTextReport(
                                    profile = profile,
                                    selectedLens = activeLens,
                                    verificationState = verificationState,
                                    sessionErrors = sessionErrors,
                                    zoomMode = zoomMode
                                )
                                val cm = context.getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(
                                    ClipData.newPlainText("RetroGrade Camera Diagnostics", report)
                                )
                                scope.launch { snackbarHostState.showSnackbar("Diagnostic report copied to clipboard") }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("diagnostics_copy_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy diagnostic report",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // 1. Device & Platform Card
                    DiagnosticsCard(title = "DEVICE & CAMERA2 PLATFORM") {
                        DiagKeyValueRow(
                            "Environment",
                            if (profile.isEmulator) "Android Emulator (Virtual HAL)" else "Physical Android Smartphone"
                        )
                        DiagKeyValueRow("Manufacturer", profile.manufacturer)
                        DiagKeyValueRow("Model", "${profile.brand} ${profile.model} (${profile.deviceName})")
                        DiagKeyValueRow("Android Version", "Android ${profile.androidVersionRelease} (API ${profile.sdkInt})")
                        DiagKeyValueRow("Chipset / SoC", "${profile.socName} • ${profile.chipsetFamily.displayName}")
                        DiagKeyValueRow("Camera2 Support Level", profile.highestHardwareLevelLabel)
                        DiagKeyValueRow(
                            "Top-Level Camera IDs",
                            profile.accessibleCameraIds.joinToString(", ").ifEmpty { "None (check CAMERA permission)" }
                        )
                        DiagKeyValueRow(
                            "Detected Logical IDs",
                            profile.logicalCameraIds.joinToString(", ").ifEmpty { "None" }
                        )
                        DiagKeyValueRow(
                            "Detected Physical IDs",
                            profile.detectedPhysicalCameraIds.joinToString(", ").ifEmpty { "None" }
                        )
                        val rearRatios = profile.verifiedRearLenses
                            .joinToString(" • ") { it.magnificationLabel }
                            .ifEmpty { "None" }
                        val frontRatios = profile.verifiedFrontLenses
                            .joinToString(" • ") { it.magnificationLabel }
                            .ifEmpty { "None" }
                        val rearRange = profile.zoomRangeForFacing(CameraFacingKind.BACK, CameraZoomMode.SMART_HYBRID)
                        val frontRange = profile.zoomRangeForFacing(CameraFacingKind.FRONT, CameraZoomMode.SMART_HYBRID)
                        DiagKeyValueRow("Active Zoom Mode", zoomMode.displayName)
                        DiagKeyValueRow(
                            "Verified Optical Ratios",
                            "Rear: $rearRatios\nFront: $frontRatios"
                        )
                        DiagKeyValueRow(
                            "Supported Zoom Range",
                            "Rear: ${if (profile.verifiedRearLenses.isEmpty()) "Unavailable" else "${HybridZoomEngine.formatLiveMagnification(rearRange.minZoom)} – ${HybridZoomEngine.formatLiveMagnification(rearRange.maxZoom)}"}\n" +
                                "Front: ${if (profile.verifiedFrontLenses.isEmpty()) "Unavailable" else "${HybridZoomEngine.formatLiveMagnification(frontRange.minZoom)} – ${HybridZoomEngine.formatLiveMagnification(frontRange.maxZoom)}"}"
                        )
                        DiagKeyValueRow(
                            "Restricted / Inaccessible",
                            profile.restrictedOrInaccessibleLenses
                                .joinToString(", ") { "ID ${it.physicalCameraId}" }
                                .ifEmpty { "None" }
                        )
                    }

                    // 2. Active Physical Session & Zoom Telemetry Card
                    DiagnosticsCard(title = "ACTIVE CAMERA SESSION & ZOOM TELEMETRY") {
                        val selectedLens = activeLens
                        if (selectedLens == null) {
                            Text(
                                text = "Open the Camera viewfinder to stream live per-frame physical camera & hybrid zoom telemetry.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        } else {
                            val effectiveStatus = verificationState?.status ?: selectedLens.verificationStatus
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                VerificationStatusBadge(status = effectiveStatus)
                                DiagKeyValueRow("Selected Lens", selectedLens.summaryTitle, compact = true)
                                DiagKeyValueRow(
                                    "Requested Physical ID",
                                    "${selectedLens.physicalCameraId} (Open ID ${selectedLens.openCameraId})",
                                    compact = true
                                )
                                DiagKeyValueRow("Routing Mode", selectedLens.routingMode.label, compact = true)
                                verificationState?.let { state ->
                                    DiagKeyValueRow(
                                        "Active Physical ID",
                                        state.activePhysicalId ?: "Not reported by HAL (HW-Managed)",
                                        compact = true
                                    )
                                    DiagKeyValueRow(
                                        "Active Zoom Status",
                                        "${state.activeZoomKind.displayLabel} [${state.activeZoomKind.badge}]",
                                        compact = true
                                    )
                                    DiagKeyValueRow(
                                        "Requested / Effective",
                                        "${HybridZoomEngine.formatLiveMagnification(state.requestedZoomRatio)} → ${HybridZoomEngine.formatLiveMagnification(state.effectiveZoomRatio)}",
                                        compact = true
                                    )
                                    state.reportedFocalLengthMm?.let { fl ->
                                        DiagKeyValueRow(
                                            "Native Focal Length",
                                            String.format(Locale.US, "%.2f mm", fl) +
                                                (selectedLens.equivalentFocalLengthMm?.let { " (${it.roundToInt()}mm opt eq)" } ?: ""),
                                            compact = true
                                        )
                                    }
                                    state.effectiveEquivalentFocalMm?.let { effEq ->
                                        DiagKeyValueRow(
                                            "Effective Eq Focal",
                                            HybridZoomEngine.formatFocalLengthLabel(
                                                effEq,
                                                state.activeZoomKind == ActiveZoomKind.OPTICAL
                                            ),
                                            compact = true
                                        )
                                    }
                                    DiagKeyValueRow(
                                        "Sensor Crop Ratio",
                                        String.format(Locale.US, "%.2f×", state.reportedCropRatio),
                                        compact = true
                                    )
                                    if (state.selectionReason.isNotBlank()) {
                                        DiagKeyValueRow("Selection Reason", state.selectionReason, compact = true)
                                    }
                                    Text(
                                        text = state.detailMessage,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = if (state.silentFallbackDetected) TerracottaCoral
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // 3. Logical-to-Physical Mappings
                    DiagnosticsCard(title = "LOGICAL & PHYSICAL CAMERA MAPPINGS") {
                        if (profile.logicalMappings.isEmpty()) {
                            Text(
                                text = "No camera mappings available. Grant CAMERA permission and rescan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        } else {
                            profile.logicalMappings.forEachIndexed { idx, mapping ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                LogicalMappingRow(mapping)
                            }
                        }
                    }

                    // 4. Detected Physical Lenses
                    Text(
                        text = "DETECTED LENSES (${profile.allLenses.size})",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    if (profile.allLenses.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No camera sensors discovered yet. Ensure CAMERA permission is granted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    } else {
                        profile.allLenses.forEach { lens ->
                            LensDiagnosticsCard(
                                lens = lens,
                                isSelected = activeLens?.id == lens.id
                            )
                        }
                    }

                    // 5. Excluded Cameras & Explicit Exclusion Reasons
                    DiagnosticsCard(
                        title = "EXCLUDED CAMERAS & REASONS (${profile.excludedCameras.size})"
                    ) {
                        if (profile.excludedCameras.isEmpty()) {
                            Text(
                                text = "No detected cameras were excluded during hardware discovery.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        } else {
                            profile.excludedCameras.forEachIndexed { idx, record ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                ExcludedCameraRow(record)
                            }
                        }
                    }

                    // 6. Camera Session Configuration Errors
                    DiagnosticsCard(
                        title = "CAMERA SESSION CONFIGURATION ERRORS (${sessionErrors.size})"
                    ) {
                        if (sessionErrors.isEmpty()) {
                            Text(
                                text = "No camera session configuration errors recorded.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        } else {
                            val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
                            sessionErrors.forEachIndexed { idx, record ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                SessionErrorRow(record, timeFormatter)
                            }
                        }
                    }

                    // 7. Compatibility & Hardware-Only Notes
                    DiagnosticsCard(title = "COMPATIBILITY NOTES") {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            profile.compatibilityNotes.forEach { note ->
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .size(14.dp)
                                    )
                                    Text(
                                        text = note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        )
    }
}

@Composable
private fun DiagnosticsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(18.dp),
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
private fun DiagKeyValueRow(
    key: String,
    value: String,
    compact: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (compact) 0.dp else 14.dp,
                vertical = if (compact) 2.dp else 7.dp
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.58f)
        )
    }
}

@Composable
private fun LogicalMappingRow(mapping: LogicalCameraMapping) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Memory,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "ID ${mapping.logicalCameraId} • ${mapping.facing.label}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (mapping.isLogicalMultiCamera) "LOGICAL MULTI-CAM" else "STANDALONE",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.sp,
                color = if (mapping.isLogicalMultiCamera) BotanicalSage else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        val physText = if (mapping.physicalCameraIds.isEmpty()) {
            "Physical IDs: not exposed by OEM"
        } else {
            "Physical IDs: ${mapping.physicalCameraIds.joinToString(", ")}"
        }
        Text(
            text = "$physText • Level: ${mapping.hardwareLevelLabel}",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        mapping.zoomRatioRangeLabel?.let { zr ->
            Text(
                text = "Logical Zoom Ratio Range: $zr",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LensDiagnosticsCard(
    lens: PhysicalCameraLens,
    isSelected: Boolean
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) TerracottaCoral else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("diag_lens_card_${lens.physicalCameraId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = null,
                        tint = if (isSelected) TerracottaCoral else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = lens.summaryTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (isSelected) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = TerracottaCoral.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = "ACTIVE",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = TerracottaCoral,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            VerificationStatusBadge(status = lens.verificationStatus)

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            DiagKeyValueRow(
                "Camera IDs",
                "Physical ${lens.physicalCameraId} • Open ${lens.openCameraId}" +
                    (lens.logicalParentId?.let { " (Parent $it)" } ?: ""),
                compact = true
            )
            DiagKeyValueRow("Facing / Type", "${lens.facing.label} • ${lens.lensType.displayName}", compact = true)
            DiagKeyValueRow("Routing Mode", lens.routingMode.label, compact = true)
            DiagKeyValueRow(
                "Focal Length",
                if (lens.focalLengthsMm.isEmpty()) {
                    "Not reported by HAL"
                } else {
                    lens.focalLengthsMm.joinToString(", ") { String.format(Locale.US, "%.2fmm", it) } +
                        (lens.equivalentFocalLengthMm?.let { " (${it.roundToInt()}mm eq)" } ?: "")
                },
                compact = true
            )
            DiagKeyValueRow(
                "Optical Mag / FoV",
                "${lens.magnificationLabel}" +
                    (lens.horizontalFovDeg?.let { String.format(Locale.US, " • %.1f° FoV", it) } ?: ""),
                compact = true
            )
            DiagKeyValueRow(
                "Sensor Size",
                String.format(
                    Locale.US,
                    "%.2f × %.2f mm (diag %.2f mm) • %d°",
                    lens.sensorWidthMm,
                    lens.sensorHeightMm,
                    lens.sensorDiagonalMm,
                    lens.sensorOrientation
                ),
                compact = true
            )
            DiagKeyValueRow("Max Resolution", lens.capabilities.maxJpegResolutionLabel, compact = true)
            DiagKeyValueRow(
                "Digital Zoom Cap",
                HybridZoomEngine.formatLiveMagnification(lens.capabilities.effectiveMaxSensorZoom),
                compact = true
            )
            DiagKeyValueRow("Hardware Level", lens.hardwareLevelLabel, compact = true)

            // Feature badges
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                CapabilityBadge("RAW DNG", lens.capabilities.supportsRawDng)
                CapabilityBadge("HEIF", lens.capabilities.supportsHeif)
                CapabilityBadge("OIS", lens.capabilities.supportsOis)
                CapabilityBadge("EIS", lens.capabilities.supportsVideoStabilization)
                CapabilityBadge("MANUAL ISO/S", lens.capabilities.supportsManualSensor)
                CapabilityBadge("MF", lens.capabilities.supportsManualFocus)
                CapabilityBadge("FLASH", lens.capabilities.hasFlashUnit)
                if (lens.isVariableOpticalZoom) {
                    CapabilityBadge("VAR OPTICAL", true)
                }
            }

            lens.restrictionReason?.let { reason ->
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = TerracottaCoral
                )
            }
        }
    }
}

@Composable
private fun VerificationStatusBadge(status: LensVerificationStatus) {
    val (bg, fg, icon) = when (status) {
        LensVerificationStatus.VERIFIED_HARDWARE_LENS ->
            Triple(BotanicalSage.copy(alpha = 0.16f), BotanicalSage, Icons.Default.CheckCircle)
        LensVerificationStatus.LOGICAL_VERIFIED_OPTICAL_SWITCHING ->
            Triple(MustardGold.copy(alpha = 0.18f), Color(0xFFB58017), Icons.Default.CheckCircle)
        LensVerificationStatus.UNVERIFIED_LENS ->
            Triple(Color(0xFF8E857B).copy(alpha = 0.18f), Color(0xFF7D746A), Icons.Default.Warning)
        LensVerificationStatus.UNSUPPORTED_OR_RESTRICTED ->
            Triple(TerracottaCoral.copy(alpha = 0.16f), TerracottaCoral, Icons.Default.Warning)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = status.label,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

@Composable
private fun CapabilityBadge(label: String, supported: Boolean) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (supported) BotanicalSage.copy(alpha = 0.15f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(
            0.7.dp,
            if (supported) BotanicalSage.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Text(
            text = if (supported) "$label ✓" else "$label —",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 9.sp,
            color = if (supported) BotanicalSage else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun ExcludedCameraRow(record: ExcludedCameraRecord) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        val parentLabel = record.logicalParentId?.let { " • Parent $it" } ?: ""
        Text(
            text = "Camera ID ${record.cameraId} • ${record.facing.label}$parentLabel",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = record.reason,
            style = MaterialTheme.typography.bodySmall,
            color = TerracottaCoral
        )
    }
}

@Composable
private fun SessionErrorRow(
    record: CameraSessionErrorRecord,
    timeFormatter: SimpleDateFormat
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = "[${timeFormatter.format(Date(record.timestampMs))}] ID ${record.cameraId} • ${record.lensSummary}",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = TerracottaCoral
        )
        Text(
            text = record.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

