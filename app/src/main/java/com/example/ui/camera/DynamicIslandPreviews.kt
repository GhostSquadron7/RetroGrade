package com.example.ui.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.data.model.PhotoFormat
import com.example.ui.theme.SnaporaTheme
import com.example.ui.theme.TerracottaCoral
import com.example.ui.theme.WarmCream
import kotlinx.coroutines.delay

/**
 * Generates a warm golden-hour gradient bitmap strictly for Android Studio @Preview rendering.
 */
private fun createPreviewPhotoBitmap(): Bitmap {
    val bmp = createBitmap(480, 480)
    val canvas = Canvas(bmp)
    val paint = Paint().apply {
        shader = LinearGradient(
            0f,
            0f,
            480f,
            480f,
            intArrayOf(
                AndroidColor.rgb(230, 155, 112),
                AndroidColor.rgb(218, 178, 122),
                AndroidColor.rgb(122, 154, 134)
            ),
            null,
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, 480f, 480f, paint)
    return bmp
}

@Preview(
    name = "Dynamic Island - Center Punch-Hole (Ejecting)",
    showBackground = true,
    widthDp = 412,
    heightDp = 915
)
@Composable
fun PreviewDynamicIslandCenterPunchHoleEjecting() {
    val density = 2.625f
    val screenW = (412 * density).toInt()
    val screenH = (915 * density).toInt()
    val centerCutout = Rect(screenW / 2 - 42, 26, screenW / 2 + 42, 108)
    val metrics = CutoutGeometryCalculator.compute(screenW, screenH, 110, listOf(centerCutout), density)
    val bitmap = remember { createPreviewPhotoBitmap() }

    SnaporaTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WarmCream)
        ) {
            DynamicIslandPolaroidOverlay(
                metrics = metrics,
                session = DynamicIslandSession(
                    stage = DynamicIslandStage.EJECTING,
                    format = PhotoFormat.CLASSIC_POLAROID,
                    previewBitmap = bitmap,
                    developProgress = 0.25f
                ),
                cameraReady = true,
                isPaused = false,
                onEjectionFinished = {},
                onSkipDevelopment = {},
                onCaptionChanged = {},
                onSave = {},
                onEdit = {},
                onShare = {},
                onRetake = {},
                previewInitialEjectionProgress = 0.72f,
                previewInitialExpandProgress = 0f
            )
        }
    }
}

@Preview(
    name = "Dynamic Island - Left Corner Punch-Hole (Ejecting)",
    showBackground = true,
    widthDp = 412,
    heightDp = 915
)
@Composable
fun PreviewDynamicIslandLeftCornerPunchHole() {
    val density = 2.625f
    val screenW = (412 * density).toInt()
    val screenH = (915 * density).toInt()
    val leftCutout = Rect(44, 28, 122, 106)
    val metrics = CutoutGeometryCalculator.compute(screenW, screenH, 110, listOf(leftCutout), density)
    val bitmap = remember { createPreviewPhotoBitmap() }

    SnaporaTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WarmCream)
        ) {
            DynamicIslandPolaroidOverlay(
                metrics = metrics,
                session = DynamicIslandSession(
                    stage = DynamicIslandStage.EJECTING,
                    format = PhotoFormat.CLASSIC_POLAROID,
                    previewBitmap = bitmap,
                    developProgress = 0.3f
                ),
                cameraReady = true,
                isPaused = false,
                onEjectionFinished = {},
                onSkipDevelopment = {},
                onCaptionChanged = {},
                onSave = {},
                onEdit = {},
                onShare = {},
                onRetake = {},
                previewInitialEjectionProgress = 0.85f,
                previewInitialExpandProgress = 0f
            )
        }
    }
}

@Preview(
    name = "Dynamic Island - Wide Notch (Expanded)",
    showBackground = true,
    widthDp = 412,
    heightDp = 915
)
@Composable
fun PreviewDynamicIslandWideNotch() {
    val density = 2.625f
    val screenW = (412 * density).toInt()
    val screenH = (915 * density).toInt()
    val wideNotch = Rect(screenW / 2 - 180, 0, screenW / 2 + 180, 96)
    val metrics = CutoutGeometryCalculator.compute(screenW, screenH, 102, listOf(wideNotch), density)

    SnaporaTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WarmCream)
        ) {
            DynamicIslandPolaroidOverlay(
                metrics = metrics,
                session = DynamicIslandSession(
                    stage = DynamicIslandStage.EXPANDED,
                    format = PhotoFormat.MINI_POLAROID
                ),
                cameraReady = true,
                isPaused = false,
                onEjectionFinished = {},
                onSkipDevelopment = {},
                onCaptionChanged = {},
                onSave = {},
                onEdit = {},
                onShare = {},
                onRetake = {}
            )
        }
    }
}

@Preview(
    name = "Dynamic Island - No Cutout Simulated (Completed Print)",
    showBackground = true,
    widthDp = 412,
    heightDp = 915
)
@Composable
fun PreviewDynamicIslandNoCutoutCompleted() {
    val density = 2.625f
    val screenW = (412 * density).toInt()
    val screenH = (915 * density).toInt()
    val metrics = CutoutGeometryCalculator.compute(screenW, screenH, 84, emptyList(), density)
    val bitmap = remember { createPreviewPhotoBitmap() }

    SnaporaTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WarmCream)
        ) {
            DynamicIslandPolaroidOverlay(
                metrics = metrics,
                session = DynamicIslandSession(
                    stage = DynamicIslandStage.COMPLETED,
                    format = PhotoFormat.CLASSIC_POLAROID,
                    previewBitmap = bitmap,
                    caption = "Sunday golden hour",
                    developProgress = 1f
                ),
                cameraReady = true,
                isPaused = false,
                onEjectionFinished = {},
                onSkipDevelopment = {},
                onCaptionChanged = {},
                onSave = {},
                onEdit = {},
                onShare = {},
                onRetake = {},
                previewInitialEjectionProgress = 1f,
                previewInitialExpandProgress = 1f
            )
        }
    }
}

@Preview(
    name = "Dynamic Island - Interactive Ejection Playground",
    showBackground = true,
    widthDp = 412,
    heightDp = 915
)
@Composable
fun PreviewDynamicIslandInteractiveAnimation() {
    val density = 2.625f
    val screenW = (412 * density).toInt()
    val screenH = (915 * density).toInt()
    val centerCutout = Rect(screenW / 2 - 40, 26, screenW / 2 + 40, 106)
    val metrics = CutoutGeometryCalculator.compute(screenW, screenH, 108, listOf(centerCutout), density)
    val bitmap = remember { createPreviewPhotoBitmap() }

    var session by remember {
        mutableStateOf(
            DynamicIslandSession(
                stage = DynamicIslandStage.EXPANDED,
                format = PhotoFormat.CLASSIC_POLAROID,
                previewBitmap = bitmap
            )
        )
    }

    LaunchedEffect(session.stage) {
        if (session.stage == DynamicIslandStage.DEVELOPING) {
            while (session.developProgress < 1f && session.stage == DynamicIslandStage.DEVELOPING) {
                delay(50)
                val next = (session.developProgress + 0.018f).coerceAtMost(1f)
                session = if (next >= 1f) {
                    session.copy(developProgress = 1f, stage = DynamicIslandStage.COMPLETED)
                } else {
                    session.copy(developProgress = next)
                }
            }
        }
    }

    SnaporaTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WarmCream)
        ) {
            if (!session.isPrintOverlayActive) {
                Button(
                    onClick = {
                        session = session.copy(
                            stage = DynamicIslandStage.EJECTING,
                            developProgress = 0.08f,
                            caption = ""
                        )
                    },
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = TerracottaCoral),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 48.dp)
                ) {
                    Text("Test Polaroid Ejection", color = Color.White)
                }
            }

            DynamicIslandPolaroidOverlay(
                metrics = metrics,
                session = session,
                cameraReady = true,
                isPaused = false,
                onEjectionFinished = {
                    session = session.copy(stage = DynamicIslandStage.DEVELOPING, developProgress = 0.12f)
                },
                onSkipDevelopment = {
                    session = session.copy(stage = DynamicIslandStage.COMPLETED, developProgress = 1f)
                },
                onCaptionChanged = { session = session.copy(caption = it) },
                onSave = { session = session.copy(stage = DynamicIslandStage.EXPANDED) },
                onEdit = { session = session.copy(stage = DynamicIslandStage.EXPANDED) },
                onShare = { session = session.copy(stage = DynamicIslandStage.EXPANDED) },
                onRetake = { session = session.copy(stage = DynamicIslandStage.EXPANDED) }
            )
        }
    }
}
