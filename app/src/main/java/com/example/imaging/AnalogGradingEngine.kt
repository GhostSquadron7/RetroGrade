package com.example.imaging

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import com.example.preset.ColorGradingParams
import com.example.preset.LightLeakLinearMask
import com.example.preset.LightLeakRadialMask
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-precision CPU/Skia analog color grading kernel implementing the EXACT same
 * mathematical pipeline as the real-time AGSL GPU camera preview shader in [com.example.camera.LiveFilterCameraView].
 *
 * Processing order (identical to LiveFilterCameraView AGSL shader):
 * 1. Sharpness (3x3 unsharp mask when active)
 * 2. Exposure + Brightness + Contrast
 * 3. Highlights & Shadows luminance-masked tonal curve
 * 4. Temperature & Tint white-balance shift
 * 5. 3x3 Analog Film Emulsion Dye-Coupler Matrix
 * 6. Saturation
 * 7. Monochrome / Sepia Emulsion Response
 * 8. Shadow & Highlight Split Toning
 * 9. Analog Matte Film Fade (lifted black floor)
 * 10. Spatially varying XMP Light Leak Masks (Linear Wash + Radial Hotspot) in normalized [0..1]² space
 * 11. Optional Optical Radial Vignette (when rendered inline for thumbnails)
 */
object AnalogGradingEngine {

    /**
     * Converts a hue angle in degrees `[0..360)` to a pure saturated RGB unit color `(r, g, b)`.
     * Shared identically with the AGSL GPU shader for 1:1 light leak color parity.
     */
    fun hueDegreesToRgb(hueDeg: Float): Triple<Float, Float, Float> {
        val h = (((hueDeg % 360f) + 360f) % 360f) / 60f
        val r = (abs(h - 3f) - 1f).coerceIn(0f, 1f)
        val g = (2f - abs(h - 2f)).coerceIn(0f, 1f)
        val b = (2f - abs(h - 4f)).coerceIn(0f, 1f)
        return Triple(r, g, b)
    }

    /**
     * Evaluates the normalized `[0..1+]` optical mask weight of a [LightLeakLinearMask]
     * at normalized upright image coordinates `(u, v) ∈ [0..1]²`.
     */
    fun evaluateLinearMaskWeight(u: Float, v: Float, mask: LightLeakLinearMask): Float {
        val strength = mask.effectiveStrength
        if (!mask.isEffectivelyActive || strength <= 0.001f) return 0f
        val vx = mask.fullX - mask.zeroX
        val vy = mask.fullY - mask.zeroY
        val invLenSq = 1f / max(vx * vx + vy * vy, 0.0001f)
        val proj = ((u - mask.zeroX) * vx + (v - mask.zeroY) * vy) * invLenSq
        val t = proj.coerceIn(0f, 1f)
        var w = t * t * (3f - 2f * t)
        if (mask.inverted) w = 1f - w
        return (w * strength).coerceIn(0f, 1.5f)
    }

    /**
     * Evaluates the normalized `[0..1+]` optical mask weight of a [LightLeakRadialMask]
     * at normalized upright image coordinates `(u, v) ∈ [0..1]²`.
     */
    fun evaluateRadialMaskWeight(u: Float, v: Float, mask: LightLeakRadialMask): Float {
        val strength = mask.effectiveStrength
        if (!mask.isEffectivelyActive || strength <= 0.001f) return 0f
        val cx = (mask.left + mask.right) * 0.5f
        val cy = (mask.top + mask.bottom) * 0.5f
        val invRx = 1f / max(abs(mask.right - mask.left) * 0.5f, 0.001f)
        val invRy = 1f / max(abs(mask.bottom - mask.top) * 0.5f, 0.001f)
        val rad = -mask.angleDegrees * (PI.toFloat() / 180f)
        val cosA = cos(rad)
        val sinA = sin(rad)
        val dx = u - cx
        val dy = v - cy
        val lx = (dx * cosA - dy * sinA) * invRx
        val ly = (dx * sinA + dy * cosA) * invRy
        val dist = sqrt(lx * lx + ly * ly)

        val f = (mask.feather / 100f).coerceIn(0.01f, 1f)
        val inner = max(0f, 1f - f)
        val outer = 1f + f * 0.45f
        val t = ((dist - inner) / max(outer - inner, 0.001f)).coerceIn(0f, 1f)
        val smooth = 1f - (t * t * (3f - 2f * t))
        var w = smooth * (0.78f + 0.22f * smooth)
        if (mask.inverted) w = 1f - w
        return (w * strength).coerceIn(0f, 1.5f)
    }

    /**
     * Applies [params] to [source] and returns a newly allocated graded ARGB_8888 Bitmap.
     * Optimized for zero per-pixel object allocations so editor previews and full-res
     * exports run smoothly off the main thread.
     */
    fun applyGrading(
        source: Bitmap,
        params: ColorGradingParams,
        includeVignette: Boolean = false
    ): Bitmap {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val out = createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val srcPixels = IntArray(w * h)
        val pixelsReadable = try {
            val readableSource = if (source.config == Bitmap.Config.ARGB_8888) {
                source
            } else {
                createBitmap(w, h, Bitmap.Config.ARGB_8888).also { copy ->
                    android.graphics.Canvas(copy).drawBitmap(source, 0f, 0f, null)
                }
            }
            try {
                readableSource.getPixels(srcPixels, 0, w, 0, 0, w, h)
                true
            } finally {
                if (readableSource !== source && !readableSource.isRecycled) {
                    readableSource.recycle()
                }
            }
        } catch (_: Throwable) {
            // Fallback for headless/legacy shadow bitmaps without backing pixel arrays
            android.graphics.Canvas(out).drawBitmap(source, 0f, 0f, null)
            false
        }

        if (!pixelsReadable) {
            return out
        }

        if (params.isIdentity) {
            out.setPixels(srcPixels, 0, w, 0, 0, w, h)
            return out
        }

        // Optional sharpness pre-pass (fast 4-neighbor unsharp mask)
        val working = if (abs(params.sharpness) > 0.02f && w >= 3 && h >= 3) {
            applyUnsharpMask(srcPixels, w, h, params.sharpness)
        } else {
            srcPixels
        }

        val expScale = 2f.pow(params.exposure * 0.75f)
        val contrastFactor = (1f + params.contrast * 0.65f).coerceIn(0.2f, 2.2f)
        val brightnessAdd = params.brightness * 0.35f
        val satFactor = (1f + params.saturation).coerceAtLeast(0f)

        val tempR = params.temperature * 0.12f + params.tint * 0.05f
        val tempG = params.temperature * 0.02f - params.tint * 0.08f
        val tempB = -params.temperature * 0.12f + params.tint * 0.05f

        val hasHighlights = abs(params.highlights) > 0.002f
        val hasShadows = abs(params.shadows) > 0.002f
        val hasToneShift = hasHighlights || hasShadows
        val hasTempTint = abs(params.temperature) > 0.002f || abs(params.tint) > 0.002f
        val hasMatrix = abs(params.m00 - 1f) > 0.001f || abs(params.m01) > 0.001f || abs(params.m02) > 0.001f ||
            abs(params.m10) > 0.001f || abs(params.m11 - 1f) > 0.001f || abs(params.m12) > 0.001f ||
            abs(params.m20) > 0.001f || abs(params.m21) > 0.001f || abs(params.m22 - 1f) > 0.001f
        val hasSat = abs(params.saturation) > 0.002f
        val hasMono = params.monochromeAmount > 0.002f
        val hasSepia = params.sepiaAmount > 0.002f
        val hasSplitTone = abs(params.shadowTintR) > 0.001f || abs(params.shadowTintG) > 0.001f ||
            abs(params.shadowTintB) > 0.001f || abs(params.highlightTintR) > 0.001f ||
            abs(params.highlightTintG) > 0.001f || abs(params.highlightTintB) > 0.001f
        val fadeFloor = (params.fade.coerceIn(0f, 1f)) * 0.18f
        val hasFade = fadeFloor > 0.001f
        val doVignette = includeVignette && params.vignette > 0.01f

        // Precompute Linear Light Leak Mask constants (zero per-pixel allocation)
        val linMask = params.linearLeak
        val hasLinLeak = linMask.isEffectivelyActive
        val linStrength = linMask.effectiveStrength
        val linZeroX = linMask.zeroX
        val linZeroY = linMask.zeroY
        val linVx = linMask.fullX - linMask.zeroX
        val linVy = linMask.fullY - linMask.zeroY
        val linInvLenSq = 1f / max(linVx * linVx + linVy * linVy, 0.0001f)
        val linScaleX = linVx * linInvLenSq
        val linScaleY = linVy * linInvLenSq
        val linInverted = linMask.inverted
        val (linR, linG, linB) = if (hasLinLeak) hueDegreesToRgb(linMask.toningHueDeg) else Triple(1f, 0.6f, 0f)
        val linSat = linMask.toningSaturation
        val linExp = linMask.localExposure
        val linExpPos = max(linExp, 0f)
        val linTempR = linMask.localTemperature * 0.11f + linMask.localTint * 0.035f
        val linTempG = linMask.localTemperature * 0.025f - linMask.localTint * 0.045f
        val linTempB = -linMask.localTemperature * 0.095f + linMask.localTint * 0.025f
        val linScreenBase = linSat * (0.46f + linExpPos * 0.78f)

        // Precompute Radial Light Leak Mask constants (zero per-pixel allocation)
        val radMask = params.radialLeak
        val hasRadLeak = radMask.isEffectivelyActive
        val radStrength = radMask.effectiveStrength
        val radCx = (radMask.left + radMask.right) * 0.5f
        val radCy = (radMask.top + radMask.bottom) * 0.5f
        val radInvRx = 1f / max(abs(radMask.right - radMask.left) * 0.5f, 0.001f)
        val radInvRy = 1f / max(abs(radMask.bottom - radMask.top) * 0.5f, 0.001f)
        val radAngle = -radMask.angleDegrees * (PI.toFloat() / 180f)
        val radCos = cos(radAngle)
        val radSin = sin(radAngle)
        val radFeather = (radMask.feather / 100f).coerceIn(0.01f, 1f)
        val radInner = max(0f, 1f - radFeather)
        val radInvSpan = 1f / max((1f + radFeather * 0.45f) - radInner, 0.001f)
        val radInverted = radMask.inverted
        val (radR, radG, radB) = if (hasRadLeak) hueDegreesToRgb(radMask.toningHueDeg) else Triple(1f, 0.6f, 0f)
        val radSat = radMask.toningSaturation
        val radExp = radMask.localExposure
        val radExpPos = max(radExp, 0f)
        val radTempR = radMask.localTemperature * 0.11f + radMask.localTint * 0.035f
        val radTempG = radMask.localTemperature * 0.025f - radMask.localTint * 0.045f
        val radTempB = -radMask.localTemperature * 0.095f + radMask.localTint * 0.025f
        val radScreenBase = radSat * (0.46f + radExpPos * 0.78f)

        val needsUv = doVignette || hasLinLeak || hasRadLeak

        val inv255 = 1f / 255f
        val invW = 1f / max(1, w - 1)
        val invH = 1f / max(1, h - 1)

        // Grade pixels in-place in `working` to avoid allocating a redundant full-res IntArray
        // (cuts peak pixel-buffer RAM by 33-50% on 12MP+ captures and editor previews).
        var idx = 0
        for (y in 0 until h) {
            val v = if (needsUv) y * invH else 0f
            val ny = if (doVignette) (v - 0.5f) else 0f
            val linRowTerm = if (hasLinLeak) (v - linZeroY) * linScaleY else 0f
            val radDy = if (hasRadLeak) (v - radCy) else 0f
            for (x in 0 until w) {
                val pixel = working[idx]
                val a = (pixel ushr 24) and 0xFF
                var r = ((pixel ushr 16) and 0xFF) * inv255
                var g = ((pixel ushr 8) and 0xFF) * inv255
                var b = (pixel and 0xFF) * inv255

                // 1. Exposure + Contrast + Brightness
                r = (r * expScale - 0.5f) * contrastFactor + 0.5f + brightnessAdd
                g = (g * expScale - 0.5f) * contrastFactor + 0.5f + brightnessAdd
                b = (b * expScale - 0.5f) * contrastFactor + 0.5f + brightnessAdd

                // 2. Highlights & Shadows
                if (hasToneShift) {
                    val cr = r.coerceIn(0f, 1f)
                    val cg = g.coerceIn(0f, 1f)
                    val cb = b.coerceIn(0f, 1f)
                    val luma = cr * 0.299f + cg * 0.587f + cb * 0.114f
                    var shift = 0f
                    if (hasShadows) {
                        val sMask = 1f - smoothStep(0f, 0.55f, luma)
                        shift += params.shadows * 0.28f * sMask * sMask
                    }
                    if (hasHighlights) {
                        val hMask = smoothStep(0.45f, 1f, luma)
                        shift += params.highlights * 0.24f * hMask * hMask
                    }
                    r += shift
                    g += shift
                    b += shift
                }

                // 3. Temperature & Tint
                if (hasTempTint) {
                    r += tempR
                    g += tempG
                    b += tempB
                }

                // 4. 3x3 Analog Emulsion Color Matrix
                if (hasMatrix) {
                    val nr = r * params.m00 + g * params.m01 + b * params.m02
                    val ng = r * params.m10 + g * params.m11 + b * params.m12
                    val nb = r * params.m20 + g * params.m21 + b * params.m22
                    r = nr
                    g = ng
                    b = nb
                }

                // 5. Saturation
                if (hasSat) {
                    val luma = r * 0.299f + g * 0.587f + b * 0.114f
                    r = luma + (r - luma) * satFactor
                    g = luma + (g - luma) * satFactor
                    b = luma + (b - luma) * satFactor
                }

                // 6. Monochrome & Sepia emulsion
                if (hasMono) {
                    val bw = (r * params.bwWeightR + g * params.bwWeightG + b * params.bwWeightB)
                        .coerceIn(0f, 1f)
                    val m = params.monochromeAmount
                    r += (bw - r) * m
                    g += (bw - g) * m
                    b += (bw - b) * m
                }
                if (hasSepia) {
                    val sr = (r * 0.393f + g * 0.769f + b * 0.189f).coerceIn(0f, 1f)
                    val sg = (r * 0.349f + g * 0.686f + b * 0.168f).coerceIn(0f, 1f)
                    val sb = (r * 0.272f + g * 0.534f + b * 0.131f).coerceIn(0f, 1f)
                    val sp = params.sepiaAmount
                    r += (sr - r) * sp
                    g += (sg - g) * sp
                    b += (sb - b) * sp
                }

                // 7. Split Toning
                if (hasSplitTone) {
                    val cr = r.coerceIn(0f, 1f)
                    val cg = g.coerceIn(0f, 1f)
                    val cb = b.coerceIn(0f, 1f)
                    val luma = cr * 0.299f + cg * 0.587f + cb * 0.114f
                    val shW = (1f - luma) * (1f - luma)
                    val hiW = luma * luma
                    r += params.shadowTintR * shW + params.highlightTintR * hiW
                    g += params.shadowTintG * shW + params.highlightTintG * hiW
                    b += params.shadowTintB * shW + params.highlightTintB * hiW
                }

                // 8. Analog Film Matte Fade (lifted black floor)
                r = r.coerceIn(0f, 1f)
                g = g.coerceIn(0f, 1f)
                b = b.coerceIn(0f, 1f)
                if (hasFade) {
                    val invFade = 1f - fadeFloor
                    r = r * invFade + fadeFloor
                    g = g * invFade + fadeFloor
                    b = b * invFade + fadeFloor
                }

                val u = if (needsUv) x * invW else 0f

                // 9a. Spatially varying Linear Gradient Light Leak Wash
                if (hasLinLeak) {
                    val proj = ((u - linZeroX) * linScaleX + linRowTerm).coerceIn(0f, 1f)
                    var lw = proj * proj * (3f - 2f * proj)
                    if (linInverted) lw = 1f - lw
                    lw = (lw * linStrength).coerceIn(0f, 1.5f)
                    if (lw > 0.001f) {
                        val localExpMul = 2f.pow(linExp * lw * 0.72f)
                        r = r * localExpMul + linTempR * lw
                        g = g * localExpMul + linTempG * lw
                        b = b * localExpMul + linTempB * lw

                        val coreBloom = smoothStep(0.42f, 1f, lw) * linExpPos * linSat
                        val bloomMix = (coreBloom * 1.45f).coerceIn(0f, 0.62f)
                        val lightR = linR + (1.00f - linR) * bloomMix
                        val lightG = linG + (0.93f - linG) * bloomMix
                        val lightB = linB + (0.74f - linB) * bloomMix

                        val screenOp = (lw * linScreenBase).coerceIn(0f, 0.92f)
                        val sr = lightR * screenOp
                        val sg = lightG * screenOp
                        val sb = lightB * screenOp

                        val cr = r.coerceIn(0f, 1f)
                        val cg = g.coerceIn(0f, 1f)
                        val cb = b.coerceIn(0f, 1f)
                        r = cr + sr - cr * sr
                        g = cg + sg - cg * sg
                        b = cb + sb - cb * sb
                    }
                }

                // 9b. Spatially varying Radial Gradient Light Leak Hotspot
                if (hasRadLeak) {
                    val radDx = u - radCx
                    val lx = (radDx * radCos - radDy * radSin) * radInvRx
                    val ly = (radDx * radSin + radDy * radCos) * radInvRy
                    val dist = sqrt(lx * lx + ly * ly)
                    val t = ((dist - radInner) * radInvSpan).coerceIn(0f, 1f)
                    val smooth = 1f - (t * t * (3f - 2f * t))
                    var rw = smooth * (0.78f + 0.22f * smooth)
                    if (radInverted) rw = 1f - rw
                    rw = (rw * radStrength).coerceIn(0f, 1.5f)
                    if (rw > 0.001f) {
                        val localExpMul = 2f.pow(radExp * rw * 0.72f)
                        r = r * localExpMul + radTempR * rw
                        g = g * localExpMul + radTempG * rw
                        b = b * localExpMul + radTempB * rw

                        val coreBloom = smoothStep(0.42f, 1f, rw) * radExpPos * radSat
                        val bloomMix = (coreBloom * 1.45f).coerceIn(0f, 0.62f)
                        val lightR = radR + (1.00f - radR) * bloomMix
                        val lightG = radG + (0.93f - radG) * bloomMix
                        val lightB = radB + (0.74f - radB) * bloomMix

                        val screenOp = (rw * radScreenBase).coerceIn(0f, 0.92f)
                        val sr = lightR * screenOp
                        val sg = lightG * screenOp
                        val sb = lightB * screenOp

                        val cr = r.coerceIn(0f, 1f)
                        val cg = g.coerceIn(0f, 1f)
                        val cb = b.coerceIn(0f, 1f)
                        r = cr + sr - cr * sr
                        g = cg + sg - cg * sg
                        b = cb + sb - cb * sb
                    }
                }

                // 10. Optional inline radial vignette (used for fast preset thumbnails)
                if (doVignette) {
                    val nx = u - 0.5f
                    val dist = sqrt(nx * nx + ny * ny)
                    val vig = 1f - params.vignette * 0.58f * smoothStep(0.32f, 0.86f, dist)
                    r *= vig
                    g *= vig
                    b *= vig
                }

                val ri = (r.coerceIn(0f, 1f) * 255f).roundToInt()
                val gi = (g.coerceIn(0f, 1f) * 255f).roundToInt()
                val bi = (b.coerceIn(0f, 1f) * 255f).roundToInt()
                working[idx] = (a shl 24) or (ri shl 16) or (gi shl 8) or bi
                idx++
            }
        }

        out.setPixels(working, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Evaluates a single normalized RGB pixel through the global grading math (no spatial masks).
     * Used in unit tests to assert numeric parity between presets, intensity blending, and adjustments.
     */
    fun gradeSingleRgb(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        params: ColorGradingParams
    ): Triple<Float, Float, Float> = gradeSingleRgbAt(
        rIn = rIn,
        gIn = gIn,
        bIn = bIn,
        u = 0.5f,
        v = 0.5f,
        params = params.copy(
            radialLeak = LightLeakRadialMask.NONE,
            linearLeak = LightLeakLinearMask.NONE
        )
    )

    /**
     * Evaluates a single normalized RGB pixel at normalized image coordinates `(u, v) ∈ [0..1]²`
     * through BOTH global grading AND spatially varying light leak masks.
     */
    fun gradeSingleRgbAt(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        u: Float,
        v: Float,
        params: ColorGradingParams
    ): Triple<Float, Float, Float> {
        if (params.isIdentity) return Triple(rIn.coerceIn(0f, 1f), gIn.coerceIn(0f, 1f), bIn.coerceIn(0f, 1f))
        val expScale = 2f.pow(params.exposure * 0.75f)
        val contrastFactor = (1f + params.contrast * 0.65f).coerceIn(0.2f, 2.2f)
        val brightnessAdd = params.brightness * 0.35f
        val satFactor = (1f + params.saturation).coerceAtLeast(0f)

        var r = (rIn * expScale - 0.5f) * contrastFactor + 0.5f + brightnessAdd
        var g = (gIn * expScale - 0.5f) * contrastFactor + 0.5f + brightnessAdd
        var b = (bIn * expScale - 0.5f) * contrastFactor + 0.5f + brightnessAdd

        val luma1 = r.coerceIn(0f, 1f) * 0.299f + g.coerceIn(0f, 1f) * 0.587f + b.coerceIn(0f, 1f) * 0.114f
        val sMask = 1f - smoothStep(0f, 0.55f, luma1)
        val hMask = smoothStep(0.45f, 1f, luma1)
        val toneShift = params.shadows * 0.28f * sMask * sMask + params.highlights * 0.24f * hMask * hMask
        r += toneShift
        g += toneShift
        b += toneShift

        r += params.temperature * 0.12f + params.tint * 0.05f
        g += params.temperature * 0.02f - params.tint * 0.08f
        b += -params.temperature * 0.12f + params.tint * 0.05f

        val nr = r * params.m00 + g * params.m01 + b * params.m02
        val ng = r * params.m10 + g * params.m11 + b * params.m12
        val nb = r * params.m20 + g * params.m21 + b * params.m22
        r = nr; g = ng; b = nb

        val luma2 = r * 0.299f + g * 0.587f + b * 0.114f
        r = luma2 + (r - luma2) * satFactor
        g = luma2 + (g - luma2) * satFactor
        b = luma2 + (b - luma2) * satFactor

        if (params.monochromeAmount > 0.002f) {
            val bw = (r * params.bwWeightR + g * params.bwWeightG + b * params.bwWeightB).coerceIn(0f, 1f)
            r += (bw - r) * params.monochromeAmount
            g += (bw - g) * params.monochromeAmount
            b += (bw - b) * params.monochromeAmount
        }
        if (params.sepiaAmount > 0.002f) {
            val sr = (r * 0.393f + g * 0.769f + b * 0.189f).coerceIn(0f, 1f)
            val sg = (r * 0.349f + g * 0.686f + b * 0.168f).coerceIn(0f, 1f)
            val sb = (r * 0.272f + g * 0.534f + b * 0.131f).coerceIn(0f, 1f)
            r += (sr - r) * params.sepiaAmount
            g += (sg - g) * params.sepiaAmount
            b += (sb - b) * params.sepiaAmount
        }

        val luma3 = r.coerceIn(0f, 1f) * 0.299f + g.coerceIn(0f, 1f) * 0.587f + b.coerceIn(0f, 1f) * 0.114f
        val shW = (1f - luma3) * (1f - luma3)
        val hiW = luma3 * luma3
        r = (r + params.shadowTintR * shW + params.highlightTintR * hiW).coerceIn(0f, 1f)
        g = (g + params.shadowTintG * shW + params.highlightTintG * hiW).coerceIn(0f, 1f)
        b = (b + params.shadowTintB * shW + params.highlightTintB * hiW).coerceIn(0f, 1f)

        val fadeFloor = params.fade.coerceIn(0f, 1f) * 0.18f
        if (fadeFloor > 0.001f) {
            val invFade = 1f - fadeFloor
            r = r * invFade + fadeFloor
            g = g * invFade + fadeFloor
            b = b * invFade + fadeFloor
        }

        // Linear wash followed by radial hotspot
        val linW = evaluateLinearMaskWeight(u, v, params.linearLeak)
        if (linW > 0.001f) {
            val (lr, lg, lb) = applySingleLightLeak(
                r, g, b, linW,
                hueDegreesToRgb(params.linearLeak.toningHueDeg),
                params.linearLeak.toningSaturation,
                params.linearLeak.localExposure,
                params.linearLeak.localTemperature,
                params.linearLeak.localTint
            )
            r = lr; g = lg; b = lb
        }

        val radW = evaluateRadialMaskWeight(u, v, params.radialLeak)
        if (radW > 0.001f) {
            val (rr, rg, rb) = applySingleLightLeak(
                r, g, b, radW,
                hueDegreesToRgb(params.radialLeak.toningHueDeg),
                params.radialLeak.toningSaturation,
                params.radialLeak.localExposure,
                params.radialLeak.localTemperature,
                params.radialLeak.localTint
            )
            r = rr; g = rg; b = rb
        }

        return Triple(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    private fun applySingleLightLeak(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        weight: Float,
        leakRgb: Triple<Float, Float, Float>,
        toningSat: Float,
        localExposure: Float,
        localTemp: Float,
        localTint: Float
    ): Triple<Float, Float, Float> {
        val localExpMul = 2f.pow(localExposure * weight * 0.72f)
        val r = rIn * localExpMul + (localTemp * 0.11f + localTint * 0.035f) * weight
        val g = gIn * localExpMul + (localTemp * 0.025f - localTint * 0.045f) * weight
        val b = bIn * localExpMul + (-localTemp * 0.095f + localTint * 0.025f) * weight

        val expPos = max(localExposure, 0f)
        val coreBloom = smoothStep(0.42f, 1f, weight) * expPos * toningSat
        val bloomMix = (coreBloom * 1.45f).coerceIn(0f, 0.62f)
        val lightR = leakRgb.first + (1.00f - leakRgb.first) * bloomMix
        val lightG = leakRgb.second + (0.93f - leakRgb.second) * bloomMix
        val lightB = leakRgb.third + (0.74f - leakRgb.third) * bloomMix

        val screenOp = (weight * toningSat * (0.46f + expPos * 0.78f)).coerceIn(0f, 0.92f)
        val sr = lightR * screenOp
        val sg = lightG * screenOp
        val sb = lightB * screenOp

        val cr = r.coerceIn(0f, 1f)
        val cg = g.coerceIn(0f, 1f)
        val cb = b.coerceIn(0f, 1f)
        return Triple(
            (cr + sr - cr * sr).coerceIn(0f, 1f),
            (cg + sg - cg * sg).coerceIn(0f, 1f),
            (cb + sb - cb * sb).coerceIn(0f, 1f)
        )
    }

    private fun applyUnsharpMask(pixels: IntArray, w: Int, h: Int, sharpness: Float): IntArray {
        val result = pixels.copyOf()
        val strength = sharpness * 0.45f
        for (y in 1 until h - 1) {
            val rowOffset = y * w
            for (x in 1 until w - 1) {
                val i = rowOffset + x
                val c = pixels[i]
                val l = pixels[i - 1]
                val r = pixels[i + 1]
                val u = pixels[i - w]
                val d = pixels[i + w]

                val a = (c ushr 24) and 0xFF
                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF

                val avgR = (((l ushr 16) and 0xFF) + ((r ushr 16) and 0xFF) + ((u ushr 16) and 0xFF) + ((d ushr 16) and 0xFF)) * 0.25f
                val avgG = (((l ushr 8) and 0xFF) + ((r ushr 8) and 0xFF) + ((u ushr 8) and 0xFF) + ((d ushr 8) and 0xFF)) * 0.25f
                val avgB = ((l and 0xFF) + (r and 0xFF) + (u and 0xFF) + (d and 0xFF)) * 0.25f

                val nr = (cr + (cr - avgR) * strength * 4f).roundToInt().coerceIn(0, 255)
                val ng = (cg + (cg - avgG) * strength * 4f).roundToInt().coerceIn(0, 255)
                val nb = (cb + (cb - avgB) * strength * 4f).roundToInt().coerceIn(0, 255)
                result[i] = Color.argb(a, nr, ng, nb)
            }
        }
        return result
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
