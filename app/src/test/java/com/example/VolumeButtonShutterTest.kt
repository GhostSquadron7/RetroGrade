package com.example

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.camera.CameraHardwareKeyTarget
import com.example.camera.VolumeButtonAction
import com.example.camera.VolumeButtonShutterController
import com.example.data.local.SettingsRepository
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.SnaporaTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VolumeButtonShutterTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun keyEvent(
        action: Int,
        keyCode: Int,
        repeatCount: Int = 0,
        metaState: Int = 0,
        flags: Int = 0
    ): KeyEvent = KeyEvent(
        0L,
        0L,
        action,
        keyCode,
        repeatCount,
        metaState,
        -1,
        0,
        flags
    )

    private fun buildActiveController(
        clock: () -> Long,
        isReady: () -> Boolean = { true },
        onShutter: () -> Unit = {},
        onZoom: (Boolean) -> Unit = {}
    ): VolumeButtonShutterController {
        return VolumeButtonShutterController(clockMs = clock).apply {
            onActivityResumed(true)
            onWindowFocusChanged(true)
            setSplashVisible(false)
            setCameraRouteActive(true)
            registerCameraTarget(
                CameraHardwareKeyTarget(
                    isCameraInteractiveAndReady = isReady,
                    onTriggerShutter = onShutter,
                    onStepZoom = onZoom
                )
            )
        }
    }

    @Test
    fun shutterBothButtons_triggersSingleCapturePerPress_suppressesHoldRepeats_andPreventsSystemVolumeHud() {
        var nowMs = 1_000L
        var shutterCount = 0
        val controller = buildActiveController(
            clock = { nowMs },
            onShutter = { shutterCount++ }
        )

        // Volume Up press + held repeats -> exactly 1 capture, all consumed (no system volume HUD)
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, repeatCount = 0)))
        assertEquals(1, shutterCount)
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, repeatCount = 1)))
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, repeatCount = 2)))
        assertEquals("Holding Volume Up must not fire repeated captures", 1, shutterCount)
        assertTrue("Matching ACTION_UP must be consumed to suppress system volume panel", controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP)))

        // Release re-arms after debounce window; Volume Down triggers 2nd capture
        nowMs += 400L
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN, repeatCount = 0)))
        assertEquals(2, shutterCount)
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN)))

        // Simultaneous Volume Up + Volume Down press -> only 1 capture
        nowMs += 400L
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, repeatCount = 0)))
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN, repeatCount = 0)))
        assertEquals("Simultaneous Volume Up + Down must trigger only 1 capture", 3, shutterCount)
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP)))
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN)))

        // Simultaneous on-screen shutter + hardware volume button within debounce -> blocked
        nowMs += 400L
        controller.noteExternalShutterTriggered()
        nowMs += 50L
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, repeatCount = 0)))
        assertEquals("Simultaneous on-screen shutter + volume press must not duplicate capture", 3, shutterCount)
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP)))
    }

    @Test
    fun volumeButtonModes_volumeUpOnly_volumeDownOnly_zoomControl_andSystemVolume() {
        var nowMs = 2_000L
        var shutterCount = 0
        val zoomSteps = mutableListOf<Boolean>()
        val controller = buildActiveController(
            clock = { nowMs },
            onShutter = { shutterCount++ },
            onZoom = { zoomSteps += it }
        )

        // Volume Up Only: Up captures, Down passes through to Android system volume
        controller.setAction(VolumeButtonAction.SHUTTER_VOLUME_UP)
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP)))
        assertEquals(1, shutterCount)
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)))
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN)))
        assertEquals(1, shutterCount)

        // Volume Down Only: Down captures, Up passes through to Android system volume
        nowMs += 400L
        controller.setAction(VolumeButtonAction.SHUTTER_VOLUME_DOWN)
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP)))
        assertEquals(1, shutterCount)
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)))
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN)))
        assertEquals(2, shutterCount)

        // Zoom Control: Up zooms in, Down zooms out, throttled smooth hold
        controller.setAction(VolumeButtonAction.ZOOM_CONTROL)
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, repeatCount = 0)))
        nowMs += 50L
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, repeatCount = 1)))
        assertEquals("Throttled hold should skip too-fast repeats", listOf(true), zoomSteps)
        nowMs += 150L
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, repeatCount = 2)))
        assertEquals(listOf(true, true), zoomSteps)
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP)))

        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN, repeatCount = 0)))
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN)))
        assertEquals(listOf(true, true, false), zoomSteps)

        // System Volume: both buttons pass through untouched
        controller.setAction(VolumeButtonAction.SYSTEM_VOLUME)
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)))
        assertEquals(2, shutterCount)
    }

    @Test
    fun contextAwareInterception_restoresSystemVolumeOutsideActiveCamera() {
        var nowMs = 5_000L
        var ready = true
        var shutterCount = 0
        val controller = buildActiveController(
            clock = { nowMs },
            isReady = { ready },
            onShutter = { shutterCount++ }
        )

        // Non-volume keys never intercepted
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POWER)))

        // Device locked -> never intercepted
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP), isDeviceLocked = true))
        assertEquals(0, shutterCount)

        // Post-capture preview / dialog / preset sheet open (ready = false) -> system volume restored
        ready = false
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        assertEquals(0, shutterCount)
        ready = true

        // Non-camera screen (Settings / Gallery / Editor) -> system volume restored
        controller.setCameraRouteActive(false)
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        assertEquals(0, shutterCount)
        controller.setCameraRouteActive(true)

        // Splash visible -> system volume restored
        controller.setSplashVisible(true)
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        assertEquals(0, shutterCount)
        controller.setSplashVisible(false)

        // Backgrounded (paused) -> system volume restored
        controller.onActivityResumed(false)
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        assertEquals(0, shutterCount)
        controller.onActivityResumed(true)

        // Lost window focus -> system volume restored
        controller.onWindowFocusChanged(false)
        assertFalse(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        assertEquals(0, shutterCount)
        controller.onWindowFocusChanged(true)

        // Active live camera again -> captures cleanly
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        assertTrue(controller.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP)))
        assertEquals(1, shutterCount)
    }

    @Test
    fun settingsRepository_persistsAllVolumeButtonActions_andDefaultsToBothButtons() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = SettingsRepository(app)
        try {
            assertEquals(VolumeButtonAction.SHUTTER_BOTH, VolumeButtonAction.fromName(null))
            assertEquals(VolumeButtonAction.SHUTTER_BOTH, VolumeButtonAction.fromName("UNKNOWN_LEGACY"))

            for (action in VolumeButtonAction.entries) {
                repo.setVolumeButtonAction(action)
                assertEquals(action, repo.settingsFlow.first().volumeButtonAction)
            }
        } finally {
            repo.setVolumeButtonAction(VolumeButtonAction.SHUTTER_BOTH)
        }
    }

    @Test
    fun settingsScreen_displaysVolumeButtonActionSetting_persistsSelection_andPreservesDeveloperSignature() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = SettingsRepository(app)
        val sound = SoundAndHapticsEngine(app).apply {
            soundEnabled = false
            hapticsEnabled = false
        }

        try {
            composeRule.setContent {
                SnaporaTheme {
                    SettingsScreen(
                        settingsRepository = repo,
                        soundAndHaptics = sound,
                        onBack = {},
                        onOpenPrivacyPolicy = {},
                        onReplayOnboarding = {}
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Volume Button Action").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("setting_volume_action_row").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("setting_volume_action_shutter_both").assertIsDisplayed()
            composeRule.onNodeWithTag("setting_volume_action_row")
                .performScrollToNode(hasTestTag("setting_volume_action_zoom_control"))
            composeRule.onNodeWithTag("setting_volume_action_zoom_control")
                .performClick()
            composeRule.waitForIdle()

            runBlocking {
                var persisted = repo.settingsFlow.first().volumeButtonAction
                var tries = 0
                while (persisted != VolumeButtonAction.ZOOM_CONTROL && tries < 25) {
                    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    delay(20L)
                    persisted = repo.settingsFlow.first().volumeButtonAction
                    tries++
                }
                assertEquals(VolumeButtonAction.ZOOM_CONTROL, persisted)
            }

            // Preserve original developer signature at bottom of Settings
            composeRule.onNodeWithTag("settings_developer_signature")
                .performScrollTo()
                .assertIsDisplayed()
        } finally {
            runBlocking { repo.setVolumeButtonAction(VolumeButtonAction.SHUTTER_BOTH) }
        }
    }

    @Test
    fun mainActivity_dispatchKeyEvent_routesToVolumeButtonControllerWithoutComposeFocus() {
        val activityController = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = activityController.get()
        val app = activity.application as SnaporaApplication
        val controller = app.appContainer.volumeButtonController

        var captured = 0
        controller.onActivityResumed(true)
        controller.onWindowFocusChanged(true)
        controller.setSplashVisible(false)
        controller.setCameraRouteActive(true)
        controller.setAction(VolumeButtonAction.SHUTTER_BOTH)

        val target = CameraHardwareKeyTarget(
            isCameraInteractiveAndReady = { true },
            onTriggerShutter = { captured++ },
            onStepZoom = {}
        )
        controller.registerCameraTarget(target)

        try {
            assertTrue(activity.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)))
            assertTrue(activity.dispatchKeyEvent(keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN)))
            assertEquals("Activity.dispatchKeyEvent must trigger shutter directly without Compose focus", 1, captured)
        } finally {
            controller.unregisterCameraTarget(target)
            activityController.pause().stop().destroy()
        }
    }
}
