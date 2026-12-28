package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.StandardAspectRatio
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.SandBorder
import com.example.ui.theme.SoftBeige
import com.example.ui.theme.TerracottaCoral

/**
 * Compact, tactile vintage pill selector displayed exclusively in Standard photography mode.
 *
 * Allows switching between 3:4, 9:16, 2:3, 1:1, and Original (full native sensor area)
 * without restarting the camera session, altering the active physical lens, or applying digital zoom.
 */
@Composable
fun StandardAspectRatioSelector(
    selectedRatio: StandardAspectRatio,
    onSelectRatio: (StandardAspectRatio) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Surface(
        modifier = modifier.testTag("standard_aspect_ratio_selector"),
        shape = RoundedCornerShape(999.dp),
        color = SoftBeige.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, SandBorder),
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StandardAspectRatio.entries.forEach { ratio ->
                val isSelected = ratio == selectedRatio
                val labelText = when (ratio) {
                    StandardAspectRatio.RATIO_3_4 -> stringResource(R.string.standard_ratio_3_4)
                    StandardAspectRatio.RATIO_9_16 -> stringResource(R.string.standard_ratio_9_16)
                    StandardAspectRatio.RATIO_2_3 -> stringResource(R.string.standard_ratio_2_3)
                    StandardAspectRatio.RATIO_1_1 -> stringResource(R.string.standard_ratio_1_1)
                    StandardAspectRatio.ORIGINAL -> stringResource(R.string.standard_ratio_original)
                }
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) TerracottaCoral else Color.Transparent,
                    animationSpec = tween(durationMillis = 180),
                    label = "standardRatioBg"
                )
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) PaperIvory else EspressoCharcoal.copy(alpha = 0.78f),
                    animationSpec = tween(durationMillis = 180),
                    label = "standardRatioText"
                )
                val pillScale by animateFloatAsState(
                    targetValue = if (isSelected) 1.0f else 0.96f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "standardRatioScale"
                )

                Surface(
                    onClick = { if (enabled) onSelectRatio(ratio) },
                    enabled = enabled,
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Transparent,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .testTag("standard_ratio_${ratio.tagSuffix}")
                        .semantics {
                            role = Role.RadioButton
                            selected = isSelected
                            contentDescription = "Standard aspect ratio $labelText"
                        }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = bgColor,
                            modifier = Modifier.graphicsLayer {
                                scaleX = pillScale
                                scaleY = pillScale
                            }
                        ) {
                            Text(
                                text = labelText,
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.sp,
                                letterSpacing = 0.4.sp,
                                color = textColor,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
