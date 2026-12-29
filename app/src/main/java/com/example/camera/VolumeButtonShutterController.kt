package com.example.camera

import android.os.SystemClock
import android.view.KeyEvent

/**
 * Configurable hardware volume button action when RetroGrade's live camera viewfinder is active.
 * Persisted locally in DataStore via [com.example.data.local.SettingsRepository].
 */
enum class VolumeButtonAction(
    val displayName: String,
    val shortLabel: String,
    val description: String
) {
    SHUTTER_BOTH(
        displayName = "Shutter – Both Buttons",
        shortLabel = "Both Buttons",
        description = "Press Volume Up or Volume Down to capture using the active camera pipeline"
    ),
    SHUTTER_VOLUME_UP(
        displayName = "Shutter – Volume Up Only",
        shortLabel = "Volume Up",
        description = "Volume Up captures photos; Volume Down adjusts Android system volume"
    ),
    SHUTTER_VOLUME_DOWN(
        displayName = "Shutter – Volume Down Only",
        shortLabel = "Volume Down",
        description = "Volume Down captures photos; Volume Up adjusts Android system volume"
    ),
    ZOOM_CONTROL(
        displayName = "Zoom Control",
        shortLabel = "Zoom",
        description = "Volume Up zooms in and Volume Down zooms out within the camera's supported range (up to 10×)"
    ),
    SYSTEM_VOLUME(
        displayName = "System Volume",
        shortLabel = "System Volume",
        description = "Disable camera shortcut and use standard Android system volume controls"
    );

    companion object {
        fun fromName(name: String?): VolumeButtonAction =
            entries.firstOrNull { it.name == name } ?: SHUTTER_BOTH
    }
}

/**
 * Active camera viewfinder receiver registered while the live camera screen is composed.
 */
data class CameraHardwareKeyTarget(
    val isCameraInteractiveAndReady: () -> Boolean,
    val onTriggerShutter: () -> Unit,
    val onStepZoom: (zoomIn: Boolean) -> Unit
)

/**
 * Strictly event-driven, lifecycle-aware hardware volume button dispatcher.
 *
 * Uses only standard public Android [KeyEvent] APIs (`Activity.dispatchKeyEvent`), requires zero
 * background services, zero wake locks, zero polling, and zero Compose focus.
 *
 * Guarantees:
 * - Intercepts volume keys ONLY when RetroGrade is resumed, focused, unlocked, past splash,
 *   on the live camera screen, and no preview/sheet/dialog/text input is active.
 * - Suppresses held-button repeats (`repeatCount > 0` and held key tracking) and simultaneous
 *   dual-button presses so each physical shutter press triggers strictly one capture.
 * - Consumes both matching `ACTION_DOWN` and `ACTION_UP` when intercepted so Android's system
 *   volume HUD does not appear during handled shutter or zoom operations.
 * - Restores normal Android system volume behavior everywhere else.
 */
class VolumeButtonShutterController(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    companion object {
        internal const val SHUTTER_DEBOUNCE_MS: Long = 220L
        internal const val ZOOM_REPEAT_INTERVAL_MS: Long = 130L
    }

    private enum class MappedKeyBehavior {
        NONE,
        SHUTTER,
        ZOOM_IN,
        ZOOM_OUT
    }

    @Volatile
    private var isActivityResumed: Boolean = false

    @Volatile
    private var hasWindowFocus: Boolean = false

    @Volatile
    private var isCameraRouteActive: Boolean = false

    @Volatile
    private var isSplashVisible: Boolean = true

    @Volatile
    private var action: VolumeButtonAction = VolumeButtonAction.SHUTTER_BOTH

    @Volatile
    private var activeTarget: CameraHardwareKeyTarget? = null

    private val consumedDownKeys = mutableSetOf<Int>()
    private val activeHeldShutterKeys = mutableSetOf<Int>()
    private var lastShutterDispatchMs: Long = Long.MIN_VALUE
    private var lastZoomStepMs: Long = Long.MIN_VALUE

    fun onActivityResumed(resumed: Boolean) {
        isActivityResumed = resumed
        if (!resumed) {
            resetPressedState()
        }
    }

    fun onWindowFocusChanged(hasFocus: Boolean) {
        hasWindowFocus = hasFocus
        if (!hasFocus) {
            resetPressedState()
        }
    }

    fun setCameraRouteActive(active: Boolean) {
        if (isCameraRouteActive != active) {
            isCameraRouteActive = active
            if (!active) {
                resetPressedState()
            }
        }
    }

    fun setSplashVisible(visible: Boolean) {
        if (isSplashVisible != visible) {
            isSplashVisible = visible
            if (visible) {
                resetPressedState()
            }
        }
    }

    fun setAction(newAction: VolumeButtonAction) {
        if (action != newAction) {
            action = newAction
            resetPressedState()
        }
    }

    fun registerCameraTarget(target: CameraHardwareKeyTarget) {
        activeTarget = target
    }

    fun unregisterCameraTarget(target: CameraHardwareKeyTarget) {
        if (activeTarget === target) {
            activeTarget = null
            resetPressedState()
        }
    }

    /**
     * Records an external shutter trigger (e.g., on-screen orange shutter tap) so a simultaneous
     * physical volume press in the same interaction window cannot launch a duplicate capture.
     */
    fun noteExternalShutterTriggered() {
        lastShutterDispatchMs = clockMs()
    }

    /**
     * Atomically checks and acquires the shared shutter debounce window for an on-screen shutter tap.
     * Returns `false` if a physical volume button shutter press already fired within
     * [SHUTTER_DEBOUNCE_MS] or is actively held down, preventing simultaneous hardware + on-screen
     * duplicate captures or unintended timer cancellations.
     */
    fun tryAcquireExternalShutter(): Boolean {
        val now = clockMs()
        if (activeHeldShutterKeys.isNotEmpty()) return false
        val outsideDebounce = lastShutterDispatchMs == Long.MIN_VALUE ||
            (now - lastShutterDispatchMs) >= SHUTTER_DEBOUNCE_MS
        if (!outsideDebounce) return false
        lastShutterDispatchMs = now
        return true
    }

    fun resetPressedState() {
        consumedDownKeys.clear()
        activeHeldShutterKeys.clear()
    }

    /**
     * Evaluates a hardware [KeyEvent] from `Activity.dispatchKeyEvent`.
     * Returns `true` if RetroGrade handled the event (suppressing Android system volume HUD),
     * or `false` to allow normal Android system volume and accessibility handling.
     */
    fun dispatchKeyEvent(event: KeyEvent, isDeviceLocked: Boolean = false): Boolean {
        val keyCode = event.keyCode
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return false
        }

        if (event.isCanceled) {
            consumedDownKeys.remove(keyCode)
            activeHeldShutterKeys.remove(keyCode)
            return false
        }

        // Never intercept system modifier chords (e.g. accessibility/OEM combos with non-zero meta state)
        if (event.metaState != 0) {
            return false
        }

        return when (event.action) {
            KeyEvent.ACTION_UP -> {
                activeHeldShutterKeys.remove(keyCode)
                consumedDownKeys.remove(keyCode)
            }

            KeyEvent.ACTION_DOWN -> handleKeyDown(event, keyCode, isDeviceLocked)

            else -> false
        }
    }

    private fun handleKeyDown(
        event: KeyEvent,
        keyCode: Int,
        isDeviceLocked: Boolean
    ): Boolean {
        if (!isActivityResumed || !hasWindowFocus || isDeviceLocked || isSplashVisible || !isCameraRouteActive) {
            return false
        }

        val mapped = resolveBehaviorForKey(keyCode)
        if (mapped == MappedKeyBehavior.NONE) {
            return false
        }

        val target = activeTarget ?: return false
        if (!target.isCameraInteractiveAndReady()) {
            // If this key press was already consumed when capture started, keep swallowing held repeats
            // until ACTION_UP so Android's volume bar does not suddenly flash mid-capture.
            return keyCode in consumedDownKeys
        }

        return when (mapped) {
            MappedKeyBehavior.NONE -> false

            MappedKeyBehavior.SHUTTER -> {
                consumedDownKeys.add(keyCode)
                val now = clockMs()
                val isFreshPress = event.repeatCount == 0 && activeHeldShutterKeys.isEmpty()
                val outsideDebounce = lastShutterDispatchMs == Long.MIN_VALUE ||
                    (now - lastShutterDispatchMs) >= SHUTTER_DEBOUNCE_MS
                if (isFreshPress && outsideDebounce) {
                    activeHeldShutterKeys.add(keyCode)
                    lastShutterDispatchMs = now
                    target.onTriggerShutter()
                }
                true
            }

            MappedKeyBehavior.ZOOM_IN,
            MappedKeyBehavior.ZOOM_OUT -> {
                consumedDownKeys.add(keyCode)
                val now = clockMs()
                val shouldStep = event.repeatCount == 0 ||
                    lastZoomStepMs == Long.MIN_VALUE ||
                    (now - lastZoomStepMs) >= ZOOM_REPEAT_INTERVAL_MS
                if (shouldStep) {
                    lastZoomStepMs = now
                    target.onStepZoom(mapped == MappedKeyBehavior.ZOOM_IN)
                }
                true
            }
        }
    }

    private fun resolveBehaviorForKey(keyCode: Int): MappedKeyBehavior = when (action) {
        VolumeButtonAction.SHUTTER_BOTH -> MappedKeyBehavior.SHUTTER
        VolumeButtonAction.SHUTTER_VOLUME_UP ->
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) MappedKeyBehavior.SHUTTER else MappedKeyBehavior.NONE
        VolumeButtonAction.SHUTTER_VOLUME_DOWN ->
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) MappedKeyBehavior.SHUTTER else MappedKeyBehavior.NONE
        VolumeButtonAction.ZOOM_CONTROL ->
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) MappedKeyBehavior.ZOOM_IN else MappedKeyBehavior.ZOOM_OUT
        VolumeButtonAction.SYSTEM_VOLUME -> MappedKeyBehavior.NONE
    }
}
