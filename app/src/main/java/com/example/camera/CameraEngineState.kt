package com.example.camera

import android.hardware.camera2.CaptureResult
import androidx.compose.runtime.Immutable

/**
 * Centralized camera engine lifecycle & capture state machine for RetroGrade v1.3.1.
 *
 * Eliminates conflicting scattered booleans by expressing one clear authoritative phase
 * for initialization, preview readiness, seamless lens switching, autofocus/AE convergence,
 * still capture, post-capture processing, and hardware error recovery.
 */
enum class CameraEngineState {
    INITIALIZING,
    PREVIEW_READY,
    LENS_SWITCHING,
    FOCUSING,
    FOCUS_LOCKED,
    EXPOSURE_METERING,
    CAPTURE_READY,
    CAPTURING,
    PROCESSING,
    ERROR_RECOVERY;

    val isPreviewInteractive: Boolean
        get() = this == PREVIEW_READY ||
            this == FOCUSING ||
            this == FOCUS_LOCKED ||
            this == EXPOSURE_METERING ||
            this == CAPTURE_READY

    val isBusyWithCaptureOrSwitch: Boolean
        get() = this == LENS_SWITCHING || this == CAPTURING || this == PROCESSING
}

/**
 * Honest runtime status for an explicit user tap-to-focus & metering request.
 * Derived strictly from real Camera2 [CaptureResult.CONTROL_AF_STATE] or CameraX
 * `FocusMeteringResult.isFocusSuccessful` — never reports fake focus lock.
 */
enum class TapFocusStatus {
    IDLE,
    FOCUSING,
    LOCKED_SUCCESS,
    LOCKED_FAILED
}

@Immutable
data class TapFocusTelemetry(
    val requestId: Long = 0L,
    val status: TapFocusStatus = TapFocusStatus.IDLE,
    val afState: Int? = null,
    val aeState: Int? = null,
    val awbState: Int? = null
)

/**
 * Determines the lightest valid Camera2 transition path when changing lenses or zoom routing.
 */
enum class LensSwitchStrategy {
    /**
     * Same logical multi-camera ID using `CONTROL_ZOOM_RATIO` with identical stream configuration
     * (RAW, HEIF, rotation, preview/still sizes). Zero `CameraDevice` or `CameraCaptureSession`
     * teardown — updates zoom & lens metadata directly via repeating request for native-grade smoothness.
     */
    LIVE_LOGICAL_ZOOM_UPDATE,

    /**
     * Same open `CameraDevice` (`openCameraId` unchanged, e.g., switching `physicalCameraId` via
     * `OutputConfiguration.setPhysicalCameraId()` or toggling RAW/HEIF). Reuses the already-open
     * `CameraDevice` and only reconfigures the `CameraCaptureSession`, cutting switch latency sharply.
     */
    REUSE_CAMERA_DEVICE_NEW_SESSION,

    /**
     * Different `openCameraId` (e.g., direct physical lens IDs, front/rear flip, or no active device).
     * Cleanly closes previous session/device before opening the new `CameraDevice`.
     */
    FULL_DEVICE_REOPEN
}

/**
 * Pure, deterministic planner choosing the minimal safe Camera2 transition path between lenses.
 */
object CameraSwitchPlanner {

    fun planLensSwitch(
        previousLens: PhysicalCameraLens?,
        targetLens: PhysicalCameraLens,
        hasOpenDevice: Boolean,
        hasActiveSession: Boolean,
        hasMatchingPreviewSurface: Boolean,
        streamConfigChanged: Boolean
    ): LensSwitchStrategy {
        if (previousLens == null || !hasOpenDevice) {
            return LensSwitchStrategy.FULL_DEVICE_REOPEN
        }
        if (previousLens.openCameraId != targetLens.openCameraId) {
            return LensSwitchStrategy.FULL_DEVICE_REOPEN
        }

        // Same open logical CameraDevice!
        val bothLogicalZoomRatio =
            previousLens.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED &&
                targetLens.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED
        val samePhysicalStream = previousLens.physicalCameraId == targetLens.physicalCameraId &&
            previousLens.routingMode == targetLens.routingMode

        if (hasActiveSession && hasMatchingPreviewSurface && !streamConfigChanged &&
            (bothLogicalZoomRatio || samePhysicalStream)
        ) {
            return LensSwitchStrategy.LIVE_LOGICAL_ZOOM_UPDATE
        }

        // Different physical stream on the same logical parent, or RAW/HEIF/rotation stream config changed:
        // reuse the open CameraDevice and reconfigure only the CaptureSession.
        return LensSwitchStrategy.REUSE_CAMERA_DEVICE_NEW_SESSION
    }
}

/**
 * Shutter-time autofocus readiness policy for non-flash captures.
 *
 * Ensures crisp captures when continuous/tap AF is actively mid-scan without adding noticeable
 * shutter lag when focus is already converged, fixed-focus, manual-focus, or timed out.
 */
sealed interface ShutterAfReadinessDecision {
    /** Focus is already ready (or not applicable) — fire still capture immediately. */
    data object ReadyImmediately : ShutterAfReadinessDecision

    /** AF is actively scanning — wait briefly up to [remainingMs] for convergence. */
    data class WaitForConvergence(val remainingMs: Long) : ShutterAfReadinessDecision

    /** Bounded AF wait timeout reached — proceed with still capture so shutter never stalls. */
    data object TimedOutProceed : ShutterAfReadinessDecision
}

object ShutterFocusPolicy {

    /** Maximum bounded wait for an in-progress AF scan on non-flash captures. */
    const val MAX_SHUTTER_AF_WAIT_MS: Long = 450L

    /** Polling interval while waiting for in-progress AF convergence. */
    const val SHUTTER_AF_POLL_MS: Long = 45L

    /** Minimum time to hold an explicit tap-to-focus lock before returning cleanly to continuous AF. */
    const val TAP_FOCUS_HOLD_MS: Long = 3_500L

    /** Hard timeout for a single tap-to-focus convergence request if HAL never reports lock. */
    const val TAP_FOCUS_TIMEOUT_MS: Long = 2_200L

    fun evaluateReadiness(
        capabilities: LensCapabilities,
        manualControls: ManualCameraControls,
        afState: Int?,
        waitedMs: Long
    ): ShutterAfReadinessDecision {
        // Fixed-focus lenses, manual focus mode, or HALs omitting AF state fire immediately
        if (!capabilities.supportsAutofocus || manualControls.manualFocusNormalized != null || afState == null) {
            return ShutterAfReadinessDecision.ReadyImmediately
        }

        val isActivelyScanning = afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN ||
            afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN

        if (!isActivelyScanning) {
            return ShutterAfReadinessDecision.ReadyImmediately
        }

        val remaining = MAX_SHUTTER_AF_WAIT_MS - waitedMs.coerceAtLeast(0L)
        return if (remaining > 0L) {
            ShutterAfReadinessDecision.WaitForConvergence(remaining)
        } else {
            ShutterAfReadinessDecision.TimedOutProceed
        }
    }

    /**
     * Classifies a Camera2 [CaptureResult.CONTROL_AF_STATE] during an active tap-to-focus request.
     * Returns `null` if AF is still scanning and has not reached a terminal state yet.
     */
    fun classifyTapFocusResult(afState: Int?): TapFocusStatus? = when (afState) {
        CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
        CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED -> TapFocusStatus.LOCKED_SUCCESS

        CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED,
        CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED -> TapFocusStatus.LOCKED_FAILED

        else -> null
    }
}
