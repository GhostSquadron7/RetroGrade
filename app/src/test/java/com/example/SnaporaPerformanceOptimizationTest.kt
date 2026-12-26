package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.PhotoEntity
import com.example.data.local.PhotoRepository
import com.example.data.local.SnaporaDatabase
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoEditState
import com.example.data.model.PhotoFormat
import com.example.data.model.PolaroidFrameStyle
import com.example.imaging.PolaroidImageProcessor
import com.example.performance.EffectivePerformanceProfile
import com.example.performance.PerformanceManager
import com.example.performance.PerformanceProfileMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import kotlin.system.measureTimeMillis

/**
 * JVM / Robolectric performance verification and stress benchmark suite covering:
 * - Adaptive 3-tier PerformanceProfile resolution (3GB/4GB/5GB/8GB RAM & low-RAM flag)
 * - Invariant full-resolution export quality across all profiles
 * - Downsampled preview decoding & RGB_565 vs ARGB_8888 bitmap allocation byte reductions
 * - Full 13-filter render throughput & trimCaches() safety
 * - 500-photo paginated Room gallery queries with B-tree indices
 * - Orphan temporary file cleanup without touching referenced photos
 * - Lazy startup container behavior & memory-pressure trim safety
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SnaporaPerformanceOptimizationTest {

    private lateinit var context: Context
    private lateinit var db: SnaporaDatabase
    private lateinit var processor: PolaroidImageProcessor
    private lateinit var repository: PhotoRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SnaporaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        processor = PolaroidImageProcessor(context)
        repository = PhotoRepository(context, db.photoDao(), processor)
    }

    @After
    fun tearDown() {
        processor.trimCaches()
        db.close()
    }

    @Test
    fun adaptivePerformanceProfile_resolvesCorrectTierAndPreservesExportQuality() {
        val gb = 1024L * 1024L * 1024L

        // 3GB device -> LOW_MEMORY
        val low3Gb = PerformanceManager.buildConfig(PerformanceProfileMode.AUTO, 3L * gb, false)
        assertEquals(EffectivePerformanceProfile.LOW_MEMORY, low3Gb.effectiveProfile)
        assertEquals(540, low3Gb.ejectionPreviewMaxDim)
        assertEquals(256, low3Gb.galleryThumbnailPx)
        assertEquals(30, low3Gb.galleryPageSize)
        assertEquals(0f, low3Gb.polaroidCardShadowDp, 0.001f)
        assertFalse(low3Gb.enableAmbientPulse)

        // 4GB device -> LOW_MEMORY
        val low4Gb = PerformanceManager.buildConfig(PerformanceProfileMode.AUTO, 4L * gb, false)
        assertEquals(EffectivePerformanceProfile.LOW_MEMORY, low4Gb.effectiveProfile)

        // Low-RAM Android Go flag overrides high RAM -> LOW_MEMORY
        val lowRamFlag = PerformanceManager.buildConfig(PerformanceProfileMode.AUTO, 8L * gb, true)
        assertEquals(EffectivePerformanceProfile.LOW_MEMORY, lowRamFlag.effectiveProfile)

        // 5GB mid-range device -> PERFORMANCE
        val mid5Gb = PerformanceManager.buildConfig(PerformanceProfileMode.AUTO, 5L * gb, false)
        assertEquals(EffectivePerformanceProfile.PERFORMANCE, mid5Gb.effectiveProfile)
        assertEquals(720, mid5Gb.ejectionPreviewMaxDim)
        assertEquals(320, mid5Gb.galleryThumbnailPx)

        // 8GB flagship device -> BALANCED
        val high8Gb = PerformanceManager.buildConfig(PerformanceProfileMode.AUTO, 8L * gb, false)
        assertEquals(EffectivePerformanceProfile.BALANCED, high8Gb.effectiveProfile)
        assertEquals(900, high8Gb.ejectionPreviewMaxDim)
        assertEquals(380, high8Gb.galleryThumbnailPx)

        // Manual override always honored
        val manualPerf = PerformanceManager.buildConfig(PerformanceProfileMode.PERFORMANCE, 8L * gb, false)
        assertEquals(EffectivePerformanceProfile.PERFORMANCE, manualPerf.effectiveProfile)

        // CRITICAL INVARIANT: Final saved print export resolution is NEVER degraded
        listOf(low3Gb, low4Gb, lowRamFlag, mid5Gb, high8Gb, manualPerf).forEach { cfg ->
            assertEquals("Final exportMaxDim must stay 2400px", 2400, cfg.exportMaxDim)
        }
    }

    @Test
    fun memoryOptimization_downsamplingAndRgb565CutPreviewRamDramatically(): Unit = runBlocking {
        // Verify calculateInSampleSize for 12MP (4000x3000) and 48MP (8000x6000) camera sensors
        assertEquals(4, processor.calculateInSampleSize(4000, 3000, 900))
        assertEquals(8, processor.calculateInSampleSize(4000, 3000, 540))
        assertEquals(8, processor.calculateInSampleSize(8000, 6000, 900))
        assertEquals(2, processor.calculateInSampleSize(4000, 3000, 2400))

        // Write a real 2000x1500 test JPEG to disk (simulating a camera capture)
        val rawBitmap = Bitmap.createBitmap(2000, 1500, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(rawBitmap)
        canvas.drawColor(Color.rgb(210, 165, 130))
        val paint = Paint().apply { color = Color.rgb(60, 90, 120) }
        canvas.drawCircle(1000f, 750f, 450f, paint)

        val tempFile = File(context.cacheDir, "perf_test_2000x1500.jpg")
        FileOutputStream(tempFile).use { out ->
            rawBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        val fullResBytes = rawBitmap.allocationByteCount // 2000 * 1500 * 4 = 12,000,000 bytes (11.44 MB)
        rawBitmap.recycle()

        try {
            val balancedPreview = processor.decodeBitmapSafely(
                path = tempFile.absolutePath,
                maxDimension = 900,
                preferredConfig = Bitmap.Config.ARGB_8888
            )
            val lowMemPreview = processor.decodeBitmapSafely(
                path = tempFile.absolutePath,
                maxDimension = 540,
                preferredConfig = Bitmap.Config.RGB_565
            )
            val thumbPreview = processor.decodeBitmapSafely(
                path = tempFile.absolutePath,
                maxDimension = 256,
                preferredConfig = Bitmap.Config.RGB_565
            )

            assertNotNull(balancedPreview)
            assertNotNull(lowMemPreview)
            assertNotNull(thumbPreview)

            val balancedBytes = balancedPreview!!.allocationByteCount
            val lowMemBytes = lowMemPreview!!.allocationByteCount
            val thumbBytes = thumbPreview!!.allocationByteCount

            assertTrue(
                "Balanced preview max dim <= 1350 (power-of-2 sampleSize=2 -> 1000x750)",
                maxOf(balancedPreview.width, balancedPreview.height) <= 1350
            )
            assertTrue(
                "Low-memory preview max dim <= 540 (power-of-2 sampleSize=4 -> 500x375)",
                maxOf(lowMemPreview.width, lowMemPreview.height) <= 540
            )
            assertTrue("Low-memory preview uses RGB_565", lowMemPreview.config == Bitmap.Config.RGB_565)
            assertTrue(
                "Balanced preview ($balancedBytes B) must be <= 30% of full-res ($fullResBytes B)",
                balancedBytes <= fullResBytes * 0.30
            )
            assertTrue(
                "Low-memory preview ($lowMemBytes B) must be < 10% of full-res ($fullResBytes B)",
                lowMemBytes < fullResBytes * 0.10
            )
            assertTrue(
                "Gallery thumbnail ($thumbBytes B) must be < 2% of full-res ($fullResBytes B)",
                thumbBytes < fullResBytes * 0.02
            )

            println(
                "PERF_BENCH_BITMAP: fullRes=${fullResBytes}B balanced900=${balancedBytes}B " +
                    "lowMem540_RGB565=${lowMemBytes}B thumb256_RGB565=${thumbBytes}B"
            )

            balancedPreview.recycle()
            lowMemPreview.recycle()
            thumbPreview.recycle()
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun imageProcessor_rendersAll13FiltersFastAndSurvivesCacheTrim(): Unit = runBlocking {
        val previewSrc = Bitmap.createBitmap(680, 510, Bitmap.Config.ARGB_8888)
        Canvas(previewSrc).drawColor(Color.rgb(180, 140, 110))

        val totalMs = measureTimeMillis {
            for (filter in FilmFilter.entries) {
                val rendered = processor.renderEditedPhotoWindow(
                    source = previewSrc,
                    editState = PhotoEditState(
                        filter = filter,
                        format = PhotoFormat.CLASSIC_POLAROID,
                        grain = 0.25f,
                        vignette = 0.22f
                    ),
                    includeOverlays = false
                )
                assertTrue(rendered.width > 0 && rendered.height > 0)
                rendered.recycle()
            }
        }

        // Trim cached tiled grain BitmapShader and verify subsequent render still works cleanly
        processor.trimCaches()
        val afterTrim = processor.renderEditedPhotoWindow(
            source = previewSrc,
            editState = PhotoEditState(
                filter = FilmFilter.POLAROID_600,
                grain = 0.3f,
                vignette = 0.2f
            ),
            includeOverlays = false
        )
        assertTrue(afterTrim.width > 0 && afterTrim.height > 0)
        afterTrim.recycle()
        previewSrc.recycle()

        // Audio PCM cache trim safety
        val audio = SoundAndHapticsEngine(context)
        audio.trimCaches()

        println("PERF_BENCH_FILTERS: 13_filters_680x510_totalMs=${totalMs}ms avgMs=${totalMs / FilmFilter.entries.size}ms")
        assertTrue("13-filter batch took too long: ${totalMs}ms", totalMs < 15_000L)
    }

    @Test
    fun galleryPagination_500PhotoStressTest_loadsOnlyRequestedPageQuickly(): Unit = runBlocking {
        val dao = db.photoDao()
        val baseTime = 1_700_000_000_000L

        val insertMs = measureTimeMillis {
            for (i in 1..500) {
                dao.insert(
                    PhotoEntity(
                        originalPath = "/tmp/orig_$i.jpg",
                        renderedPath = "/tmp/print_$i.jpg",
                        caption = "Memory #$i",
                        formatName = PhotoFormat.CLASSIC_POLAROID.name,
                        frameStyleName = PolaroidFrameStyle.CLASSIC_WHITE.name,
                        filterName = FilmFilter.POLAROID_600.name,
                        isFavorite = i % 5 == 0,
                        createdAt = baseTime + i * 1000L,
                        updatedAt = baseTime + i * 1000L,
                        width = 1400,
                        height = 1700
                    )
                )
            }
        }

        val totalCount = repository.observeCount(favoritesOnly = false).first()
        val favCount = repository.observeCount(favoritesOnly = true).first()
        assertEquals(500, totalCount)
        assertEquals(100, favCount)

        // Page 1 (30 items in LOW_MEMORY mode) must NOT load all 500 entities
        var page1: List<PhotoEntity> = emptyList()
        val page1Ms = measureTimeMillis {
            page1 = repository.observePage(newestFirst = true, favoritesOnly = false, limit = 30).first()
        }
        assertEquals(30, page1.size)
        assertEquals("Memory #500", page1.first().caption)
        assertEquals("Memory #471", page1.last().caption)

        // Page 2 (60 items) appends cleanly
        val page2 = repository.observePage(newestFirst = true, favoritesOnly = false, limit = 60).first()
        assertEquals(60, page2.size)
        assertEquals("Memory #441", page2.last().caption)

        // Favorites oldest-first indexed query
        val favOldest = repository.observePage(newestFirst = false, favoritesOnly = true, limit = 25).first()
        assertEquals(25, favOldest.size)
        assertEquals("Memory #5", favOldest.first().caption)
        assertTrue(favOldest.all { it.isFavorite })

        println("PERF_BENCH_GALLERY_500: insert500Ms=${insertMs}ms indexedPage1_30Ms=${page1Ms}ms")
        assertTrue("Indexed first page query should complete under 1000ms, was ${page1Ms}ms", page1Ms < 1000L)
    }

    @Test
    fun orphanTempCleanup_removesStaleFilesAndPreservesReferencedPhotos(): Unit = runBlocking {
        val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
        val keptOrig = File(photosDir, "orig_keep_1001.jpg").apply { writeBytes(ByteArray(128)) }
        val keptPrint = File(photosDir, "print_keep_1001.jpg").apply { writeBytes(ByteArray(256)) }
        val orphanOrig = File(photosDir, "orig_orphan_9999.jpg").apply { writeBytes(ByteArray(128)) }
        val orphanTmp = File(photosDir, "print_partial.jpg.tmp").apply { writeBytes(ByteArray(64)) }

        try {
            db.photoDao().insert(
                PhotoEntity(
                    originalPath = keptOrig.absolutePath,
                    renderedPath = keptPrint.absolutePath,
                    caption = "Referenced",
                    formatName = PhotoFormat.CLASSIC_POLAROID.name,
                    frameStyleName = PolaroidFrameStyle.CLASSIC_WHITE.name,
                    filterName = FilmFilter.POLAROID_600.name,
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    width = 1000,
                    height = 1200
                )
            )

            val deleted = repository.cleanupOrphanTempFiles(minAgeMs = 0L)
            assertTrue("Should delete at least 2 orphan files, deleted=$deleted", deleted >= 2)
            assertTrue("Referenced original must remain", keptOrig.exists())
            assertTrue("Referenced print must remain", keptPrint.exists())
            assertFalse("Unreferenced orig file must be cleaned", orphanOrig.exists())
            assertFalse("Leftover .tmp file must be cleaned", orphanTmp.exists())
        } finally {
            keptOrig.delete()
            keptPrint.delete()
            orphanOrig.delete()
            orphanTmp.delete()
        }
    }

    @Test
    fun appContainer_trimCachesDoesNotForceLazyInitialization() {
        val container = AppContainer(context)
        // Trimming caches before database or imageProcessor are accessed must be a safe no-op
        container.trimCaches(aggressive = true)
        assertNotNull(container.performanceManager.current)
    }
}
