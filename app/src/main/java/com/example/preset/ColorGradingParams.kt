package com.example.preset

import androidx.compose.runtime.Immutable
import kotlin.math.abs

/**
 * Spatially varying Adobe Camera Raw Circular Gradient (`Mask/CircularGradient`) light-leak
 * hotspot mask defined in normalized upright image-space coordinates `[0..1] × [0..1]`.
 * Bounds may extend outside `[0..1]` to represent off-frame light sources leaking from an edge.
 */
@Immutable
data class LightLeakRadialMask(
    val active: Boolean = false,
    val top: Float = 0f,
    val left: Float = 0f,
    val bottom: Float = 0f,
    val right: Float = 0f,
    val angleDegrees: Float = 0f,
    val midpoint: Float = 50f,
    val roundness: Float = 0f,
    val feather: Float = 85f,
    val inverted: Boolean = false,
    val maskValue: Float = 1f,
    val toningHueDeg: Float = 35f,
    val toningSaturation: Float = 0f,
    val localExposure: Float = 0f,
    val localTemperature: Float = 0f,
    val localTint: Float = 0f,
    val correctionAmount: Float = 1f
) {
    val effectiveStrength: Float
        get() = if (!active) 0f else (maskValue * correctionAmount).coerceIn(0f, 2f)

    val isEffectivelyActive: Boolean
        get() = effectiveStrength > 0.001f && (
            toningSaturation > 0.001f ||
                abs(localExposure) > 0.001f ||
                abs(localTemperature) > 0.001f ||
                abs(localTint) > 0.001f
            )

    /**
     * Horizontally mirrors normalized mask geometry across the vertical center axis `x = 0.5`
     * while preserving all optical toning, exposure, temperature, tint, and feather settings.
     */
    fun mirrorHorizontally(): LightLeakRadialMask = copy(
        left = 1f - right,
        right = 1f - left,
        angleDegrees = -angleDegrees
    )

    fun scaledBy(intensity: Float): LightLeakRadialMask {
        val t = intensity.coerceIn(0f, 1f)
        if (!active || t <= 0.0001f) return NONE
        return copy(correctionAmount = correctionAmount * t)
    }

    companion object {
        val NONE = LightLeakRadialMask(active = false, correctionAmount = 0f)

        fun lerp(a: LightLeakRadialMask, b: LightLeakRadialMask, fraction: Float): LightLeakRadialMask {
            val t = fraction.coerceIn(0f, 1f)
            val aActive = a.isEffectivelyActive
            val bActive = b.isEffectivelyActive
            if (!aActive && !bActive) return NONE
            if (!aActive && bActive) {
                return if (t <= 0.0001f) NONE else b.copy(correctionAmount = b.correctionAmount * t)
            }
            if (aActive && !bActive) {
                val inv = 1f - t
                return if (inv <= 0.0001f) NONE else a.copy(correctionAmount = a.correctionAmount * inv)
            }
            fun mix(x: Float, y: Float): Float = x + (y - x) * t
            return LightLeakRadialMask(
                active = true,
                top = mix(a.top, b.top),
                left = mix(a.left, b.left),
                bottom = mix(a.bottom, b.bottom),
                right = mix(a.right, b.right),
                angleDegrees = mix(a.angleDegrees, b.angleDegrees),
                midpoint = mix(a.midpoint, b.midpoint),
                roundness = mix(a.roundness, b.roundness),
                feather = mix(a.feather, b.feather),
                inverted = if (t < 0.5f) a.inverted else b.inverted,
                maskValue = mix(a.maskValue, b.maskValue),
                toningHueDeg = lerpHueDegrees(a.toningHueDeg, b.toningHueDeg, t),
                toningSaturation = mix(a.toningSaturation, b.toningSaturation),
                localExposure = mix(a.localExposure, b.localExposure),
                localTemperature = mix(a.localTemperature, b.localTemperature),
                localTint = mix(a.localTint, b.localTint),
                correctionAmount = mix(a.correctionAmount, b.correctionAmount)
            )
        }
    }
}

/**
 * Spatially varying Adobe Camera Raw Linear Gradient (`Mask/Gradient`) light-leak wash mask
 * defined in normalized upright image-space coordinates `[0..1] × [0..1]`.
 */
@Immutable
data class LightLeakLinearMask(
    val active: Boolean = false,
    val zeroX: Float = 0.5f,
    val zeroY: Float = 0.5f,
    val fullX: Float = 1.0f,
    val fullY: Float = 0.5f,
    val inverted: Boolean = false,
    val maskValue: Float = 1f,
    val toningHueDeg: Float = 35f,
    val toningSaturation: Float = 0f,
    val localExposure: Float = 0f,
    val localTemperature: Float = 0f,
    val localTint: Float = 0f,
    val correctionAmount: Float = 1f
) {
    val effectiveStrength: Float
        get() = if (!active) 0f else (maskValue * correctionAmount).coerceIn(0f, 2f)

    val isEffectivelyActive: Boolean
        get() = effectiveStrength > 0.001f && (
            toningSaturation > 0.001f ||
                abs(localExposure) > 0.001f ||
                abs(localTemperature) > 0.001f ||
                abs(localTint) > 0.001f
            )

    /**
     * Horizontally mirrors normalized linear gradient endpoints across `x = 0.5`
     * while preserving all optical toning, exposure, temperature, and tint settings.
     */
    fun mirrorHorizontally(): LightLeakLinearMask = copy(
        zeroX = 1f - zeroX,
        fullX = 1f - fullX
    )

    fun scaledBy(intensity: Float): LightLeakLinearMask {
        val t = intensity.coerceIn(0f, 1f)
        if (!active || t <= 0.0001f) return NONE
        return copy(correctionAmount = correctionAmount * t)
    }

    companion object {
        val NONE = LightLeakLinearMask(active = false, correctionAmount = 0f)

        fun lerp(a: LightLeakLinearMask, b: LightLeakLinearMask, fraction: Float): LightLeakLinearMask {
            val t = fraction.coerceIn(0f, 1f)
            val aActive = a.isEffectivelyActive
            val bActive = b.isEffectivelyActive
            if (!aActive && !bActive) return NONE
            if (!aActive && bActive) {
                return if (t <= 0.0001f) NONE else b.copy(correctionAmount = b.correctionAmount * t)
            }
            if (aActive && !bActive) {
                val inv = 1f - t
                return if (inv <= 0.0001f) NONE else a.copy(correctionAmount = a.correctionAmount * inv)
            }
            fun mix(x: Float, y: Float): Float = x + (y - x) * t
            return LightLeakLinearMask(
                active = true,
                zeroX = mix(a.zeroX, b.zeroX),
                zeroY = mix(a.zeroY, b.zeroY),
                fullX = mix(a.fullX, b.fullX),
                fullY = mix(a.fullY, b.fullY),
                inverted = if (t < 0.5f) a.inverted else b.inverted,
                maskValue = mix(a.maskValue, b.maskValue),
                toningHueDeg = lerpHueDegrees(a.toningHueDeg, b.toningHueDeg, t),
                toningSaturation = mix(a.toningSaturation, b.toningSaturation),
                localExposure = mix(a.localExposure, b.localExposure),
                localTemperature = mix(a.localTemperature, b.localTemperature),
                localTint = mix(a.localTint, b.localTint),
                correctionAmount = mix(a.correctionAmount, b.correctionAmount)
            )
        }
    }
}

private fun lerpHueDegrees(aDeg: Float, bDeg: Float, t: Float): Float {
    val a = ((aDeg % 360f) + 360f) % 360f
    val b = ((bDeg % 360f) + 360f) % 360f
    var delta = b - a
    if (delta > 180f) delta -= 360f
    if (delta < -180f) delta += 360f
    return ((a + delta * t) % 360f + 360f) % 360f
}

/**
 * Lightroom / Camera Raw XMP-equivalent analog color grading parameter block.
 * Shared identically by BOTH the real-time AGSL GPU camera preview shader
 * and the high-resolution CPU/Skia post-capture processor to guarantee visual parity.
 */
@Immutable
data class ColorGradingParams(
    val exposure: Float = 0f,        // -1.0f..1.0f EV stops
    val brightness: Float = 0f,      // -1.0f..1.0f additive lift
    val contrast: Float = 0f,        // -1.0f..1.0f (0f = 1.0x neutral)
    val saturation: Float = 0f,      // -1.0f..1.0f (0f = 1.0x neutral, -1f = grayscale)
    val temperature: Float = 0f,     // -1.0f..1.0f (cool blue <-> warm amber)
    val tint: Float = 0f,            // -1.0f..1.0f (green <-> magenta)
    val highlights: Float = 0f,      // -1.0f..1.0f (recover <-> boost bright tones)
    val shadows: Float = 0f,         // -1.0f..1.0f (deepen <-> lift dark tones)
    val fade: Float = 0f,            // 0.0f..1.0f (matte lifted black floor)
    val grain: Float = 0f,           // 0.0f..1.0f (organic analog grain)
    val vignette: Float = 0f,        // 0.0f..1.0f (optical lens falloff)
    val sharpness: Float = 0f,       // -0.5f..1.0f (crispness / unsharp detail)
    // Film emulsion split toning (applied subtly across shadows and highlights)
    val shadowTintR: Float = 0f,     // -0.25f..0.25f
    val shadowTintG: Float = 0f,
    val shadowTintB: Float = 0f,
    val highlightTintR: Float = 0f,  // -0.25f..0.25f
    val highlightTintG: Float = 0f,
    val highlightTintB: Float = 0f,
    // 3x3 analog dye-coupler channel cross-talk matrix (row-major, identity by default)
    val m00: Float = 1f, val m01: Float = 0f, val m02: Float = 0f,
    val m10: Float = 0f, val m11: Float = 1f, val m12: Float = 0f,
    val m20: Float = 0f, val m21: Float = 0f, val m22: Float = 1f,
    // Monochrome / sepia film emulsion emulation
    val monochromeAmount: Float = 0f, // 0f..1f
    val bwWeightR: Float = 0.299f,
    val bwWeightG: Float = 0.587f,
    val bwWeightB: Float = 0.114f,
    val sepiaAmount: Float = 0f,      // 0f..1f
    // Spatially varying XMP localized light leak masks (radial hotspot + linear wash)
    val radialLeak: LightLeakRadialMask = LightLeakRadialMask.NONE,
    val linearLeak: LightLeakLinearMask = LightLeakLinearMask.NONE
) {
    val hasLightLeakMasks: Boolean
        get() = radialLeak.isEffectivelyActive || linearLeak.isEffectivelyActive

    val isIdentity: Boolean
        get() = abs(exposure) < 0.001f &&
            abs(brightness) < 0.001f &&
            abs(contrast) < 0.001f &&
            abs(saturation) < 0.001f &&
            abs(temperature) < 0.001f &&
            abs(tint) < 0.001f &&
            abs(highlights) < 0.001f &&
            abs(shadows) < 0.001f &&
            fade < 0.001f &&
            grain < 0.001f &&
            vignette < 0.001f &&
            abs(sharpness) < 0.001f &&
            abs(shadowTintR) < 0.001f && abs(shadowTintG) < 0.001f && abs(shadowTintB) < 0.001f &&
            abs(highlightTintR) < 0.001f && abs(highlightTintG) < 0.001f && abs(highlightTintB) < 0.001f &&
            abs(m00 - 1f) < 0.001f && abs(m01) < 0.001f && abs(m02) < 0.001f &&
            abs(m10) < 0.001f && abs(m11 - 1f) < 0.001f && abs(m12) < 0.001f &&
            abs(m20) < 0.001f && abs(m21) < 0.001f && abs(m22 - 1f) < 0.001f &&
            monochromeAmount < 0.001f &&
            sepiaAmount < 0.001f &&
            !hasLightLeakMasks

    /**
     * Returns this preset scaled by [intensity] in [0f..1f], linearly interpolating
     * smoothly from neutral identity (0f) to full film look (1f), scaling both global grading
     * and any localized light leak masks consistently.
     */
    fun scaledBy(intensity: Float): ColorGradingParams {
        val t = intensity.coerceIn(0f, 1f)
        if (t <= 0.0001f) return IDENTITY
        if (t >= 0.9999f) return this
        return lerp(IDENTITY, this, t)
    }

    /**
     * Mirrors both radial and linear light leak masks horizontally across the vertical center axis
     * while leaving all global grading parameters unchanged.
     */
    fun mirrorLightLeaksHorizontally(): ColorGradingParams = copy(
        radialLeak = radialLeak.mirrorHorizontally(),
        linearLeak = linearLeak.mirrorHorizontally()
    )

    /**
     * Merges a preset (already scaled by preset intensity) with optional user fine-tune adjustments.
     * Used identically by both the live camera shader and the post-capture editor/export engine.
     */
    fun combineWithUserAdjustments(
        userExposure: Float = 0f,
        userBrightness: Float = 0f,
        userContrastDelta: Float = 0f,    // (state.contrast - 1f)
        userSaturationDelta: Float = 0f,  // (state.saturation - 1f)
        userTemperature: Float = 0f,
        userTint: Float = 0f,
        userHighlights: Float = 0f,
        userShadows: Float = 0f,
        userFade: Float = 0f,
        userGrain: Float = 0f,
        userVignette: Float = 0f,
        userSharpness: Float = 0f
    ): ColorGradingParams = copy(
        exposure = (exposure + userExposure).coerceIn(-1.5f, 1.5f),
        brightness = (brightness + userBrightness).coerceIn(-1f, 1f),
        contrast = (contrast + userContrastDelta).coerceIn(-0.8f, 1.2f),
        saturation = (saturation + userSaturationDelta).coerceIn(-1f, 1.2f),
        temperature = (temperature + userTemperature).coerceIn(-1.2f, 1.2f),
        tint = (tint + userTint).coerceIn(-1.2f, 1.2f),
        highlights = (highlights + userHighlights).coerceIn(-1f, 1f),
        shadows = (shadows + userShadows).coerceIn(-1f, 1f),
        fade = (fade + userFade).coerceIn(0f, 1f),
        grain = (grain + userGrain).coerceIn(0f, 1f),
        vignette = (vignette + userVignette).coerceIn(0f, 1f),
        sharpness = (sharpness + userSharpness).coerceIn(-0.5f, 1.2f)
    )

    fun toMatrix3x3ColumnMajor(): FloatArray = floatArrayOf(
        m00, m10, m20,
        m01, m11, m21,
        m02, m12, m22
    )

    companion object {
        val IDENTITY = ColorGradingParams()

        fun lerp(a: ColorGradingParams, b: ColorGradingParams, fraction: Float): ColorGradingParams {
            val t = fraction.coerceIn(0f, 1f)
            fun mix(x: Float, y: Float): Float = x + (y - x) * t
            return ColorGradingParams(
                exposure = mix(a.exposure, b.exposure),
                brightness = mix(a.brightness, b.brightness),
                contrast = mix(a.contrast, b.contrast),
                saturation = mix(a.saturation, b.saturation),
                temperature = mix(a.temperature, b.temperature),
                tint = mix(a.tint, b.tint),
                highlights = mix(a.highlights, b.highlights),
                shadows = mix(a.shadows, b.shadows),
                fade = mix(a.fade, b.fade),
                grain = mix(a.grain, b.grain),
                vignette = mix(a.vignette, b.vignette),
                sharpness = mix(a.sharpness, b.sharpness),
                shadowTintR = mix(a.shadowTintR, b.shadowTintR),
                shadowTintG = mix(a.shadowTintG, b.shadowTintG),
                shadowTintB = mix(a.shadowTintB, b.shadowTintB),
                highlightTintR = mix(a.highlightTintR, b.highlightTintR),
                highlightTintG = mix(a.highlightTintG, b.highlightTintG),
                highlightTintB = mix(a.highlightTintB, b.highlightTintB),
                m00 = mix(a.m00, b.m00), m01 = mix(a.m01, b.m01), m02 = mix(a.m02, b.m02),
                m10 = mix(a.m10, b.m10), m11 = mix(a.m11, b.m11), m12 = mix(a.m12, b.m12),
                m20 = mix(a.m20, b.m20), m21 = mix(a.m21, b.m21), m22 = mix(a.m22, b.m22),
                monochromeAmount = mix(a.monochromeAmount, b.monochromeAmount),
                bwWeightR = mix(a.bwWeightR, b.bwWeightR),
                bwWeightG = mix(a.bwWeightG, b.bwWeightG),
                bwWeightB = mix(a.bwWeightB, b.bwWeightB),
                sepiaAmount = mix(a.sepiaAmount, b.sepiaAmount),
                radialLeak = LightLeakRadialMask.lerp(a.radialLeak, b.radialLeak, t),
                linearLeak = LightLeakLinearMask.lerp(a.linearLeak, b.linearLeak, t)
            )
        }
    }
}
