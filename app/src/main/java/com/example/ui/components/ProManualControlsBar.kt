package com.example.ui.components

import android.hardware.camera2.CaptureRequest
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.camera.ManualCameraControls
import com.example.camera.PhysicalCameraLens
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import java.util.Locale

private enum class ProControlTab(val label: String) {
    EV("EV"),
    ISO("ISO"),
    SHUTTER("SHUTTER"),
    FOCUS("FOCUS"),
    WB("WB")
}

/**
 * Capability-aware hardware Pro Controls strip.
 * Dynamically enables ONLY the hardware controls actually exposed by the selected physical sensor
 * (EV, Manual ISO, Manual Shutter, Manual Focus, AWB, OIS, RAW DNG, HEIF, Max-Res Mode).
 */
@Composable
fun ProManualControlsBar(
    lens: PhysicalCameraLens,
    controls: ManualCameraControls,
    onUpdateControls: (ManualCameraControls) -> Unit,
    onResetControls: () -> Unit,
    modifier: Modifier = Modifier
) {
    val caps = lens.capabilities
    val availableTabs = remember(lens.id, caps) {
        buildList {
            if (caps.supportsExposureCompensation) add(ProControlTab.EV)
            if (caps.supportsManualSensor && caps.isoRange != null) add(ProControlTab.ISO)
            if (caps.supportsManualSensor && caps.exposureTimeRangeNs != null) add(ProControlTab.SHUTTER)
            if (caps.supportsManualFocus) add(ProControlTab.FOCUS)
            if (caps.supportedAwbModes.size > 1) add(ProControlTab.WB)
        }
    }

    var selectedTab by remember(lens.id) { mutableStateOf(availableTabs.firstOrNull()) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xE0161311))
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("camera_pro_controls_panel"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1: Capability toggles (OIS, RAW DNG, HEIF, HI-RES, Reset) + Tab selectors
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(availableTabs, key = { it.name }) { tab ->
                val active = selectedTab == tab
                ProChip(
                    label = tab.label,
                    selected = active,
                    accent = MustardGold,
                    onClick = { selectedTab = if (active) null else tab },
                    tag = "pro_tab_${tab.name.lowercase(Locale.US)}"
                )
            }

            if (caps.supportsOis) {
                item(key = "ois_toggle") {
                    ProChip(
                        label = if (controls.oisEnabled) "OIS ON" else "OIS OFF",
                        selected = controls.oisEnabled,
                        accent = BotanicalSage,
                        onClick = { onUpdateControls(controls.copy(oisEnabled = !controls.oisEnabled)) },
                        tag = "pro_toggle_ois"
                    )
                }
            }

            if (caps.supportsRawDng) {
                item(key = "raw_toggle") {
                    ProChip(
                        label = if (controls.captureRawDng) "RAW+JPG" else "RAW",
                        selected = controls.captureRawDng,
                        accent = TerracottaCoral,
                        onClick = { onUpdateControls(controls.copy(captureRawDng = !controls.captureRawDng)) },
                        tag = "pro_toggle_raw"
                    )
                }
            }

            if (caps.supportsHeif) {
                item(key = "heif_toggle") {
                    ProChip(
                        label = if (controls.preferHeif) "HEIF" else "JPEG",
                        selected = controls.preferHeif,
                        accent = MustardGold,
                        onClick = { onUpdateControls(controls.copy(preferHeif = !controls.preferHeif)) },
                        tag = "pro_toggle_heif"
                    )
                }
            }

            if (caps.supportsUltraHighResolution) {
                item(key = "max_res_toggle") {
                    ProChip(
                        label = if (controls.useMaxResolutionMode) "MAX MP" else "STD MP",
                        selected = controls.useMaxResolutionMode,
                        accent = MustardGold,
                        onClick = { onUpdateControls(controls.copy(useMaxResolutionMode = !controls.useMaxResolutionMode)) },
                        tag = "pro_toggle_max_res"
                    )
                }
            }

            if (controls.hasCustomProSettings) {
                item(key = "pro_reset") {
                    ProChip(
                        label = "AUTO",
                        selected = false,
                        accent = PaperIvory,
                        onClick = onResetControls,
                        tag = "pro_reset_button"
                    )
                }
            }
        }

        // Row 2: Active control adjustment strip
        when (selectedTab) {
            ProControlTab.EV -> {
                val range = caps.aeCompensationRange
                val evVal = controls.exposureIndex * caps.aeCompensationStepEv
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = String.format(Locale.US, "EV %+.1f", evVal),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = MustardGold,
                        modifier = Modifier.width(62.dp)
                    )
                    Slider(
                        value = controls.exposureIndex.toFloat(),
                        onValueChange = { v ->
                            onUpdateControls(
                                controls.copy(
                                    exposureIndex = v.toInt().coerceIn(range.lower, range.upper),
                                    manualIso = null,
                                    manualExposureTimeNs = null
                                )
                            )
                        },
                        valueRange = range.lower.toFloat()..range.upper.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = MustardGold,
                            activeTrackColor = TerracottaCoral,
                            inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                    )
                }
            }

            ProControlTab.ISO -> {
                val isoRange = caps.isoRange
                if (isoRange != null) {
                    val stops = remember(isoRange) {
                        listOf(50, 100, 200, 400, 800, 1600, 3200, 6400)
                            .filter { it in isoRange.lower..isoRange.upper }
                            .ifEmpty { listOf(isoRange.lower, isoRange.upper).distinct() }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item(key = "iso_auto") {
                            ProChip(
                                label = "AUTO",
                                selected = controls.manualIso == null,
                                accent = MustardGold,
                                onClick = { onUpdateControls(controls.copy(manualIso = null, manualExposureTimeNs = null)) }
                            )
                        }
                        items(stops, key = { it }) { iso ->
                            ProChip(
                                label = "$iso",
                                selected = controls.manualIso == iso,
                                accent = TerracottaCoral,
                                onClick = { onUpdateControls(controls.copy(manualIso = iso)) }
                            )
                        }
                    }
                }
            }

            ProControlTab.SHUTTER -> {
                val expRange = caps.exposureTimeRangeNs
                if (expRange != null) {
                    val shutterStops = remember(expRange) {
                        listOf(
                            "1/1000" to 1_000_000L,
                            "1/500" to 2_000_000L,
                            "1/250" to 4_000_000L,
                            "1/125" to 8_000_000L,
                            "1/60" to 16_666_666L,
                            "1/30" to 33_333_333L,
                            "1/15" to 66_666_666L,
                            "1/4" to 250_000_000L
                        ).filter { (_, ns) -> ns in expRange.lower..expRange.upper }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item(key = "shutter_auto") {
                            ProChip(
                                label = "AUTO",
                                selected = controls.manualExposureTimeNs == null,
                                accent = MustardGold,
                                onClick = { onUpdateControls(controls.copy(manualExposureTimeNs = null, manualIso = null)) }
                            )
                        }
                        items(shutterStops, key = { it.first }) { (label, ns) ->
                            ProChip(
                                label = label,
                                selected = controls.manualExposureTimeNs == ns,
                                accent = TerracottaCoral,
                                onClick = { onUpdateControls(controls.copy(manualExposureTimeNs = ns)) }
                            )
                        }
                    }
                }
            }

            ProControlTab.FOCUS -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ProChip(
                        label = if (controls.manualFocusNormalized == null) "AF" else "MF",
                        selected = controls.manualFocusNormalized != null,
                        accent = MustardGold,
                        onClick = {
                            onUpdateControls(
                                controls.copy(
                                    manualFocusNormalized = if (controls.manualFocusNormalized == null) 0.5f else null
                                )
                            )
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "∞",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = PaperIvory.copy(alpha = 0.7f)
                    )
                    Slider(
                        value = controls.manualFocusNormalized ?: 0f,
                        onValueChange = { v ->
                            onUpdateControls(controls.copy(manualFocusNormalized = v.coerceIn(0f, 1f)))
                        },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = MustardGold,
                            activeTrackColor = TerracottaCoral,
                            inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                    )
                    Text(
                        text = "NEAR",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        color = PaperIvory.copy(alpha = 0.7f)
                    )
                }
            }

            ProControlTab.WB -> {
                val awbOptions = remember(caps.supportedAwbModes) {
                    listOf(
                        CaptureRequest.CONTROL_AWB_MODE_AUTO to "AUTO",
                        CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT to "DAY",
                        CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT to "CLOUDY",
                        CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT to "TUNGSTEN",
                        CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT to "FLUOR",
                        CaptureRequest.CONTROL_AWB_MODE_SHADE to "SHADE"
                    ).filter { (mode, _) -> mode in caps.supportedAwbModes }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(awbOptions, key = { it.first }) { (mode, label) ->
                        ProChip(
                            label = label,
                            selected = controls.awbMode == mode,
                            accent = MustardGold,
                            onClick = { onUpdateControls(controls.copy(awbMode = mode)) }
                        )
                    }
                }
            }

            null -> Unit
        }
    }
}

@Composable
private fun ProChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    tag: String? = null
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accent.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.08f),
        border = BorderStroke(
            0.8.dp,
            if (selected) accent else Color.White.copy(alpha = 0.16f)
        ),
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) PaperIvory else Color(0xFFCFC6BB),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
        )
    }
}
