package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import com.example.camera.EmulatorDemoLens
import com.example.camera.EmulatorDemoLensRegistry
import com.example.camera.LensDisplayMode
import com.example.camera.LensVerificationState
import com.example.camera.LensVerificationStatus
import com.example.camera.OpticalCalibrationMath
import com.example.camera.PhysicalCameraLens
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Dynamic Hardware-Only Optical Lens Selector.
 *
 * On physical Android smartphones (and all release builds), displays ONLY verified native physical
 * lenses discovered at runtime — never simulated digital zoom stops or unverified focal lengths.
 *
 * Inside an Android Emulator (debug builds only, when optional demo mode is enabled), displays
 * the clearly labeled "Simulated Lens Preview – Emulator Only" demonstration selector
 * (`0.5× | 1× | 2× | 3× | 5× | 10× | mm`) for testing layout, animations, and selection states
 * without falsely reporting simulated lenses as hardware or writing simulated EXIF metadata.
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
    isEmulatorDemoActive: Boolean = false,
    selectedEmulatorDemoLens: EmulatorDemoLens = EmulatorDemoLensRegistry.defaultLens,
    onSelectEmulatorDemoLens: (EmulatorDemoLens) -> Unit = {}
) {
    if (!isEmulatorDemoActive && verifiedLenses.isEmpty()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Optional true continuous optical focal-length control ONLY for genuine variable-optical lenses
        if (!isEmulatorDemoActive && activeLens != null && activeLens.isVariableOpticalZoom) {
            val currentFocal = (selectedVariableFocalMm ?: activeLens.primaryFocalLengthMm)
                .coerceIn(activeLens.minOpticalFocalLengthMm, activeLens.maxOpticalFocalLengthMm)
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
                    valueRange = activeLens.minOpticalFocalLengthMm..activeLens.maxOpticalFocalLengthMm,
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

        // Clear developer-only label when running simulated lens selector demo inside Android Emulator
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

        // Horizontal optical lens bar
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
            // Live hardware verification status dot (amber in emulator demo mode)
            val statusColor = when {
                isEmulatorDemoActive -> MustardGold
                isSwitchingLens -> MustardGold
                verificationState.silentFallbackDetected -> TerracottaCoral
                verificationState.isVerifiedActive &&
                    verificationState.status == LensVerificationStatus.VERIFIED_HARDWARE_LENS -> BotanicalSage
                verificationState.isVerifiedActive -> MustardGold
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
            } else {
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

            // Dedicated magnification <-> equivalent mm display mode toggle
            Surface(
                onClick = onToggleDisplayMode,
                shape = RoundedCornerShape(14.dp),
                color = Color.White.copy(alpha = 0.10f),
                border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.18f)),
                modifier = Modifier
                    .padding(start = 2.dp, end = 2.dp)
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

        // Subtle sensor fallback warning or optical caption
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
        } else if (verificationState.silentFallbackDetected && !isSwitchingLens) {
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
        } else if (activeLens != null && activeLens.equivalentFocalLengthMm != null) {
            Spacer(modifier = Modifier.height(2.dp))
            val lensHint = buildString {
                append(activeLens.lensType.displayName.uppercase(Locale.US))
                append(" • ")
                append(OpticalCalibrationMath.formatMagnification(activeLens.opticalMagnification))
                append(" (${activeLens.equivalentFocalLengthMm.roundToInt()}mm)")
                if (activeLens.capabilities.supportsOis) append(" • OIS")
            }
            Text(
                text = lensHint,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.sp,
                color = PaperIvory.copy(alpha = 0.72f),
                maxLines = 1
            )
        }
    }
}
