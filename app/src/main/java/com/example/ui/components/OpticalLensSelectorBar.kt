package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.camera.ActiveZoomKind
import com.example.camera.CameraZoomMode
import com.example.camera.EmulatorDemoLens
import com.example.camera.EmulatorDemoLensRegistry
import com.example.camera.HybridZoomEngine
import com.example.camera.LensDisplayMode
import com.example.camera.LensVerificationState
import com.example.camera.LensVerificationStatus
import com.example.camera.PhysicalCameraLens
import com.example.camera.ZoomStopOption
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Dynamic Optical-First Hybrid Zoom & Lens Selector Bar.
 *
 * - Displays dynamically detected native optical focal lengths plus supported hybrid/digital stops
 *   strictly within the active facing's real Camera2 zoom range (never leaking rear stops onto front).
 * - In [CameraZoomMode.OPTICAL_ONLY], strictly shows only verified native optical lenses.
 * - Includes an expandable precision logarithmic Zoom Slider/Dial, live current magnification &
 *   effective equivalent mm readout, and clear optical vs hybrid vs digital indicators.
 * - Preserves the developer-only Emulator Preview Mode demonstration selector in debug builds.
 */
@Composable
fun OpticalLensSelectorBar(
    verifiedLenses: List<PhysicalCameraLens>,
    activeLens: PhysicalCameraLens?,
    displayMode: LensDisplayMode,
    verificationState: LensVerificationState,
    isSwitchingLens: Boolean,
    selectedVariableFocalMm: Float?,
    onSelectLens: (PhysicalCameraLens) -> Unit,
    onToggleDisplayMode: () -> Unit,
    onVariableFocalChanged: (Float) -> Unit,
    modifier: Modifier = Modifier,
    zoomStops: List<ZoomStopOption> = emptyList(),
    currentZoomRatio: Float = activeLens?.opticalMagnification ?: 1f,
    minZoomRatio: Float = 1f,
    maxZoomRatio: Float = 1f,
    zoomMode: CameraZoomMode = CameraZoomMode.SMART_HYBRID,
    activeZoomKind: ActiveZoomKind = ActiveZoomKind.OPTICAL,
    effectiveEquivalentFocalMm: Float? = activeLens?.equivalentFocalLengthMm,
    isZoomDialExpanded: Boolean = false,
    onSelectZoomStop: (ZoomStopOption) -> Unit = {},
    onZoomSliderChanged: (Float) -> Unit = {},
    onToggleZoomDial: () -> Unit = {},
    isEmulatorDemoActive: Boolean = false,
    selectedEmulatorDemoLens: EmulatorDemoLens = EmulatorDemoLensRegistry.defaultLens,
    onSelectEmulatorDemoLens: (EmulatorDemoLens) -> Unit = {}
) {
    if (!isEmulatorDemoActive && verifiedLenses.isEmpty() && zoomStops.isEmpty()) return

    val supportsContinuousHybridDial = !isEmulatorDemoActive &&
        zoomMode == CameraZoomMode.SMART_HYBRID &&
        maxZoomRatio > minZoomRatio + 0.05f

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Expandable Smooth Logarithmic Hybrid Zoom Slider / Dial (Smart Hybrid mode)
        AnimatedVisibility(
            visible = supportsContinuousHybridDial && isZoomDialExpanded,
            enter = fadeIn(tween(140)) + expandVertically(tween(180)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(160))
        ) {
            val sliderProgress = HybridZoomEngine.zoomToSliderProgress(
                zoom = currentZoomRatio,
                minZoom = minZoomRatio,
                maxZoom = maxZoomRatio
            )
            val readout = HybridZoomEngine.formatZoomReadout(
                zoom = currentZoomRatio,
                displayMode = displayMode,
                effectiveEqMm = effectiveEquivalentFocalMm,
                isNativeOptical = activeZoomKind == ActiveZoomKind.OPTICAL
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth(0.90f)
                    .padding(bottom = 5.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xD9161311))
                    .border(0.7.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("hybrid_zoom_dial_panel")
            ) {
                Text(
                    text = HybridZoomEngine.formatLiveMagnification(minZoomRatio),
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.sp,
                    color = PaperIvory.copy(alpha = 0.65f)
                )
                Slider(
                    value = sliderProgress,
                    onValueChange = { p ->
                        val nextZoom = HybridZoomEngine.sliderProgressToZoom(
                            progress = p,
                            minZoom = minZoomRatio,
                            maxZoom = maxZoomRatio
                        )
                        onZoomSliderChanged(nextZoom)
                    },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = if (activeZoomKind == ActiveZoomKind.OPTICAL) BotanicalSage else MustardGold,
                        activeTrackColor = TerracottaCoral,
                        inactiveTrackColor = Color.White.copy(alpha = 0.24f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                        .height(34.dp)
                        .testTag("hybrid_zoom_slider")
                )
                Text(
                    text = readout,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = MustardGold,
                    modifier = Modifier.testTag("hybrid_zoom_dial_readout")
                )
            }
        }

        // 2. Optional true continuous optical focal-length control for genuine variable-optical lenses in Optical Only mode
        if (!isEmulatorDemoActive &&
            zoomMode == CameraZoomMode.OPTICAL_ONLY &&
            activeLens != null &&
            activeLens.isVariableOpticalZoom
        ) {
            val maxAllowedFocal = if (activeLens.opticalMagnification > 0.1f) {
                activeLens.primaryFocalLengthMm *
                    (HybridZoomEngine.MAX_OVERALL_ZOOM / activeLens.opticalMagnification)
            } else {
                activeLens.maxOpticalFocalLengthMm
            }
            val effectiveMaxFocal = minOf(activeLens.maxOpticalFocalLengthMm, maxAllowedFocal)
                .coerceAtLeast(activeLens.minOpticalFocalLengthMm)
            val currentFocal = (selectedVariableFocalMm ?: activeLens.primaryFocalLengthMm)
                .coerceIn(activeLens.minOpticalFocalLengthMm, effectiveMaxFocal)
            val eqScale = (activeLens.equivalentFocalLengthMm ?: (activeLens.primaryFocalLengthMm * 7f)) /
                activeLens.primaryFocalLengthMm.coerceAtLeast(0.1f)
            val currentEqMm = (currentFocal * eqScale).roundToInt()

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .padding(bottom = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 12.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "OPTICAL ${currentEqMm}mm",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = MustardGold
                )
                Spacer(modifier = Modifier.width(8.dp))
                Slider(
                    value = currentFocal,
                    onValueChange = onVariableFocalChanged,
                    valueRange = activeLens.minOpticalFocalLengthMm..effectiveMaxFocal,
                    enabled = !isSwitchingLens,
                    colors = SliderDefaults.colors(
                        thumbColor = MustardGold,
                        activeTrackColor = TerracottaCoral,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                        .testTag("optical_variable_focal_slider")
                )
            }
        }

        // 3. Clear developer-only label when running simulated lens selector demo inside Android Emulator
        if (isEmulatorDemoActive) {
            Text(
                text = "Simulated Lens Preview – Emulator Only",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = MustardGold,
                modifier = Modifier
                    .padding(bottom = 3.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(0.6.dp, MustardGold.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .testTag("emulator_simulated_lens_banner")
            )
        }

        // 4. Horizontal quick-tap zoom / optical lens selector bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xCC181513))
                .border(0.8.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(24.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
                .testTag("optical_lens_selector_bar")
        ) {
            // Live hardware verification & optical/hybrid status dot
            val statusColor = when {
                isEmulatorDemoActive -> MustardGold
                isSwitchingLens -> MustardGold
                verificationState.silentFallbackDetected -> TerracottaCoral
                activeZoomKind == ActiveZoomKind.OPTICAL && verificationState.isVerifiedActive -> BotanicalSage
                activeZoomKind == ActiveZoomKind.HYBRID -> MustardGold
                activeZoomKind == ActiveZoomKind.DIGITAL -> Color(0xFFD99B66)
                activeZoomKind == ActiveZoomKind.HARDWARE_MANAGED -> MustardGold
                verificationState.isVerifiedActive -> BotanicalSage
                else -> Color(0xFF8E857B)
            }
            Box(
                modifier = Modifier
                    .padding(start = 6.dp, end = 4.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(statusColor)
                    .semantics {
                        contentDescription = if (isEmulatorDemoActive) {
                            "Simulated Lens Preview – Emulator Only"
                        } else {
                            verificationState.detailMessage
                        }
                    }
                    .testTag("optical_lens_verified_dot")
            )

            if (isEmulatorDemoActive) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(
                        items = EmulatorDemoLensRegistry.demoLenses,
                        key = { it.id }
                    ) { demoLens ->
                        val isSelected = selectedEmulatorDemoLens.id == demoLens.id
                        val pillBg by animateColorAsState(
                            targetValue = if (isSelected) TerracottaCoral else Color.Transparent,
                            animationSpec = tween(180),
                            label = "demoLensPillBg"
                        )
                        val pillScale by animateFloatAsState(
                            targetValue = if (isSelected) 1.04f else 1f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "demoLensPillScale"
                        )
                        val label = demoLens.selectorLabel(displayMode)

                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .scale(pillScale)
                                .clip(RoundedCornerShape(18.dp))
                                .background(pillBg)
                                .clickable {
                                    if (isSelected) {
                                        onToggleDisplayMode()
                                    } else {
                                        onSelectEmulatorDemoLens(demoLens)
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("emulator_demo_lens_pill_${demoLens.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Color.White else Color(0xFFE0D7CD),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            } else if (zoomStops.isNotEmpty()) {
                val activeStopId = resolveActiveStopId(
                    zoomStops = zoomStops,
                    activeLens = activeLens,
                    currentZoomRatio = currentZoomRatio,
                    activeZoomKind = activeZoomKind
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(
                        items = zoomStops,
                        key = { it.id }
                    ) { stop ->
                        val isSelected = stop.id == activeStopId
                        val isIntermediateOnThisStop = isSelected &&
                            abs(currentZoomRatio - stop.magnification) > 0.08f &&
                            zoomMode == CameraZoomMode.SMART_HYBRID

                        val pillBg by animateColorAsState(
                            targetValue = when {
                                isSelected && isSwitchingLens -> MustardGold.copy(alpha = 0.85f)
                                isSelected -> TerracottaCoral
                                else -> Color.Transparent
                            },
                            animationSpec = tween(160),
                            label = "zoomStopPillBg"
                        )
                        val pillScale by animateFloatAsState(
                            targetValue = if (isSelected) 1.04f else 1f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "zoomStopPillScale"
                        )
                        val label = if (isIntermediateOnThisStop) {
                            HybridZoomEngine.formatZoomReadout(
                                zoom = currentZoomRatio,
                                displayMode = displayMode,
                                effectiveEqMm = effectiveEquivalentFocalMm,
                                isNativeOptical = activeZoomKind == ActiveZoomKind.OPTICAL
                            )
                        } else {
                            stop.selectorLabel(displayMode)
                        }

                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .scale(pillScale)
                                .clip(RoundedCornerShape(18.dp))
                                .background(pillBg)
                                .clickable(enabled = !isSwitchingLens) {
                                    if (isSelected && supportsContinuousHybridDial && !isIntermediateOnThisStop) {
                                        onToggleZoomDial()
                                    } else {
                                        onSelectZoomStop(stop)
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                                .testTag("zoom_stop_pill_${stop.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = label,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else Color(0xFFE0D7CD),
                                    maxLines = 1,
                                    softWrap = false
                                )
                                // Subtle optical indicator dot for native optical stops when in Smart Hybrid mode
                                if (zoomMode == CameraZoomMode.SMART_HYBRID && stop.isOpticalNative && !isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .size(3.5.dp)
                                            .clip(CircleShape)
                                            .background(BotanicalSage.copy(alpha = 0.85f))
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Backward-compatible direct lens list rendering
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(
                        items = verifiedLenses,
                        key = { it.id }
                    ) { lens ->
                        val isSelected = activeLens?.id == lens.id
                        val pillBg by animateColorAsState(
                            targetValue = when {
                                isSelected && isSwitchingLens -> MustardGold.copy(alpha = 0.85f)
                                isSelected -> TerracottaCoral
                                else -> Color.Transparent
                            },
                            animationSpec = tween(180),
                            label = "lensPillBg"
                        )
                        val pillScale by animateFloatAsState(
                            targetValue = if (isSelected) 1.04f else 1f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "lensPillScale"
                        )
                        val label = lens.selectorLabel(displayMode)

                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .scale(pillScale)
                                .clip(RoundedCornerShape(18.dp))
                                .background(pillBg)
                                .clickable(enabled = !isSwitchingLens) {
                                    if (isSelected) {
                                        onToggleDisplayMode()
                                    } else {
                                        onSelectLens(lens)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("optical_lens_pill_${lens.physicalCameraId}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Color.White else Color(0xFFE0D7CD),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Precision zoom dial toggle (shown when continuous Smart Hybrid Zoom is supported)
            if (supportsContinuousHybridDial) {
                Surface(
                    onClick = onToggleZoomDial,
                    shape = RoundedCornerShape(14.dp),
                    color = if (isZoomDialExpanded) TerracottaCoral.copy(alpha = 0.34f)
                    else Color.White.copy(alpha = 0.10f),
                    border = BorderStroke(
                        0.6.dp,
                        if (isZoomDialExpanded) MustardGold.copy(alpha = 0.7f)
                        else Color.White.copy(alpha = 0.18f)
                    ),
                    modifier = Modifier
                        .padding(start = 2.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("zoom_dial_toggle_button")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = if (isZoomDialExpanded) "Hide zoom slider" else "Show zoom slider",
                            tint = if (isZoomDialExpanded) MustardGold else PaperIvory,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            // Dedicated magnification <-> equivalent mm display mode toggle
            Surface(
                onClick = onToggleDisplayMode,
                shape = RoundedCornerShape(14.dp),
                color = Color.White.copy(alpha = 0.10f),
                border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.18f)),
                modifier = Modifier
                    .padding(start = 2.dp, end = 2.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("optical_lens_unit_toggle")
            ) {
                Text(
                    text = if (displayMode == LensDisplayMode.MAGNIFICATION) "mm" else "×",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MustardGold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }

        // 5. Transparent Optical / Hybrid / Digital status caption
        if (isEmulatorDemoActive) {
            val realHwHint = activeLens?.let { real ->
                val eqText = real.equivalentFocalLengthMm?.let { "${it.roundToInt()}mm eq" } ?: "virtual sensor"
                "DEMO UI: ${selectedEmulatorDemoLens.magnificationLabel} (${selectedEmulatorDemoLens.focalLengthLabel}) • HW: ID ${real.physicalCameraId} ($eqText)"
            } ?: "DEMO UI: ${selectedEmulatorDemoLens.magnificationLabel} (${selectedEmulatorDemoLens.focalLengthLabel})"
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = realHwHint,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.sp,
                color = PaperIvory.copy(alpha = 0.72f),
                maxLines = 1
            )
        } else if (verificationState.silentFallbackDetected && !isSwitchingLens && zoomMode == CameraZoomMode.OPTICAL_ONLY) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "HAL sensor fallback detected — optical telephoto locked off",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.sp,
                color = TerracottaCoral,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .testTag("optical_lens_fallback_warning")
            )
        } else if (activeLens != null) {
            Spacer(modifier = Modifier.height(2.dp))
            val badgeColor = when (activeZoomKind) {
                ActiveZoomKind.OPTICAL -> BotanicalSage
                ActiveZoomKind.HYBRID -> MustardGold
                ActiveZoomKind.DIGITAL -> Color(0xFFE0A472)
                ActiveZoomKind.HARDWARE_MANAGED -> MustardGold
                ActiveZoomKind.UNVERIFIED -> TerracottaCoral
            }
            val eqLabel = HybridZoomEngine.formatFocalLengthLabel(
                effectiveEqMm = effectiveEquivalentFocalMm ?: activeLens.equivalentFocalLengthMm,
                isNativeOptical = activeZoomKind == ActiveZoomKind.OPTICAL
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 7.dp, vertical = 1.5.dp)
                    .testTag("zoom_mode_kind_badge")
            ) {
                Text(
                    text = activeZoomKind.badge,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeColor
                )
                val lensHint = buildString {
                    append(activeLens.lensType.displayName.uppercase(Locale.US))
                    append(" • ")
                    append(HybridZoomEngine.formatLiveMagnification(currentZoomRatio))
                    if (eqLabel != "—") {
                        append(" ($eqLabel)")
                    }
                    if (activeLens.capabilities.supportsOis) append(" • OIS")
                }
                Text(
                    text = lensHint,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 8.5.sp,
                    color = PaperIvory.copy(alpha = 0.78f),
                    maxLines = 1
                )
            }
        }
    }
}

private fun resolveActiveStopId(
    zoomStops: List<ZoomStopOption>,
    activeLens: PhysicalCameraLens?,
    currentZoomRatio: Float,
    activeZoomKind: ActiveZoomKind
): String? {
    if (zoomStops.isEmpty()) return null
    // Exact native optical lens match when at native 1.0x optical magnification
    if (activeLens != null && activeZoomKind == ActiveZoomKind.OPTICAL) {
        zoomStops.firstOrNull { it.nativeLensId == activeLens.id }?.let { return it.id }
    }
    // Otherwise pick the stop closest to the current magnification (favoring lower optical anchor for intermediate crops)
    val exact = zoomStops.minByOrNull { abs(it.magnification - currentZoomRatio) }
    if (exact != null && abs(exact.magnification - currentZoomRatio) <= 0.12f) {
        return exact.id
    }
    return zoomStops.lastOrNull { it.magnification <= currentZoomRatio + 0.05f }?.id
        ?: exact?.id
}
