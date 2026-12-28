package com.example.ui.system

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Native Android WindowInsets immersive fullscreen controller for RetroGrade.
 *
 * Hides both the status bar (clock, battery, notifications, network icons) and navigation bar
 * (3-button bar or gesture pill) using AndroidX [WindowCompat] and [WindowInsetsControllerCompat]
 * with [WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE], so users can always
 * temporarily swipe from the top or bottom edge to access system controls and let them auto-hide.
 *
 * Compatible across Android 8.0–16+ (API 26–36+) and OEM skins (One UI, ColorOS, OxygenOS,
 * Funtouch/OriginOS, HyperOS, Realme UI, Pixel, Nothing OS, Motorola).
 */
object ImmersiveFullscreenController {

    /**
     * One-time window setup called from [Activity.onCreate] to enable true edge-to-edge drawing,
     * display-cutout extension across orientations, permanent Light Mode chrome for transient bars,
     * and initial hiding of system bars.
     */
    fun configureImmersiveWindow(window: Window) {
        WindowCompat.setDecorFitsSystemWindows(window, false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.decorView.isForceDarkAllowed = false
            window.isNavigationBarContrastEnforced = false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window.isStatusBarContrastEnforced = false
            }
        }

        applyImmersiveMode(window)
    }

    /**
     * Idempotently applies true immersive fullscreen (status + navigation bars hidden with
     * transient swipe-to-reveal behavior) while preserving permanent Light Mode icon contrast
     * whenever the user temporarily swipes system bars into view.
     */
    fun applyImmersiveMode(window: Window) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.decorView.isForceDarkAllowed = false
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = true
        controller.isAppearanceLightNavigationBars = true
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

/**
 * Safely resolves the hosting [Activity] from any Compose [Context].
 */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Restores true immersive fullscreen cleanly on discrete UI transitions (e.g., returning to the
 * camera screen, dismissing a bottom sheet or dialog, switching lenses/frames, or rotating)
 * without polling or fighting Android system edge-swipe gestures.
 */
@Composable
fun RestoreImmersiveFullscreenEffect(vararg keys: Any?) {
    val context = LocalContext.current
    LaunchedEffect(keys = keys) {
        val window = context.findActivity()?.window ?: return@LaunchedEffect
        ImmersiveFullscreenController.applyImmersiveMode(window)
    }
}

/**
 * Safe-area padding for non-camera secondary screens (Settings, Gallery, Editor, Develop,
 * Onboarding, Diagnostics) while running in immersive fullscreen: takes the union of
 * [WindowInsets.displayCutout] and [WindowInsets.systemBars] so headers never collide with
 * physical punch-hole cutouts when system bars are hidden and never double-pad if bars appear.
 */
fun Modifier.immersiveSafeAreaPadding(): Modifier = composed {
    this.windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.systemBars))
}
