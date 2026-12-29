package com.example.camera

import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureResult
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Supported camera flash operating modes.
 *
 * Cycling order (`OFF -> ON -> AUTO -> OFF`) guarantees that the first tap from the default
 * `OFF` state immediately arms `ON`, preserving existing UX expectations while adding full
 * capability-aware Auto Flash support.
 */
enum class CameraFlashMode(val label: String) {
    OFF("Flash Off"),
    ON("Flash On"),
    AUTO("Auto Flash");

    val isArmed: Boolean
        get() = this != OFF

    fun next(): CameraFlashMode = when (this) {
        OFF -> ON
        ON -> AUTO
        AUTO -> OFF
    }
}

/**
 * Centralized state machine governing capture-synchronized flash illumination,
 * 3A metering convergence, still capture, immediate flash release, and error recovery.
 */
enum class FlashCaptureState {
    IDLE,
    SHUTTER_REQUESTED,
    FLASH_INITIALIZING,
    FLASH_METERING,
    WAITING_FOR_CAMERA_READY,
    CAPTURING,
    CAPTURE_COMPLETED,
    FLASH_RELEASED,
    IMAGE_PROCESSING,
    ERROR_RECOVERY
}

/**
 * Hardware-adaptive flash execution strategy selected per capture from live sensor capabilities,
 * flash mode, scene lighting telemetry, and PRO manual exposure controls.
 */
enum class FlashExecutionStrategy {
    /** No flash illumination (Flash Off, or Auto Flash in a bright scene). */
    NO_FLASH,

    /**
     * Primary Flash-On / low-light Auto-Flash path on lenses with a physical LED flash:
     * lights capture-scoped TORCH under `CONTROL_AE_MODE_ON`, runs AE precapture + AF/AWB
     * stabilization on the actually illuminated subject, locks 3A if supported, captures the
     * full-resolution still while illumination is active, and turns the LED off immediately
     * upon sensor capture completion.
     */
    CONTINUOUS_TORCH_METERING,

    /**
     * Native Camera2 HAL-managed AE precapture + flash strobe path used when a lens supports
     * `CONTROL_AE_MODE_ON_ALWAYS_FLASH` / `ON_AUTO_FLASH` but continuous torch capture is
     * restricted or unavailable.
     */
    NATIVE_AE_PRECAPTURE_FLASH,

    /**
     * PRO Manual Exposure path (`CONTROL_AE_MODE_OFF`): preserves user-chosen ISO & shutter speed
     * without silently overriding them while still illuminating the subject with capture-scoped
     * torch/flash during capture.
     */
    MANUAL_PRO_TORCH_ASSIST,

    /**
     * Front / LED-less camera screen-flash path following official Camera2 screen-flash guidelines:
     * displays a neutral light overlay at maximum window brightness, enables
     * `CONTROL_AE_MODE_ON_EXTERNAL_FLASH` (API 28+) or `CONTROL_AE_MODE_ON`, runs AE precapture
     * and waits for real AE/AWB convergence before capturing, then immediately restores window
     * brightness upon sensor capture completion.
     */
    SCREEN_FLASH_EXTERNAL_AE
}

/**
 * Real-time 3A & flash telemetry extracted from a Camera2 [CaptureResult] / [TotalCaptureResult].
 */
@Immutable
data class Flash3ATelemetry(
    val aeState: Int? = null,
    val afState: Int? = null,
    val awbState: Int? = null,
    val flashState: Int? = null,
    val iso: Int? = null,
    val exposureTimeNs: Long? = null,
    val activePhysicalCameraId: String? = null,
    val sensorTimestampNs: Long? = null
) {
    val isLowLightScene: Boolean
        get() = aeState == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED ||
            (iso != null && iso >= 1200) ||
            (exposureTimeNs != null && exposureTimeNs >= 33_000_000L)
}

/**
 * Explicit, mutually-consistent Camera2 CaptureRequest overrides computed by the state machine.
 * Enforces Camera2 spec invariants (for example, `FLASH_MODE_TORCH` is NEVER paired with
 * `CONTROL_AE_MODE_ON_ALWAYS_FLASH` or `CONTROL_AE_MODE_ON_AUTO_FLASH`).
 */
@Immutable
data class FlashRequestOverrides(
    val aeMode: Int = CameraMetadata.CONTROL_AE_MODE_ON,
    val flashMode: Int = CameraMetadata.FLASH_MODE_OFF,
    val aeLock: Boolean = false,
    val awbLock: Boolean = false,
    val flashStrengthLevel: Int? = null,
    val isManualExposure: Boolean = false
) {
    init {
        if (flashMode == CameraMetadata.FLASH_MODE_TORCH || flashMode == CameraMetadata.FLASH_MODE_SINGLE) {
            require(
                aeMode == CameraMetadata.CONTROL_AE_MODE_ON ||
                    aeMode == CameraMetadata.CONTROL_AE_MODE_OFF
            ) {
                "Incompatible Camera2 request: flashMode=$flashMode cannot be combined with aeMode=$aeMode"
            }
        }
    }
}

/**
 * Advisory evaluation for PRO manual ISO / shutter settings combined with active flash.
 * Never silently overrides the user's manual exposure parameters.
 */
@Immutable
data class ManualFlashRiskAssessment(
    val isHighOverexposureRisk: Boolean = false,
    val advisoryMessage: String? = null
)

/**
 * Development-only structured capture & flash synchronization diagnostics timeline.
 */
@Immutable
data class FlashCaptureDiagnostics(
    val captureToken: Long = 0L,
    val flashMode: CameraFlashMode = CameraFlashMode.OFF,
    val strategy: FlashExecutionStrategy = FlashExecutionStrategy.NO_FLASH,
    val activePhysicalCameraId: String? = null,
    val shutterPressElapsedMs: Long = 0L,
    val flashActivatedElapsedMs: Long? = null,
    val aePrecaptureTriggerElapsedMs: Long? = null,
    val stillCaptureRequestElapsedMs: Long? = null,
    val sensorCaptureTimestampNs: Long? = null,
    val captureCompletedElapsedMs: Long? = null,
    val flashDeactivatedElapsedMs: Long? = null,
    val imageProcessingDurationMs: Long? = null,
    val initialIso: Int? = null,
    val meteredIso: Int? = null,
    val capturedIso: Int? = null,
    val initialExposureTimeNs: Long? = null,
    val meteredExposureTimeNs: Long? = null,
    val capturedExposureTimeNs: Long? = null,
    val capturedFlashState: Int? = null,
    val meteringFrameCount: Int = 0,
    val stateHistory: List<String> = emptyList(),
    val telemetryEvents: List<String> = emptyList(),
    val errorMessage: String? = null
) {
    val totalFlashIlluminationMs: Long?
        get() {
            val start = flashActivatedElapsedMs ?: return null
            val end = flashDeactivatedElapsedMs ?: return null
            return (end - start).coerceAtLeast(0L)
        }

    val meteringDurationMs: Long?
        get() {
            val start = flashActivatedElapsedMs ?: aePrecaptureTriggerElapsedMs ?: return null
            val end = stillCaptureRequestElapsedMs ?: return null
            return (end - start).coerceAtLeast(0L)
        }

    fun formatCompactSummary(): String = buildString {
        append("FlashSync[token=").append(captureToken)
        append(" mode=").append(flashMode.name)
        append(" strategy=").append(strategy.name)
        append(" physId=").append(activePhysicalCameraId ?: "unknown")
        append(" flashMs=").append(totalFlashIlluminationMs ?: 0L)
        append(" meterMs=").append(meteringDurationMs ?: 0L)
        append(" frames=").append(meteringFrameCount)
        append(" iso=").append(initialIso).append("->").append(meteredIso).append("->").append(capturedIso)
        append(" expMs=").append(initialExposureTimeNs?.div(1_000_000L))
            .append("->").append(meteredExposureTimeNs?.div(1_000_000L))
            .append("->").append(capturedExposureTimeNs?.div(1_000_000L))
        append(" procMs=").append(imageProcessingDurationMs ?: 0L)
        if (errorMessage != null) append(" err=").append(errorMessage)
        append("]")
    }
}

/**
 * Directives returned by [CameraFlashSyncController] telling [NativeCamera2Engine] what exact
 * hardware command to execute next.
 */
sealed interface FlashSyncDirective {
    data object None : FlashSyncDirective

    /** Apply repeating preview request with torch/external-flash enabled to initialize illumination. */
    data class ApplyIlluminationPreview(
        val token: Long,
        val overrides: FlashRequestOverrides,
        val enableScreenFlash: Boolean
    ) : FlashSyncDirective

    /** Fire AE precapture (+ optional AF trigger) once illumination is confirmed active. */
    data class TriggerPrecaptureMetering(
        val token: Long,
        val overrides: FlashRequestOverrides,
        val triggerAf: Boolean
    ) : FlashSyncDirective

    /** Lock 3A (if supported) and submit the high-resolution TEMPLATE_STILL_CAPTURE request. */
    data class SubmitStillCapture(
        val token: Long,
        val overrides: FlashRequestOverrides,
        val lock3ABeforeStill: Boolean
    ) : FlashSyncDirective

    /** Immediately turn off LED / screen illumination and restore normal preview. */
    data class ReleaseFlashAndRestorePreview(
        val token: Long,
        val disableScreenFlash: Boolean,
        val cancelTriggers: Boolean
    ) : FlashSyncDirective

    /** Emergency abort due to timeout or hardware failure. */
    data class AbortCapture(
        val token: Long,
        val reason: String,
        val disableScreenFlash: Boolean
    ) : FlashSyncDirective
}

/**
 * Pure, deterministic Flash Synchronization & 3A Metering State Machine.
 *
 * Designed to be 100% testable on the JVM while directly driving [NativeCamera2Engine]:
 * - Keeps flash strictly OFF during normal preview.
 * - Rejects duplicate or overlapping shutter requests.
 * - Flushes stale dark-room ISP pipeline frames before trusting `AE_STATE_CONVERGED`.
 * - Waits for real AE + AWB (+ AF where supported) convergence with bounded soft/hard timeouts.
 * - Guarantees immediate flash release on sensor capture completion, failure, cancellation,
 *   background pause, or emergency watchdog timeout.
 */
class CameraFlashSyncController(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    companion object {
        /** Minimum frames after torch ignition before triggering AE precapture when HAL omits FLASH_STATE. */
        const val MIN_IGNITION_FRAMES = 2
        const val TORCH_IGNITION_TIMEOUT_MS = 220L

        /** Minimum ISP frames after AE precapture start so pre-flash dark frames are flushed. */
        const val MIN_TORCH_METERING_FRAMES = 4
        const val MIN_TORCH_SETTLE_MS = 180L

        /** Minimum sustained convergence frames if AE never transitioned through SEARCHING/PRECAPTURE. */
        const val MIN_ALREADY_CONVERGED_FRAMES = 6
        const val MIN_ALREADY_CONVERGED_MS = 280L

        /** Fallback settle window for LEGACY devices that omit CONTROL_AE_STATE and CONTROL_AWB_STATE. */
        const val LEGACY_NULL_3A_SETTLE_FRAMES = 6
        const val LEGACY_NULL_3A_SETTLE_MS = 420L

        /** Manual PRO torch-assist settle before firing user-defined manual exposure. */
        const val MANUAL_PRO_TORCH_SETTLE_MS = 160L

        /** Soft timeout allowing capture as soon as AE is converged even if AWB/AF is slow to lock. */
        const val AWB_AF_SOFT_TIMEOUT_MS = 650L

        /** Hard upper bound for flash metering so shutter never stalls indefinitely. */
        const val METERING_HARD_TIMEOUT_MS = 1_200L

        /** Absolute thermal/battery safety watchdog: continuous torch must never stay active longer. */
        const val EMERGENCY_FLASH_MAX_DURATION_MS = 3_500L

        /** Screen-flash brightness ramp stabilization before triggering precapture. */
        const val SCREEN_FLASH_RAMP_MS = 160L

        private const val MAX_TELEMETRY_LOG_ENTRIES = 24

        /**
         * Determines the best supported [FlashExecutionStrategy] for the active lens and capture settings.
         */
        fun selectStrategy(
            flashMode: CameraFlashMode,
            capabilities: LensCapabilities,
            manualControls: ManualCameraControls,
            latestPreviewTelemetry: Flash3ATelemetry,
            allowContinuousTorchCapture: Boolean = true
        ): FlashExecutionStrategy {
            if (flashMode == CameraFlashMode.OFF) {
                return FlashExecutionStrategy.NO_FLASH
            }

            // In Auto Flash mode, avoid firing flash unnecessarily in well-lit scenes
            if (flashMode == CameraFlashMode.AUTO && !latestPreviewTelemetry.isLowLightScene) {
                // If the HAL explicitly supports native AUTO_FLASH and telemetry is unavailable (null),
                // let the native HAL decide via AE precapture rather than guessing blindly.
                val hasTelemetry = latestPreviewTelemetry.aeState != null ||
                    latestPreviewTelemetry.iso != null ||
                    latestPreviewTelemetry.exposureTimeNs != null
                if (hasTelemetry) {
                    return FlashExecutionStrategy.NO_FLASH
                }
                if (capabilities.hasFlashUnit && capabilities.supportsAutoFlashAeMode) {
                    return FlashExecutionStrategy.NATIVE_AE_PRECAPTURE_FLASH
                }
                return FlashExecutionStrategy.NO_FLASH
            }

            // Flash IS required (Flash ON, or Auto Flash in a dim/dark scene)
            if (!capabilities.hasFlashUnit) {
                // Front or LED-less camera: use screen-flash with external-flash AE metering
                return FlashExecutionStrategy.SCREEN_FLASH_EXTERNAL_AE
            }

            if (manualControls.isManualExposureActive && capabilities.supportsManualSensor) {
                // Respect intentional manual ISO/shutter while still providing capture illumination
                return FlashExecutionStrategy.MANUAL_PRO_TORCH_ASSIST
            }

            // Primary calibrated path: capture-scoped continuous TORCH + real AE/AF/AWB convergence
            if (allowContinuousTorchCapture) {
                return FlashExecutionStrategy.CONTINUOUS_TORCH_METERING
            }

            // Fallback when continuous torch capture is restricted: native Camera2 AE precapture + flash
            if (capabilities.supportsAlwaysFlashAeMode || capabilities.supportsAutoFlashAeMode) {
                return FlashExecutionStrategy.NATIVE_AE_PRECAPTURE_FLASH
            }

            return FlashExecutionStrategy.CONTINUOUS_TORCH_METERING
        }

        /**
         * Selects a balanced flash/torch intensity level on Android 15+ devices that expose
         * adjustable `FLASH_STRENGTH_LEVEL`, avoiding harsh blinding hotspots at close range
         * while staying strictly within manufacturer-exposed hardware limits.
         */
        fun selectBalancedFlashStrength(capabilities: LensCapabilities): Int? {
            if (!capabilities.supportsCaptureFlashStrengthControl) return null
            val maxLevel = capabilities.flashMaxStrengthLevel
            if (maxLevel <= 1) return null
            val defaultLevel = capabilities.flashDefaultStrengthLevel.coerceIn(1, maxLevel)
            // If OEM default is already calibrated below max, respect it; otherwise target ~70%
            // to preserve highlight rolloff and thermal efficiency without dimming excessively.
            return if (defaultLevel < maxLevel) {
                defaultLevel
            } else {
                (maxLevel * 0.70f).roundToInt().coerceIn(1, maxLevel)
            }
        }

        /**
         * Evaluates whether user-selected PRO manual ISO/shutter settings combined with active
         * flash are likely to produce severe overexposure, returning a helpful advisory without
         * ever overriding the user's intentional manual settings.
         */
        fun assessManualFlashRisk(
            flashMode: CameraFlashMode,
            controls: ManualCameraControls,
            capabilities: LensCapabilities
        ): ManualFlashRiskAssessment {
            if (flashMode == CameraFlashMode.OFF || !controls.isManualExposureActive) {
                return ManualFlashRiskAssessment()
            }
            val iso = controls.manualIso ?: 200
            val expNs = controls.manualExposureTimeNs ?: 16_666_666L
            val severeIso = iso >= 1600
            val severeShutter = expNs >= 66_000_000L // >= 1/15s
            val combinedHigh = iso >= 800 && expNs >= 33_000_000L // ISO 800+ and >= 1/30s

            if (severeIso || severeShutter || combinedHigh) {
                val targetLabel = if (capabilities.hasFlashUnit) "LED flash" else "screen flash"
                return ManualFlashRiskAssessment(
                    isHighOverexposureRisk = true,
                    advisoryMessage = "PRO manual exposure (ISO $iso) with $targetLabel may overexpose. Lower ISO/shutter or switch to Auto AE."
                )
            }
            return ManualFlashRiskAssessment()
        }
    }

    var state: FlashCaptureState = FlashCaptureState.IDLE
        private set

    var activeToken: Long = 0L
        private set

    var activeStrategy: FlashExecutionStrategy = FlashExecutionStrategy.NO_FLASH
        private set

    var activeFlashMode: CameraFlashMode = CameraFlashMode.OFF
        private set

    var isContinuousIlluminationActive: Boolean = false
        private set

    var isScreenFlashActive: Boolean = false
        private set

    private var activeCapabilities: LensCapabilities = LensCapabilities()
    private var activeManualControls: ManualCameraControls = ManualCameraControls()
    private var tokenCounter: Long = 0L
    private var stageStartedMs: Long = 0L
    private var flashActivatedMs: Long = 0L
    private var framesInCurrentStage: Int = 0
    private var sawAeTransitionAfterTrigger: Boolean = false
    private var sawExposureDropAfterTorch: Boolean = false
    private var initialTelemetry: Flash3ATelemetry = Flash3ATelemetry()
    private var lastDiagnostics: FlashCaptureDiagnostics = FlashCaptureDiagnostics()
    private val stateHistory = mutableListOf<String>()
    private val telemetryLog = mutableListOf<String>()
    private var lastLogged3ASignature: String = ""

    /** Latest completed or in-progress capture diagnostics snapshot. */
    val latestDiagnostics: FlashCaptureDiagnostics
        get() = lastDiagnostics

    /** True whenever a capture sequence (metering, capturing, or processing) is active. */
    val isBusy: Boolean
        get() = state != FlashCaptureState.IDLE

    /**
     * Starts a new capture sequence. Returns `null` if a capture is already in progress
     * (prevents duplicate/overlapping captures from rapid shutter presses).
     */
    fun beginCapture(
        flashMode: CameraFlashMode,
        capabilities: LensCapabilities,
        manualControls: ManualCameraControls,
        latestPreviewTelemetry: Flash3ATelemetry,
        allowContinuousTorchCapture: Boolean = true
    ): FlashSyncDirective? {
        if (state != FlashCaptureState.IDLE) {
            return null
        }

        val now = clockMs()
        val token = ++tokenCounter
        activeToken = token
        activeFlashMode = flashMode
        activeCapabilities = capabilities
        activeManualControls = manualControls
        initialTelemetry = latestPreviewTelemetry
        framesInCurrentStage = 0
        sawAeTransitionAfterTrigger = false
        sawExposureDropAfterTorch = false
        isContinuousIlluminationActive = false
        isScreenFlashActive = false
        stateHistory.clear()
        telemetryLog.clear()
        lastLogged3ASignature = ""

        val strategy = selectStrategy(
            flashMode = flashMode,
            capabilities = capabilities,
            manualControls = manualControls,
            latestPreviewTelemetry = latestPreviewTelemetry,
            allowContinuousTorchCapture = allowContinuousTorchCapture
        )
        activeStrategy = strategy

        lastDiagnostics = FlashCaptureDiagnostics(
            captureToken = token,
            flashMode = flashMode,
            strategy = strategy,
            activePhysicalCameraId = latestPreviewTelemetry.activePhysicalCameraId,
            shutterPressElapsedMs = now,
            initialIso = latestPreviewTelemetry.iso,
            initialExposureTimeNs = latestPreviewTelemetry.exposureTimeNs
        )

        transitionTo(FlashCaptureState.SHUTTER_REQUESTED, now)

        return when (strategy) {
            FlashExecutionStrategy.NO_FLASH -> {
                transitionTo(FlashCaptureState.CAPTURING, now)
                lastDiagnostics = lastDiagnostics.copy(
                    stillCaptureRequestElapsedMs = now,
                    stateHistory = stateHistory.toList()
                )
                FlashSyncDirective.SubmitStillCapture(
                    token = token,
                    overrides = buildStillCaptureOverrides(strategy, flashMode, capabilities, manualControls),
                    lock3ABeforeStill = false
                )
            }

            FlashExecutionStrategy.CONTINUOUS_TORCH_METERING,
            FlashExecutionStrategy.MANUAL_PRO_TORCH_ASSIST -> {
                transitionTo(FlashCaptureState.FLASH_INITIALIZING, now)
                isContinuousIlluminationActive = true
                flashActivatedMs = now
                lastDiagnostics = lastDiagnostics.copy(
                    flashActivatedElapsedMs = now,
                    stateHistory = stateHistory.toList()
                )
                FlashSyncDirective.ApplyIlluminationPreview(
                    token = token,
                    overrides = buildPreviewIlluminationOverrides(strategy, flashMode, capabilities, manualControls),
                    enableScreenFlash = false
                )
            }

            FlashExecutionStrategy.SCREEN_FLASH_EXTERNAL_AE -> {
                transitionTo(FlashCaptureState.FLASH_INITIALIZING, now)
                isContinuousIlluminationActive = true
                isScreenFlashActive = true
                flashActivatedMs = now
                lastDiagnostics = lastDiagnostics.copy(
                    flashActivatedElapsedMs = now,
                    stateHistory = stateHistory.toList()
                )
                FlashSyncDirective.ApplyIlluminationPreview(
                    token = token,
                    overrides = buildPreviewIlluminationOverrides(strategy, flashMode, capabilities, manualControls),
                    enableScreenFlash = true
                )
            }

            FlashExecutionStrategy.NATIVE_AE_PRECAPTURE_FLASH -> {
                transitionTo(FlashCaptureState.FLASH_METERING, now)
                isContinuousIlluminationActive = true
                flashActivatedMs = now
                lastDiagnostics = lastDiagnostics.copy(
                    flashActivatedElapsedMs = now,
                    aePrecaptureTriggerElapsedMs = now,
                    stateHistory = stateHistory.toList()
                )
                FlashSyncDirective.TriggerPrecaptureMetering(
                    token = token,
                    overrides = buildPreviewIlluminationOverrides(strategy, flashMode, capabilities, manualControls),
                    triggerAf = shouldTriggerAf(capabilities, manualControls)
                )
            }
        }
    }

    /**
     * Feeds every repeating preview [CaptureResult] telemetry frame into the state machine.
     * Drives torch-ignition confirmation, AE precapture triggering, and real 3A convergence checks.
     */
    fun onPreviewFrameTelemetry(token: Long, telemetry: Flash3ATelemetry): FlashSyncDirective {
        if (token != activeToken || state == FlashCaptureState.IDLE) {
            return FlashSyncDirective.None
        }

        val now = clockMs()
        recordTelemetryChange(telemetry, now)

        // Emergency safety cap against any stuck illumination state
        if (isContinuousIlluminationActive &&
            state in setOf(
                FlashCaptureState.FLASH_INITIALIZING,
                FlashCaptureState.FLASH_METERING,
                FlashCaptureState.WAITING_FOR_CAMERA_READY
            ) &&
            (now - flashActivatedMs) >= EMERGENCY_FLASH_MAX_DURATION_MS
        ) {
            return abortInternal("Flash metering exceeded safety timeout.", now)
        }

        when (state) {
            FlashCaptureState.FLASH_INITIALIZING -> {
                framesInCurrentStage++
                val elapsed = now - stageStartedMs
                val ignitionReady = when (activeStrategy) {
                    FlashExecutionStrategy.CONTINUOUS_TORCH_METERING -> {
                        telemetry.flashState == CaptureResult.FLASH_STATE_FIRED ||
                            (framesInCurrentStage >= MIN_IGNITION_FRAMES && elapsed >= TORCH_IGNITION_TIMEOUT_MS)
                    }

                    FlashExecutionStrategy.MANUAL_PRO_TORCH_ASSIST -> {
                        telemetry.flashState == CaptureResult.FLASH_STATE_FIRED && elapsed >= MANUAL_PRO_TORCH_SETTLE_MS ||
                            (framesInCurrentStage >= MIN_IGNITION_FRAMES && elapsed >= TORCH_IGNITION_TIMEOUT_MS)
                    }

                    FlashExecutionStrategy.SCREEN_FLASH_EXTERNAL_AE -> {
                        // Allow display brightness + white overlay to actually illuminate the face
                        elapsed >= SCREEN_FLASH_RAMP_MS && framesInCurrentStage >= MIN_IGNITION_FRAMES
                    }

                    else -> true
                }

                if (!ignitionReady) return FlashSyncDirective.None

                // In PRO manual exposure mode, AE is OFF so skip AE precapture and capture once torch is steady
                if (activeStrategy == FlashExecutionStrategy.MANUAL_PRO_TORCH_ASSIST) {
                    return advanceToCapturing(now, telemetry, lock3A = false)
                }

                transitionTo(FlashCaptureState.FLASH_METERING, now)
                lastDiagnostics = lastDiagnostics.copy(
                    aePrecaptureTriggerElapsedMs = now,
                    stateHistory = stateHistory.toList()
                )
                return FlashSyncDirective.TriggerPrecaptureMetering(
                    token = activeToken,
                    overrides = buildPreviewIlluminationOverrides(
                        activeStrategy,
                        activeFlashMode,
                        activeCapabilities,
                        activeManualControls
                    ),
                    triggerAf = shouldTriggerAf(activeCapabilities, activeManualControls)
                )
            }

            FlashCaptureState.FLASH_METERING -> {
                // Wait for precapture trigger acknowledgment or transition automatically on first frame
                transitionTo(FlashCaptureState.WAITING_FOR_CAMERA_READY, now)
                return evaluateMeteringConvergence(telemetry, now)
            }

            FlashCaptureState.WAITING_FOR_CAMERA_READY -> {
                return evaluateMeteringConvergence(telemetry, now)
            }

            else -> return FlashSyncDirective.None
        }
    }

    /**
     * Called once the one-shot AE precapture trigger request has been processed by the HAL.
     */
    fun onPrecaptureTriggerSubmitted(token: Long) {
        if (token != activeToken) return
        if (state == FlashCaptureState.FLASH_METERING) {
            transitionTo(FlashCaptureState.WAITING_FOR_CAMERA_READY, clockMs())
        }
    }

    /**
     * Periodic timeout evaluation (called by a bounded Handler runnable) so convergence never hangs
     * even if a buggy OEM HAL pauses preview callbacks during precapture.
     */
    fun evaluateTimeout(token: Long): FlashSyncDirective {
        if (token != activeToken || state == FlashCaptureState.IDLE) {
            return FlashSyncDirective.None
        }
        val now = clockMs()
        return when (state) {
            FlashCaptureState.FLASH_INITIALIZING -> {
                if ((now - stageStartedMs) >= TORCH_IGNITION_TIMEOUT_MS) {
                    if (activeStrategy == FlashExecutionStrategy.MANUAL_PRO_TORCH_ASSIST) {
                        advanceToCapturing(now, initialTelemetry, lock3A = false)
                    } else {
                        transitionTo(FlashCaptureState.FLASH_METERING, now)
                        lastDiagnostics = lastDiagnostics.copy(
                            aePrecaptureTriggerElapsedMs = now,
                            stateHistory = stateHistory.toList()
                        )
                        FlashSyncDirective.TriggerPrecaptureMetering(
                            token = activeToken,
                            overrides = buildPreviewIlluminationOverrides(
                                activeStrategy,
                                activeFlashMode,
                                activeCapabilities,
                                activeManualControls
                            ),
                            triggerAf = shouldTriggerAf(activeCapabilities, activeManualControls)
                        )
                    }
                } else {
                    FlashSyncDirective.None
                }
            }

            FlashCaptureState.FLASH_METERING,
            FlashCaptureState.WAITING_FOR_CAMERA_READY -> {
                if ((now - flashActivatedMs) >= METERING_HARD_TIMEOUT_MS) {
                    advanceToCapturing(
                        now = now,
                        telemetry = Flash3ATelemetry(
                            iso = lastDiagnostics.meteredIso ?: initialTelemetry.iso,
                            exposureTimeNs = lastDiagnostics.meteredExposureTimeNs ?: initialTelemetry.exposureTimeNs,
                            activePhysicalCameraId = lastDiagnostics.activePhysicalCameraId
                        ),
                        lock3A = shouldLock3AForStill(activeStrategy, activeCapabilities)
                    )
                } else {
                    FlashSyncDirective.None
                }
            }

            FlashCaptureState.CAPTURING -> {
                if (isContinuousIlluminationActive && (now - flashActivatedMs) >= EMERGENCY_FLASH_MAX_DURATION_MS) {
                    abortInternal("Flash capture safety watchdog triggered.", now)
                } else {
                    FlashSyncDirective.None
                }
            }

            else -> FlashSyncDirective.None
        }
    }

    /**
     * Called the instant Camera2's still capture `onCaptureCompleted` fires.
     * Immediately commands flash release BEFORE slow disk I/O or film grading!
     */
    fun onSensorCaptureCompleted(
        token: Long,
        resultTelemetry: Flash3ATelemetry
    ): FlashSyncDirective {
        if (token != activeToken) return FlashSyncDirective.None
        if (state != FlashCaptureState.CAPTURING) return FlashSyncDirective.None

        val now = clockMs()
        transitionTo(FlashCaptureState.CAPTURE_COMPLETED, now)

        val hadFlash = isContinuousIlluminationActive
        val hadScreenFlash = isScreenFlashActive
        val hadTriggers = activeStrategy != FlashExecutionStrategy.NO_FLASH &&
            activeStrategy != FlashExecutionStrategy.MANUAL_PRO_TORCH_ASSIST

        lastDiagnostics = lastDiagnostics.copy(
            captureCompletedElapsedMs = now,
            sensorCaptureTimestampNs = resultTelemetry.sensorTimestampNs,
            capturedIso = resultTelemetry.iso,
            capturedExposureTimeNs = resultTelemetry.exposureTimeNs,
            capturedFlashState = resultTelemetry.flashState,
            activePhysicalCameraId = resultTelemetry.activePhysicalCameraId ?: lastDiagnostics.activePhysicalCameraId,
            stateHistory = stateHistory.toList()
        )

        isContinuousIlluminationActive = false
        isScreenFlashActive = false
        transitionTo(FlashCaptureState.FLASH_RELEASED, now)
        lastDiagnostics = lastDiagnostics.copy(
            flashDeactivatedElapsedMs = if (hadFlash) now else null,
            stateHistory = stateHistory.toList()
        )
        transitionTo(FlashCaptureState.IMAGE_PROCESSING, now)

        return if (hadFlash || hadScreenFlash || hadTriggers) {
            FlashSyncDirective.ReleaseFlashAndRestorePreview(
                token = token,
                disableScreenFlash = hadScreenFlash,
                cancelTriggers = hadTriggers
            )
        } else {
            FlashSyncDirective.None
        }
    }

    /**
     * Marks post-capture file finalization complete and resets the state machine to [FlashCaptureState.IDLE].
     */
    fun onImageProcessingFinished(token: Long) {
        if (token != activeToken) return
        val now = clockMs()
        val procStart = lastDiagnostics.captureCompletedElapsedMs ?: now
        lastDiagnostics = lastDiagnostics.copy(
            imageProcessingDurationMs = (now - procStart).coerceAtLeast(0L),
            stateHistory = stateHistory.toList()
        )
        isContinuousIlluminationActive = false
        isScreenFlashActive = false
        transitionTo(FlashCaptureState.IDLE, now)
    }

    /**
     * Handles capture failure, user cancellation, background suspend, or camera disconnect.
     * Guarantees flash resources are ALWAYS released and state returns cleanly to [FlashCaptureState.IDLE].
     */
    fun onErrorOrCancelled(reason: String, token: Long? = null): FlashSyncDirective {
        if (token != null && token != activeToken) return FlashSyncDirective.None
        if (state == FlashCaptureState.IDLE) return FlashSyncDirective.None
        return abortInternal(reason, clockMs())
    }

    private fun evaluateMeteringConvergence(
        telemetry: Flash3ATelemetry,
        now: Long
    ): FlashSyncDirective {
        framesInCurrentStage++
        val meteringElapsed = now - stageStartedMs
        val totalFlashElapsed = now - flashActivatedMs

        // Track active AE recalculation and exposure drops caused by the LED/screen light
        val ae = telemetry.aeState
        if (ae == CaptureResult.CONTROL_AE_STATE_SEARCHING ||
            ae == CaptureResult.CONTROL_AE_STATE_PRECAPTURE
        ) {
            sawAeTransitionAfterTrigger = true
        }

        val initIso = initialTelemetry.iso
        val curIso = telemetry.iso
        val initExp = initialTelemetry.exposureTimeNs
        val curExp = telemetry.exposureTimeNs
        if ((initIso != null && curIso != null && curIso <= (initIso * 0.85f).roundToInt()) ||
            (initExp != null && curExp != null && curExp <= (initExp * 0.85f).toLong())
        ) {
            sawExposureDropAfterTorch = true
        }

        lastDiagnostics = lastDiagnostics.copy(
            meteredIso = curIso ?: lastDiagnostics.meteredIso,
            meteredExposureTimeNs = curExp ?: lastDiagnostics.meteredExposureTimeNs,
            activePhysicalCameraId = telemetry.activePhysicalCameraId ?: lastDiagnostics.activePhysicalCameraId,
            meteringFrameCount = framesInCurrentStage
        )

        // Hard timeout: always proceed so capture never stalls on non-compliant HALs
        if (totalFlashElapsed >= METERING_HARD_TIMEOUT_MS) {
            return advanceToCapturing(
                now = now,
                telemetry = telemetry,
                lock3A = shouldLock3AForStill(activeStrategy, activeCapabilities)
            )
        }

        // Flush stale dark-room frames already queued in the sensor/ISP pipeline before judging convergence
        val minFramesReached = framesInCurrentStage >= MIN_TORCH_METERING_FRAMES
        val minSettleReached = totalFlashElapsed >= MIN_TORCH_SETTLE_MS
        if (!minFramesReached || !minSettleReached) {
            return FlashSyncDirective.None
        }

        val isAeConverged = when (activeStrategy) {
            FlashExecutionStrategy.NATIVE_AE_PRECAPTURE_FLASH -> {
                // Native precapture finishes when AE exits PRECAPTURE into CONVERGED, FLASH_REQUIRED, or LOCKED
                ae == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                    ae == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED ||
                    ae == CaptureResult.CONTROL_AE_STATE_LOCKED
            }

            else -> {
                // Under continuous torch / screen flash, wait for real CONVERGED or LOCKED
                ae == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                    ae == CaptureResult.CONTROL_AE_STATE_LOCKED
            }
        }

        val isAeAbsentLegacy = ae == null
        val aeReady = when {
            isAeAbsentLegacy -> {
                framesInCurrentStage >= LEGACY_NULL_3A_SETTLE_FRAMES &&
                    totalFlashElapsed >= LEGACY_NULL_3A_SETTLE_MS
            }

            !isAeConverged -> false

            // If we observed AE actively re-metering or dropping ISO/shutter under torch, trust convergence now
            sawAeTransitionAfterTrigger || sawExposureDropAfterTorch -> true

            // Otherwise (e.g., already-bright room or HAL skipped reporting SEARCHING), wait a brief
            // extra confirmation window so stale dark-room CONVERGED frames can never slip through
            else -> framesInCurrentStage >= MIN_ALREADY_CONVERGED_FRAMES &&
                totalFlashElapsed >= MIN_ALREADY_CONVERGED_MS
        }

        if (!aeReady) {
            return FlashSyncDirective.None
        }

        // Once AE is converged, check AWB & AF readiness (with soft timeout so slow AWB/AF cannot block forever)
        val awb = telemetry.awbState
        val awbReady = awb == null ||
            awb == CaptureResult.CONTROL_AWB_STATE_CONVERGED ||
            awb == CaptureResult.CONTROL_AWB_STATE_LOCKED ||
            meteringElapsed >= AWB_AF_SOFT_TIMEOUT_MS

        val af = telemetry.afState
        val afRequired = shouldTriggerAf(activeCapabilities, activeManualControls)
        val afReady = !afRequired ||
            af == null ||
            af == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
            af == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED ||
            af == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED ||
            af == CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED ||
            af == CaptureResult.CONTROL_AF_STATE_INACTIVE ||
            meteringElapsed >= AWB_AF_SOFT_TIMEOUT_MS

        if (awbReady && afReady) {
            return advanceToCapturing(
                now = now,
                telemetry = telemetry,
                lock3A = shouldLock3AForStill(activeStrategy, activeCapabilities)
            )
        }

        return FlashSyncDirective.None
    }

    private fun advanceToCapturing(
        now: Long,
        telemetry: Flash3ATelemetry,
        lock3A: Boolean
    ): FlashSyncDirective {
        transitionTo(FlashCaptureState.CAPTURING, now)
        lastDiagnostics = lastDiagnostics.copy(
            stillCaptureRequestElapsedMs = now,
            meteredIso = telemetry.iso ?: lastDiagnostics.meteredIso,
            meteredExposureTimeNs = telemetry.exposureTimeNs ?: lastDiagnostics.meteredExposureTimeNs,
            stateHistory = stateHistory.toList()
        )
        return FlashSyncDirective.SubmitStillCapture(
            token = activeToken,
            overrides = buildStillCaptureOverrides(
                strategy = activeStrategy,
                flashMode = activeFlashMode,
                capabilities = activeCapabilities,
                manualControls = activeManualControls,
                lock3A = lock3A
            ),
            lock3ABeforeStill = lock3A
        )
    }

    private fun abortInternal(reason: String, now: Long): FlashSyncDirective {
        val token = activeToken
        val hadFlash = isContinuousIlluminationActive
        val hadScreenFlash = isScreenFlashActive
        transitionTo(FlashCaptureState.ERROR_RECOVERY, now)
        isContinuousIlluminationActive = false
        isScreenFlashActive = false
        transitionTo(FlashCaptureState.FLASH_RELEASED, now)
        lastDiagnostics = lastDiagnostics.copy(
            flashDeactivatedElapsedMs = if (hadFlash) now else lastDiagnostics.flashDeactivatedElapsedMs,
            errorMessage = reason,
            stateHistory = stateHistory.toList()
        )
        transitionTo(FlashCaptureState.IDLE, now)
        return FlashSyncDirective.AbortCapture(
            token = token,
            reason = reason,
            disableScreenFlash = hadScreenFlash
        )
    }

    private fun transitionTo(next: FlashCaptureState, nowMs: Long) {
        state = next
        stageStartedMs = nowMs
        framesInCurrentStage = 0
        stateHistory.add("${next.name}@${nowMs - lastDiagnostics.shutterPressElapsedMs}ms")
        lastDiagnostics = lastDiagnostics.copy(stateHistory = stateHistory.toList())
    }

    private fun recordTelemetryChange(t: Flash3ATelemetry, nowMs: Long) {
        val sig = "ae=${t.aeState}/af=${t.afState}/awb=${t.awbState}/fl=${t.flashState}"
        val significantIsoChange = t.iso != null && lastDiagnostics.meteredIso != null &&
            abs(t.iso - lastDiagnostics.meteredIso!!) >= 100
        if (sig != lastLogged3ASignature || significantIsoChange) {
            lastLogged3ASignature = sig
            if (telemetryLog.size < MAX_TELEMETRY_LOG_ENTRIES) {
                telemetryLog.add(
                    "@${nowMs - lastDiagnostics.shutterPressElapsedMs}ms $sig iso=${t.iso} expMs=${t.exposureTimeNs?.div(1_000_000L)}"
                )
                lastDiagnostics = lastDiagnostics.copy(telemetryEvents = telemetryLog.toList())
            }
        }
    }

    private fun shouldTriggerAf(
        capabilities: LensCapabilities,
        controls: ManualCameraControls
    ): Boolean = capabilities.supportsAutofocus && controls.manualFocusNormalized == null

    private fun shouldLock3AForStill(
        strategy: FlashExecutionStrategy,
        capabilities: LensCapabilities
    ): Boolean = when (strategy) {
        FlashExecutionStrategy.CONTINUOUS_TORCH_METERING,
        FlashExecutionStrategy.SCREEN_FLASH_EXTERNAL_AE -> capabilities.supportsAeLock || capabilities.supportsAwbLock
        else -> false
    }

    private fun buildPreviewIlluminationOverrides(
        strategy: FlashExecutionStrategy,
        flashMode: CameraFlashMode,
        capabilities: LensCapabilities,
        manualControls: ManualCameraControls
    ): FlashRequestOverrides {
        val strength = selectBalancedFlashStrength(capabilities)
        return when (strategy) {
            FlashExecutionStrategy.CONTINUOUS_TORCH_METERING -> FlashRequestOverrides(
                aeMode = CameraMetadata.CONTROL_AE_MODE_ON,
                flashMode = CameraMetadata.FLASH_MODE_TORCH,
                aeLock = false,
                awbLock = false,
                flashStrengthLevel = strength,
                isManualExposure = false
            )

            FlashExecutionStrategy.MANUAL_PRO_TORCH_ASSIST -> FlashRequestOverrides(
                aeMode = CameraMetadata.CONTROL_AE_MODE_OFF,
                flashMode = CameraMetadata.FLASH_MODE_TORCH,
                aeLock = false,
                awbLock = false,
                flashStrengthLevel = strength,
                isManualExposure = true
            )

            FlashExecutionStrategy.NATIVE_AE_PRECAPTURE_FLASH -> {
                val aeMode = when {
                    flashMode == CameraFlashMode.AUTO && capabilities.supportsAutoFlashAeMode ->
                        CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
                    capabilities.supportsAlwaysFlashAeMode ->
                        CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                    else -> CameraMetadata.CONTROL_AE_MODE_ON
                }
                FlashRequestOverrides(
                    aeMode = aeMode,
                    flashMode = CameraMetadata.FLASH_MODE_OFF,
                    aeLock = false,
                    awbLock = false,
                    flashStrengthLevel = null,
                    isManualExposure = false
                )
            }

            FlashExecutionStrategy.SCREEN_FLASH_EXTERNAL_AE -> {
                val aeMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    capabilities.supportsExternalFlashAeMode
                ) {
                    CameraMetadata.CONTROL_AE_MODE_ON_EXTERNAL_FLASH
                } else {
                    CameraMetadata.CONTROL_AE_MODE_ON
                }
                FlashRequestOverrides(
                    aeMode = aeMode,
                    flashMode = CameraMetadata.FLASH_MODE_OFF,
                    aeLock = false,
                    awbLock = false,
                    flashStrengthLevel = null,
                    isManualExposure = manualControls.isManualExposureActive && capabilities.supportsManualSensor
                )
            }

            FlashExecutionStrategy.NO_FLASH -> FlashRequestOverrides(
                aeMode = if (manualControls.isManualExposureActive && capabilities.supportsManualSensor) {
                    CameraMetadata.CONTROL_AE_MODE_OFF
                } else {
                    CameraMetadata.CONTROL_AE_MODE_ON
                },
                flashMode = CameraMetadata.FLASH_MODE_OFF,
                isManualExposure = manualControls.isManualExposureActive && capabilities.supportsManualSensor
            )
        }
    }

    private fun buildStillCaptureOverrides(
        strategy: FlashExecutionStrategy,
        flashMode: CameraFlashMode,
        capabilities: LensCapabilities,
        manualControls: ManualCameraControls,
        lock3A: Boolean = false
    ): FlashRequestOverrides {
        val strength = selectBalancedFlashStrength(capabilities)
        return when (strategy) {
            FlashExecutionStrategy.CONTINUOUS_TORCH_METERING -> FlashRequestOverrides(
                aeMode = CameraMetadata.CONTROL_AE_MODE_ON,
                flashMode = CameraMetadata.FLASH_MODE_TORCH,
                aeLock = lock3A && capabilities.supportsAeLock,
                awbLock = lock3A && capabilities.supportsAwbLock,
                flashStrengthLevel = strength,
                isManualExposure = false
            )

            FlashExecutionStrategy.MANUAL_PRO_TORCH_ASSIST -> FlashRequestOverrides(
                aeMode = CameraMetadata.CONTROL_AE_MODE_OFF,
                flashMode = CameraMetadata.FLASH_MODE_TORCH,
                aeLock = false,
                awbLock = false,
                flashStrengthLevel = strength,
                isManualExposure = true
            )

            FlashExecutionStrategy.NATIVE_AE_PRECAPTURE_FLASH -> {
                val aeMode = when {
                    flashMode == CameraFlashMode.AUTO && capabilities.supportsAutoFlashAeMode ->
                        CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
                    capabilities.supportsAlwaysFlashAeMode ->
                        CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                    else -> CameraMetadata.CONTROL_AE_MODE_ON
                }
                FlashRequestOverrides(
                    aeMode = aeMode,
                    flashMode = CameraMetadata.FLASH_MODE_OFF,
                    aeLock = false,
                    awbLock = false,
                    flashStrengthLevel = null,
                    isManualExposure = false
                )
            }

            FlashExecutionStrategy.SCREEN_FLASH_EXTERNAL_AE -> {
                val aeMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    capabilities.supportsExternalFlashAeMode
                ) {
                    CameraMetadata.CONTROL_AE_MODE_ON_EXTERNAL_FLASH
                } else {
                    CameraMetadata.CONTROL_AE_MODE_ON
                }
                FlashRequestOverrides(
                    aeMode = aeMode,
                    flashMode = CameraMetadata.FLASH_MODE_OFF,
                    aeLock = lock3A && capabilities.supportsAeLock,
                    awbLock = lock3A && capabilities.supportsAwbLock,
                    flashStrengthLevel = null,
                    isManualExposure = manualControls.isManualExposureActive && capabilities.supportsManualSensor
                )
            }

            FlashExecutionStrategy.NO_FLASH -> FlashRequestOverrides(
                aeMode = if (manualControls.isManualExposureActive && capabilities.supportsManualSensor) {
                    CameraMetadata.CONTROL_AE_MODE_OFF
                } else {
                    CameraMetadata.CONTROL_AE_MODE_ON
                },
                flashMode = CameraMetadata.FLASH_MODE_OFF,
                aeLock = false,
                awbLock = false,
                flashStrengthLevel = null,
                isManualExposure = manualControls.isManualExposureActive && capabilities.supportsManualSensor
            )
        }
    }
}
