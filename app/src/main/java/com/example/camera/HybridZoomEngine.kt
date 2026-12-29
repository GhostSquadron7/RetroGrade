package com.example.camera

import android.graphics.Rect
import android.os.Build
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Mutually exclusive Camera2 zoom execution plan.
 * Guarantees that `CONTROL_ZOOM_RATIO` and `SCALER_CROP_REGION` are NEVER applied together
 * on the same request (preventing accidental double magnification).
 */
sealed interface ZoomControlPlan {
    /** Native 1.0× sensor field of view without digital magnification. */
    data object NativeUnzoomed : ZoomControlPlan

    /** API 30+ hardware zoom ratio via `CaptureRequest.CONTROL_ZOOM_RATIO` (no `SCALER_CROP_REGION` crop). */
    data class ControlZoomRatio(val ratio: Float) : ZoomControlPlan

    /** Fallback centered crop via `CaptureRequest.SCALER_CROP_REGION` (no `CONTROL_ZOOM_RATIO`). */
    data class ScalerCropRegion(val cropRect: Rect, val effectiveZoom: Float) : ZoomControlPlan
}

/**
 * Universal Optical-First Hybrid Zoom Engine.
 *
 * Computes real per-facing zoom bounds strictly from Camera2 hardware metadata (never hardcoded
 * device names, camera IDs, or arbitrary zoom ceilings), intelligently selects the optimal physical
 * sensor for any requested magnification with anti-oscillation hysteresis and low-light / close-focus
 * awareness, and enforces mutually exclusive `CONTROL_ZOOM_RATIO` vs `SCALER_CROP_REGION` execution.
 */
object HybridZoomEngine {

    /**
     * Maximum permitted overall magnification relative to the primary 1× camera across
     * all cameras (front & rear), optical/hybrid/digital zoom paths, and UI controls.
     */
    const val MAX_OVERALL_ZOOM: Float = 10f

    private const val HYSTERESIS_BAND_FRACTION = 0.08f
    private const val MIN_ADAPTIVE_HYSTERESIS = 0.065f
    private const val MAX_ADAPTIVE_HYSTERESIS = 0.125f
    private const val OPTICAL_MATCH_TOLERANCE = 0.045f

    /**
     * Short anti-oscillation cooldown between automatic physical sensor switches during continuous
     * pinch/slider gestures. Deliberate quick-stop jumps bypass this cooldown immediately.
     */
    const val LENS_SWITCH_COOLDOWN_MS: Long = 320L

    /**
     * Computes a device-adaptive hysteresis band around an optical switch boundary based on the
     * ratio between adjacent native optical focal lengths (no hardcoded OEM assumptions).
     */
    fun computeAdaptiveHysteresisBand(
        lowerOpticalMag: Float,
        upperOpticalMag: Float
    ): Float {
        val lo = lowerOpticalMag.coerceAtLeast(0.25f)
        val hi = upperOpticalMag.coerceAtLeast(lo)
        val stepRatio = hi / lo
        return when {
            stepRatio <= 1.6f -> MIN_ADAPTIVE_HYSTERESIS
            stepRatio <= 2.3f -> HYSTERESIS_BAND_FRACTION
            stepRatio <= 3.5f -> 0.10f
            else -> MAX_ADAPTIVE_HYSTERESIS
        }
    }

    /**
     * Clamps any requested or restored overall magnification safely into
     * `[minZoom, min(maxZoom, MAX_OVERALL_ZOOM)]`.
     */
    fun clampOverallZoom(zoom: Float, minZoom: Float = 1f, maxZoom: Float = MAX_OVERALL_ZOOM): Float {
        val safeMin = minZoom.takeIf { it.isFinite() && it >= 0.25f } ?: 1f
        val safeMax = maxZoom.takeIf { it.isFinite() }
            ?.coerceIn(safeMin, MAX_OVERALL_ZOOM)
            ?: MAX_OVERALL_ZOOM.coerceAtLeast(safeMin)
        val safeZoom = zoom.takeIf { it.isFinite() && it > 0f } ?: 1f
        return safeZoom.coerceIn(safeMin, safeMax)
    }

    /**
     * Computes the maximum sensor-relative zoom permitted for [lens] without exceeding
     * [MAX_OVERALL_ZOOM] relative to the primary 1× camera.
     */
    fun maxPermittedSensorRelativeZoom(lens: PhysicalCameraLens): Float {
        val opticalMag = lens.opticalMagnification.takeIf { it.isFinite() && it >= 0.25f } ?: 1f
        val overallCapRelative = (MAX_OVERALL_ZOOM / opticalMag).coerceAtLeast(1f)
        val hardwareMax = lens.capabilities.effectiveMaxSensorZoom.coerceAtLeast(1f)
        return minOf(hardwareMax, overallCapRelative).coerceAtLeast(1f)
    }

    /**
     * Computes the true public Camera2 zoom range `[minZoom, maxZoom]` independently for [facing].
     * Rear camera limits never leak onto front cameras, and vice-versa.
     */
    fun computeZoomRange(
        profile: DeviceHardwareProfile,
        facing: CameraFacingKind,
        zoomMode: CameraZoomMode,
        restrictedLensIds: Set<String> = emptySet()
    ): ZoomRangeSummary {
        val lenses = profile.verifiedLensesForFacing(facing)
            .filter { it.id !in restrictedLensIds }
        if (lenses.isEmpty()) {
            return ZoomRangeSummary(
                minZoom = 1f,
                maxZoom = 1f,
                maxHardwareDigitalZoom = 1f,
                supportsContinuousZoom = false,
                hasMultipleOpticalLenses = false
            )
        }

        val zoomCapableLenses = lenses.filter {
            it.lensType != LensType.MACRO && it.lensType != LensType.MONOCHROME
        }.ifEmpty { lenses }

        val minOptical = zoomCapableLenses.minOf { lens ->
            if (lens.isVariableOpticalZoom && lens.primaryFocalLengthMm > 0.1f) {
                (lens.opticalMagnification * (lens.minOpticalFocalLengthMm / lens.primaryFocalLengthMm))
                    .coerceAtLeast(0.25f)
            } else {
                lens.opticalMagnification.coerceAtLeast(0.25f)
            }
        }.coerceAtMost(MAX_OVERALL_ZOOM)
        val maxOptical = zoomCapableLenses.maxOf { lens ->
            if (lens.isVariableOpticalZoom && lens.primaryFocalLengthMm > 0.1f) {
                (lens.opticalMagnification * (lens.maxOpticalFocalLengthMm / lens.primaryFocalLengthMm))
                    .coerceAtLeast(1f)
            } else {
                lens.opticalMagnification.coerceAtLeast(1f)
            }
        }.coerceAtMost(MAX_OVERALL_ZOOM)

        val distinctOpticalStops = zoomCapableLenses.map {
            OpticalCalibrationMath.snapDisplayMagnification(it.opticalMagnification)
        }.distinct().size > 1

        if (zoomMode == CameraZoomMode.OPTICAL_ONLY) {
            val hasVariable = zoomCapableLenses.any { it.isVariableOpticalZoom }
            return ZoomRangeSummary(
                minZoom = minOptical,
                maxZoom = maxOptical.coerceAtLeast(minOptical).coerceAtMost(MAX_OVERALL_ZOOM),
                maxHardwareDigitalZoom = 1f,
                supportsContinuousZoom = hasVariable,
                hasMultipleOpticalLenses = distinctOpticalStops
            )
        }

        // SMART_HYBRID: derive true min & max strictly from public Camera2 hardware limits for this facing,
        // capped at RetroGrade's maximum overall magnification (10×) without artificially extending weaker devices.
        val logicalForFacing = profile.logicalMappingForFacing(facing)
        val logicalMin = logicalForFacing?.minZoomRatio?.takeIf { it.isFinite() && it >= 0.25f }
        val logicalMax = logicalForFacing?.maxZoomRatio?.takeIf { it.isFinite() && it >= 1f }
        val logicalDigitalMax = logicalForFacing?.maxDigitalZoom?.takeIf { it.isFinite() && it >= 1f } ?: 1f

        var computedMin = minOptical
        if (logicalMin != null && logicalMin < computedMin &&
            lenses.any { it.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED }
        ) {
            computedMin = logicalMin
        }
        computedMin = computedMin.coerceAtMost(MAX_OVERALL_ZOOM)

        val maxFromPhysicalLenses = zoomCapableLenses.maxOf { lens ->
            when (lens.routingMode) {
                CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED -> {
                    maxOf(
                        lens.capabilities.effectiveMaxSensorZoom,
                        logicalMax ?: 1f,
                        lens.opticalMagnification
                    )
                }
                else -> {
                    val lensMaxZoom = lens.capabilities.effectiveMaxSensorZoom.coerceAtLeast(1f)
                    val variableBoost = if (lens.isVariableOpticalZoom && lens.primaryFocalLengthMm > 0.1f) {
                        (lens.maxOpticalFocalLengthMm / lens.primaryFocalLengthMm).coerceAtLeast(1f)
                    } else {
                        1f
                    }
                    lens.opticalMagnification * variableBoost * lensMaxZoom
                }
            }
        }

        val maxFromLogical = when {
            lenses.any { it.isLogicalSubCamera || it.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED } -> {
                maxOf(logicalMax ?: 1f, logicalDigitalMax)
            }
            else -> 1f
        }

        val computedMax = maxOf(maxOptical, maxFromPhysicalLenses, maxFromLogical, computedMin)
            .coerceIn(computedMin.coerceAtLeast(1f), MAX_OVERALL_ZOOM)

        val maxHardwareDigital = maxOf(
            zoomCapableLenses.maxOf { it.capabilities.effectiveMaxSensorZoom },
            logicalMax ?: 1f,
            logicalDigitalMax
        ).coerceIn(1f, MAX_OVERALL_ZOOM)

        return ZoomRangeSummary(
            minZoom = computedMin,
            maxZoom = computedMax,
            maxHardwareDigitalZoom = maxHardwareDigital,
            supportsContinuousZoom = computedMax > computedMin + 0.05f,
            hasMultipleOpticalLenses = distinctOpticalStops
        )
    }

    /**
     * Generates clean, dynamically adapted quick-tap zoom stops strictly valid for [facing] and [zoomMode].
     * Never exposes rear zoom options on front cameras or zooms beyond hardware limits.
     */
    fun buildZoomStops(
        profile: DeviceHardwareProfile,
        facing: CameraFacingKind,
        zoomMode: CameraZoomMode,
        restrictedLensIds: Set<String> = emptySet()
    ): List<ZoomStopOption> {
        val lenses = profile.verifiedLensesForFacing(facing)
            .filter { it.id !in restrictedLensIds }
        if (lenses.isEmpty()) return emptyList()

        val primaryEqMm = resolvePrimaryEquivalentFocalMm(lenses)
        val range = computeZoomRange(profile, facing, zoomMode, restrictedLensIds)

        // 1. Always start with every verified native optical lens within the permitted <= 10× range
        val stops = mutableListOf<ZoomStopOption>()
        lenses.forEach { lens ->
            val snappedMag = OpticalCalibrationMath.snapDisplayMagnification(lens.opticalMagnification)
            val isSpecialLens = lens.lensType == LensType.MACRO || lens.lensType == LensType.MONOCHROME
            if (!isSpecialLens && snappedMag > MAX_OVERALL_ZOOM + 0.01f) return@forEach
            stops += ZoomStopOption(
                id = "optical_${lens.id}",
                magnification = snappedMag.coerceAtMost(MAX_OVERALL_ZOOM),
                magnificationLabel = lens.magnificationLabel,
                focalLengthLabel = lens.focalLengthLabel,
                kind = ActiveZoomKind.OPTICAL,
                nativeLensId = lens.id,
                isOpticalNative = true
            )
        }

        if (zoomMode == CameraZoomMode.OPTICAL_ONLY || !range.supportsContinuousZoom) {
            return stops
        }

        // 2. Add practical supported intermediate / extended hybrid & digital stops strictly within [minZoom, min(maxZoom, 10×)]
        val effectiveRangeMax = range.maxZoom.coerceAtMost(MAX_OVERALL_ZOOM)
        val zoomCandidates = if (facing == CameraFacingKind.FRONT && effectiveRangeMax < 2.95f) {
            listOf(1.5f, 2f)
        } else {
            listOf(2f, 3f, 6f, 8f)
        }

        val existingOpticalMags = lenses
            .filter { it.lensType != LensType.MACRO && it.lensType != LensType.MONOCHROME }
            .map { OpticalCalibrationMath.snapDisplayMagnification(it.opticalMagnification) }

        val maxExtraDigitalStops = 4
        val addedExtras = mutableListOf<ZoomStopOption>()

        for (candidate in zoomCandidates) {
            if (candidate > MAX_OVERALL_ZOOM + 0.01f) continue
            if (candidate < range.minZoom - 0.01f || candidate > effectiveRangeMax + 0.01f) continue
            val isTooCloseToOptical = existingOpticalMags.any { opt ->
                abs(candidate - opt) / opt.coerceAtLeast(0.5f) < 0.18f
            }
            if (isTooCloseToOptical) continue

            // Classify honestly: HYBRID if served by a telephoto/ultrawide + digital crop, DIGITAL if single/primary crop
            val decision = selectSensorAndZoom(
                requestedZoom = candidate,
                profile = profile,
                facing = facing,
                zoomMode = zoomMode,
                currentLens = null,
                currentZoom = 1f,
                sceneTelemetry = SceneTelemetrySnapshot(),
                restrictedLensIds = restrictedLensIds
            )
            val kind = decision?.activeZoomKind ?: ActiveZoomKind.DIGITAL
            val eqMm = decision?.effectiveEquivalentFocalMm
                ?: primaryEqMm?.let { it * candidate }
            val focalLabel = formatFocalLengthLabel(
                effectiveEqMm = eqMm,
                isNativeOptical = false
            )
            addedExtras += ZoomStopOption(
                id = "zoom_${candidate.toString().replace('.', '_')}",
                magnification = candidate,
                magnificationLabel = OpticalCalibrationMath.formatMagnification(candidate),
                focalLengthLabel = focalLabel,
                kind = kind,
                nativeLensId = null,
                isOpticalNative = false
            )
        }

        // Keep the quick bar tidy (avoid 10+ tiny pills) while ensuring useful stops like 2× and upper range (6×, 8×) are reachable
        val curatedExtras = selectTidyExtraStops(addedExtras, maxExtraDigitalStops)

        // Separate special-purpose Macro/Mono lenses at the end so numeric zoom ratios stay cleanly ordered
        val specialStops = stops.filter { stop ->
            val lens = lenses.firstOrNull { it.id == stop.nativeLensId }
            lens?.lensType == LensType.MACRO || lens?.lensType == LensType.MONOCHROME
        }
        val numericStops = (stops.filterNot { it in specialStops } + curatedExtras)
            .sortedBy { it.magnification }

        return numericStops + specialStops
    }

    private fun selectTidyExtraStops(
        candidates: List<ZoomStopOption>,
        maxCount: Int
    ): List<ZoomStopOption> {
        if (candidates.size <= maxCount) return candidates
        val selected = mutableListOf<ZoomStopOption>()
        // Always prioritize 2x (portrait/medium crop) when present
        candidates.firstOrNull { abs(it.magnification - 2f) < 0.05f }?.let { selected += it }
        // Prioritize 8x or highest available milestone for extended zoom
        val remaining = candidates.filterNot { it in selected }
        if (remaining.isNotEmpty() && selected.size < maxCount) {
            val midIdx = remaining.size / 2
            selected += remaining[midIdx]
        }
        if (remaining.size > 1 && selected.size < maxCount) {
            val top = remaining.last()
            if (top !in selected) selected += top
        }
        return selected.sortedBy { it.magnification }.take(maxCount)
    }

    /**
     * Intelligent Optical-First Sensor & Zoom Selector.
     *
     * Evaluates optical magnification match, sensor resolution, sensor physical size, aperture,
     * OIS/EIS, autofocus, effective digital crop, live low-light exposure/ISO telemetry, close-focus
     * distance constraints, and switching hysteresis to choose the highest-detail sensor cleanly.
     */
    fun selectSensorAndZoom(
        requestedZoom: Float,
        profile: DeviceHardwareProfile,
        facing: CameraFacingKind,
        zoomMode: CameraZoomMode,
        currentLens: PhysicalCameraLens?,
        currentZoom: Float,
        sceneTelemetry: SceneTelemetrySnapshot = SceneTelemetrySnapshot(),
        restrictedLensIds: Set<String> = emptySet(),
        msSinceLastLensSwitch: Long = Long.MAX_VALUE
    ): HybridZoomDecision? {
        val lenses = profile.verifiedLensesForFacing(facing)
            .filter { it.id !in restrictedLensIds }
        if (lenses.isEmpty()) return null

        val range = computeZoomRange(profile, facing, zoomMode, restrictedLensIds)
        val effectiveMaxOverall = range.maxZoom.coerceAtMost(MAX_OVERALL_ZOOM)
        val clampedOverall = clampOverallZoom(
            zoom = requestedZoom,
            minZoom = range.minZoom,
            maxZoom = effectiveMaxOverall
        )

        val primaryLens = lenses.firstOrNull { it.lensType == LensType.PRIMARY_WIDE }
            ?: lenses.minByOrNull { abs(it.opticalMagnification - 1f) }
            ?: lenses.first()
        val primaryEqMm = resolvePrimaryEquivalentFocalMm(lenses)

        // Filter out Macro/Mono and any >10× exotic lens from automatic continuous zoom selection
        val zoomCandidates = lenses.filter {
            it.lensType != LensType.MACRO &&
                it.lensType != LensType.MONOCHROME &&
                it.opticalMagnification <= MAX_OVERALL_ZOOM + 0.05f
        }.ifEmpty { lenses }

        if (zoomMode == CameraZoomMode.OPTICAL_ONLY) {
            val bestOptical = zoomCandidates.minByOrNull { abs(it.opticalMagnification - clampedOverall) }
                ?: primaryLens
            val effectiveOpticalMag = OpticalCalibrationMath.snapDisplayMagnification(bestOptical.opticalMagnification)
                .coerceAtMost(MAX_OVERALL_ZOOM)
            return HybridZoomDecision(
                requestedOverallZoom = effectiveOpticalMag,
                effectiveOverallZoom = effectiveOpticalMag,
                sensorRelativeZoom = 1f,
                selectedLens = bestOptical,
                useLogicalMultiCameraZoom = bestOptical.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED,
                activeZoomKind = ActiveZoomKind.OPTICAL,
                nativeOpticalFocalMm = bestOptical.equivalentFocalLengthMm,
                effectiveEquivalentFocalMm = bestOptical.equivalentFocalLengthMm,
                selectionReason = "Optical Only mode: locked to native ${bestOptical.summaryTitle}"
            )
        }

        // Close-up / macro focus optimization in SMART_HYBRID:
        // If the subject is closer than the primary wide lens can focus (measured via live diopter
        // telemetry) and the user is at wide-to-normal zoom, consider verified macro-capable lenses
        // (AF ultrawide with closer minimum focus distance or dedicated macro lens).
        val closeUpMacroCandidate = if (sceneTelemetry.isCloseFocus && clampedOverall in 0.5f..2.2f) {
            findBestCloseUpMacroLens(
                allLenses = lenses,
                primaryLens = primaryLens,
                sceneTelemetry = sceneTelemetry
            )
        } else {
            null
        }

        // Determine capable candidate sensors for the requested magnification
        val capable = buildList {
            zoomCandidates.forEach { lens ->
                if (canLensServeZoom(
                        lens = lens,
                        requestedZoom = clampedOverall,
                        profile = profile,
                        facing = facing,
                        isCurrentLens = currentLens?.id == lens.id
                    )
                ) {
                    add(lens)
                }
            }
            if (closeUpMacroCandidate != null && none { it.id == closeUpMacroCandidate.id }) {
                add(closeUpMacroCandidate)
            }
        }.ifEmpty { listOf(primaryLens) }

        val bestLens = if (closeUpMacroCandidate != null && closeUpMacroCandidate in capable &&
            shouldPreferCloseUpMacroLens(closeUpMacroCandidate, primaryLens, sceneTelemetry)
        ) {
            closeUpMacroCandidate
        } else {
            chooseBestQualityLens(
                candidates = capable,
                primaryLens = primaryLens,
                requestedZoom = clampedOverall,
                currentLens = currentLens?.takeIf { it.facing == facing && it in capable },
                currentZoom = currentZoom,
                sceneTelemetry = sceneTelemetry,
                msSinceLastLensSwitch = msSinceLastLensSwitch
            )
        }

        val useLogicalZoom = bestLens.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED
        val sensorRelativeZoom: Float
        val effectiveOverallZoom: Float

        if (useLogicalZoom) {
            val logicalRange = bestLens.capabilities.logicalZoomRatioRange
                ?: profile.logicalMappingForFacing(facing)?.let { map ->
                    if (map.minZoomRatio != null && map.maxZoomRatio != null) {
                        android.util.Range(map.minZoomRatio, map.maxZoomRatio)
                    } else null
                }
            val clampedLogical = if (logicalRange != null) {
                val cappedUpper = minOf(logicalRange.upper, MAX_OVERALL_ZOOM).coerceAtLeast(logicalRange.lower)
                clampedOverall.coerceIn(logicalRange.lower, cappedUpper)
            } else {
                clampedOverall.coerceIn(1f, MAX_OVERALL_ZOOM)
            }
            effectiveOverallZoom = clampedLogical.coerceAtMost(MAX_OVERALL_ZOOM)
            sensorRelativeZoom = (effectiveOverallZoom / bestLens.opticalMagnification.coerceAtLeast(0.25f))
                .coerceAtLeast(1f)
        } else {
            val opticalMag = bestLens.opticalMagnification.coerceAtLeast(0.25f)
            val rawRelative = clampedOverall / opticalMag
            val sensorMin = bestLens.capabilities.logicalZoomRatioRange?.lower
                ?.takeIf { it.isFinite() && it in 0.25f..1f } ?: 1f
            // Never allow telephoto sensor-relative digital zoom to exceed the overall 10× limit
            val sensorMax = maxPermittedSensorRelativeZoom(bestLens)
            sensorRelativeZoom = rawRelative.coerceIn(sensorMin, sensorMax)
            effectiveOverallZoom = (opticalMag * sensorRelativeZoom).coerceAtMost(MAX_OVERALL_ZOOM)
        }

        val isAtNativeOptical = abs(sensorRelativeZoom - 1f) <= OPTICAL_MATCH_TOLERANCE &&
            (!useLogicalZoom || abs(effectiveOverallZoom - bestLens.opticalMagnification) <= OPTICAL_MATCH_TOLERANCE * bestLens.opticalMagnification.coerceAtLeast(1f))

        val activeZoomKind = when {
            isAtNativeOptical -> ActiveZoomKind.OPTICAL
            useLogicalZoom -> ActiveZoomKind.HYBRID
            bestLens.opticalMagnification > 1.15f && sensorRelativeZoom > 1f + OPTICAL_MATCH_TOLERANCE -> ActiveZoomKind.HYBRID
            bestLens.opticalMagnification < 0.90f && sensorRelativeZoom > 1f + OPTICAL_MATCH_TOLERANCE -> ActiveZoomKind.HYBRID
            else -> ActiveZoomKind.DIGITAL
        }

        val nativeEqMm = bestLens.equivalentFocalLengthMm
        val effectiveEqMm = when {
            nativeEqMm != null -> nativeEqMm * sensorRelativeZoom
            primaryEqMm != null -> primaryEqMm * effectiveOverallZoom
            else -> null
        }

        val reason = buildSelectionReason(
            lens = bestLens,
            primaryLens = primaryLens,
            requestedZoom = clampedOverall,
            sensorRelativeZoom = sensorRelativeZoom,
            activeZoomKind = activeZoomKind,
            sceneTelemetry = sceneTelemetry
        )

        return HybridZoomDecision(
            requestedOverallZoom = clampedOverall,
            effectiveOverallZoom = effectiveOverallZoom,
            sensorRelativeZoom = sensorRelativeZoom,
            selectedLens = bestLens,
            useLogicalMultiCameraZoom = useLogicalZoom,
            activeZoomKind = activeZoomKind,
            nativeOpticalFocalMm = nativeEqMm,
            effectiveEquivalentFocalMm = effectiveEqMm,
            selectionReason = reason
        )
    }

    private fun canLensServeZoom(
        lens: PhysicalCameraLens,
        requestedZoom: Float,
        profile: DeviceHardwareProfile,
        facing: CameraFacingKind,
        isCurrentLens: Boolean = false
    ): Boolean {
        if (lens.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED) {
            val lr = lens.capabilities.logicalZoomRatioRange
                ?: profile.logicalMappingForFacing(facing)?.let { m ->
                    if (m.minZoomRatio != null && m.maxZoomRatio != null) {
                        android.util.Range(m.minZoomRatio, m.maxZoomRatio)
                    } else null
                }
            return if (lr != null) {
                requestedZoom in (lr.lower - 0.02f)..(lr.upper + 0.02f)
            } else {
                val lowerFraction = if (isCurrentLens) 1f - MAX_ADAPTIVE_HYSTERESIS - 0.005f else 0.94f
                requestedZoom >= lens.opticalMagnification * lowerFraction
            }
        }
        val lowerFraction = if (isCurrentLens) 1f - MAX_ADAPTIVE_HYSTERESIS - 0.005f else 0.96f
        val minZoomForLens = lens.opticalMagnification * lowerFraction
        val maxZoomForLens = lens.opticalMagnification * lens.capabilities.effectiveMaxSensorZoom * 1.02f
        return requestedZoom in minZoomForLens..maxZoomForLens
    }

    private fun chooseBestQualityLens(
        candidates: List<PhysicalCameraLens>,
        primaryLens: PhysicalCameraLens,
        requestedZoom: Float,
        currentLens: PhysicalCameraLens?,
        currentZoom: Float,
        sceneTelemetry: SceneTelemetrySnapshot,
        msSinceLastLensSwitch: Long = Long.MAX_VALUE
    ): PhysicalCameraLens {
        if (candidates.size == 1) return candidates.first()

        val isContinuousSmallStep = abs(requestedZoom - currentZoom) < 0.45f
        if (currentLens != null && isContinuousSmallStep) {
            val currentCrop = (requestedZoom / currentLens.opticalMagnification.coerceAtLeast(0.25f))
                .coerceAtLeast(1f)
            val currentPenalty = computeScenePenalty(currentLens, primaryLens, requestedZoom, sceneTelemetry)
            val currentCanLegallyCover = currentCrop <= maxPermittedSensorRelativeZoom(currentLens) + 0.01f &&
                requestedZoom >= currentLens.opticalMagnification * (1f - MAX_ADAPTIVE_HYSTERESIS)

            // 1. Short switching cooldown during continuous zoom prevents rapid back-and-forth sensor thrashing
            if (msSinceLastLensSwitch in 0 until LENS_SWITCH_COOLDOWN_MS &&
                currentCanLegallyCover &&
                currentPenalty > 0.7f
            ) {
                return currentLens
            }

            // 2. Adaptive optical boundary hysteresis scaled to the adjacent lens focal-length gap
            val nearestUpper = candidates
                .filter { it.id != currentLens.id && it.opticalMagnification > currentLens.opticalMagnification }
                .minByOrNull { it.opticalMagnification }
            val nearestLower = candidates
                .filter { it.id != currentLens.id && it.opticalMagnification < currentLens.opticalMagnification }
                .maxByOrNull { it.opticalMagnification }

            val upperBand = nearestUpper?.let {
                computeAdaptiveHysteresisBand(currentLens.opticalMagnification, it.opticalMagnification)
            } ?: HYSTERESIS_BAND_FRACTION
            val lowerBand = nearestLower?.let {
                computeAdaptiveHysteresisBand(it.opticalMagnification, currentLens.opticalMagnification)
            } ?: HYSTERESIS_BAND_FRACTION

            val zoomingOutPastOptical = requestedZoom < currentZoom &&
                requestedZoom >= currentLens.opticalMagnification * (1f - lowerBand)
            val zoomingInBelowNextThreshold = requestedZoom > currentZoom &&
                nearestUpper != null &&
                requestedZoom in (nearestUpper.opticalMagnification * (1f - upperBand))..(nearestUpper.opticalMagnification * (1f + upperBand * 0.55f))

            if ((zoomingOutPastOptical || zoomingInBelowNextThreshold) &&
                currentCrop <= currentLens.capabilities.effectiveMaxSensorZoom &&
                currentPenalty > 0.7f
            ) {
                return currentLens
            }
        }

        return candidates.maxByOrNull { lens ->
            scoreLensForZoom(
                lens = lens,
                primaryLens = primaryLens,
                requestedZoom = requestedZoom,
                isCurrentLens = currentLens?.id == lens.id,
                sceneTelemetry = sceneTelemetry
            )
        } ?: primaryLens
    }

    private fun findBestCloseUpMacroLens(
        allLenses: List<PhysicalCameraLens>,
        primaryLens: PhysicalCameraLens,
        sceneTelemetry: SceneTelemetrySnapshot
    ): PhysicalCameraLens? {
        val focusDiopters = sceneTelemetry.focusDistanceDiopters ?: return null
        val primaryMinFocus = primaryLens.capabilities.minFocusDistanceDiopters
        // Only engage macro optimization when subject distance genuinely approaches/exceeds primary close-focus limit
        if (primaryMinFocus <= 0f || focusDiopters < primaryMinFocus * 0.90f) {
            return null
        }

        // Prefer an AF-capable ultrawide with significantly closer focus distance (higher detail & brighter optics)
        val afUltrawideMacro = allLenses
            .filter {
                it.id != primaryLens.id &&
                    it.lensType == LensType.ULTRAWIDE &&
                    it.capabilities.supportsAutofocus &&
                    it.capabilities.minFocusDistanceDiopters > primaryMinFocus * 1.35f
            }
            .maxByOrNull { it.capabilities.minFocusDistanceDiopters }
        if (afUltrawideMacro != null) return afUltrawideMacro

        // Otherwise check for a verified dedicated macro lens with sufficient quality
        return allLenses
            .filter {
                it.id != primaryLens.id &&
                    it.lensType == LensType.MACRO &&
                    it.capabilities.minFocusDistanceDiopters > primaryMinFocus * 1.35f
            }
            .maxByOrNull { it.capabilities.maxJpegMegapixels }
    }

    private fun shouldPreferCloseUpMacroLens(
        macroCandidate: PhysicalCameraLens,
        primaryLens: PhysicalCameraLens,
        sceneTelemetry: SceneTelemetrySnapshot
    ): Boolean {
        val focusDiopters = sceneTelemetry.focusDistanceDiopters ?: return false
        val primaryMinFocus = primaryLens.capabilities.minFocusDistanceDiopters
        if (primaryMinFocus <= 0f) return false
        return focusDiopters >= primaryMinFocus * 0.94f &&
            macroCandidate.capabilities.minFocusDistanceDiopters > primaryMinFocus * 1.35f
    }

    private fun scoreLensForZoom(
        lens: PhysicalCameraLens,
        primaryLens: PhysicalCameraLens,
        requestedZoom: Float,
        isCurrentLens: Boolean,
        sceneTelemetry: SceneTelemetrySnapshot
    ): Double {
        val mag = lens.opticalMagnification.coerceAtLeast(0.25f)
        val crop = (requestedZoom / mag).coerceAtLeast(1f)

        // 1. Effective pixel detail retention after digital crop (strongest factor — natively optical-first!)
        val rawMp = lens.capabilities.maxJpegMegapixels.coerceAtLeast(4f).toDouble()
        val effectiveMp = rawMp / (crop.toDouble() * crop.toDouble())
        var score = effectiveMp * 10.0

        // 2. Native optical match bonus (avoids unnecessary cropping when a native lens matches requestedZoom)
        if (abs(requestedZoom - mag) / mag <= 0.06f) {
            score *= 1.35
        }

        // 3. Sensor physical size bonus (larger sensor = better SNR & dynamic range)
        val sensorBonus = sqrt(lens.sensorDiagonalMm.coerceIn(3f, 20f).toDouble()) / 2.8
        score *= (0.78 + sensorBonus * 0.35)

        // 4. Aperture light-gathering factor (brighter f/1.7 beats dim f/3.4)
        val aperture = lens.capabilities.maxAperture?.takeIf { it in 0.9f..8f } ?: 2.0f
        val apertureFactor = (2.0 / aperture.toDouble()).coerceIn(0.65, 1.35)
        score *= (0.75 + 0.25 * apertureFactor)

        // 5. Stabilization bonus (OIS/EIS is increasingly valuable at longer magnifications)
        if (lens.capabilities.supportsOis) {
            score *= if (requestedZoom >= 2.5f) 1.24 else 1.10
        } else if (lens.capabilities.supportsVideoStabilization) {
            score *= 1.05
        }

        // 6. Autofocus capability bonus
        if (lens.capabilities.supportsAutofocus) {
            score *= 1.12
        } else {
            score *= 0.85
        }

        // 7. Scene-aware quality penalties (low-light & close-focus fallback to primary wide)
        score *= computeScenePenalty(lens, primaryLens, requestedZoom, sceneTelemetry)

        // 8. Mild continuity preference (4%) for currently active lens to prevent micro-thrashing on ties
        if (isCurrentLens) {
            score *= 1.04
        }

        return score
    }

    private fun computeScenePenalty(
        lens: PhysicalCameraLens,
        primaryLens: PhysicalCameraLens,
        requestedZoom: Float,
        sceneTelemetry: SceneTelemetrySnapshot
    ): Double {
        var factor = 1.0
        val isTelephoto = lens.opticalMagnification > primaryLens.opticalMagnification * 1.35f

        // Low-light protection: dim small-sensor telephoto lenses degrade sharply in darkness.
        // Prefer brighter larger primary wide sensor for moderate zoom when primary can legally crop there.
        if (sceneTelemetry.isLowLight && isTelephoto) {
            val primaryCanCover = requestedZoom <= primaryLens.opticalMagnification *
                primaryLens.capabilities.effectiveMaxSensorZoom
            val isDimmerThanPrimary = (lens.capabilities.maxAperture ?: 2.4f) >=
                ((primaryLens.capabilities.maxAperture ?: 1.8f) + 0.5f)
            val isSmallerSensor = lens.sensorDiagonalMm > 0f && primaryLens.sensorDiagonalMm > 0f &&
                lens.sensorDiagonalMm < primaryLens.sensorDiagonalMm * 0.82f
            if (primaryCanCover && (isDimmerThanPrimary || isSmallerSensor) &&
                requestedZoom <= lens.opticalMagnification * 1.45f
            ) {
                factor *= 0.05
            }
        }

        // Close-focus protection: if current subject distance (diopters) exceeds what telephoto can focus on,
        // keep the closer-focusing sensor active so the photo stays sharp.
        val focusDiopters = sceneTelemetry.focusDistanceDiopters
        val lensMinFocus = lens.capabilities.minFocusDistanceDiopters
        if (sceneTelemetry.isCloseFocus && isTelephoto &&
            focusDiopters != null && lensMinFocus > 0f && focusDiopters > lensMinFocus * 0.92f
        ) {
            val primaryMinFocus = primaryLens.capabilities.minFocusDistanceDiopters
            if (primaryMinFocus == 0f || primaryMinFocus > lensMinFocus * 1.25f) {
                factor *= 0.015
            }
        }

        return factor
    }

    /**
     * Produces a mutually exclusive Camera2 zoom execution plan so `CONTROL_ZOOM_RATIO`
     * and `SCALER_CROP_REGION` are NEVER applied simultaneously.
     */
    fun buildZoomControlPlan(
        lens: PhysicalCameraLens,
        requestedOverallZoom: Float,
        sensorRelativeZoom: Float,
        useLogicalMultiCameraZoom: Boolean,
        zoomMode: CameraZoomMode,
        activeArraySize: Rect?,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): ZoomControlPlan {
        // Strict Optical Only mode: never apply digital crop; only allow native optical ratio on verified logical switching
        if (zoomMode == CameraZoomMode.OPTICAL_ONLY) {
            if (lens.routingMode == CameraRoutingMode.LOGICAL_ZOOM_RATIO_VERIFIED &&
                sdkInt >= Build.VERSION_CODES.R
            ) {
                val targetRatio = lens.logicalZoomRatioTarget?.coerceAtMost(MAX_OVERALL_ZOOM)
                    ?: return ZoomControlPlan.NativeUnzoomed
                return ZoomControlPlan.ControlZoomRatio(targetRatio)
            }
            if (sdkInt >= Build.VERSION_CODES.R && lens.capabilities.supportsLogicalZoomRatio) {
                val range = lens.capabilities.logicalZoomRatioRange
                if (range != null && 1f in range.lower..range.upper) {
                    return ZoomControlPlan.ControlZoomRatio(1f)
                }
            }
            return ZoomControlPlan.NativeUnzoomed
        }

        // Enforce RetroGrade's 10× overall magnification ceiling directly in the Camera2 execution plan
        val maxAllowedRatio = if (useLogicalMultiCameraZoom) {
            MAX_OVERALL_ZOOM
        } else {
            maxPermittedSensorRelativeZoom(lens)
        }
        val rawTarget = if (useLogicalMultiCameraZoom) requestedOverallZoom else sensorRelativeZoom
        val targetRatio = rawTarget.takeIf { it.isFinite() && it > 0f }
            ?.coerceAtMost(maxAllowedRatio)
            ?: 1f

        // Preferred path on API 30+: CONTROL_ZOOM_RATIO (never also set SCALER_CROP_REGION)
        if (sdkInt >= Build.VERSION_CODES.R && lens.capabilities.supportsLogicalZoomRatio) {
            val range = lens.capabilities.logicalZoomRatioRange
            if (range != null && range.upper > range.lower) {
                val cappedUpper = minOf(range.upper, maxAllowedRatio).coerceAtLeast(range.lower)
                val clamped = targetRatio.coerceIn(range.lower, cappedUpper)
                return ZoomControlPlan.ControlZoomRatio(clamped)
            }
        }

        // Fallback path on API < 30 or devices without CONTROL_ZOOM_RATIO: SCALER_CROP_REGION
        val maxDigital = minOf(lens.capabilities.maxDigitalZoom.coerceAtLeast(1f), maxAllowedRatio)
        if (activeArraySize != null && targetRatio > 1.005f && maxDigital > 1.005f) {
            val clampedZoom = targetRatio.coerceIn(1f, maxDigital)
            val cropRect = computeScalerCropRegion(
                activeArray = activeArraySize,
                zoomRatio = clampedZoom,
                maxDigitalZoom = maxDigital
            )
            return ZoomControlPlan.ScalerCropRegion(cropRect = cropRect, effectiveZoom = clampedZoom)
        }

        return ZoomControlPlan.NativeUnzoomed
    }

    /**
     * Computes a centered, bounds-safe `SCALER_CROP_REGION` rectangle inside [activeArray]
     * for devices on API < 30 or without `CONTROL_ZOOM_RATIO`.
     */
    fun computeScalerCropRegion(
        activeArray: Rect,
        zoomRatio: Float,
        maxDigitalZoom: Float
    ): Rect {
        val fullW = activeArray.width().coerceAtLeast(2)
        val fullH = activeArray.height().coerceAtLeast(2)
        val safeMax = maxDigitalZoom.takeIf { it.isFinite() && it >= 1f } ?: 1f
        val safeZoom = zoomRatio.takeIf { it.isFinite() }?.coerceIn(1f, safeMax) ?: 1f

        if (safeZoom <= 1.001f) {
            return Rect(activeArray)
        }

        val cropW = ((fullW / safeZoom).roundToInt()).coerceIn(2, fullW)
        val cropH = ((fullH / safeZoom).roundToInt()).coerceIn(2, fullH)
        // Align to even dimensions for YUV/JPEG encoder compatibility
        val evenW = if (cropW > 2 && cropW % 2 != 0) cropW - 1 else cropW
        val evenH = if (cropH > 2 && cropH % 2 != 0) cropH - 1 else cropH

        val left = activeArray.left + ((fullW - evenW) / 2)
        val top = activeArray.top + ((fullH - evenH) / 2)
        return Rect(left, top, left + evenW, top + evenH)
    }

    /**
     * Maps logarithmic slider progress `[0f, 1f]` <-> zoom ratio `[minZoom, min(maxZoom, 10×)]` so
     * fine-grained control between 0.5×–3× feels just as smooth as extended zoom up to 10×.
     */
    fun sliderProgressToZoom(progress: Float, minZoom: Float, maxZoom: Float): Float {
        val lo = minZoom.coerceAtLeast(0.25f).coerceAtMost(MAX_OVERALL_ZOOM)
        val hi = maxZoom.coerceIn(lo, MAX_OVERALL_ZOOM)
        if (hi <= lo + 0.001f) return lo
        val p = progress.coerceIn(0f, 1f)
        return (lo * (hi / lo).toDouble().pow(p.toDouble())).toFloat().coerceIn(lo, hi)
    }

    fun zoomToSliderProgress(zoom: Float, minZoom: Float, maxZoom: Float): Float {
        val lo = minZoom.coerceAtLeast(0.25f).coerceAtMost(MAX_OVERALL_ZOOM)
        val hi = maxZoom.coerceIn(lo, MAX_OVERALL_ZOOM)
        if (hi <= lo + 0.001f) return 0f
        val z = zoom.coerceIn(lo, hi)
        return (ln((z / lo).toDouble()) / ln((hi / lo).toDouble())).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Formats focal length readouts transparently:
     * - Native optical: `"24mm"` (exact optical equivalent)
     * - Digitally/hybrid zoomed FoV: `"~48mm eq"` (clearly distinguished from native optics)
     */
    fun formatFocalLengthLabel(
        effectiveEqMm: Float?,
        isNativeOptical: Boolean
    ): String {
        val eq = effectiveEqMm?.takeIf { it.isFinite() && it > 1f } ?: return "—"
        val rounded = eq.roundToInt()
        return if (isNativeOptical) "${rounded}mm" else "~${rounded}mm eq"
    }

    fun formatZoomReadout(
        zoom: Float,
        displayMode: LensDisplayMode,
        effectiveEqMm: Float?,
        isNativeOptical: Boolean
    ): String = when (displayMode) {
        LensDisplayMode.MAGNIFICATION -> formatLiveMagnification(zoom)
        LensDisplayMode.FOCAL_LENGTH_MM -> formatFocalLengthLabel(effectiveEqMm, isNativeOptical)
    }

    /**
     * Formats live magnification cleanly:
     * - Under 10×: `"0.6×"`, `"1×"`, `"1.5×"`, `"2.4×"`, `"3×"`
     * - 10× and above: `"10×"`, `"12.5×"` or integer `"15×"`
     */
    fun formatLiveMagnification(zoom: Float): String {
        val safe = zoom.takeIf { it.isFinite() && it > 0f } ?: 1f
        val tenths = (safe * 10f).roundToInt()
        val snapped = tenths / 10f
        return if (abs(snapped - snapped.roundToInt()) < 0.05f) {
            "${snapped.roundToInt()}×"
        } else {
            String.format(Locale.US, "%.1f×", snapped)
        }
    }

    private fun resolvePrimaryEquivalentFocalMm(lenses: List<PhysicalCameraLens>): Float? {
        val primary = lenses.firstOrNull { it.lensType == LensType.PRIMARY_WIDE }
            ?: lenses.minByOrNull { abs(it.opticalMagnification - 1f) }
            ?: lenses.firstOrNull()
        return primary?.equivalentFocalLengthMm
    }

    private fun buildSelectionReason(
        lens: PhysicalCameraLens,
        primaryLens: PhysicalCameraLens,
        requestedZoom: Float,
        sensorRelativeZoom: Float,
        activeZoomKind: ActiveZoomKind,
        sceneTelemetry: SceneTelemetrySnapshot
    ): String {
        val zoomLabel = formatLiveMagnification(requestedZoom)
        return when {
            sceneTelemetry.isCloseFocus &&
                (lens.lensType == LensType.MACRO ||
                    (lens.lensType == LensType.ULTRAWIDE && requestedZoom >= 0.9f && lens.capabilities.supportsAutofocus)) ->
                "${lens.summaryTitle} engaged for close-up macro focus"
            activeZoomKind == ActiveZoomKind.OPTICAL ->
                "Native optical ${lens.summaryTitle} at $zoomLabel"
            sceneTelemetry.isCloseFocus && lens.id == primaryLens.id && requestedZoom > 1.8f ->
                "Primary wide + ${formatLiveMagnification(sensorRelativeZoom)} digital crop (close-focus protection)"
            sceneTelemetry.isLowLight && lens.id == primaryLens.id && requestedZoom > 1.8f ->
                "Primary wide + ${formatLiveMagnification(sensorRelativeZoom)} digital crop (low-light quality boost)"
            activeZoomKind == ActiveZoomKind.HYBRID ->
                "${lens.summaryTitle} + ${formatLiveMagnification(sensorRelativeZoom)} sensor zoom for $zoomLabel"
            else ->
                "${lens.summaryTitle} + ${formatLiveMagnification(sensorRelativeZoom)} digital zoom"
        }
    }
}
