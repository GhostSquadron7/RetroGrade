package com.example.data.model

import androidx.compose.runtime.Immutable

/**
 * Defines how each photographic mode crops or preserves sensor frames.
 */
enum class FrameCropPolicy {
    /** Fixed instant-film print window center-crop (Classic, Mini, Square). */
    CENTER_CROP_TO_WINDOW,
    /** Three stacked 5:4 photobooth triptych panels (Strip). */
    STRIP_TRIPTYCH_5_4,
    /** Dynamic user-selected aspect ratio or uncropped native sensor framing (Standard). */
    STANDARD_DYNAMIC_OR_NATIVE
}

/**
 * Defines post-capture presentation & animation behavior per photographic mode.
 */
enum class FrameAnimationStyle {
    /** Authentic instant-film ejection out of the roller/Dynamic Island with chemical emulsion development. */
    INSTANT_FILM_DEVELOP,
    /** Clean borderless film photograph reveal without compulsory instant-film paper borders or emulsion lock. */
    BORDERLESS_FILM_REVEAL
}

/**
 * Independent paper border & card presentation specification for a photographic frame mode.
 */
@Immutable
data class FrameBorderSpec(
    val hasPaperBorder: Boolean,
    val topFraction: Float,
    val sideFraction: Float,
    val bottomFraction: Float,
    val previewCornerRadiusDp: Float,
    val previewSidePadDp: Float,
    val previewTopPadDp: Float,
    val previewBottomPadDp: Float
)

/**
 * Independent handwritten memory / caption chin area specification for a photographic frame mode.
 */
@Immutable
data class FrameMemoryAreaSpec(
    val supportsCaption: Boolean,
    val requiresChin: Boolean,
    val previewChinHeightDp: Float
)

/**
 * Dedicated, independent frame configuration for each RetroGrade photographic mode
 * (Classic, Mini, Square, Strip, Standard).
 *
 * Strictly decouples:
 * - Live viewfinder framing aspect ratio
 * - Captured image aspect ratio & crop policy
 * - Final print borders & paper dimensions
 * - Bottom handwritten memory / caption area
 * - Maximum export resolution
 * - Frame-specific post-capture animation style
 */
@Immutable
data class FrameConfiguration(
    val format: PhotoFormat,
    val defaultViewfinderAspectRatio: Float,
    val defaultImageAspectRatio: Float,
    val borderSpec: FrameBorderSpec,
    val memoryAreaSpec: FrameMemoryAreaSpec,
    val cropPolicy: FrameCropPolicy,
    val exportMaxDimensionPx: Int = DEFAULT_EXPORT_MAX_DIMENSION_PX,
    val supportsDateStamp: Boolean = true,
    val supportsStandardAspectRatioSelector: Boolean = false,
    val animationStyle: FrameAnimationStyle = FrameAnimationStyle.INSTANT_FILM_DEVELOP
) {
    /**
     * Resolves the exact live camera viewfinder aspect ratio (`width / height`) for this mode.
     * Guarantees accurate framing that matches the final captured photograph with zero digital zoom.
     */
    fun resolveViewfinderAspectRatio(
        standardAspectRatio: StandardAspectRatio = StandardAspectRatio.DEFAULT,
        nativeSensorAspectRatio: Float? = null,
        isLandscape: Boolean = false
    ): Float = when (cropPolicy) {
        FrameCropPolicy.STANDARD_DYNAMIC_OR_NATIVE ->
            standardAspectRatio.resolveViewfinderAspectRatio(
                isLandscape = isLandscape,
                nativeSensorAspectRatio = nativeSensorAspectRatio
            )
        FrameCropPolicy.CENTER_CROP_TO_WINDOW,
        FrameCropPolicy.STRIP_TRIPTYCH_5_4 -> defaultViewfinderAspectRatio
    }

    /**
     * Resolves the exact still-capture crop aspect ratio (`width / height`).
     * Returns `null` when [cropPolicy] is [FrameCropPolicy.STANDARD_DYNAMIC_OR_NATIVE] and
     * [standardAspectRatio] is [StandardAspectRatio.ORIGINAL] so the full native sensor image is preserved.
     */
    fun resolveCaptureCropAspectRatio(
        standardAspectRatio: StandardAspectRatio = StandardAspectRatio.DEFAULT,
        isLandscape: Boolean = false
    ): Float? = when (cropPolicy) {
        FrameCropPolicy.STANDARD_DYNAMIC_OR_NATIVE ->
            standardAspectRatio.resolveCaptureCropAspectRatio(isLandscape = isLandscape)
        FrameCropPolicy.CENTER_CROP_TO_WINDOW,
        FrameCropPolicy.STRIP_TRIPTYCH_5_4 -> defaultImageAspectRatio
    }

    companion object {
        const val DEFAULT_EXPORT_MAX_DIMENSION_PX: Int = 2400
    }
}

/**
 * Central registry providing a dedicated, independent [FrameConfiguration] for every [PhotoFormat].
 */
object FrameConfigurationRegistry {

    val classic: FrameConfiguration = FrameConfiguration(
        format = PhotoFormat.CLASSIC_POLAROID,
        defaultViewfinderAspectRatio = 1f,
        defaultImageAspectRatio = 1f,
        borderSpec = FrameBorderSpec(
            hasPaperBorder = true,
            topFraction = 0.08f,
            sideFraction = 0.075f,
            bottomFraction = 0.28f,
            previewCornerRadiusDp = 6f,
            previewSidePadDp = 15f,
            previewTopPadDp = 16f,
            previewBottomPadDp = 30f
        ),
        memoryAreaSpec = FrameMemoryAreaSpec(
            supportsCaption = true,
            requiresChin = true,
            previewChinHeightDp = 30f
        ),
        cropPolicy = FrameCropPolicy.CENTER_CROP_TO_WINDOW,
        exportMaxDimensionPx = FrameConfiguration.DEFAULT_EXPORT_MAX_DIMENSION_PX,
        supportsDateStamp = true,
        supportsStandardAspectRatioSelector = false,
        animationStyle = FrameAnimationStyle.INSTANT_FILM_DEVELOP
    )

    val mini: FrameConfiguration = FrameConfiguration(
        format = PhotoFormat.MINI_POLAROID,
        defaultViewfinderAspectRatio = 0.74f,
        defaultImageAspectRatio = 0.74f,
        borderSpec = FrameBorderSpec(
            hasPaperBorder = true,
            topFraction = 0.07f,
            sideFraction = 0.075f,
            bottomFraction = 0.22f,
            previewCornerRadiusDp = 6f,
            previewSidePadDp = 13f,
            previewTopPadDp = 13f,
            previewBottomPadDp = 24f
        ),
        memoryAreaSpec = FrameMemoryAreaSpec(
            supportsCaption = true,
            requiresChin = true,
            previewChinHeightDp = 30f
        ),
        cropPolicy = FrameCropPolicy.CENTER_CROP_TO_WINDOW,
        exportMaxDimensionPx = FrameConfiguration.DEFAULT_EXPORT_MAX_DIMENSION_PX,
        supportsDateStamp = true,
        supportsStandardAspectRatioSelector = false,
        animationStyle = FrameAnimationStyle.INSTANT_FILM_DEVELOP
    )

    val square: FrameConfiguration = FrameConfiguration(
        format = PhotoFormat.SQUARE_INSTANT,
        defaultViewfinderAspectRatio = 1f,
        defaultImageAspectRatio = 1f,
        borderSpec = FrameBorderSpec(
            hasPaperBorder = true,
            topFraction = 0.06f,
            sideFraction = 0.06f,
            bottomFraction = 0.18f,
            previewCornerRadiusDp = 6f,
            previewSidePadDp = 11f,
            previewTopPadDp = 11f,
            previewBottomPadDp = 15f
        ),
        memoryAreaSpec = FrameMemoryAreaSpec(
            supportsCaption = true,
            requiresChin = true,
            previewChinHeightDp = 30f
        ),
        cropPolicy = FrameCropPolicy.CENTER_CROP_TO_WINDOW,
        exportMaxDimensionPx = FrameConfiguration.DEFAULT_EXPORT_MAX_DIMENSION_PX,
        supportsDateStamp = true,
        supportsStandardAspectRatioSelector = false,
        animationStyle = FrameAnimationStyle.INSTANT_FILM_DEVELOP
    )

    val strip: FrameConfiguration = FrameConfiguration(
        format = PhotoFormat.VERTICAL_STRIP,
        defaultViewfinderAspectRatio = 0.62f,
        defaultImageAspectRatio = 1.25f,
        borderSpec = FrameBorderSpec(
            hasPaperBorder = true,
            topFraction = 0.045f,
            sideFraction = 0.075f,
            bottomFraction = 0.11f,
            previewCornerRadiusDp = 6f,
            previewSidePadDp = 13f,
            previewTopPadDp = 13f,
            previewBottomPadDp = 24f
        ),
        memoryAreaSpec = FrameMemoryAreaSpec(
            supportsCaption = true,
            requiresChin = true,
            previewChinHeightDp = 30f
        ),
        cropPolicy = FrameCropPolicy.STRIP_TRIPTYCH_5_4,
        exportMaxDimensionPx = FrameConfiguration.DEFAULT_EXPORT_MAX_DIMENSION_PX,
        supportsDateStamp = true,
        supportsStandardAspectRatioSelector = false,
        animationStyle = FrameAnimationStyle.INSTANT_FILM_DEVELOP
    )

    val standard: FrameConfiguration = FrameConfiguration(
        format = PhotoFormat.STANDARD_PHOTO,
        defaultViewfinderAspectRatio = 3f / 4f,
        defaultImageAspectRatio = 3f / 4f,
        borderSpec = FrameBorderSpec(
            hasPaperBorder = false,
            topFraction = 0f,
            sideFraction = 0f,
            bottomFraction = 0f,
            previewCornerRadiusDp = 12f,
            previewSidePadDp = 0f,
            previewTopPadDp = 0f,
            previewBottomPadDp = 0f
        ),
        memoryAreaSpec = FrameMemoryAreaSpec(
            supportsCaption = false,
            requiresChin = false,
            previewChinHeightDp = 0f
        ),
        cropPolicy = FrameCropPolicy.STANDARD_DYNAMIC_OR_NATIVE,
        exportMaxDimensionPx = FrameConfiguration.DEFAULT_EXPORT_MAX_DIMENSION_PX,
        supportsDateStamp = true,
        supportsStandardAspectRatioSelector = true,
        animationStyle = FrameAnimationStyle.BORDERLESS_FILM_REVEAL
    )

    fun forFormat(format: PhotoFormat): FrameConfiguration = when (format) {
        PhotoFormat.CLASSIC_POLAROID -> classic
        PhotoFormat.MINI_POLAROID -> mini
        PhotoFormat.SQUARE_INSTANT -> square
        PhotoFormat.VERTICAL_STRIP -> strip
        PhotoFormat.STANDARD_PHOTO -> standard
    }
}
