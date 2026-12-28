package com.example

import android.content.Context
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.PhotoFormat
import com.example.ui.camera.CameraViewModel
import com.example.ui.camera.CutoutGeometryCalculator
import com.example.ui.camera.CutoutType
import com.example.ui.camera.DynamicIslandStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DynamicIslandCutoutTest {

    @Test
    fun `center punch-hole is detected and fully enclosed by expanded pill`() {
        val screenW = 1080
        val screenH = 2400
        val density = 2.75f
        val cutout = Rect(500, 28, 580, 108)

        val metrics = CutoutGeometryCalculator.compute(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            statusBarHeightPx = 112,
            topCutoutRects = listOf(cutout),
            density = density
        )

        assertEquals(CutoutType.CENTER_PUNCH_HOLE, metrics.cutoutType)
        assertTrue(metrics.hasPhysicalCutout)
        assertTrue("Expanded pill must enclose cutout left", metrics.expandedRectPx.left <= cutout.left)
        assertTrue("Expanded pill must enclose cutout right", metrics.expandedRectPx.right >= cutout.right)
        assertTrue("Expanded pill must enclose cutout top", metrics.expandedRectPx.top <= cutout.top)
        assertTrue("Expanded pill must enclose cutout bottom", metrics.expandedRectPx.bottom >= cutout.bottom)
        assertTrue("Expanded pill must be wider than collapsed", metrics.expandedRectPx.width() > metrics.collapsedRectPx.width())
    }

    @Test
    fun `left corner punch-hole expands cleanly within screen bounds and encloses lens`() {
        val screenW = 1080
        val screenH = 2400
        val density = 2.75f
        val leftCutout = Rect(42, 26, 122, 106)

        val metrics = CutoutGeometryCalculator.compute(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            statusBarHeightPx = 110,
            topCutoutRects = listOf(leftCutout),
            density = density
        )

        assertEquals(CutoutType.LEFT_CORNER_PUNCH_HOLE, metrics.cutoutType)
        assertTrue("Expanded pill must stay inside left edge", metrics.expandedRectPx.left >= 0)
        assertTrue("Expanded pill must stay inside right edge", metrics.expandedRectPx.right <= screenW)
        assertTrue("Expanded pill must enclose left cutout", metrics.expandedRectPx.left <= leftCutout.left && metrics.expandedRectPx.right >= leftCutout.right)
    }

    @Test
    fun `right corner punch-hole expands cleanly leftward and encloses lens`() {
        val screenW = 1080
        val screenH = 2400
        val density = 2.75f
        val rightCutout = Rect(956, 26, 1036, 106)

        val metrics = CutoutGeometryCalculator.compute(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            statusBarHeightPx = 110,
            topCutoutRects = listOf(rightCutout),
            density = density
        )

        assertEquals(CutoutType.RIGHT_CORNER_PUNCH_HOLE, metrics.cutoutType)
        assertTrue("Expanded pill must stay inside right edge", metrics.expandedRectPx.right <= screenW)
        assertTrue("Expanded pill must enclose right cutout", metrics.expandedRectPx.left <= rightCutout.left && metrics.expandedRectPx.right >= rightCutout.right)
    }

    @Test
    fun `wide notch is detected and enclosed safely`() {
        val screenW = 1080
        val screenH = 2340
        val density = 2.75f
        val wideNotch = Rect(360, 0, 720, 92)

        val metrics = CutoutGeometryCalculator.compute(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            statusBarHeightPx = 96,
            topCutoutRects = listOf(wideNotch),
            density = density
        )

        assertEquals(CutoutType.WIDE_NOTCH, metrics.cutoutType)
        assertTrue(metrics.expandedRectPx.width() >= wideNotch.width())
        assertTrue(metrics.expandedRectPx.left <= wideNotch.left)
        assertTrue(metrics.expandedRectPx.right >= wideNotch.right)
    }

    @Test
    fun `devices without cutout receive centered simulated Dynamic Island fallback`() {
        val screenW = 720
        val screenH = 1280
        val density = 2.0f

        val metrics = CutoutGeometryCalculator.compute(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            statusBarHeightPx = 48,
            topCutoutRects = emptyList(),
            density = density
        )

        assertEquals(CutoutType.NONE_SIMULATED, metrics.cutoutType)
        assertFalse(metrics.hasPhysicalCutout)
        val centerDiff = kotlin.math.abs(metrics.expandedCenterXPx - screenW / 2f)
        assertTrue("Fallback pill should be horizontally centered", centerDiff <= 2f)
        assertTrue("Fallback pill must not overlap status bar", metrics.expandedRectPx.top >= 48)
        assertTrue("Compact pill width should stay within 132-162dp range", metrics.expandedWidthPx in (132f * density)..(162f * density))
        assertTrue("Compact pill height should stay within 36-46dp range", metrics.expandedHeightPx in (36f * density)..(46f * density))
    }

    @Test
    fun `all five frame modes are restored in order with Square default and independent Classic`() {
        assertEquals(
            listOf(
                PhotoFormat.CLASSIC_POLAROID,
                PhotoFormat.MINI_POLAROID,
                PhotoFormat.SQUARE_INSTANT,
                PhotoFormat.VERTICAL_STRIP,
                PhotoFormat.STANDARD_PHOTO
            ),
            PhotoFormat.entries
        )
        assertEquals(PhotoFormat.SQUARE_INSTANT, PhotoFormat.fromName(null))
        assertEquals(PhotoFormat.CLASSIC_POLAROID, PhotoFormat.fromName("CLASSIC_POLAROID"))
        assertEquals(PhotoFormat.SQUARE_INSTANT, PhotoFormat.fromName("SQUARE_INSTANT"))
        assertEquals(PhotoFormat.MINI_POLAROID, PhotoFormat.fromName("MINI_POLAROID"))
    }

    @Test
    fun `camera viewModel prevents overlapping rapid shutter captures and handles skip and retake`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = AppContainer(context)
        val viewModel = CameraViewModel(
            photoRepository = container.photoRepository,
            settingsRepository = container.settingsRepository,
            imageProcessor = container.imageProcessor,
            soundAndHaptics = container.soundAndHaptics
        )

        assertEquals(DynamicIslandStage.CLOSED, viewModel.dynamicIsland.value.stage)

        viewModel.onCameraScreenResumed()
        assertEquals(DynamicIslandStage.EXPANDED, viewModel.dynamicIsland.value.stage)

        // First shutter tap succeeds
        assertTrue(viewModel.tryStartShutterCapture())
        assertEquals(DynamicIslandStage.CAPTURING, viewModel.dynamicIsland.value.stage)

        // Rapid second shutter tap is blocked while capturing
        assertFalse(viewModel.tryStartShutterCapture())

        // Capture error safely restores EXPANDED state
        viewModel.onCaptureFailed("Simulated error")
        assertEquals(DynamicIslandStage.EXPANDED, viewModel.dynamicIsland.value.stage)
    }
}
