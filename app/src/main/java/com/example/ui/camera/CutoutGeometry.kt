package com.example.ui.camera

import android.graphics.Rect
import android.os.Build
import android.view.View
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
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
        density: Float,
        immersiveFullscreen: Boolean = false
    ): CutoutPillMetrics {
        val safeScreenW = screenWidthPx.coerceAtLeast((320f * density).roundToInt())
        val safeScreenH = screenHeightPx.coerceAtLeast((560f * density).roundToInt())
        val safeStatusH = if (immersiveFullscreen) {
            0
        } else {
            statusBarHeightPx.coerceAtLeast((24f * density).roundToInt())
        }

        val dp = { value: Float -> (value * density).roundToInt() }

        // Find the top-edge display cutout (front camera punch-hole or notch).
        // Use a stable search band independent of hidden/transient status bar height.
        val cutoutSearchBandPx = max(safeStatusH, dp(56f)) + dp(20f)
        val topCutout = topCutoutRects
            .filter { it.width() > 0 && it.height() > 0 && it.top <= cutoutSearchBandPx }
            .minByOrNull { it.top }

        // Compact, sleek Dynamic Island sizing (~22-24% narrower, ~18-20% shorter) responsive to screen width
        val horizontalMargin = dp(12f)
        val minExpandedW = dp(136f)
        val idealExpandedW = dp(156f).coerceAtMost((safeScreenW * 0.48f).roundToInt())
        val idealExpandedH = dp(39f)

        if (topCutout == null) {
            // Device has no top cutout: in true immersive fullscreen sit cleanly near top edge
            // without wasted status-bar gap and without jumping when transient bars appear.
            val topY = if (immersiveFullscreen) dp(10f) else max(dp(6f), safeStatusH + dp(2f))
            val collapsedW = dp(34f)
            val collapsedH = dp(22f)
            val centerX = safeScreenW / 2
            val collapsedRect = Rect(
                centerX - collapsedW / 2,
                topY + (idealExpandedH - collapsedH) / 2,
                centerX + collapsedW / 2,
                topY + (idealExpandedH + collapsedH) / 2
            )
            val maxAllowedW = (safeScreenW - horizontalMargin * 2).coerceAtLeast(collapsedW)
            val expandedW = idealExpandedW.coerceAtLeast(minExpandedW).coerceAtMost(maxAllowedW)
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
                topClearancePx = expandedRect.bottom + dp(6f)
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

        // Collapsed capsule tightly encloses the real cutout with minimal optical bezel padding
        val bezelPadX = dp(5f)
        val bezelPadY = dp(3f)
        val collapsedTop = (topCutout.top - bezelPadY).coerceAtLeast(dp(3f))
        val collapsedBottom = max(topCutout.bottom + bezelPadY, collapsedTop + dp(22f))
        val collapsedLeft = (topCutout.left - bezelPadX).coerceAtLeast(horizontalMargin / 2)
        val collapsedRight = (topCutout.right + bezelPadX).coerceAtMost(safeScreenW - horizontalMargin / 2)
        val collapsedRect = Rect(collapsedLeft, collapsedTop, collapsedRight, collapsedBottom)

        // Expanded capsule stays compact while ALWAYS fully enclosing the physical cutout
        val targetExpandedW = max(
            idealExpandedW.coerceAtLeast(minExpandedW),
            topCutout.width() + dp(50f)
        ).coerceAtMost(safeScreenW - horizontalMargin * 2)

        val targetExpandedH = max(
            idealExpandedH,
            topCutout.height() + dp(10f)
        ).coerceAtMost(dp(48f))

        // Vertical anchoring: keep the physical camera lens cleanly inside the slim black pill
        val expandedTop = (topCutout.top - dp(4f))
            .coerceAtMost(topCutout.top)
            .coerceAtLeast(dp(3f))
        val expandedBottom = max(expandedTop + targetExpandedH, topCutout.bottom + dp(4f))

        // Horizontal anchoring adapts to center vs. left corner vs. right corner punch-holes
        val rawLeft = when (cutoutType) {
            CutoutType.LEFT_CORNER_PUNCH_HOLE -> {
                // Anchor near the left punch-hole and expand cleanly rightward
                min(topCutout.left - dp(8f), safeScreenW - horizontalMargin - targetExpandedW)
            }
            CutoutType.RIGHT_CORNER_PUNCH_HOLE -> {
                // Anchor near the right punch-hole and expand cleanly leftward
                max(topCutout.right + dp(8f) - targetExpandedW, horizontalMargin)
            }
            else -> {
                // Horizontally centered on the real cutout center
                (cutoutCenterX - targetExpandedW / 2f).roundToInt()
            }
        }

        var expandedLeft = rawLeft.coerceIn(horizontalMargin, safeScreenW - horizontalMargin - targetExpandedW)
        var expandedRight = expandedLeft + targetExpandedW

        // Guarantee physical cutout is completely enclosed inside expanded pill
        if (expandedLeft > topCutout.left - dp(5f)) {
            expandedLeft = (topCutout.left - dp(5f)).coerceAtLeast(dp(4f))
            expandedRight = (expandedLeft + targetExpandedW).coerceAtMost(safeScreenW - dp(4f))
        }
        if (expandedRight < topCutout.right + dp(5f)) {
            expandedRight = (topCutout.right + dp(5f)).coerceAtMost(safeScreenW - dp(4f))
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
            topClearancePx = if (immersiveFullscreen) {
                expandedRect.bottom + dp(6f)
            } else {
                max(expandedRect.bottom, safeStatusH) + dp(6f)
            }
        )
    }
}

/**
 * Observes real Android DisplayCutout bounding rectangles dynamically.
 * Automatically updates on rotation, foldable posture changes, or multi-window resizing.
 * In [immersiveFullscreen] mode, ignores transient visible status-bar insets so the Dynamic
 * Island and camera layout never jump when users swipe to peek at system bars.
 */
@Composable
fun rememberCameraCutoutMetrics(
    containerWidthPx: Int,
    containerHeightPx: Int,
    immersiveFullscreen: Boolean = true
): CutoutPillMetrics {
    val view = LocalView.current
    val densityObj = LocalDensity.current
    val density = densityObj.density
    val layoutDirection = LocalLayoutDirection.current

    // Reactive Compose displayCutout signal so rotation/foldable changes immediately refresh rects
    val cutoutInsetSignature = WindowInsets.displayCutout.let { dc ->
        dc.getTop(densityObj) * 31 +
            dc.getLeft(densityObj, layoutDirection) * 17 +
            dc.getRight(densityObj, layoutDirection)
    }

    var cutoutRects by remember { mutableStateOf<List<Rect>>(emptyList()) }
    var statusBarHeightPx by remember {
        mutableIntStateOf(if (immersiveFullscreen) 0 else (32f * density).roundToInt())
    }

    DisposableEffect(view, immersiveFullscreen, cutoutInsetSignature) {
        fun readInsets(targetView: View) {
            val compatInsets = ViewCompat.getRootWindowInsets(targetView)
            if (!immersiveFullscreen && compatInsets != null) {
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

    return remember(containerWidthPx, containerHeightPx, statusBarHeightPx, cutoutRects, density, immersiveFullscreen) {
        CutoutGeometryCalculator.compute(
            screenWidthPx = containerWidthPx,
            screenHeightPx = containerHeightPx,
            statusBarHeightPx = if (immersiveFullscreen) 0 else statusBarHeightPx,
            topCutoutRects = cutoutRects,
            density = density,
            immersiveFullscreen = immersiveFullscreen
        )
    }
}
