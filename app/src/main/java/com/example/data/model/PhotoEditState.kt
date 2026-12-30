package com.example.data.model

import com.example.frame.FrameCustomizationState
import com.example.frame.SignatureWatermarkConfig
import com.example.preset.ColorGradingParams
import com.example.preset.FilmPreset
import com.example.preset.PresetRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class CropPreset(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    SQUARE_1_1("1:1", 1f),
    PORTRAIT_2_3("2:3", 2f / 3f),
    LANDSCAPE_3_2("3:2", 3f / 2f),
    PORTRAIT_4_5("4:5", 4f / 5f),
    CLASSIC_3_4("3:4", 3f / 4f),
    LANDSCAPE_4_3("4:3", 4f / 3f),
    TALL_9_16("9:16", 9f / 16f),
    LANDSCAPE_16_9("16:9", 16f / 9f);

    companion object {
        fun fromName(name: String?): CropPreset =
            entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}

data class NormalizedPoint(
    val x: Float,
    val y: Float
)

data class BrushStroke(
    val id: String = UUID.randomUUID().toString(),
    val points: List<NormalizedPoint>,
    val colorArgb: Int,
    val widthFraction: Float // fraction of image width, e.g. 0.012f
)

data class StickerOverlay(
    val id: String = UUID.randomUUID().toString(),
    val emoji: String,
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.5f,
    val scale: Float = 1f,
    val rotationDegrees: Float = 0f
)

data class TextOverlay(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val colorArgb: Int = 0xFFFFFFFF.toInt(),
    val xFraction: Float = 0.5f,
    val yFraction: Float = 0.5f,
    val sizeFraction: Float = 0.075f,
    val hasPillBackground: Boolean = true
)

enum class StripCaptureMode(val shortLabel: String, val displayName: String) {
    SINGLE_SHOT("Single Shot", "Single Shot Strip"),
    TRIPLE_SHOT("Triple Shot", "Triple Shot Booth");

    companion object {
        fun fromName(name: String?): StripCaptureMode =
            entries.firstOrNull { it.name == name } ?: SINGLE_SHOT
    }
}

/**
 * Non-destructive metadata for one independent panel inside a Triple Shot photo strip.
 * Always references the raw ungraded original JPEG so film presets are applied exactly once.
 */
data class StripPanelEditState(
    val id: String = UUID.randomUUID().toString(),
    val originalPath: String,
    val presetId: String = PresetRegistry.defaultCameraPreset.id,
    val presetIntensity: Float = 1f,
    val capturedAtMs: Long = System.currentTimeMillis(),
    val lensLabel: String = ""
) {
    fun resolvedPreset(): FilmPreset = PresetRegistry.findByIdIncludingLegacy(presetId)
}

/**
 * Full immutable snapshot of all editor adjustments, enabling clean Undo/Redo stacks
 * and non-destructive JSON persistence across editing sessions.
 */
data class PhotoEditState(
    val filter: FilmFilter = FilmFilter.ORIGINAL,
    val presetId: String = "",
    val presetIntensity: Float = 1f, // 0f..1f (0%..100%)
    val exposure: Float = 0f,        // -1f..1f
    val brightness: Float = 0f,      // -1f..1f
    val contrast: Float = 1f,        // 0.5f..1.8f (1f = neutral)
    val saturation: Float = 1f,      // 0f..2f (1f = neutral)
    val temperature: Float = 0f,     // -1f..1f (cool -> warm)
    val tint: Float = 0f,            // -1f..1f (green -> magenta)
    val highlights: Float = 0f,      // -1f..1f
    val shadows: Float = 0f,         // -1f..1f
    val fade: Float = 0f,            // 0f..1f
    val grain: Float = 0f,           // 0f..1f (additive on top of preset grain)
    val vignette: Float = 0f,        // 0f..1f (additive on top of preset vignette)
    val sharpness: Float = 0f,       // -0.5f..1f
    val format: PhotoFormat = PhotoFormat.SQUARE_INSTANT,
    val frameStyle: PolaroidFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
    val caption: String = "",
    val captionFontStyle: CaptionFontStyle = CaptionFontStyle.CLASSIC,
    val showDateStamp: Boolean = true,
    val rotationDegrees: Int = 0,    // 0, 90, 180, 270
    val cropPreset: CropPreset = CropPreset.ORIGINAL,
    val standardAspectRatio: StandardAspectRatio = StandardAspectRatio.DEFAULT,
    val capturedInLandscape: Boolean? = null,
    val stickers: List<StickerOverlay> = emptyList(),
    val textOverlays: List<TextOverlay> = emptyList(),
    val brushStrokes: List<BrushStroke> = emptyList(),
    val stripCaptureMode: StripCaptureMode = StripCaptureMode.SINGLE_SHOT,
    val stripPanels: List<StripPanelEditState> = emptyList(),
    val frameCustomization: FrameCustomizationState = FrameCustomizationState.DEFAULT,
    val signatureWatermark: SignatureWatermarkConfig = SignatureWatermarkConfig.DEFAULT
) {
    /**
     * True when this print is a multi-capture Triple Shot vertical strip with 3 independent panels.
     */
    val isTripleShotStrip: Boolean
        get() = format == PhotoFormat.VERTICAL_STRIP &&
            stripCaptureMode == StripCaptureMode.TRIPLE_SHOT &&
            stripPanels.size == 3

    /**
     * Builds a single-panel [PhotoEditState] for rendering panel [panelIndex] of a Triple Shot strip
     * using that panel's own independent film preset & intensity, without ever double-applying grading.
     */
    fun editStateForStripPanel(panelIndex: Int): PhotoEditState {
        val panel = stripPanels.getOrNull(panelIndex) ?: return this
        val panelPreset = panel.resolvedPreset()
        return copy(
            filter = panelPreset.legacyFilter,
            presetId = panelPreset.id,
            presetIntensity = panel.presetIntensity.coerceIn(0f, 1f)
        )
    }

    /**
     * Resolves the active [FilmPreset] from [presetId], falling back cleanly to legacy [filter].
     */
    fun resolvedPreset(): FilmPreset =
        if (presetId.isNotBlank()) PresetRegistry.findByIdIncludingLegacy(presetId)
        else PresetRegistry.fromLegacyFilter(filter)

    /**
     * Combines the active preset (scaled by [presetIntensity]) with all 12 optional adjustment sliders
     * into the single unified [ColorGradingParams] consumed identically by live preview and export.
     */
    fun resolveGradingParams(): ColorGradingParams {
        val preset = resolvedPreset()
        val scaledPreset = preset.grading.scaledBy(presetIntensity)
        return scaledPreset.combineWithUserAdjustments(
            userExposure = exposure,
            userBrightness = brightness,
            userContrastDelta = contrast - 1f,
            userSaturationDelta = saturation - 1f,
            userTemperature = temperature,
            userTint = tint,
            userHighlights = highlights,
            userShadows = shadows,
            userFade = fade,
            userGrain = grain,
            userVignette = vignette,
            userSharpness = sharpness
        )
    }

    fun toJson(): String {
        val obj = JSONObject()
        obj.put("presetId", resolvedPreset().id)
        obj.put("presetIntensity", presetIntensity.toDouble())
        obj.put("exposure", exposure.toDouble())
        obj.put("brightness", brightness.toDouble())
        obj.put("contrast", contrast.toDouble())
        obj.put("saturation", saturation.toDouble())
        obj.put("temperature", temperature.toDouble())
        obj.put("tint", tint.toDouble())
        obj.put("highlights", highlights.toDouble())
        obj.put("shadows", shadows.toDouble())
        obj.put("fade", fade.toDouble())
        obj.put("grain", grain.toDouble())
        obj.put("vignette", vignette.toDouble())
        obj.put("sharpness", sharpness.toDouble())
        obj.put("format", format.name)
        obj.put("frameStyle", frameStyle.name)
        obj.put("caption", caption)
        obj.put("captionFont", captionFontStyle.id)
        obj.put("showDateStamp", showDateStamp)
        obj.put("rotationDegrees", rotationDegrees)
        obj.put("cropPreset", cropPreset.name)
        obj.put("standardAspectRatio", standardAspectRatio.name)
        if (capturedInLandscape != null) {
            obj.put("capturedInLandscape", capturedInLandscape)
        }

        val stickersArr = JSONArray()
        stickers.forEach { s ->
            stickersArr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("emoji", s.emoji)
                    .put("x", s.xFraction.toDouble())
                    .put("y", s.yFraction.toDouble())
                    .put("scale", s.scale.toDouble())
                    .put("rot", s.rotationDegrees.toDouble())
            )
        }
        obj.put("stickers", stickersArr)

        val textsArr = JSONArray()
        textOverlays.forEach { t ->
            textsArr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("text", t.text)
                    .put("color", t.colorArgb)
                    .put("x", t.xFraction.toDouble())
                    .put("y", t.yFraction.toDouble())
                    .put("size", t.sizeFraction.toDouble())
                    .put("pill", t.hasPillBackground)
            )
        }
        obj.put("textOverlays", textsArr)

        val strokesArr = JSONArray()
        brushStrokes.forEach { b ->
            val pts = JSONArray()
            b.points.forEach { p ->
                pts.put(JSONObject().put("x", p.x.toDouble()).put("y", p.y.toDouble()))
            }
            strokesArr.put(
                JSONObject()
                    .put("id", b.id)
                    .put("color", b.colorArgb)
                    .put("w", b.widthFraction.toDouble())
                    .put("pts", pts)
            )
        }
        obj.put("brushStrokes", strokesArr)
        obj.put("stripCaptureMode", stripCaptureMode.name)
        val panelsArr = JSONArray()
        stripPanels.forEach { panel ->
            panelsArr.put(
                JSONObject()
                    .put("id", panel.id)
                    .put("path", panel.originalPath)
                    .put("presetId", panel.presetId)
                    .put("intensity", panel.presetIntensity.toDouble())
                    .put("ts", panel.capturedAtMs)
                    .put("lens", panel.lensLabel)
            )
        }
        obj.put("stripPanels", panelsArr)
        obj.put("frameCustomization", frameCustomization.toJsonObject())
        obj.put("signatureWatermark", signatureWatermark.toJsonObject())
        return obj.toString()
    }

    companion object {
        fun serializeStripPanelsJson(panels: List<StripPanelEditState?>): String {
            val arr = JSONArray()
            panels.forEachIndexed { index, panel ->
                if (panel != null) {
                    arr.put(
                        JSONObject()
                            .put("slot", index)
                            .put("id", panel.id)
                            .put("path", panel.originalPath)
                            .put("presetId", panel.presetId)
                            .put("intensity", panel.presetIntensity.toDouble())
                            .put("ts", panel.capturedAtMs)
                            .put("lens", panel.lensLabel)
                    )
                }
            }
            return arr.toString()
        }

        fun parseStripPanelsSlotsJson(json: String?): List<StripPanelEditState?> {
            val result = MutableList<StripPanelEditState?>(3) { null }
            if (json.isNullOrBlank()) return result
            runCatching {
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    val slot = p.optInt("slot", i)
                    val path = p.optString("path", "")
                    if (slot in 0..2 && path.isNotBlank()) {
                        result[slot] = StripPanelEditState(
                            id = p.optString("id", UUID.randomUUID().toString()),
                            originalPath = path,
                            presetId = p.optString("presetId", PresetRegistry.defaultCameraPreset.id),
                            presetIntensity = p.optDouble("intensity", 1.0).toFloat().coerceIn(0f, 1f),
                            capturedAtMs = p.optLong("ts", System.currentTimeMillis()),
                            lensLabel = p.optString("lens", "")
                        )
                    }
                }
            }
            return result
        }

        fun extractReferencedStripOriginalPaths(json: String?): List<String> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val obj = JSONObject(json)
                val arr = obj.optJSONArray("stripPanels") ?: return emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val path = arr.optJSONObject(i)?.optString("path", "").orEmpty()
                        if (path.isNotBlank()) add(path)
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun fromJsonOrDefaults(
            json: String?,
            fallbackFilterName: String?,
            fallbackFormatName: String?,
            fallbackFrameName: String?,
            fallbackCaption: String
        ): PhotoEditState {
            val fallbackPreset = PresetRegistry.findByIdIncludingLegacy(fallbackFilterName)
            val fallbackStyle = PolaroidFrameStyle.fromName(fallbackFrameName)
            val defaults = PhotoEditState(
                filter = fallbackPreset.legacyFilter,
                presetId = fallbackPreset.id,
                format = PhotoFormat.fromName(fallbackFormatName),
                frameStyle = fallbackStyle,
                caption = fallbackCaption,
                frameCustomization = FrameCustomizationState.fromLegacyFrameStyle(fallbackStyle),
                signatureWatermark = SignatureWatermarkConfig.DISABLED
            )
            if (json.isNullOrBlank()) return defaults

            return runCatching {
                val obj = JSONObject(json)
                val parsedPreset = PresetRegistry.findByIdIncludingLegacy(obj.optString("presetId", fallbackPreset.id))

                val stickers = buildList {
                    val arr = obj.optJSONArray("stickers") ?: return@buildList
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        add(
                            StickerOverlay(
                                id = s.optString("id", UUID.randomUUID().toString()),
                                emoji = s.optString("emoji", "✨"),
                                xFraction = s.optDouble("x", 0.5).toFloat(),
                                yFraction = s.optDouble("y", 0.5).toFloat(),
                                scale = s.optDouble("scale", 1.0).toFloat(),
                                rotationDegrees = s.optDouble("rot", 0.0).toFloat()
                            )
                        )
                    }
                }

                val textOverlays = buildList {
                    val arr = obj.optJSONArray("textOverlays") ?: return@buildList
                    for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i) ?: continue
                        add(
                            TextOverlay(
                                id = t.optString("id", UUID.randomUUID().toString()),
                                text = t.optString("text", ""),
                                colorArgb = t.optInt("color", 0xFFFFFFFF.toInt()),
                                xFraction = t.optDouble("x", 0.5).toFloat(),
                                yFraction = t.optDouble("y", 0.5).toFloat(),
                                sizeFraction = t.optDouble("size", 0.075).toFloat(),
                                hasPillBackground = t.optBoolean("pill", true)
                            )
                        )
                    }
                }

                val strokes = buildList {
                    val arr = obj.optJSONArray("brushStrokes") ?: return@buildList
                    for (i in 0 until arr.length()) {
                        val b = arr.optJSONObject(i) ?: continue
                        val ptsArr = b.optJSONArray("pts") ?: continue
                        val pts = buildList {
                            for (j in 0 until ptsArr.length()) {
                                val p = ptsArr.optJSONObject(j) ?: continue
                                add(
                                    NormalizedPoint(
                                        x = p.optDouble("x", 0.5).toFloat(),
                                        y = p.optDouble("y", 0.5).toFloat()
                                    )
                                )
                            }
                        }
                        if (pts.isNotEmpty()) {
                            add(
                                BrushStroke(
                                    id = b.optString("id", UUID.randomUUID().toString()),
                                    points = pts,
                                    colorArgb = b.optInt("color", 0xFFFFFFFF.toInt()),
                                    widthFraction = b.optDouble("w", 0.014).toFloat()
                                )
                            )
                        }
                    }
                }

                val stripPanels = buildList {
                    val arr = obj.optJSONArray("stripPanels") ?: return@buildList
                    for (i in 0 until arr.length()) {
                        val p = arr.optJSONObject(i) ?: continue
                        val path = p.optString("path", "")
                        if (path.isNotBlank()) {
                            add(
                                StripPanelEditState(
                                    id = p.optString("id", UUID.randomUUID().toString()),
                                    originalPath = path,
                                    presetId = p.optString("presetId", parsedPreset.id),
                                    presetIntensity = p.optDouble("intensity", 1.0).toFloat().coerceIn(0f, 1f),
                                    capturedAtMs = p.optLong("ts", System.currentTimeMillis()),
                                    lensLabel = p.optString("lens", "")
                                )
                            )
                        }
                    }
                }
                val parsedStripMode = StripCaptureMode.fromName(
                    obj.optString("stripCaptureMode", StripCaptureMode.SINGLE_SHOT.name)
                )

                val parsedFrameStyle = PolaroidFrameStyle.fromName(obj.optString("frameStyle", defaults.frameStyle.name))
                val parsedFrameCustomization = FrameCustomizationState.fromJsonObject(
                    obj = obj.optJSONObject("frameCustomization"),
                    fallbackStyle = parsedFrameStyle
                )
                val parsedSignature = SignatureWatermarkConfig.fromJsonObject(
                    obj = obj.optJSONObject("signatureWatermark")
                )

                PhotoEditState(
                    filter = parsedPreset.legacyFilter,
                    presetId = parsedPreset.id,
                    presetIntensity = obj.optDouble("presetIntensity", 1.0).toFloat().coerceIn(0f, 1f),
                    exposure = obj.optDouble("exposure", 0.0).toFloat().coerceIn(-1f, 1f),
                    brightness = obj.optDouble("brightness", 0.0).toFloat().coerceIn(-1f, 1f),
                    contrast = obj.optDouble("contrast", 1.0).toFloat().coerceIn(0.5f, 1.8f),
                    saturation = obj.optDouble("saturation", 1.0).toFloat().coerceIn(0f, 2f),
                    temperature = obj.optDouble("temperature", 0.0).toFloat().coerceIn(-1f, 1f),
                    tint = obj.optDouble("tint", 0.0).toFloat().coerceIn(-1f, 1f),
                    highlights = obj.optDouble("highlights", 0.0).toFloat().coerceIn(-1f, 1f),
                    shadows = obj.optDouble("shadows", 0.0).toFloat().coerceIn(-1f, 1f),
                    fade = obj.optDouble("fade", 0.0).toFloat().coerceIn(0f, 1f),
                    grain = obj.optDouble("grain", 0.0).toFloat().coerceIn(0f, 1f),
                    vignette = obj.optDouble("vignette", 0.0).toFloat().coerceIn(0f, 1f),
                    sharpness = obj.optDouble("sharpness", 0.0).toFloat().coerceIn(-0.5f, 1f),
                    format = PhotoFormat.fromName(obj.optString("format", defaults.format.name)),
                    frameStyle = parsedFrameStyle,
                    caption = obj.optString("caption", fallbackCaption),
                    captionFontStyle = CaptionFontStyle.fromId(
                        if (obj.has("captionFont")) obj.optString("captionFont", CaptionFontStyle.CLASSIC.id)
                        else null
                    ),
                    showDateStamp = obj.optBoolean("showDateStamp", true),
                    rotationDegrees = obj.optInt("rotationDegrees", 0),
                    cropPreset = CropPreset.fromName(obj.optString("cropPreset", CropPreset.ORIGINAL.name)),
                    standardAspectRatio = StandardAspectRatio.fromName(
                        obj.optString("standardAspectRatio", StandardAspectRatio.DEFAULT.name)
                    ),
                    capturedInLandscape = if (obj.has("capturedInLandscape")) {
                        obj.optBoolean("capturedInLandscape")
                    } else {
                        null
                    },
                    stickers = stickers,
                    textOverlays = textOverlays,
                    brushStrokes = strokes,
                    stripCaptureMode = parsedStripMode,
                    stripPanels = stripPanels,
                    frameCustomization = parsedFrameCustomization,
                    signatureWatermark = parsedSignature
                )
            }.getOrDefault(defaults)
        }
    }
}
