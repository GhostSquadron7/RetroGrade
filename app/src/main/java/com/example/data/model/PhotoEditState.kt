package com.example.data.model

import java.util.UUID

enum class CropPreset(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    SQUARE_1_1("1:1", 1f),
    PORTRAIT_4_5("4:5", 4f / 5f),
    CLASSIC_3_4("3:4", 3f / 4f),
    LANDSCAPE_4_3("4:3", 4f / 3f),
    TALL_9_16("9:16", 9f / 16f)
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
 * Full immutable snapshot of all editor adjustments, enabling clean Undo/Redo stacks.
 */
data class PhotoEditState(
    val filter: FilmFilter = FilmFilter.ORIGINAL,
    val brightness: Float = 0f,     // -1f..1f
    val contrast: Float = 1f,       // 0.5f..1.8f
    val saturation: Float = 1f,     // 0f..2f
    val exposure: Float = 0f,       // -1f..1f
    val temperature: Float = 0f,    // -1f..1f (cool -> warm)
    val grain: Float = 0.12f,       // 0f..1f
    val vignette: Float = 0.15f,    // 0f..1f
    val format: PhotoFormat = PhotoFormat.CLASSIC_POLAROID,
    val frameStyle: PolaroidFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
    val caption: String = "",
    val showDateStamp: Boolean = true,
    val rotationDegrees: Int = 0,   // 0, 90, 180, 270
    val cropPreset: CropPreset = CropPreset.ORIGINAL,
    val stickers: List<StickerOverlay> = emptyList(),
    val textOverlays: List<TextOverlay> = emptyList(),
    val brushStrokes: List<BrushStroke> = emptyList()
)
