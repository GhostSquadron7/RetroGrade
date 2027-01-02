package com.example.frame

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.example.data.model.PolaroidFrameStyle
import org.json.JSONObject

/**
 * Curated categories for RetroGrade's post-capture print frame collections.
 */
enum class PrintFrameCategory(val displayName: String) {
    ORIGINAL("Original"),
    VINTAGE("Vintage"),
    MODERN("Modern"),
    POSTER("Poster")
}

/**
 * Tactile paper surface texture variants cached and rendered by [PrintFrameRenderer].
 */
enum class FrameTextureStyle {
    NONE,
    AGED_POLAROID,
    VINTAGE_PAPER,
    MATTE_DARKROOM,
    FILM_NEGATIVE,
    OLD_POSTCARD,
    SOFT_MATTE,
    ARCHIVAL_COTTON,
    KRAFT_SCRAPBOOK,
    TORN_MEMORIES_PAPER
}

/**
 * Architectural & decorative border motifs distinguishing each frame design.
 */
enum class FrameDecorationStyle {
    NONE,
    AGED_EDGE_VIGNETTE,
    PAPER_DECKLE_EDGE,
    FILM_SPROCKETS,
    POSTCARD_MARKS,
    EDITORIAL_TYPOGRAPHY,
    MODERN_OUTLINE,
    POSTER_MAGAZINE_COVER,
    POSTER_FILM_STRIP,
    POSTER_POLAROID_STACK,
    POSTER_POSTCARD,
    POSTER_ART_PRINT,
    POSTER_FILM_POSTER,
    POSTER_SCRAPBOOK,
    POSTER_VINTAGE_CINEMA,
    TORN_MEMORIES_EDGE
}

/**
 * Restricted editable text slot on poster templates that contain customizable place/title text
 * (e.g., Postcard destination/stamp replacing "Italy"/"ITALY", Art Print headline replacing "ITALIAN SUMMER").
 */
@Immutable
data class FrameEditableTextSlot(
    val id: String,
    val label: String,
    val defaultText: String,
    val placeholder: String,
    val prefix: String = "",
    val maxLength: Int = 32,
    val uppercaseByDefault: Boolean = false
)

/**
 * Alignment options for the optional RetroGrade Signature watermark inside the border.
 */
enum class SignaturePosition(val displayName: String, val shortLabel: String) {
    BOTTOM_LEFT("Bottom Left", "Left"),
    BOTTOM_CENTER("Bottom Center", "Center"),
    BOTTOM_RIGHT("Bottom Right", "Right");

    companion object {
        fun fromName(name: String?): SignaturePosition =
            entries.firstOrNull { it.name == name } ?: BOTTOM_RIGHT
    }
}

/**
 * Proportional size options for the optional RetroGrade Signature watermark.
 */
enum class SignatureSize(
    val displayName: String,
    val heightFractionOfPhotoWidth: Float
) {
    SMALL("Small", 0.036f),
    EXTRA_SMALL("Extra Small", 0.026f);

    companion object {
        fun fromName(name: String?): SignatureSize =
            entries.firstOrNull { it.name == name } ?: SMALL
    }
}

/**
 * Immutable definition of a single print frame design in [PrintFrameRegistry].
 * Designed to be completely extensible so new frame packs can be added without
 * touching rendering or UI plumbing.
 */
@Immutable
data class PrintFrameDefinition(
    val id: String,
    val name: String,
    val shortName: String,
    val category: PrintFrameCategory,
    val description: String,
    val defaultBorderColorArgb: Int,
    val defaultStrokeColorArgb: Int,
    val defaultInkColorArgb: Int,
    val sideBorderScale: Float = 1.0f,
    val topBorderScale: Float = 1.0f,
    val bottomBorderScale: Float = 1.0f,
    val defaultCornerRadiusFraction: Float = 0.0f,
    val defaultTextureIntensity: Float = 0.0f,
    val textureStyle: FrameTextureStyle = FrameTextureStyle.NONE,
    val decorationStyle: FrameDecorationStyle = FrameDecorationStyle.NONE,
    val supportsMemoryArea: Boolean = true,
    val defaultShowMemoryArea: Boolean = true,
    val defaultSignaturePosition: SignaturePosition = SignaturePosition.BOTTOM_RIGHT,
    val exportMaxDimensionPx: Int = 2400,
    val legacyFrameStyle: PolaroidFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
    val editableTextSlots: List<FrameEditableTextSlot> = emptyList(),
    val hasBuiltInBrandMark: Boolean = false,
    val isFullBleedPoster: Boolean = false,
    val usesCustomPosterSignature: Boolean = false,
    val hasTornBottomEdge: Boolean = false
) {
    val defaultBorderComposeColor: Color get() = Color(defaultBorderColorArgb)
    val defaultStrokeComposeColor: Color get() = Color(defaultStrokeColorArgb)
    val defaultInkComposeColor: Color get() = Color(defaultInkColorArgb)
    val isPosterTemplate: Boolean get() = category == PrintFrameCategory.POSTER
    val hasEditableText: Boolean get() = editableTextSlots.isNotEmpty()
}

/**
 * Non-destructive per-photo frame customization parameters stored inside [com.example.data.model.PhotoEditState].
 */
@Immutable
data class FrameCustomizationState(
    val frameId: String = PrintFrameRegistry.ORIGINAL_WHITE_ID,
    val customBorderColorArgb: Int? = null,
    val borderThicknessScale: Float = 1.0f,
    val cornerRadiusOverride: Float? = null,
    val textureIntensityOverride: Float? = null,
    val showMemoryArea: Boolean? = null,
    val addFrameToStandard: Boolean = false,
    val customTextValues: Map<String, String> = emptyMap()
) {
    fun resolvedDefinition(): PrintFrameDefinition = PrintFrameRegistry.findById(frameId)

    fun resolvedEditableText(slot: FrameEditableTextSlot): String =
        customTextValues[slot.id] ?: slot.defaultText

    fun hasCustomTextChanges(definition: PrintFrameDefinition = resolvedDefinition()): Boolean =
        definition.editableTextSlots.any { slot ->
            val current = customTextValues[slot.id]
            current != null && current != slot.defaultText
        }

    fun effectiveBorderColorArgb(): Int {
        val def = resolvedDefinition()
        if (def.isFullBleedPoster || def.decorationStyle == FrameDecorationStyle.POSTER_FILM_POSTER) {
            return def.defaultBorderColorArgb
        }
        return customBorderColorArgb ?: def.defaultBorderColorArgb
    }

    fun effectiveStrokeColorArgb(): Int {
        val def = resolvedDefinition()
        if (def.isFullBleedPoster || def.decorationStyle == FrameDecorationStyle.POSTER_FILM_POSTER) {
            return def.defaultStrokeColorArgb
        }
        val custom = customBorderColorArgb ?: return def.defaultStrokeColorArgb
        return deriveStrokeColor(custom)
    }

    fun effectiveInkColorArgb(): Int {
        val def = resolvedDefinition()
        if (def.isFullBleedPoster || def.decorationStyle == FrameDecorationStyle.POSTER_FILM_POSTER) {
            return def.defaultInkColorArgb
        }
        val custom = customBorderColorArgb ?: return def.defaultInkColorArgb
        return deriveContrastingInkColor(custom)
    }

    fun effectiveCornerRadiusFraction(): Float =
        (cornerRadiusOverride ?: resolvedDefinition().defaultCornerRadiusFraction).coerceIn(0f, 0.06f)

    fun effectiveTextureIntensity(): Float =
        (textureIntensityOverride ?: resolvedDefinition().defaultTextureIntensity).coerceIn(0f, 1f)

    fun effectiveShowMemoryArea(formatSupportsMemoryArea: Boolean): Boolean {
        val def = resolvedDefinition()
        val baseAllowed = formatSupportsMemoryArea || addFrameToStandard
        if (!baseAllowed || !def.supportsMemoryArea) return false
        return showMemoryArea ?: def.defaultShowMemoryArea
    }

    fun isDefaultOriginalWhite(): Boolean =
        frameId == PrintFrameRegistry.ORIGINAL_WHITE_ID &&
            customBorderColorArgb == null &&
            kotlin.math.abs(borderThicknessScale - 1.0f) < 0.01f &&
            cornerRadiusOverride == null &&
            textureIntensityOverride == null &&
            showMemoryArea == null &&
            !addFrameToStandard &&
            customTextValues.isEmpty()

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("frameId", frameId)
        if (customBorderColorArgb != null) put("customBorderColorArgb", customBorderColorArgb)
        put("borderThicknessScale", borderThicknessScale.toDouble())
        if (cornerRadiusOverride != null) put("cornerRadiusOverride", cornerRadiusOverride.toDouble())
        if (textureIntensityOverride != null) put("textureIntensityOverride", textureIntensityOverride.toDouble())
        if (showMemoryArea != null) put("showMemoryArea", showMemoryArea)
        put("addFrameToStandard", addFrameToStandard)
        if (customTextValues.isNotEmpty()) {
            val textObj = JSONObject()
            customTextValues.forEach { (k, v) -> textObj.put(k, v) }
            put("customTextValues", textObj)
        }
    }

    companion object {
        val DEFAULT = FrameCustomizationState()

        const val MIN_THICKNESS_SCALE = 0.55f
        const val MAX_THICKNESS_SCALE = 1.45f
        const val MAX_CORNER_RADIUS_FRACTION = 0.06f

        /**
         * Curated harmonious border colour palette for instant customization.
         */
        val CURATED_BORDER_COLORS: List<Pair<String, Int>> = listOf(
            "Pure White" to 0xFFFFFFFF.toInt(),
            "Classic Ivory" to 0xFFFCFBF8.toInt(),
            "Warm Cream" to 0xFFF5ECDA.toInt(),
            "Vintage Sand" to 0xFFE9DEC8.toInt(),
            "Sage Mist" to 0xFFD5DFD4.toInt(),
            "Dusty Rose" to 0xFFF0DDD4.toInt(),
            "Powder Blue" to 0xFFDCE4EC.toInt(),
            "Muted Slate" to 0xFF3A3C40.toInt(),
            "Matte Charcoal" to 0xFF28282B.toInt(),
            "Darkroom Black" to 0xFF1A1817.toInt()
        )

        fun fromLegacyFrameStyle(style: PolaroidFrameStyle): FrameCustomizationState = when (style) {
            PolaroidFrameStyle.CLASSIC_WHITE -> DEFAULT
            PolaroidFrameStyle.VINTAGE_CREAM -> FrameCustomizationState(
                frameId = PrintFrameRegistry.AGED_POLAROID_ID,
                customBorderColorArgb = style.paperColorArgb,
                textureIntensityOverride = 0.20f
            )
            PolaroidFrameStyle.DARKROOM_BLACK -> FrameCustomizationState(
                frameId = PrintFrameRegistry.RETRO_BLACK_ID,
                customBorderColorArgb = style.paperColorArgb,
                textureIntensityOverride = 0.0f
            )
            PolaroidFrameStyle.SAGE_PASTEL -> FrameCustomizationState(
                frameId = PrintFrameRegistry.SAGE_GREEN_ID,
                customBorderColorArgb = style.paperColorArgb
            )
            else -> FrameCustomizationState(
                frameId = PrintFrameRegistry.ORIGINAL_WHITE_ID,
                customBorderColorArgb = style.paperColorArgb
            )
        }

        fun fromJsonObject(obj: JSONObject?, fallbackStyle: PolaroidFrameStyle): FrameCustomizationState {
            if (obj == null) return fromLegacyFrameStyle(fallbackStyle)
            val parsedId = obj.optString("frameId", "").ifBlank {
                fromLegacyFrameStyle(fallbackStyle).frameId
            }
            return FrameCustomizationState(
                frameId = PrintFrameRegistry.findById(parsedId).id,
                customBorderColorArgb = if (obj.has("customBorderColorArgb")) obj.optInt("customBorderColorArgb") else null,
                borderThicknessScale = obj.optDouble("borderThicknessScale", 1.0)
                    .toFloat()
                    .coerceIn(MIN_THICKNESS_SCALE, MAX_THICKNESS_SCALE),
                cornerRadiusOverride = if (obj.has("cornerRadiusOverride")) {
                    obj.optDouble("cornerRadiusOverride", 0.0).toFloat().coerceIn(0f, MAX_CORNER_RADIUS_FRACTION)
                } else null,
                textureIntensityOverride = if (obj.has("textureIntensityOverride")) {
                    obj.optDouble("textureIntensityOverride", 0.0).toFloat().coerceIn(0f, 1f)
                } else null,
                showMemoryArea = if (obj.has("showMemoryArea")) obj.optBoolean("showMemoryArea") else null,
                addFrameToStandard = obj.optBoolean("addFrameToStandard", false),
                customTextValues = buildMap {
                    val textObj = obj.optJSONObject("customTextValues")
                    if (textObj != null) {
                        val keys = textObj.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            put(key, textObj.optString(key, ""))
                        }
                    }
                }
            )
        }

        fun isDarkColor(argb: Int): Boolean {
            val r = ((argb shr 16) and 0xFF) / 255f
            val g = ((argb shr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val luminance = 0.2126f * r + 0.7152f * g + 0.0722f * b
            return luminance < 0.46f
        }

        fun deriveContrastingInkColor(borderColorArgb: Int): Int =
            if (isDarkColor(borderColorArgb)) 0xFFF4EFE7.toInt() else 0xFF28231F.toInt()

        fun deriveStrokeColor(borderColorArgb: Int): Int {
            val r = (borderColorArgb shr 16) and 0xFF
            val g = (borderColorArgb shr 8) and 0xFF
            val b = borderColorArgb and 0xFF
            return if (isDarkColor(borderColorArgb)) {
                android.graphics.Color.rgb(
                    (r + 24).coerceAtMost(255),
                    (g + 24).coerceAtMost(255),
                    (b + 24).coerceAtMost(255)
                )
            } else {
                android.graphics.Color.rgb(
                    (r - 22).coerceAtLeast(0),
                    (g - 22).coerceAtLeast(0),
                    (b - 22).coerceAtLeast(0)
                )
            }
        }
    }
}

/**
 * RetroGrade Signature watermark configuration.
 * Automatically enabled by default on every newly captured photograph (Bottom Right, Small, 78% opacity),
 * and freely removable or customizable per individual photo without affecting future captures.
 */
@Immutable
data class SignatureWatermarkConfig(
    val enabled: Boolean = true,
    val position: SignaturePosition = SignaturePosition.BOTTOM_RIGHT,
    val size: SignatureSize = SignatureSize.SMALL,
    val opacity: Float = DEFAULT_OPACITY
) {
    val clampedOpacity: Float get() = opacity.coerceIn(MIN_OPACITY, MAX_OPACITY)

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("position", position.name)
        put("size", size.name)
        put("opacity", clampedOpacity.toDouble())
    }

    companion object {
        const val MIN_OPACITY = 0.25f
        const val MAX_OPACITY = 1.0f
        const val DEFAULT_OPACITY = 0.78f

        /** Default automatic watermark applied to every newly captured photograph. */
        val DEFAULT = SignatureWatermarkConfig(
            enabled = true,
            position = SignaturePosition.BOTTOM_RIGHT,
            size = SignatureSize.SMALL,
            opacity = DEFAULT_OPACITY
        )

        /** Explicitly disabled watermark (used for legacy photos without signature metadata and Original compare). */
        val DISABLED = SignatureWatermarkConfig(
            enabled = false,
            position = SignaturePosition.BOTTOM_RIGHT,
            size = SignatureSize.SMALL,
            opacity = DEFAULT_OPACITY
        )

        fun fromJsonObject(obj: JSONObject?): SignatureWatermarkConfig {
            if (obj == null) return DISABLED
            return SignatureWatermarkConfig(
                enabled = obj.optBoolean("enabled", false),
                position = SignaturePosition.fromName(obj.optString("position", SignaturePosition.BOTTOM_RIGHT.name)),
                size = SignatureSize.fromName(obj.optString("size", SignatureSize.SMALL.name)),
                opacity = obj.optDouble("opacity", DEFAULT_OPACITY.toDouble())
                    .toFloat()
                    .coerceIn(MIN_OPACITY, MAX_OPACITY)
            )
        }
    }
}
