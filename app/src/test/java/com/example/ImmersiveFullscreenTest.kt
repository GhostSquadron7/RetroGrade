package com.example

import android.content.res.Configuration
import android.graphics.Rect
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.ui.camera.CutoutGeometryCalculator
import com.example.ui.camera.CutoutType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Verifies RetroGrade's native true immersive fullscreen implementation and
 * zero-jump Dynamic Island cutout geometry when system bars are hidden or transiently revealed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImmersiveFullscreenTest {

    @Test
    fun `MainActivity configures true immersive fullscreen with transient swipe behavior and cutout extension`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val activity = controller.get()
        val window = activity.window

        // Edge-to-edge display cutout extension on API 30+
        assertEquals(
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS,
            window.attributes.layoutInDisplayCutoutMode
        )

        // Contrast scrims disabled and permanent Light Mode force-dark lock preserved
        assertFalse(window.decorView.isForceDarkAllowed)
        assertFalse(window.isNavigationBarContrastEnforced)

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        assertEquals(
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
            insetsController.systemBarsBehavior
        )
        assertTrue(insetsController.isAppearanceLightStatusBars)
        assertTrue(insetsController.isAppearanceLightNavigationBars)

        // Restores cleanly across focus regain and configuration changes
        activity.onWindowFocusChanged(true)
        activity.onConfigurationChanged(Configuration(activity.resources.configuration))

        assertEquals(
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
            WindowCompat.getInsetsController(window, window.decorView).systemBarsBehavior
        )
        assertTrue(WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars)
        assertTrue(WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars)

        controller.pause().stop().destroy()
    }

    @Test
    fun `immersive Dynamic Island without cutout removes status bar gap and never jumps on transient bars`() {
        val screenW = 1080
        val screenH = 2400
        val density = 3.0f

        val hiddenBars = CutoutGeometryCalculator.compute(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            statusBarHeightPx = 0,
            topCutoutRects = emptyList(),
            density = density,
            immersiveFullscreen = true
        )
        val transientBars = CutoutGeometryCalculator.compute(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            statusBarHeightPx = 108,
            topCutoutRects = emptyList(),
            density = density,
            immersiveFullscreen = true
        )

        assertEquals(CutoutType.NONE_SIMULATED, hiddenBars.cutoutType)
        // Compact top breathing margin (10dp) instead of wasted status bar height
        assertEquals((10f * density).roundToInt(), hiddenBars.expandedRectPx.top)
        assertTrue("Pill must remain horizontally centered", abs(hiddenBars.expandedCenterXPx - screenW / 2f) <= 2f)

        // Zero layout jump when transient system bars appear
        assertEquals(hiddenBars.expandedRectPx, transientBars.expandedRectPx)
        assertEquals(hiddenBars.topClearancePx, transientBars.topClearancePx)
    }

    @Test
    fun `immersive Dynamic Island with punch-hole detects cutout at zero status bar height without transient jump`() {
        val screenW = 1080
        val screenH = 2400
        val density = 2.75f
        val punchHole = Rect(500, 28, 580, 108)

        val hiddenBars = CutoutGeometryCalculator.compute(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            statusBarHeightPx = 0,
            topCutoutRects = listOf(punchHole),
            density = density,
            immersiveFullscreen = true
        )
        val transientBars = CutoutGeometryCalculator.compute(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            statusBarHeightPx = 132,
            topCutoutRects = listOf(punchHole),
            density = density,
            immersiveFullscreen = true
        )

        assertEquals(CutoutType.CENTER_PUNCH_HOLE, hiddenBars.cutoutType)
        assertTrue(hiddenBars.hasPhysicalCutout)
        assertTrue("Pill must enclose punch-hole left", hiddenBars.expandedRectPx.left <= punchHole.left)
        assertTrue("Pill must enclose punch-hole right", hiddenBars.expandedRectPx.right >= punchHole.right)
        assertTrue("Pill must enclose punch-hole top", hiddenBars.expandedRectPx.top <= punchHole.top)
        assertTrue("Pill must enclose punch-hole bottom", hiddenBars.expandedRectPx.bottom >= punchHole.bottom)

        // Zero layout jump when transient status bar appears
        assertEquals(hiddenBars.expandedRectPx, transientBars.expandedRectPx)
        assertEquals(hiddenBars.topClearancePx, transientBars.topClearancePx)
    }
}
