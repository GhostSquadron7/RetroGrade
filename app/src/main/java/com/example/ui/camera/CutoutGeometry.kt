package com.example.ui.camera

import android.graphics.Rect
import android.os.Build
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CutoutType {
    CENTER_PUNCH_HOLE,
    LEFT_CORNER_PUNCH_HOLE,
    RIGHT_CORNER_PUNCH_HOLE,
    WIDE_NOTCH,
    WATERDROP_NOTCH,
    NONE_SIMULATED
}

/**
 * Exact pixel-space geometry for the Snapora Dynamic Island pill in both
 * collapsed (tightly hugging the physical cutout) and expanded states.
 */
@Immutable
data class CutoutPillMetrics(
    val cutoutType: CutoutType,
    val hasPhysicalCutout: Boolean,
    val physicalCutoutRectPx: Rect?,
    val collapsedRectPx: Rect,
    val expandedRectPx: Rect,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val topClearancePx: Int
) {
    val expandedCenterXPx: Float get() = expandedRectPx.exactCenterX()
    val expandedBottomPx: Float get() = expandedRectPx.bottom.toFloat()
    val expandedWidthPx: Float get() = expandedRectPx.width().toFloat()
    val expandedHeightPx: Float get() = expandedRectPx.height().toFloat()
}

/**
 * Deterministic, pure geometry engine supporting center punch-holes, corner punch-holes,
 * waterdrop notches, wide notches, and devices without any display cutout (including Android 8).
 */
object CutoutGeometryCalculator {

    fun compute(
        screenWidthPx: Int,
        screenHeightPx: Int,
        statusBarHeightPx: Int,
        topCutoutRects: List<Rect>,
        density: Float
    ): CutoutPillMetrics {
        val safeScreenW = screenWidthPx.coerceAtLeast((320f * density).roundToInt())
        val safeScreenH = screenHeightPx.coerceAtLeast((560f * density).roundToInt())
        val safeStatusH = statusBarHeightPx.coerceAtLeast((24f * density).roundToInt())

        val dp = { value: Float -> (value * density).roundToInt() }

        // Find the top-edge display cutout (front camera punch-hole or notch)
        val topCutout = topCutoutRects
            .filter { it.width() > 0 && it.height() > 0 && it.top <= safeStatusH + dp(20f) }
            .minByOrNull { it.top }

        val minExpandedW = dp(176f)
        val idealExpandedW = dp(204f).coerceAtMost((safeScreenW * 0.62f).roundToInt())
        val idealExpandedH = dp(48f)
        val horizontalMargin = dp(12f)

        if (topCutout == null) {
            // Device has no top cutout (or Android 8.0 / 8.1): tasteful top-center simulated pill
            val topY = max(dp(8f), (safeStatusH - dp(20f)).coerceAtLeast(dp(8f)))
            val collapsedW = dp(42f)
            val collapsedH = dp(26f)
            val centerX = safeScreenW / 2
            val collapsedRect = Rect(
                centerX - collapsedW / 2,
                topY + (idealExpandedH - collapsedH) / 2,
                centerX + collapsedW / 2,
                topY + (idealExpandedH + collapsedH) / 2
            )
            val expandedW = idealExpandedW.coerceAtLeast(minExpandedW)
            val expandedRect = Rect(
                (centerX - expandedW / 2).coerceAtLeast(horizontalMargin),
                topY,
                (centerX + expandedW / 2).coerceAtMost(safeScreenW - horizontalMargin),
                topY + idealExpandedH
            )
            return CutoutPillMetrics(
                cutoutType = CutoutType.NONE_SIMULATED,
                hasPhysicalCutout = false,
                physicalCutoutRectPx = null,
                collapsedRectPx = collapsedRect,
                expandedRectPx = expandedRect,
                screenWidthPx = safeScreenW,
                screenHeightPx = safeScreenH,
                topClearancePx = expandedRect.bottom + dp(10f)
            )
        }

        // Classify real hardware cutout
        val cutoutCenterX = topCutout.exactCenterX()
        val widthFraction = topCutout.width().toFloat() / safeScreenW.toFloat()
        val offsetFromCenterFraction = abs(cutoutCenterX - safeScreenW / 2f) / safeScreenW.toFloat()

        val cutoutType = when {
            widthFraction >= 0.24f -> CutoutType.WIDE_NOTCH
            offsetFromCenterFraction > 0.14f && cutoutCenterX < safeScreenW / 2f -> CutoutType.LEFT_CORNER_PUNCH_HOLE
            offsetFromCenterFraction > 0.14f && cutoutCenterX > safeScreenW / 2f -> CutoutType.RIGHT_CORNER_PUNCH_HOLE
            topCutout.top <= dp(2f) && topCutout.width() <= dp(54f) -> CutoutType.WATERDROP_NOTCH
            else -> CutoutType.CENTER_PUNCH_HOLE
        }

        // Collapsed capsule tightly encloses the real cutout with subtle optical bezel padding
        val bezelPadX = dp(6f)
        val bezelPadY = dp(4f)
        val collapsedTop = (topCutout.top - bezelPadY).coerceAtLeast(dp(4f))
        val collapsedBottom = max(topCutout.bottom + bezelPadY, collapsedTop + dp(26f))
        val collapsedLeft = (topCutout.left - bezelPadX).coerceAtLeast(horizontalMargin / 2)
        val collapsedRight = (topCutout.right + bezelPadX).coerceAtMost(safeScreenW - horizontalMargin / 2)
        val collapsedRect = Rect(collapsedLeft, collapsedTop, collapsedRight, collapsedBottom)

        // Expanded capsule must ALWAYS fully enclose the physical cutout horizontally and vertically
        val targetExpandedW = max(
            idealExpandedW.coerceAtLeast(minExpandedW),
            topCutout.width() + dp(68f)
        ).coerceAtMost(safeScreenW - horizontalMargin * 2)

        val targetExpandedH = max(
            idealExpandedH,
            topCutout.height() + dp(16f)
        ).coerceAtMost(dp(58f))

        // Vertical anchoring: keep the physical camera lens centered or comfortably inside the black pill
        val expandedTop = (topCutout.top - dp(5f))
            .coerceAtMost(topCutout.top)
            .coerceAtLeast(dp(4f))
        val expandedBottom = max(expandedTop + targetExpandedH, topCutout.bottom + dp(8f))

        // Horizontal anchoring adapts to center vs. left corner vs. right corner punch-holes
        val rawLeft = when (cutoutType) {
            CutoutType.LEFT_CORNER_PUNCH_HOLE -> {
                // Anchor near the left punch-hole and expand cleanly rightward
                min(topCutout.left - dp(10f), safeScreenW - horizontalMargin - targetExpandedW)
            }
            CutoutType.RIGHT_CORNER_PUNCH_HOLE -> {
                // Anchor near the right punch-hole and expand cleanly leftward
                max(topCutout.right + dp(10f) - targetExpandedW, horizontalMargin)
            }
            else -> {
                // Centered on the real cutout center
                (cutoutCenterX - targetExpandedW / 2f).roundToInt()
            }
        }

        var expandedLeft = rawLeft.coerceIn(horizontalMargin, safeScreenW - horizontalMargin - targetExpandedW)
        var expandedRight = expandedLeft + targetExpandedW

        // Guarantee physical cutout is completely enclosed inside expanded pill
        if (expandedLeft > topCutout.left - dp(6f)) {
            expandedLeft = (topCutout.left - dp(6f)).coerceAtLeast(dp(4f))
            expandedRight = (expandedLeft + targetExpandedW).coerceAtMost(safeScreenW - dp(4f))
        }
        if (expandedRight < topCutout.right + dp(6f)) {
            expandedRight = (topCutout.right + dp(6f)).coerceAtMost(safeScreenW - dp(4f))
            expandedLeft = (expandedRight - targetExpandedW).coerceAtLeast(dp(4f))
        }

        val expandedRect = Rect(expandedLeft, expandedTop, expandedRight, expandedBottom)

        return CutoutPillMetrics(
            cutoutType = cutoutType,
            hasPhysicalCutout = true,
            physicalCutoutRectPx = Rect(topCutout),
            collapsedRectPx = collapsedRect,
            expandedRectPx = expandedRect,
            screenWidthPx = safeScreenW,
            screenHeightPx = safeScreenH,
            topClearancePx = expandedRect.bottom + dp(10f)
        )
    }
}

/**
 * Observes real Android WindowInsets & DisplayCutout bounding rectangles dynamically.
 * Automatically updates on rotation, foldable posture changes, or multi-window resizing.
 */
@Composable
fun rememberCameraCutoutMetrics(
    containerWidthPx: Int,
    containerHeightPx: Int
): CutoutPillMetrics {
    val view = LocalView.current
    val density = LocalDensity.current.density

    var cutoutRects by remember { mutableStateOf<List<Rect>>(emptyList()) }
    var statusBarHeightPx by remember { mutableIntStateOf((32f * density).roundToInt()) }

    DisposableEffect(view) {
        fun readInsets(targetView: View) {
            val compatInsets = ViewCompat.getRootWindowInsets(targetView)
            if (compatInsets != null) {
                val statusTop = compatInsets.getInsets(WindowInsetsCompat.Type.statusBars()).top
                if (statusTop > 0) statusBarHeightPx = statusTop
            }
            val rects = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val nativeCutout = targetView.rootWindowInsets?.displayCutout
                val compatCutout = compatInsets?.displayCutout
                nativeCutout?.boundingRects ?: compatCutout?.boundingRects ?: emptyList()
            } else {
                emptyList()
            }
            cutoutRects = rects.map { Rect(it) }
        }

        readInsets(view)

        val listener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            readInsets(v)
        }
        view.addOnLayoutChangeListener(listener)
        onDispose {
            view.removeOnLayoutChangeListener(listener)
        }
    }

    return remember(containerWidthPx, containerHeightPx, statusBarHeightPx, cutoutRects, density) {
        CutoutGeometryCalculator.compute(
            screenWidthPx = containerWidthPx,
            screenHeightPx = containerHeightPx,
            statusBarHeightPx = statusBarHeightPx,
            topCutoutRects = cutoutRects,
            density = density
        )
    }
}
