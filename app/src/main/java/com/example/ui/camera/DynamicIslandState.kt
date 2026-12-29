package com.example.ui.camera

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import com.example.data.model.FilmFilter
import com.example.data.model.FrameAnimationStyle
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StandardAspectRatio
import com.example.data.model.StripCaptureMode
import com.example.data.model.StripPanelEditState
import com.example.frame.SignatureWatermarkConfig
import com.example.preset.PresetRegistry

/**
 * Six-stage lifecycle for the RetroGrade Dynamic Island Polaroid Ejection experience.
 */
enum class DynamicIslandStage {
    /** Hidden or collapsed tightly around the camera cutout when camera is inactive. */
    CLOSED,
    /** Expanded sleek black capsule at the cutout with camera icon & ready indicator. */
    EXPANDED,
    /** Shutter pressed: CameraX capturing real frame while pill pulses gently. */
    CAPTURING,
    /** Physical Polaroid sliding downward out of the bottom edge of the Dynamic Island pill, then expanding to screen center. */
    EJECTING,
    /** Natural 3–5 second analog chemical film reveal with shake-to-develop and Skip option. */
    DEVELOPING,
    /** Completed crisp Polaroid card with caption editor and Save, Share, Edit, Retake actions. */
    COMPLETED
}

/**
 * Active capture and ejection session managed safely inside CameraViewModel.
 */
@Stable
data class DynamicIslandSession(
    val stage: DynamicIslandStage = DynamicIslandStage.CLOSED,
    val capturePath: String = "",
    val format: PhotoFormat = PhotoFormat.SQUARE_INSTANT,
    val standardAspectRatio: StandardAspectRatio = StandardAspectRatio.DEFAULT,
    val capturedInLandscape: Boolean? = null,
    val filter: FilmFilter = FilmFilter.POLAROID_600,
    val presetId: String = PresetRegistry.defaultCameraPreset.id,
    val frameStyle: PolaroidFrameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
    val showDateStamp: Boolean = true,
    val signatureWatermark: SignatureWatermarkConfig = SignatureWatermarkConfig.DEFAULT,
    val previewBitmap: Bitmap? = null,
    val stripCaptureMode: StripCaptureMode = StripCaptureMode.SINGLE_SHOT,
    val stripPanels: List<StripPanelEditState> = emptyList(),
    val stripPreviewBitmaps: List<Bitmap> = emptyList(),
    val tripleShotCapturedCount: Int = 0,
    val caption: String = "",
    val developProgress: Float = 0f,
    val shakeCount: Int = 0,
    val savedPhotoId: Long? = null,
    val isSavingAction: Boolean = false,
    val errorMessage: String? = null
) {
    val isBorderlessStandardReveal: Boolean
        get() = format.frameConfig.animationStyle == FrameAnimationStyle.BORDERLESS_FILM_REVEAL

    val isTripleShotPrint: Boolean
        get() = format.isStrip &&
            stripCaptureMode == StripCaptureMode.TRIPLE_SHOT &&
            stripPanels.size == 3

    val isTripleShotActiveInCamera: Boolean
        get() = format.isStrip && stripCaptureMode == StripCaptureMode.TRIPLE_SHOT

    val isPrintOverlayActive: Boolean
        get() = stage == DynamicIslandStage.EJECTING ||
            stage == DynamicIslandStage.DEVELOPING ||
            stage == DynamicIslandStage.COMPLETED

    val isBusyWithCapture: Boolean
        get() = stage == DynamicIslandStage.CAPTURING ||
            stage == DynamicIslandStage.EJECTING
}
