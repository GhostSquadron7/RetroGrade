package com.example.camera

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Surface
import android.view.TextureView
import androidx.annotation.RequiresApi
import androidx.camera.core.MeteringPointFactory
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.core.content.ContextCompat
import com.example.imaging.AnalogGradingEngine
import com.example.preset.ColorGradingParams
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Hardware-accelerated real-time camera preview supporting BOTH:
 * 1. Direct Android Camera2 multi-camera streaming via [attachCamera2Target] (primary engine), AND
 * 2. CameraX [Preview.SurfaceProvider] fallback compatibility.
 *
 * Uses [TextureView] (managed by HWUI RenderThread) instead of a standalone `GLSurfaceView`:
 * - Eliminates secondary `EGLContext` / `SurfaceTexture(oesTextureId)` `eglQueryContext`
 *   (`EGL_BAD_ATTRIBUTE`) errors on Android Emulators and diverse GPU HALs.
 * - Natively honors Jetpack Compose rounded-corner clipping, animations, and overlays.
 * - On Android 13+ (API 33+), runs an exact AGSL [RuntimeShader] via [RenderEffect] evaluating
 *   all 11 analog grading stages identically to [com.example.imaging.AnalogGradingEngine].
 * - On Android 8–12 (API 26–32), falls back gracefully to hardware [ColorMatrixColorFilter].
 * - Keeps the previous sensor frame visible while switching physical lenses for flicker-free
 *   optical transitions while preserving the active film preset.
 */
class LiveFilterCameraView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : TextureView(context, attrs), TextureView.SurfaceTextureListener {

    private data class PendingCamera2Target(
        val bufferWidth: Int,
        val bufferHeight: Int,
        val sensorOrientation: Int,
        val displayRotation: Int,
        val onSurfaceReady: (Surface) -> Unit
    )

    var onGlInitializationFailed: (() -> Unit)? = null
    var onAgslAvailabilityChanged: ((Boolean) -> Unit)? = null

    /** True while Android 13+ AGSL RuntimeShader is actively rendering live film grading & light leaks. */
    val isAgslActive: Boolean get() = agslSupported

    private var currentSurfaceTexture: SurfaceTexture? = null
    private var activeSurface: Surface? = null
    private var activeSurfaceSource: SurfaceTexture? = null
    private var pendingCamera2Target: PendingCamera2Target? = null
    private var pendingSurfaceRequest: SurfaceRequest? = null

    private var bufferWidth: Int = 1280
    private var bufferHeight: Int = 960
    private var sensorOrientation: Int = 90
    private var displayRotation: Int = Surface.ROTATION_0
    private var horizontalFlip: Boolean = false
    private var isCameraXSource: Boolean = false
    private var cameraXRotationDegrees: Int = 0

    private var targetGrading: ColorGradingParams = ColorGradingParams.IDENTITY
    private var currentGrading: ColorGradingParams = ColorGradingParams.IDENTITY
    private var sensorNormR: Float = 1f
    private var sensorNormG: Float = 1f
    private var sensorNormB: Float = 1f
    private var pendingSensorNormR: Float? = null
    private var pendingSensorNormG: Float? = null
    private var pendingSensorNormB: Float? = null

    private var agslShader: RuntimeShader? = null
    private var agslSupported: Boolean = false
    private val legacyPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private var isTransitionAnimating: Boolean = false
    private var isAwaitingFirstFrameAfterSwitch: Boolean = false
    private var isPaused: Boolean = false
    private var lastGrainUpdateElapsedMs: Long = 0L
    private var grainSeed: Float = 0f

    var onFirstFrameAfterTransition: (() -> Unit)? = null

    private val transitionStepRunnable = Runnable {
        stepGradingAnimation()
    }

    private val lensTransitionFallbackRunnable = Runnable {
        if (isAwaitingFirstFrameAfterSwitch) {
            completeLensTransitionOnFirstFrame()
        }
    }

    val surfaceProvider: Preview.SurfaceProvider = Preview.SurfaceProvider { request ->
        runOnUiThread {
            attachSurfaceRequest(request)
        }
    }

    val meteringPointFactory: MeteringPointFactory
        get() = SurfaceOrientedMeteringPointFactory(
            width.coerceAtLeast(1).toFloat(),
            height.coerceAtLeast(1).toFloat()
        )

    init {
        isOpaque = true
        surfaceTextureListener = this
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            initAgslShaderApi33()
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun initAgslShaderApi33() {
        val shader = runCatching { RuntimeShader(AGSL_FILM_SHADER) }.getOrNull()
        agslShader = shader
        agslSupported = shader != null
        onAgslAvailabilityChanged?.invoke(agslSupported)
    }

    /**
     * Attaches a direct Camera2 output stream with exact buffer dimensions and display-aligned
     * orientation. Reuses the existing [TextureView] [SurfaceTexture] so switching physical lenses
     * keeps the last frame visible seamlessly without recreating EGL contexts or resetting presets.
     */
    fun attachCamera2Target(
        bufferWidth: Int,
        bufferHeight: Int,
        sensorOrientation: Int,
        displayRotation: Int,
        onSurfaceReady: (Surface) -> Unit
    ) {
        runOnUiThread {
            pendingSurfaceRequest?.willNotProvideSurface()
            pendingSurfaceRequest = null
            isCameraXSource = false
            pendingCamera2Target = PendingCamera2Target(
                bufferWidth = bufferWidth.coerceAtLeast(1),
                bufferHeight = bufferHeight.coerceAtLeast(1),
                sensorOrientation = ((sensorOrientation % 360) + 360) % 360,
                displayRotation = displayRotation,
                onSurfaceReady = onSurfaceReady
            )
            provideCamera2SurfaceIfReady()
        }
    }

    /**
     * Smoothly updates the live GPU grading parameters without interrupting the camera stream.
     */
    fun updateGrading(params: ColorGradingParams, immediate: Boolean = false) {
        runOnUiThread {
            if (!immediate && params == targetGrading && isApproximatelyEqual(currentGrading, params)) {
                return@runOnUiThread
            }
            targetGrading = params
            if (immediate) {
                currentGrading = params
                stopGradingAnimation()
                applyVisualEffect()
            } else if (!isApproximatelyEqual(currentGrading, params)) {
                startGradingAnimation()
            } else {
                currentGrading = params
                applyVisualEffect()
            }
        }
    }

    /**
     * Marks the start of a genuine physical lens switch.
     * The existing [TextureView] [SurfaceTexture] keeps displaying the last valid GPU frame
     * (preventing black flashes), while any incoming per-lens sensor color normalization is
     * staged and committed atomically on the very first real frame from the new sensor.
     */
    fun beginLensTransition() {
        runOnUiThread {
            isAwaitingFirstFrameAfterSwitch = true
            removeCallbacks(lensTransitionFallbackRunnable)
            postDelayed(lensTransitionFallbackRunnable, LENS_TRANSITION_TIMEOUT_MS)
        }
    }

    private fun completeLensTransitionOnFirstFrame() {
        isAwaitingFirstFrameAfterSwitch = false
        removeCallbacks(lensTransitionFallbackRunnable)
        val pR = pendingSensorNormR
        val pG = pendingSensorNormG
        val pB = pendingSensorNormB
        if (pR != null && pG != null && pB != null) {
            sensorNormR = pR
            sensorNormG = pG
            sensorNormB = pB
            pendingSensorNormR = null
            pendingSensorNormG = null
            pendingSensorNormB = null
            applyVisualEffect()
        }
        onFirstFrameAfterTransition?.invoke()
    }

    /**
     * Applies subtle per-lens white-point normalization when switching physical sensors so film
     * aesthetics remain consistent across ultrawide, wide, telephoto, and periscope optics.
     */
    fun updateSensorColorNorm(gainR: Float, gainG: Float, gainB: Float) {
        runOnUiThread {
            if (isAwaitingFirstFrameAfterSwitch) {
                pendingSensorNormR = gainR
                pendingSensorNormG = gainG
                pendingSensorNormB = gainB
            } else {
                sensorNormR = gainR
                sensorNormG = gainG
                sensorNormB = gainB
                applyVisualEffect()
            }
        }
    }

    /**
     * Toggles horizontal preview flip cleanly via TextureView matrix without restarting streams.
     */
    fun setHorizontalFlip(flipped: Boolean) {
        runOnUiThread {
            if (horizontalFlip != flipped) {
                horizontalFlip = flipped
                applyPreviewTransform()
            }
        }
    }

    /** True while GPU rendering, shader uniforms, and transition animations are suspended for background. */
    val isGpuPaused: Boolean get() = isPaused

    /** True while a live preview Surface is allocated on this TextureView. */
    val hasActivePreviewSurface: Boolean get() = activeSurface?.isValid == true

    fun onPause() {
        runOnUiThread {
            isPaused = true
            isAwaitingFirstFrameAfterSwitch = false
            removeCallbacks(lensTransitionFallbackRunnable)
            pendingSensorNormR = null
            pendingSensorNormG = null
            pendingSensorNormB = null
            stopGradingAnimation()
            pendingCamera2Target = null
            pendingSurfaceRequest?.willNotProvideSurface()
            pendingSurfaceRequest = null
            activeSurface?.release()
            activeSurface = null
            activeSurfaceSource = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRenderEffect(null)
            } else {
                setLayerType(LAYER_TYPE_NONE, null)
            }
        }
    }

    fun onResume() {
        runOnUiThread {
            isPaused = false
            if (!isApproximatelyEqual(currentGrading, targetGrading)) {
                startGradingAnimation()
            } else {
                applyVisualEffect()
            }
        }
    }

    fun releaseResources() {
        runOnUiThread {
            isAwaitingFirstFrameAfterSwitch = false
            removeCallbacks(lensTransitionFallbackRunnable)
            pendingSensorNormR = null
            pendingSensorNormG = null
            pendingSensorNormB = null
            stopGradingAnimation()
            pendingCamera2Target = null
            pendingSurfaceRequest?.willNotProvideSurface()
            pendingSurfaceRequest = null
            activeSurface?.release()
            activeSurface = null
            activeSurfaceSource = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRenderEffect(null)
            } else {
                setLayerType(LAYER_TYPE_NONE, null)
            }
        }
    }

    // -------------------------------------------------------------------------
    // TextureView.SurfaceTextureListener
    // -------------------------------------------------------------------------

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        currentSurfaceTexture = surface
        applyPreviewTransform()
        applyVisualEffect()
        provideCamera2SurfaceIfReady()
        provideSurfaceRequestIfReady()
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        currentSurfaceTexture = surface
        applyPreviewTransform()
        applyVisualEffect()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stopGradingAnimation()
        activeSurface?.release()
        activeSurface = null
        activeSurfaceSource = null
        if (currentSurfaceTexture === surface) {
            currentSurfaceTexture = null
        }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        if (isAwaitingFirstFrameAfterSwitch) {
            completeLensTransitionOnFirstFrame()
        }
        if (!isPaused && agslSupported && currentGrading.grain > 0.01f && !isTransitionAnimating) {
            val nowMs = SystemClock.elapsedRealtime()
            // Throttle grain seed RenderEffect rebuilds to ~8 Hz (every 125ms) to preserve
            // organic analog motion while slashing JNI/RenderThread object churn by ~70%.
            if (nowMs - lastGrainUpdateElapsedMs >= GRAIN_UPDATE_INTERVAL_MS) {
                lastGrainUpdateElapsedMs = nowMs
                grainSeed = ((grainSeed + 0.031f) % 17.0f)
                applyVisualEffect()
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyPreviewTransform()
        applyVisualEffect()
    }

    // -------------------------------------------------------------------------
    // Surface provisioning
    // -------------------------------------------------------------------------

    private fun provideCamera2SurfaceIfReady() {
        val target = pendingCamera2Target ?: return
        val st = currentSurfaceTexture ?: surfaceTexture ?: return
        pendingCamera2Target = null

        bufferWidth = target.bufferWidth
        bufferHeight = target.bufferHeight
        sensorOrientation = target.sensorOrientation
        displayRotation = target.displayRotation
        st.setDefaultBufferSize(bufferWidth, bufferHeight)

        val surface = if (activeSurface != null && activeSurface?.isValid == true && activeSurfaceSource === st) {
            activeSurface!!
        } else {
            activeSurface?.release()
            Surface(st).also {
                activeSurface = it
                activeSurfaceSource = st
            }
        }

        applyPreviewTransform()
        applyVisualEffect()
        target.onSurfaceReady(surface)
    }

    private fun attachSurfaceRequest(request: SurfaceRequest) {
        pendingCamera2Target = null
        pendingSurfaceRequest?.willNotProvideSurface()
        pendingSurfaceRequest = request
        isCameraXSource = true
        bufferWidth = request.resolution.width.coerceAtLeast(1)
        bufferHeight = request.resolution.height.coerceAtLeast(1)
        val mainExec = ContextCompat.getMainExecutor(context)
        request.setTransformationInfoListener(mainExec) { info ->
            cameraXRotationDegrees = info.rotationDegrees
            applyPreviewTransform()
        }
        provideSurfaceRequestIfReady()
    }

    private fun provideSurfaceRequestIfReady() {
        val request = pendingSurfaceRequest ?: return
        val st = currentSurfaceTexture ?: surfaceTexture ?: return
        pendingSurfaceRequest = null

        st.setDefaultBufferSize(request.resolution.width, request.resolution.height)
        activeSurface?.release()
        val surface = Surface(st)
        activeSurface = surface
        activeSurfaceSource = st
        applyPreviewTransform()
        applyVisualEffect()

        val mainExec = ContextCompat.getMainExecutor(context)
        request.provideSurface(surface, mainExec) {
            surface.release()
            if (activeSurface === surface) {
                activeSurface = null
                activeSurfaceSource = null
            }
        }
    }

    // -------------------------------------------------------------------------
    // Aspect-Ratio FILL_CENTER + Display Rotation + Mirroring Transform
    // -------------------------------------------------------------------------

    private fun applyPreviewTransform() {
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        if (viewW <= 0f || viewH <= 0f || bufferWidth <= 0 || bufferHeight <= 0) return

        val matrix = Matrix()
        val centerX = viewW / 2f
        val centerY = viewH / 2f

        val deviceDegrees = if (isCameraXSource) {
            0
        } else {
            when (displayRotation) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
        }

        // Camera2 HAL bakes sensorOrientation into TextureView's internal SurfaceTexture transform
        // for natural orientation (ROTATION_0), so natural upright buffer dimensions swap on 90°/270° sensors.
        val isSensorPortrait = if (isCameraXSource) {
            (cameraXRotationDegrees % 180) != 0
        } else {
            (sensorOrientation % 180) != 0
        }
        val natW = if (isSensorPortrait) bufferHeight.toFloat() else bufferWidth.toFloat()
        val natH = if (isSensorPortrait) bufferWidth.toFloat() else bufferHeight.toFloat()

        val isDisplayLandscape = (deviceDegrees == 90 || deviceDegrees == 270)
        val contentW = if (isDisplayLandscape) natH else natW
        val contentH = if (isDisplayLandscape) natW else natH

        // FILL_CENTER: scale uniformly so content covers the full viewfinder with zero stretching
        val coverScale = max(viewW / contentW, viewH / contentH)
        val renderedW = contentW * coverScale
        val renderedH = contentH * coverScale

        if (deviceDegrees != 0) {
            matrix.postRotate(-deviceDegrees.toFloat(), centerX, centerY)
        }

        val scaleX = if (isDisplayLandscape) renderedW / viewH else renderedW / viewW
        val scaleY = if (isDisplayLandscape) renderedH / viewW else renderedH / viewH
        matrix.postScale(scaleX, scaleY, centerX, centerY)

        if (horizontalFlip) {
            matrix.postScale(-1f, 1f, centerX, centerY)
        }

        setTransform(matrix)
    }

    // -------------------------------------------------------------------------
    // Smooth Preset Transition Animation & GPU Shader / ColorMatrix Rendering
    // -------------------------------------------------------------------------

    private fun startGradingAnimation() {
        if (isPaused) {
            currentGrading = targetGrading
            applyVisualEffect()
            return
        }
        if (!isTransitionAnimating) {
            isTransitionAnimating = true
            postOnAnimation(transitionStepRunnable)
        }
    }

    private fun stopGradingAnimation() {
        isTransitionAnimating = false
        removeCallbacks(transitionStepRunnable)
    }

    private fun stepGradingAnimation() {
        if (!isTransitionAnimating || isPaused) return
        val target = targetGrading
        if (isApproximatelyEqual(currentGrading, target)) {
            currentGrading = target
            isTransitionAnimating = false
            applyVisualEffect()
            return
        }
        val blended = ColorGradingParams.lerp(currentGrading, target, 0.28f)
        currentGrading = if (isApproximatelyEqual(blended, target)) {
            isTransitionAnimating = false
            target
        } else {
            blended
        }
        applyVisualEffect()
        if (isTransitionAnimating) {
            postOnAnimation(transitionStepRunnable)
        }
    }

    private fun applyVisualEffect() {
        if (isPaused) return
        val g = currentGrading
        val neutralNorm = abs(sensorNormR - 1f) < 0.002f &&
            abs(sensorNormG - 1f) < 0.002f &&
            abs(sensorNormB - 1f) < 0.002f

        if (g.isIdentity && neutralNorm) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRenderEffect(null)
            } else {
                setLayerType(LAYER_TYPE_NONE, null)
            }
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslSupported) {
            val applied = applyAgslRenderEffectApi33(g)
            if (applied) return
        }

        val cm = buildApproximateColorMatrix(g, sensorNormR, sensorNormG, sensorNormB)
        val filter = ColorMatrixColorFilter(cm)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setRenderEffect(RenderEffect.createColorFilterEffect(filter))
        } else {
            legacyPaint.colorFilter = filter
            setLayerType(LAYER_TYPE_HARDWARE, legacyPaint)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun applyAgslRenderEffectApi33(g: ColorGradingParams): Boolean {
        val shader = agslShader ?: return false
        return runCatching {
            val resW = width.coerceAtLeast(1).toFloat()
            val resH = height.coerceAtLeast(1).toFloat()
            shader.setFloatUniform("uResolution", resW, resH)
            shader.setFloatUniform("uSensorNorm", sensorNormR, sensorNormG, sensorNormB)
            shader.setFloatUniform("uExposure", g.exposure)
            shader.setFloatUniform("uBrightness", g.brightness)
            shader.setFloatUniform("uContrast", g.contrast)
            shader.setFloatUniform("uSaturation", g.saturation)
            shader.setFloatUniform("uTemperature", g.temperature)
            shader.setFloatUniform("uTint", g.tint)
            shader.setFloatUniform("uHighlights", g.highlights)
            shader.setFloatUniform("uShadows", g.shadows)
            shader.setFloatUniform("uFade", g.fade)
            shader.setFloatUniform("uGrain", g.grain)
            shader.setFloatUniform("uVignette", g.vignette)
            shader.setFloatUniform("uSharpness", g.sharpness)
            shader.setFloatUniform("uShadowTint", g.shadowTintR, g.shadowTintG, g.shadowTintB)
            shader.setFloatUniform("uHighlightTint", g.highlightTintR, g.highlightTintG, g.highlightTintB)
            shader.setFloatUniform("uMatRow0", g.m00, g.m01, g.m02)
            shader.setFloatUniform("uMatRow1", g.m10, g.m11, g.m12)
            shader.setFloatUniform("uMatRow2", g.m20, g.m21, g.m22)
            shader.setFloatUniform("uMonoAmount", g.monochromeAmount)
            shader.setFloatUniform("uBwWeights", g.bwWeightR, g.bwWeightG, g.bwWeightB)
            shader.setFloatUniform("uSepiaAmount", g.sepiaAmount)
            shader.setFloatUniform("uGrainSeed", grainSeed)

            // Spatially varying XMP Linear Gradient Light Leak Wash uniforms
            val lin = g.linearLeak
            if (lin.isEffectivelyActive) {
                val vx = lin.fullX - lin.zeroX
                val vy = lin.fullY - lin.zeroY
                val invLenSq = 1f / max(vx * vx + vy * vy, 0.0001f)
                val (lr, lg, lb) = AnalogGradingEngine.hueDegreesToRgb(lin.toningHueDeg)
                shader.setFloatUniform("uLinGeom", lin.zeroX, lin.zeroY, vx * invLenSq, vy * invLenSq)
                shader.setFloatUniform("uLinColor", lr, lg, lb, lin.effectiveStrength)
                shader.setFloatUniform("uLinOptics", lin.toningSaturation, lin.localExposure, lin.localTemperature, lin.localTint)
            } else {
                shader.setFloatUniform("uLinGeom", 0f, 0f, 1f, 0f)
                shader.setFloatUniform("uLinColor", 0f, 0f, 0f, 0f)
                shader.setFloatUniform("uLinOptics", 0f, 0f, 0f, 0f)
            }

            // Spatially varying XMP Radial Gradient Light Leak Hotspot uniforms
            val rad = g.radialLeak
            if (rad.isEffectivelyActive) {
                val cx = (rad.left + rad.right) * 0.5f
                val cy = (rad.top + rad.bottom) * 0.5f
                val invRx = 1f / max(abs(rad.right - rad.left) * 0.5f, 0.001f)
                val invRy = 1f / max(abs(rad.bottom - rad.top) * 0.5f, 0.001f)
                val angleRad = -rad.angleDegrees * (PI.toFloat() / 180f)
                val f = (rad.feather / 100f).coerceIn(0.01f, 1f)
                val inner = max(0f, 1f - f)
                val invSpan = 1f / max((1f + f * 0.45f) - inner, 0.001f)
                val (rr, rg, rb) = AnalogGradingEngine.hueDegreesToRgb(rad.toningHueDeg)
                shader.setFloatUniform("uRadBounds", cx, cy, invRx, invRy)
                shader.setFloatUniform("uRadShape", cos(angleRad), sin(angleRad), inner, invSpan)
                shader.setFloatUniform("uRadColor", rr, rg, rb, rad.effectiveStrength)
                shader.setFloatUniform("uRadOptics", rad.toningSaturation, rad.localExposure, rad.localTemperature, rad.localTint)
            } else {
                shader.setFloatUniform("uRadBounds", 0.5f, 0.5f, 1f, 1f)
                shader.setFloatUniform("uRadShape", 1f, 0f, 0f, 1f)
                shader.setFloatUniform("uRadColor", 0f, 0f, 0f, 0f)
                shader.setFloatUniform("uRadOptics", 0f, 0f, 0f, 0f)
            }
            shader.setFloatUniform(
                "uMaskInvertFlags",
                if (rad.inverted) 1f else 0f,
                if (lin.inverted) 1f else 0f
            )

            setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "contents"))
            true
        }.getOrElse {
            if (agslSupported) {
                agslSupported = false
                agslShader = null
                onAgslAvailabilityChanged?.invoke(false)
            } else {
                agslShader = null
            }
            false
        }
    }

    private fun buildApproximateColorMatrix(
        g: ColorGradingParams,
        normR: Float,
        normG: Float,
        normB: Float
    ): ColorMatrix {
        val result = ColorMatrix()

        // 1. Sensor norm + exposure + contrast + brightness
        val expScale = 2.0.pow(g.exposure * 0.75).toFloat()
        val contrast = (1f + g.contrast * 0.65f).coerceIn(0.2f, 2.2f)
        val toneOffset = ((0.5f - 0.5f * contrast) + g.brightness * 0.35f) * 255f
        val tone = ColorMatrix(
            floatArrayOf(
                normR * expScale * contrast, 0f, 0f, 0f, toneOffset + (g.temperature * 0.12f + g.tint * 0.05f) * 255f,
                0f, normG * expScale * contrast, 0f, 0f, toneOffset + (g.temperature * 0.02f - g.tint * 0.08f) * 255f,
                0f, 0f, normB * expScale * contrast, 0f, toneOffset + (-g.temperature * 0.12f + g.tint * 0.05f) * 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        result.postConcat(tone)

        // 2. 3x3 analog emulsion matrix
        val emulsion = ColorMatrix(
            floatArrayOf(
                g.m00, g.m01, g.m02, 0f, 0f,
                g.m10, g.m11, g.m12, 0f, 0f,
                g.m20, g.m21, g.m22, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        result.postConcat(emulsion)

        // 3. Saturation
        val sat = ColorMatrix().apply { setSaturation((1f + g.saturation).coerceAtLeast(0f)) }
        result.postConcat(sat)

        // 4. Monochrome blend
        if (g.monochromeAmount > 0.002f) {
            val m = g.monochromeAmount.coerceIn(0f, 1f)
            val inv = 1f - m
            val mono = ColorMatrix(
                floatArrayOf(
                    inv + m * g.bwWeightR, m * g.bwWeightG, m * g.bwWeightB, 0f, 0f,
                    m * g.bwWeightR, inv + m * g.bwWeightG, m * g.bwWeightB, 0f, 0f,
                    m * g.bwWeightR, m * g.bwWeightG, inv + m * g.bwWeightB, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            result.postConcat(mono)
        }

        // 5. Sepia blend
        if (g.sepiaAmount > 0.002f) {
            val s = g.sepiaAmount.coerceIn(0f, 1f)
            val inv = 1f - s
            val sep = ColorMatrix(
                floatArrayOf(
                    inv + s * 0.393f, s * 0.769f, s * 0.189f, 0f, 0f,
                    s * 0.349f, inv + s * 0.686f, s * 0.168f, 0f, 0f,
                    s * 0.272f, s * 0.534f, inv + s * 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            result.postConcat(sep)
        }

        // 6. Matte lifted fade floor
        if (g.fade > 0.002f) {
            val floor = g.fade.coerceIn(0f, 1f) * 0.18f
            val scale = 1f - floor
            val lift = floor * 255f
            val fadeMat = ColorMatrix(
                floatArrayOf(
                    scale, 0f, 0f, 0f, lift,
                    0f, scale, 0f, 0f, lift,
                    0f, 0f, scale, 0f, lift,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            result.postConcat(fadeMat)
        }

        return result
    }

    private fun isApproximatelyEqual(a: ColorGradingParams, b: ColorGradingParams): Boolean {
        val eps = 0.004f
        return abs(a.exposure - b.exposure) < eps &&
            abs(a.brightness - b.brightness) < eps &&
            abs(a.contrast - b.contrast) < eps &&
            abs(a.saturation - b.saturation) < eps &&
            abs(a.temperature - b.temperature) < eps &&
            abs(a.tint - b.tint) < eps &&
            abs(a.highlights - b.highlights) < eps &&
            abs(a.shadows - b.shadows) < eps &&
            abs(a.fade - b.fade) < eps &&
            abs(a.grain - b.grain) < eps &&
            abs(a.vignette - b.vignette) < eps &&
            abs(a.shadowTintR - b.shadowTintR) < eps &&
            abs(a.shadowTintG - b.shadowTintG) < eps &&
            abs(a.shadowTintB - b.shadowTintB) < eps &&
            abs(a.highlightTintR - b.highlightTintR) < eps &&
            abs(a.highlightTintG - b.highlightTintG) < eps &&
            abs(a.highlightTintB - b.highlightTintB) < eps &&
            abs(a.monochromeAmount - b.monochromeAmount) < eps &&
            abs(a.sepiaAmount - b.sepiaAmount) < eps &&
            abs(a.m00 - b.m00) < eps &&
            abs(a.m22 - b.m22) < eps &&
            abs(a.radialLeak.effectiveStrength - b.radialLeak.effectiveStrength) < eps &&
            abs(a.radialLeak.left - b.radialLeak.left) < eps &&
            abs(a.radialLeak.top - b.radialLeak.top) < eps &&
            abs(a.radialLeak.right - b.radialLeak.right) < eps &&
            abs(a.radialLeak.bottom - b.radialLeak.bottom) < eps &&
            abs(a.radialLeak.angleDegrees - b.radialLeak.angleDegrees) < 0.4f &&
            abs(a.radialLeak.feather - b.radialLeak.feather) < 0.5f &&
            abs(a.radialLeak.toningHueDeg - b.radialLeak.toningHueDeg) < 0.4f &&
            abs(a.radialLeak.toningSaturation - b.radialLeak.toningSaturation) < eps &&
            abs(a.radialLeak.localExposure - b.radialLeak.localExposure) < eps &&
            abs(a.radialLeak.localTemperature - b.radialLeak.localTemperature) < eps &&
            abs(a.radialLeak.localTint - b.radialLeak.localTint) < eps &&
            abs(a.linearLeak.effectiveStrength - b.linearLeak.effectiveStrength) < eps &&
            abs(a.linearLeak.fullX - b.linearLeak.fullX) < eps &&
            abs(a.linearLeak.fullY - b.linearLeak.fullY) < eps &&
            abs(a.linearLeak.zeroX - b.linearLeak.zeroX) < eps &&
            abs(a.linearLeak.zeroY - b.linearLeak.zeroY) < eps &&
            abs(a.linearLeak.toningHueDeg - b.linearLeak.toningHueDeg) < 0.4f &&
            abs(a.linearLeak.toningSaturation - b.linearLeak.toningSaturation) < eps &&
            abs(a.linearLeak.localExposure - b.linearLeak.localExposure) < eps &&
            abs(a.linearLeak.localTemperature - b.linearLeak.localTemperature) < eps &&
            abs(a.linearLeak.localTint - b.linearLeak.localTint) < eps
    }

    private fun runOnUiThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            post(block)
        }
    }

    companion object {
        private const val GRAIN_UPDATE_INTERVAL_MS = 125L
        private const val LENS_TRANSITION_TIMEOUT_MS = 600L

        /**
         * AGSL fragment shader (Android 13+ / API 33+) matching [com.example.imaging.AnalogGradingEngine]
         * stage-for-stage on the GPU via HWUI RenderEffect without creating a secondary GLThread/EGLContext.
         */
        private const val AGSL_FILM_SHADER = """
            uniform shader contents;
            uniform float2 uResolution;
            uniform float3 uSensorNorm;
            uniform float uExposure;
            uniform float uBrightness;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uTemperature;
            uniform float uTint;
            uniform float uHighlights;
            uniform float uShadows;
            uniform float uFade;
            uniform float uGrain;
            uniform float uVignette;
            uniform float uSharpness;
            uniform float3 uShadowTint;
            uniform float3 uHighlightTint;
            uniform float3 uMatRow0;
            uniform float3 uMatRow1;
            uniform float3 uMatRow2;
            uniform float uMonoAmount;
            uniform float3 uBwWeights;
            uniform float uSepiaAmount;
            uniform float uGrainSeed;
            uniform float4 uLinGeom;
            uniform float4 uLinColor;
            uniform float4 uLinOptics;
            uniform float4 uRadBounds;
            uniform float4 uRadShape;
            uniform float4 uRadColor;
            uniform float4 uRadOptics;
            uniform float2 uMaskInvertFlags;

            float randNoise(float2 co) {
                return fract(sin(dot(co, float2(12.9898, 78.233))) * 43758.5453);
            }

            float3 applyLightLeakOptical(float3 baseRgb, float w, float3 leakRgb, float4 optics) {
                float toningSat = optics.x;
                float localExp = optics.y;
                float localTemp = optics.z;
                float localTint = optics.w;

                float expMul = exp2(localExp * w * 0.72);
                float3 c = baseRgb * expMul;
                c.r += (localTemp * 0.11 + localTint * 0.035) * w;
                c.g += (localTemp * 0.025 - localTint * 0.045) * w;
                c.b += (-localTemp * 0.095 + localTint * 0.025) * w;

                float expPos = max(localExp, 0.0);
                float coreBloom = smoothstep(0.42, 1.0, w) * expPos * toningSat;
                float bloomMix = clamp(coreBloom * 1.45, 0.0, 0.62);
                float3 lightRgb = mix(leakRgb, float3(1.0, 0.93, 0.74), bloomMix);

                float screenOp = clamp(w * toningSat * (0.46 + expPos * 0.78), 0.0, 0.92);
                float3 stray = lightRgb * screenOp;
                float3 clamped = clamp(c, 0.0, 1.0);
                return clamp(clamped + stray - clamped * stray, 0.0, 1.0);
            }

            half4 main(float2 fragCoord) {
                float2 safeRes = max(uResolution, float2(1.0, 1.0));
                float2 screenUv = clamp(fragCoord / safeRes, 0.0, 1.0);

                float3 rgb = clamp(float3(contents.eval(fragCoord).rgb) * uSensorNorm, 0.0, 1.0);

                // 1. Sharpness (lightweight 4-tap unsharp mask in pixel coordinates)
                if (abs(uSharpness) > 0.02) {
                    float3 nL = float3(contents.eval(fragCoord + float2(-1.0, 0.0)).rgb) * uSensorNorm;
                    float3 nR = float3(contents.eval(fragCoord + float2(1.0, 0.0)).rgb) * uSensorNorm;
                    float3 nU = float3(contents.eval(fragCoord + float2(0.0, -1.0)).rgb) * uSensorNorm;
                    float3 nD = float3(contents.eval(fragCoord + float2(0.0, 1.0)).rgb) * uSensorNorm;
                    float3 avg = (nL + nR + nU + nD) * 0.25;
                    rgb = rgb + (rgb - avg) * (uSharpness * 1.6);
                }

                // 2. Exposure + Contrast + Brightness
                float expScale = exp2(uExposure * 0.75);
                float contrastFactor = clamp(1.0 + uContrast * 0.65, 0.2, 2.2);
                rgb = (rgb * expScale - 0.5) * contrastFactor + 0.5 + uBrightness * 0.35;

                // 3. Highlights & Shadows
                float3 clamped1 = clamp(rgb, 0.0, 1.0);
                float luma1 = dot(clamped1, float3(0.299, 0.587, 0.114));
                float sMask = 1.0 - smoothstep(0.0, 0.55, luma1);
                float hMask = smoothstep(0.45, 1.0, luma1);
                float toneShift = uShadows * 0.28 * sMask * sMask + uHighlights * 0.24 * hMask * hMask;
                rgb += float3(toneShift);

                // 4. Temperature & Tint
                rgb.r += uTemperature * 0.12 + uTint * 0.05;
                rgb.g += uTemperature * 0.02 - uTint * 0.08;
                rgb.b += -uTemperature * 0.12 + uTint * 0.05;

                // 5. 3x3 Analog Emulsion Color Matrix
                rgb = float3(
                    dot(uMatRow0, rgb),
                    dot(uMatRow1, rgb),
                    dot(uMatRow2, rgb)
                );

                // 6. Saturation
                float luma2 = dot(rgb, float3(0.299, 0.587, 0.114));
                rgb = mix(float3(luma2), rgb, max(0.0, 1.0 + uSaturation));

                // 7. Monochrome & Sepia Film Emulsion
                if (uMonoAmount > 0.002) {
                    float bw = clamp(dot(rgb, uBwWeights), 0.0, 1.0);
                    rgb = mix(rgb, float3(bw), uMonoAmount);
                }
                if (uSepiaAmount > 0.002) {
                    float3 sep = float3(
                        clamp(dot(rgb, float3(0.393, 0.769, 0.189)), 0.0, 1.0),
                        clamp(dot(rgb, float3(0.349, 0.686, 0.168)), 0.0, 1.0),
                        clamp(dot(rgb, float3(0.272, 0.534, 0.131)), 0.0, 1.0)
                    );
                    rgb = mix(rgb, sep, uSepiaAmount);
                }

                // 8. Shadow & Highlight Split Toning
                float3 clamped2 = clamp(rgb, 0.0, 1.0);
                float luma3 = dot(clamped2, float3(0.299, 0.587, 0.114));
                float shW = (1.0 - luma3) * (1.0 - luma3);
                float hiW = luma3 * luma3;
                rgb = clamp(rgb + uShadowTint * shW + uHighlightTint * hiW, 0.0, 1.0);

                // 9. Analog Film Matte Fade (lifted black point)
                float fadeFloor = clamp(uFade, 0.0, 1.0) * 0.18;
                rgb = rgb * (1.0 - fadeFloor) + float3(fadeFloor);

                // 9b. Spatially varying XMP Linear Gradient Light Leak Wash
                if (uLinColor.w > 0.001) {
                    float proj = clamp(
                        (screenUv.x - uLinGeom.x) * uLinGeom.z + (screenUv.y - uLinGeom.y) * uLinGeom.w,
                        0.0,
                        1.0
                    );
                    float lw = proj * proj * (3.0 - 2.0 * proj);
                    if (uMaskInvertFlags.y > 0.5) lw = 1.0 - lw;
                    lw = clamp(lw * uLinColor.w, 0.0, 1.5);
                    if (lw > 0.001) {
                        rgb = applyLightLeakOptical(rgb, lw, uLinColor.rgb, uLinOptics);
                    }
                }

                // 9c. Spatially varying XMP Radial Gradient Light Leak Hotspot
                if (uRadColor.w > 0.001) {
                    float2 d = screenUv - uRadBounds.xy;
                    float2 local = float2(
                        (d.x * uRadShape.x - d.y * uRadShape.y) * uRadBounds.z,
                        (d.x * uRadShape.y + d.y * uRadShape.x) * uRadBounds.w
                    );
                    float dist = length(local);
                    float t = clamp((dist - uRadShape.z) * uRadShape.w, 0.0, 1.0);
                    float s = 1.0 - (t * t * (3.0 - 2.0 * t));
                    float rw = s * (0.78 + 0.22 * s);
                    if (uMaskInvertFlags.x > 0.5) rw = 1.0 - rw;
                    rw = clamp(rw * uRadColor.w, 0.0, 1.5);
                    if (rw > 0.001) {
                        rgb = applyLightLeakOptical(rgb, rw, uRadColor.rgb, uRadOptics);
                    }
                }

                // 10. Subtle Organic Analog Film Grain
                if (uGrain > 0.01) {
                    float n = randNoise(screenUv * float2(420.0, 420.0) + float2(uGrainSeed, uGrainSeed * 1.37)) - 0.5;
                    rgb = clamp(rgb + float3(n * uGrain * 0.18), 0.0, 1.0);
                }

                // 11. Optical Lens Radial Vignette
                if (uVignette > 0.01) {
                    float dist = length(screenUv - float2(0.5, 0.5));
                    float vig = 1.0 - uVignette * 0.58 * smoothstep(0.32, 0.86, dist);
                    rgb *= vig;
                }

                return half4(half3(clamp(rgb, 0.0, 1.0)), 1.0);
            }
        """
    }
}
