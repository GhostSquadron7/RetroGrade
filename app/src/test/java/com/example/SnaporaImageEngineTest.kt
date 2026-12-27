package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.BrushStroke
import com.example.data.model.FilmFilter
import com.example.data.model.NormalizedPoint
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.data.model.StickerOverlay
import com.example.data.model.TextOverlay
import com.example.imaging.PolaroidImageProcessor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SnaporaImageEngineTest {

    @Test
    fun `app name matches RetroGrade branding`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("RetroGrade", context.getString(R.string.app_name))
    }

    @Test
    fun `renderFinalPrint generates framed classic polaroid taller than wide`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val processor = PolaroidImageProcessor(context)
        val source = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(180, 140, 110))
        }

        val state = PhotoEditState(
            filter = FilmFilter.POLAROID_600,
            brightness = 0.1f,
            contrast = 1.15f,
            saturation = 1.1f,
            grain = 0.2f,
            vignette = 0.25f,
            format = PhotoFormat.SQUARE_INSTANT,
            frameStyle = PolaroidFrameStyle.CLASSIC_WHITE,
            caption = "Summer breeze",
            stickers = listOf(StickerOverlay(emoji = "✨", xFraction = 0.5f, yFraction = 0.5f)),
            textOverlays = listOf(TextOverlay(text = "Hello", xFraction = 0.5f, yFraction = 0.3f)),
            brushStrokes = listOf(
                BrushStroke(
                    points = listOf(NormalizedPoint(0.2f, 0.2f), NormalizedPoint(0.8f, 0.8f)),
                    colorArgb = Color.WHITE,
                    widthFraction = 0.02f
                )
            )
        )

        val rendered = processor.renderFinalPrint(source, state)
        assertTrue("Polaroid print height should exceed width for chin border", rendered.height > rendered.width)
        assertTrue("Rendered width should be larger than square crop width", rendered.width > 300)

        source.recycle()
        rendered.recycle()
    }

    @Test
    fun `renderFinalPrint supports vertical photo strip and standard photo`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val processor = PolaroidImageProcessor(context)
        val source = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(90, 120, 130))
        }

        val strip = processor.renderFinalPrint(
            source,
            PhotoEditState(
                filter = FilmFilter.NOIR_BW,
                format = PhotoFormat.VERTICAL_STRIP,
                frameStyle = PolaroidFrameStyle.DARKROOM_BLACK
            )
        )
        assertTrue("Vertical strip should be significantly taller than wide", strip.height > strip.width * 2)

        val standard = processor.renderFinalPrint(
            source,
            PhotoEditState(
                filter = FilmFilter.KODACHROME_64,
                format = PhotoFormat.STANDARD_PHOTO,
                rotationDegrees = 90
            )
        )
        assertTrue("Standard photo should have valid positive dimensions", standard.width > 0 && standard.height > 0)

        source.recycle()
        strip.recycle()
        standard.recycle()
    }
}
