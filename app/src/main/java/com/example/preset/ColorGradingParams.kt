package com.example.preset

import androidx.compose.runtime.Immutable
import kotlin.math.abs

/**
 * Lightroom / Camera Raw XMP-equivalent analog color grading parameter block.
 * Shared identically by BOTH the real-time OpenGL ES 2.0 CameraX preview shader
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
    val sepiaAmount: Float = 0f       // 0f..1f
) {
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
            sepiaAmount < 0.001f

    /**
     * Returns this preset scaled by [intensity] in [0f..1f], linearly interpolating
     * smoothly from neutral identity (0f) to full film look (1f).
     */
    fun scaledBy(intensity: Float): ColorGradingParams {
        val t = intensity.coerceIn(0f, 1f)
        if (t <= 0.0001f) return IDENTITY
        if (t >= 0.9999f) return this
        return lerp(IDENTITY, this, t)
    }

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
                sepiaAmount = mix(a.sepiaAmount, b.sepiaAmount)
            )
        }
    }
}
