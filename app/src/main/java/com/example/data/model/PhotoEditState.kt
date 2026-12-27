package com.example.data.model

import com.example.preset.ColorGradingParams
import com.example.preset.FilmPreset
import com.example.preset.PresetRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class CropPreset(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    SQUARE_1_1("1:1", 1f),
    PORTRAIT_4_5("4:5", 4f / 5f),
    CLASSIC_3_4("3:4", 3f / 4f),
    LANDSCAPE_4_3("4:3", 4f / 3f),
    TALL_9_16("9:16", 9f / 16f);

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
    val showDateStamp: Boolean = true,
    val rotationDegrees: Int = 0,    // 0, 90, 180, 270
    val cropPreset: CropPreset = CropPreset.ORIGINAL,
    val stickers: List<StickerOverlay> = emptyList(),
    val textOverlays: List<TextOverlay> = emptyList(),
    val brushStrokes: List<BrushStroke> = emptyList()
) {
    /**
     * Resolves the active [FilmPreset] from [presetId], falling back cleanly to legacy [filter].
     */
    fun resolvedPreset(): FilmPreset =
        if (presetId.isNotBlank()) PresetRegistry.findById(presetId)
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
        obj.put("showDateStamp", showDateStamp)
        obj.put("rotationDegrees", rotationDegrees)
        obj.put("cropPreset", cropPreset.name)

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
        return obj.toString()
    }

    companion object {
        fun fromJsonOrDefaults(
            json: String?,
            fallbackFilterName: String?,
            fallbackFormatName: String?,
            fallbackFrameName: String?,
            fallbackCaption: String
        ): PhotoEditState {
            val fallbackPreset = PresetRegistry.findById(fallbackFilterName)
            val defaults = PhotoEditState(
                filter = fallbackPreset.legacyFilter,
                presetId = fallbackPreset.id,
                format = PhotoFormat.fromName(fallbackFormatName),
                frameStyle = PolaroidFrameStyle.fromName(fallbackFrameName),
                caption = fallbackCaption
            )
            if (json.isNullOrBlank()) return defaults

            return runCatching {
                val obj = JSONObject(json)
                val parsedPreset = PresetRegistry.findById(obj.optString("presetId", fallbackPreset.id))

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
                    frameStyle = PolaroidFrameStyle.fromName(obj.optString("frameStyle", defaults.frameStyle.name)),
                    caption = obj.optString("caption", fallbackCaption),
                    showDateStamp = obj.optBoolean("showDateStamp", true),
                    rotationDegrees = obj.optInt("rotationDegrees", 0),
                    cropPreset = CropPreset.fromName(obj.optString("cropPreset", CropPreset.ORIGINAL.name)),
                    stickers = stickers,
                    textOverlays = textOverlays,
                    brushStrokes = strokes
                )
            }.getOrDefault(defaults)
        }
    }
}
