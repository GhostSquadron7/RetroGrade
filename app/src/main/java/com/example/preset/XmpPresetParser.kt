package com.example.preset

import kotlin.math.abs
import kotlin.math.cos

/**
 * Full-featured Adobe Lightroom / Camera Raw `.xmp` preset parser that translates
 * tonal controls, `ToneCurvePV2012` (master + per-channel RGB curves), HSL channel
 * adjustments, Split Toning / Color Grading, grain, vignette, localized
 * `MaskGroupBasedCorrections` (`Mask/CircularGradient` radial hotspots and
 * `Mask/Gradient` linear washes), and metadata into RetroGrade's native [ColorGradingParams].
 */
object XmpPresetParser {

    private val attrRegex = Regex("""crs:([A-Za-z0-9_]+)="([^"]*)"""")
    private val curvePointRegex = Regex("""<rdf:li>\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*</rdf:li>""")
    private val correctionBlockRegex = Regex(
        """<rdf:Description\b([\s\S]*?)</rdf:Description>""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val maskLiTagRegex = Regex(
        """<rdf:li\b([^>]*?)/>""",
        setOf(RegexOption.IGNORE_CASE)
    )

    /**
     * Extracts `(name, description)` from `<crs:Name>` and `<crs:Description>` blocks if present.
     */
    fun parsePresetMetadata(xmpContent: String): Pair<String, String> {
        val name = extractLocalizedTag(xmpContent, "Name")
        val description = extractLocalizedTag(xmpContent, "Description")
        return name to description
    }

    fun parseToGradingParams(xmpContent: String): ColorGradingParams {
        // Isolate top-level global attributes before MaskGroupBasedCorrections so nested local
        // mask attributes never overwrite global preset settings.
        val globalSection = xmpContent.substringBefore("<crs:MaskGroupBasedCorrections")
        val attrs = parseAttributes(globalSection)

        fun floatAttr(name: String, default: Float = 0f): Float =
            attrs[name]?.trim()?.toFloatOrNull() ?: default

        val convertToGray = attrs["ConvertToGrayscale"]?.equals("True", ignoreCase = true) == true

        // 1. Core tone controls
        val exposure = (floatAttr("Exposure2012") / 2.2f).coerceIn(-1f, 1f)
        val contrast = (floatAttr("Contrast2012") / 100f).coerceIn(-0.8f, 1f)
        val whites = floatAttr("Whites2012")
        val blacks = floatAttr("Blacks2012")

        // Master ToneCurvePV2012 black lift (0, y0) & white rolloff (255, yMax)
        val masterCurve = parseToneCurve(xmpContent, "ToneCurvePV2012")
        val curveBlackLift = (masterCurve.firstOrNull { it.first <= 1f }?.second ?: 0f) / 255f
        val curveWhitePoint = (masterCurve.lastOrNull { it.first >= 254f }?.second ?: 255f) / 255f
        val curveWhiteRolloff = (1f - curveWhitePoint).coerceIn(0f, 0.2f)

        val rawHighlights = floatAttr("Highlights2012") / 100f +
            (whites / 350f) - curveWhiteRolloff * 0.9f
        val highlights = rawHighlights.coerceIn(-1f, 1f)
        val shadows = (floatAttr("Shadows2012") / 100f).coerceIn(-1f, 1f)

        // Analog matte fade combines curve black floor (primary) + positive Blacks2012 lift
        val fadeFromCurve = (curveBlackLift / 0.18f).coerceIn(0f, 0.72f)
        val fadeFromBlacks = if (blacks > 0f) (blacks / 180f).coerceIn(0f, 0.35f) else 0f
        val fade = when {
            curveBlackLift > 0.001f -> (fadeFromCurve * 0.85f + fadeFromBlacks * 0.35f).coerceIn(0f, 0.75f)
            else -> fadeFromBlacks
        }

        // 2. White balance (Temperature supports both Kelvin 2000..10000 and relative IncrementalTemperature)
        val hasIncrementalTemp = attrs.containsKey("IncrementalTemperature")
        val rawTemp = if (hasIncrementalTemp) {
            floatAttr("IncrementalTemperature")
        } else {
            floatAttr("Temperature", 0f)
        }
        val temperature = when {
            rawTemp > 1000f -> ((rawTemp - 5500f) / 3000f).coerceIn(-1f, 1f)
            hasIncrementalTemp -> (rawTemp / 42f).coerceIn(-1f, 1f)
            else -> (rawTemp / 60f).coerceIn(-1f, 1f)
        }
        val rawTint = floatAttr("IncrementalTint", floatAttr("Tint", 0f))
        val tint = (rawTint / 75f).coerceIn(-1f, 1f)

        // 3. Saturation + Vibrance
        val rawSaturation = floatAttr("Saturation")
        val rawVibrance = floatAttr("Vibrance")
        val saturation = ((rawSaturation + rawVibrance * 0.45f) / 100f).coerceIn(-1f, 1f)

        // 4. Texture, Clarity, Sharpness, Grain, Vignette
        val rawSharpness = floatAttr("Sharpness")
        val claritySoftness = (floatAttr("Texture") * 0.002f + floatAttr("Clarity2012") * 0.003f)
        val sharpness = if (rawSharpness > 0f) {
            (rawSharpness / 120f).coerceIn(0f, 1f)
        } else {
            claritySoftness.coerceIn(-0.25f, 0.4f)
        }
        val grain = (floatAttr("GrainAmount") / 100f).coerceIn(0f, 1f)
        val vignette = (abs(floatAttr("PostCropVignetteAmount").coerceAtMost(0f)) / 100f)
            .coerceIn(0f, 1f)

        // 5. Per-channel RGB Tone Curves (e.g., Instant Sepia Retro)
        val redCurve = parseToneCurve(xmpContent, "ToneCurvePV2012Red")
        val greenCurve = parseToneCurve(xmpContent, "ToneCurvePV2012Green")
        val blueCurve = parseToneCurve(xmpContent, "ToneCurvePV2012Blue")

        val redMidDelta = curveMidDelta(redCurve)
        val greenMidDelta = curveMidDelta(greenCurve)
        val blueMidDelta = curveMidDelta(blueCurve)

        // 6. HSL channel adjustments -> 3x3 analog dye-coupler matrix
        val satRed = floatAttr("SaturationAdjustmentRed") / 100f
        val satOrange = floatAttr("SaturationAdjustmentOrange") / 100f
        val satYellow = floatAttr("SaturationAdjustmentYellow") / 100f
        val satGreen = floatAttr("SaturationAdjustmentGreen") / 100f
        val satAqua = floatAttr("SaturationAdjustmentAqua") / 100f
        val satBlue = floatAttr("SaturationAdjustmentBlue") / 100f

        val hueYellow = floatAttr("HueAdjustmentYellow") / 100f
        val hueGreen = floatAttr("HueAdjustmentGreen") / 100f
        val hueBlue = floatAttr("HueAdjustmentBlue") / 100f

        val lumRed = floatAttr("LuminanceAdjustmentRed") / 100f
        val lumGreen = floatAttr("LuminanceAdjustmentGreen") / 100f
        val lumBlue = floatAttr("LuminanceAdjustmentBlue") / 100f

        val m00 = (1f + (satRed * 0.14f + satOrange * 0.08f + lumRed * 0.12f) + redMidDelta * 0.45f)
            .coerceIn(0.84f, 1.18f)
        val m01 = (satOrange * 0.05f - hueYellow * 0.06f).coerceIn(-0.08f, 0.10f)
        val m02 = 0f

        val m10 = (hueYellow * 0.04f).coerceIn(-0.06f, 0.06f)
        val m11 = (1f + (satGreen * 0.14f + satYellow * 0.06f + lumGreen * 0.12f) + greenMidDelta * 0.45f)
            .coerceIn(0.84f, 1.16f)
        val m12 = (satAqua * 0.06f - hueGreen * 0.04f).coerceIn(-0.08f, 0.08f)

        val m20 = (-hueBlue * 0.04f).coerceIn(-0.06f, 0.08f)
        val m21 = (satAqua * 0.05f - hueGreen * 0.03f).coerceIn(-0.08f, 0.08f)
        val m22 = (1f + (satBlue * 0.14f + satAqua * 0.06f + lumBlue * 0.12f) + blueMidDelta * 0.55f)
            .coerceIn(0.76f, 1.16f)

        // 7. Split Toning + Color Grading Midtones + Balance
        val balance = (floatAttr("SplitToningBalance") / 100f).coerceIn(-1f, 1f)
        val shWeight = (1f - balance * 0.35f).coerceIn(0.55f, 1.45f)
        val hiWeight = (1f + balance * 0.35f).coerceIn(0.55f, 1.45f)

        val shHue = floatAttr("SplitToningShadowHue")
        val shSat = (floatAttr("SplitToningShadowSaturation") / 100f).coerceIn(0f, 1f)
        val hiHue = floatAttr("SplitToningHighlightHue")
        val hiSat = (floatAttr("SplitToningHighlightSaturation") / 100f).coerceIn(0f, 1f)
        val midHue = floatAttr("ColorGradeMidtoneHue")
        val midSat = (floatAttr("ColorGradeMidtoneSat") / 100f).coerceIn(0f, 1f)

        val (rawShR, rawShG, rawShB) = hueSatToOffset(shHue, shSat * 0.24f * shWeight)
        val (rawHiR, rawHiG, rawHiB) = hueSatToOffset(hiHue, hiSat * 0.24f * hiWeight)
        val (midR, midG, midB) = hueSatToOffset(midHue, midSat * 0.12f)

        // Incorporate per-channel black lift into shadow tint subtly
        val rBlack = (redCurve.firstOrNull { it.first <= 1f }?.second ?: 0f) / 255f
        val gBlack = (greenCurve.firstOrNull { it.first <= 1f }?.second ?: 0f) / 255f
        val bBlack = (blueCurve.firstOrNull { it.first <= 1f }?.second ?: 0f) / 255f
        val rgbBlackMean = (rBlack + gBlack + bBlack) / 3f

        val shR = (rawShR + midR * 0.5f + (rBlack - rgbBlackMean) * 0.6f).coerceIn(-0.22f, 0.22f)
        val shG = (rawShG + midG * 0.5f + (gBlack - rgbBlackMean) * 0.6f).coerceIn(-0.22f, 0.22f)
        val shB = (rawShB + midB * 0.5f + (bBlack - rgbBlackMean) * 0.6f).coerceIn(-0.22f, 0.22f)

        val hiR = (rawHiR + midR * 0.5f).coerceIn(-0.22f, 0.22f)
        val hiG = (rawHiG + midG * 0.5f).coerceIn(-0.22f, 0.22f)
        val hiB = (rawHiB + midB * 0.5f).coerceIn(-0.22f, 0.22f)

        // 8. Detect rich sepia emulsion (warm RGB curve separation + strong cool-channel desaturation + amber split tone)
        val coolDesat = (-(satGreen + satAqua + satBlue) / 3f).coerceIn(0f, 1f)
        val warmCurveSep = (redMidDelta - blueMidDelta).coerceAtLeast(0f)
        val sepiaAmount = if (!convertToGray && warmCurveSep > 0.10f && coolDesat > 0.25f) {
            ((warmCurveSep * 2.2f + coolDesat * 0.55f + (shSat + hiSat) * 0.35f)).coerceIn(0f, 0.85f)
        } else {
            0f
        }

        // 9. Localized MaskGroupBasedCorrections (Radial hotspot + Linear wash light leak masks)
        val (radialLeak, linearLeak) = parseMaskGroupBasedCorrections(xmpContent)

        return ColorGradingParams(
            exposure = exposure,
            contrast = contrast,
            highlights = highlights,
            shadows = shadows,
            saturation = if (convertToGray) -1f else saturation,
            temperature = temperature,
            tint = tint,
            fade = fade,
            grain = grain,
            vignette = vignette,
            sharpness = sharpness,
            shadowTintR = if (convertToGray) 0f else shR,
            shadowTintG = if (convertToGray) 0f else shG,
            shadowTintB = if (convertToGray) 0f else shB,
            highlightTintR = if (convertToGray) 0f else hiR,
            highlightTintG = if (convertToGray) 0f else hiG,
            highlightTintB = if (convertToGray) 0f else hiB,
            m00 = if (convertToGray) 1f else m00,
            m01 = if (convertToGray) 0f else m01,
            m02 = if (convertToGray) 0f else m02,
            m10 = if (convertToGray) 0f else m10,
            m11 = if (convertToGray) 1f else m11,
            m12 = if (convertToGray) 0f else m12,
            m20 = if (convertToGray) 0f else m20,
            m21 = if (convertToGray) 0f else m21,
            m22 = if (convertToGray) 1f else m22,
            monochromeAmount = if (convertToGray) 1f else 0f,
            sepiaAmount = sepiaAmount,
            radialLeak = radialLeak,
            linearLeak = linearLeak
        )
    }

    /**
     * Parses Adobe Camera Raw `<crs:MaskGroupBasedCorrections>` containing active
     * `Mask/CircularGradient` (radial hotspot) and `Mask/Gradient` (linear gradient wash) masks.
     */
    fun parseMaskGroupBasedCorrections(
        xmpContent: String
    ): Pair<LightLeakRadialMask, LightLeakLinearMask> {
        val openTag = "<crs:MaskGroupBasedCorrections>"
        val closeTag = "</crs:MaskGroupBasedCorrections>"
        val start = xmpContent.indexOf(openTag)
        if (start < 0) return LightLeakRadialMask.NONE to LightLeakLinearMask.NONE
        val end = xmpContent.indexOf(closeTag, start)
        if (end < 0) return LightLeakRadialMask.NONE to LightLeakLinearMask.NONE
        val block = xmpContent.substring(start + openTag.length, end)

        var parsedRadial = LightLeakRadialMask.NONE
        var parsedLinear = LightLeakLinearMask.NONE

        correctionBlockRegex.findAll(block).forEach { corrMatch ->
            val corrBody = corrMatch.groupValues[1]
            val corrHeader = corrBody.substringBefore("<crs:CorrectionMasks")
            val corrAttrs = parseAttributes(corrHeader)
            val isCorrectionActive = corrAttrs["CorrectionActive"]?.equals("false", ignoreCase = true) != true
            if (!isCorrectionActive) return@forEach

            val amount = corrAttrs["CorrectionAmount"]?.toFloatOrNull() ?: 1f
            val toningHue = corrAttrs["LocalToningHue"]?.toFloatOrNull() ?: 35f
            val toningSat = (corrAttrs["LocalToningSaturation"]?.toFloatOrNull() ?: 0f).coerceIn(0f, 1f)
            val localExposure = corrAttrs["LocalExposure2012"]?.toFloatOrNull()
                ?: corrAttrs["LocalExposure"]?.toFloatOrNull()
                ?: 0f
            val localTemp = (corrAttrs["LocalTemperature"]?.toFloatOrNull() ?: 0f).coerceIn(-1f, 1f)
            val localTint = (corrAttrs["LocalTint"]?.toFloatOrNull() ?: 0f).coerceIn(-1f, 1f)

            val masksSection = corrBody.substringAfter("<crs:CorrectionMasks>", "")
            if (masksSection.isEmpty()) return@forEach

            maskLiTagRegex.findAll(masksSection).forEach { maskMatch ->
                val maskAttrs = parseAttributes(maskMatch.groupValues[1])
                val maskActive = maskAttrs["MaskActive"]?.equals("false", ignoreCase = true) != true
                if (!maskActive) return@forEach

                val what = maskAttrs["What"].orEmpty()
                val inverted = maskAttrs["MaskInverted"]?.equals("true", ignoreCase = true) == true
                val maskValue = (maskAttrs["MaskValue"]?.toFloatOrNull() ?: 1f).coerceIn(0f, 1f)

                when (what) {
                    "Mask/CircularGradient" -> {
                        if (!parsedRadial.isEffectivelyActive) {
                            parsedRadial = LightLeakRadialMask(
                                active = true,
                                top = maskAttrs["Top"]?.toFloatOrNull() ?: 0f,
                                left = maskAttrs["Left"]?.toFloatOrNull() ?: 0f,
                                bottom = maskAttrs["Bottom"]?.toFloatOrNull() ?: 1f,
                                right = maskAttrs["Right"]?.toFloatOrNull() ?: 1f,
                                angleDegrees = maskAttrs["Angle"]?.toFloatOrNull() ?: 0f,
                                midpoint = (maskAttrs["Midpoint"]?.toFloatOrNull() ?: 50f).coerceIn(0f, 100f),
                                roundness = (maskAttrs["Roundness"]?.toFloatOrNull() ?: 0f).coerceIn(-100f, 100f),
                                feather = (maskAttrs["Feather"]?.toFloatOrNull() ?: 85f).coerceIn(0f, 100f),
                                inverted = inverted,
                                maskValue = maskValue,
                                toningHueDeg = toningHue,
                                toningSaturation = toningSat,
                                localExposure = localExposure,
                                localTemperature = localTemp,
                                localTint = localTint,
                                correctionAmount = amount
                            )
                        }
                    }

                    "Mask/Gradient" -> {
                        if (!parsedLinear.isEffectivelyActive) {
                            parsedLinear = LightLeakLinearMask(
                                active = true,
                                zeroX = maskAttrs["ZeroX"]?.toFloatOrNull() ?: 0.5f,
                                zeroY = maskAttrs["ZeroY"]?.toFloatOrNull() ?: 0.5f,
                                fullX = maskAttrs["FullX"]?.toFloatOrNull() ?: 1.0f,
                                fullY = maskAttrs["FullY"]?.toFloatOrNull() ?: 0.5f,
                                inverted = inverted,
                                maskValue = maskValue,
                                toningHueDeg = toningHue,
                                toningSaturation = toningSat,
                                localExposure = localExposure,
                                localTemperature = localTemp,
                                localTint = localTint,
                                correctionAmount = amount
                            )
                        }
                    }
                }
            }
        }

        return parsedRadial to parsedLinear
    }

    private fun parseAttributes(segment: String): Map<String, String> {
        val attrs = mutableMapOf<String, String>()
        attrRegex.findAll(segment).forEach { match ->
            attrs[match.groupValues[1]] = match.groupValues[2]
        }
        return attrs
    }

    private fun parseToneCurve(xmpContent: String, tagName: String): List<Pair<Float, Float>> {
        val openTag = "<crs:$tagName>"
        val closeTag = "</crs:$tagName>"
        val start = xmpContent.indexOf(openTag)
        if (start < 0) return emptyList()
        val end = xmpContent.indexOf(closeTag, start)
        if (end < 0) return emptyList()
        val block = xmpContent.substring(start + openTag.length, end)
        return curvePointRegex.findAll(block).mapNotNull { m ->
            val x = m.groupValues[1].toFloatOrNull()
            val y = m.groupValues[2].toFloatOrNull()
            if (x != null && y != null) x to y else null
        }.toList()
    }

    private fun curveMidDelta(points: List<Pair<Float, Float>>): Float {
        if (points.isEmpty()) return 0f
        val mid = points.minByOrNull { abs(it.first - 128f) } ?: return 0f
        if (abs(mid.first - 128f) > 32f) return 0f
        return (mid.second - mid.first) / 128f
    }

    private fun extractLocalizedTag(xmpContent: String, tagName: String): String {
        val openTag = "<crs:$tagName>"
        val closeTag = "</crs:$tagName>"
        val start = xmpContent.indexOf(openTag)
        if (start < 0) return ""
        val end = xmpContent.indexOf(closeTag, start)
        if (end < 0) return ""
        val block = xmpContent.substring(start + openTag.length, end)
        val match = Regex("""<rdf:li[^>]*>([^<]+)</rdf:li>""").find(block)
        return match?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun hueSatToOffset(hueDeg: Float, strength: Float): Triple<Float, Float, Float> {
        if (strength <= 0.001f) return Triple(0f, 0f, 0f)
        val rad = Math.toRadians(hueDeg.toDouble())
        val r = (cos(rad) * strength).toFloat()
        val g = (cos(rad - 2.0943951) * strength).toFloat()
        val b = (cos(rad + 2.0943951) * strength).toFloat()
        return Triple(r, g, b)
    }
}
