package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.StripCaptureMode
import com.example.ui.camera.TripleShotSlot
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import java.util.Locale

/**
 * Compact rounded pill selector (Single Shot | Triple Shot) shown ONLY when the Strip frame
 * is active, matching RetroGrade's warm cream, espresso, and terracotta palette.
 */
@Composable
fun StripCaptureModePillSelector(
    selectedMode: StripCaptureMode,
    onSelectMode: (StripCaptureMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shadowElevation = 2.dp,
        modifier = modifier
            .testTag("strip_capture_mode_selector")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            StripCaptureMode.entries.forEach { mode ->
                val selected = mode == selectedMode
                val bgColor by animateColorAsState(
                    targetValue = if (selected) TerracottaCoral else Color.Transparent,
                    animationSpec = tween(160),
                    label = "stripModeBg_${mode.name}"
                )
                val textColor by animateColorAsState(
                    targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(160),
                    label = "stripModeText_${mode.name}"
                )
                val label = when (mode) {
                    StripCaptureMode.SINGLE_SHOT -> stringResource(R.string.strip_mode_single_shot)
                    StripCaptureMode.TRIPLE_SHOT -> stringResource(R.string.strip_mode_triple_shot)
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .clickable { onSelectMode(mode) }
                        .testTag("strip_mode_${mode.name.lowercase(Locale.US)}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(28.dp)
                            .clip(RoundedCornerShape(50))
                            .background(bgColor)
                            .padding(horizontal = 12.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact Triple Shot Photo Booth progress strip inside the dark camera chassis.
 * Displays 3 tappable mini slot thumbnails (or numbered placeholders), shot counter (0/3..3/3),
 * and quick Retake / Restart / Cancel controls without obstructing the live viewfinder.
 */
@Composable
fun TripleShotBoothHud(
    slots: List<TripleShotSlot?>,
    activeTargetSlotIndex: Int,
    retakeSlotIndex: Int?,
    isCapturing: Boolean,
    onTapSlot: (Int) -> Unit,
    onRetakeLast: () -> Unit,
    onRequestRestart: () -> Unit,
    onRequestCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val capturedCount = slots.count { it != null }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.56f))
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("triple_shot_booth_hud"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Left: 3 compact progress slots + 0/3 counter
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (capturedCount == 3) BotanicalSage.copy(alpha = 0.28f)
                        else TerracottaCoral.copy(alpha = 0.24f)
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp)
                    .testTag("triple_shot_progress_badge")
            ) {
                Text(
                    text = "$capturedCount/3",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (capturedCount == 3) BotanicalSage else PaperIvory
                )
            }

            for (index in 0 until 3) {
                val slot = slots.getOrNull(index)
                val isRetakeTarget = retakeSlotIndex == index
                val isNextTarget = activeTargetSlotIndex == index && !isCapturing
                val thumbImage = remember(slot?.thumbnailBitmap) {
                    slot?.thumbnailBitmap?.takeUnless { it.isRecycled }?.asImageBitmap()
                }
                val borderColor = when {
                    isRetakeTarget -> TerracottaCoral
                    isNextTarget -> MustardGold
                    slot != null -> PaperIvory.copy(alpha = 0.72f)
                    else -> Color.White.copy(alpha = 0.22f)
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(width = 36.dp, height = 30.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF1F1B18))
                        .border(
                            width = if (isRetakeTarget || isNextTarget) 1.5.dp else 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(6.dp)
                        )
                        .clickable(enabled = slot != null && !isCapturing) {
                            onTapSlot(index)
                        }
                        .testTag("triple_shot_slot_$index")
                ) {
                    if (thumbImage != null) {
                        Image(
                            bitmap = thumbImage,
                            contentDescription = "Captured strip photo ${index + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isRetakeTarget) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(TerracottaCoral.copy(alpha = 0.48f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Replay,
                                    contentDescription = "Retaking slot ${index + 1}",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isNextTarget) MustardGold else Color.White.copy(alpha = 0.28f)
                                )
                        )
                    }
                }
            }
        }

        // Right: contextual prompt when 0/3 or Retake / Restart / Cancel when in progress
        if (capturedCount == 0) {
            Text(
                text = "Shoot 1 of 3",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = PaperIvory.copy(alpha = 0.78f),
                maxLines = 1
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                CompactBoothActionButton(
                    label = stringResource(R.string.strip_retake_last),
                    icon = Icons.Default.Replay,
                    contentDescription = "Retake last strip shot",
                    tint = MustardGold,
                    enabled = !isCapturing,
                    onClick = onRetakeLast,
                    testTag = "triple_shot_retake_button"
                )
                CompactBoothActionButton(
                    label = null,
                    icon = Icons.Default.Refresh,
                    contentDescription = "Restart Triple Shot strip",
                    tint = PaperIvory.copy(alpha = 0.88f),
                    enabled = !isCapturing,
                    onClick = onRequestRestart,
                    testTag = "triple_shot_restart_button"
                )
                CompactBoothActionButton(
                    label = null,
                    icon = Icons.Default.Close,
                    contentDescription = "Cancel Triple Shot strip",
                    tint = TerracottaCoral,
                    enabled = !isCapturing,
                    onClick = onRequestCancel,
                    testTag = "triple_shot_cancel_button"
                )
            }
        }
    }
}

@Composable
private fun CompactBoothActionButton(
    label: String?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.10f))
                .padding(horizontal = if (label != null) 7.dp else 6.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) tint else tint.copy(alpha = 0.4f),
                modifier = Modifier.size(14.dp)
            )
            if (label != null) {
                Text(
                    text = label,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) tint else tint.copy(alpha = 0.4f),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun DiscardTripleShotDialog(
    capturedCount: Int,
    onConfirmDiscard: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperIvory,
        titleContentColor = EspressoCharcoal,
        textContentColor = EspressoCharcoal.copy(alpha = 0.85f),
        title = {
            Text(
                text = stringResource(R.string.strip_discard_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                text = stringResource(R.string.strip_discard_desc, capturedCount),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmDiscard,
                colors = ButtonDefaults.buttonColors(containerColor = TerracottaCoral),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("confirm_discard_triple_shot_button")
            ) {
                Text(stringResource(R.string.strip_discard_confirm), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("keep_shooting_triple_shot_button")
            ) {
                Text(stringResource(R.string.strip_discard_keep), color = EspressoCharcoal)
            }
        }
    )
}
