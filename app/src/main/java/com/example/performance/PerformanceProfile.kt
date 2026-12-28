package com.example.performance

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User-selectable performance preference exposed in Settings.
 * AUTO inspects device RAM and Android's low-RAM flag to choose the optimal profile.
 */
enum class PerformanceProfileMode(
    val displayName: String,
    val shortLabel: String,
    val description: String
) {
    AUTO(
        displayName = "Auto (Recommended)",
        shortLabel = "Auto",
        description = "Adapts automatically to your phone's RAM"
    ),
    BALANCED(
        displayName = "Balanced",
        shortLabel = "Balanced",
        description = "Full shadows, crisp previews, and smooth animations"
    ),
    PERFORMANCE(
        displayName = "Performance",
        shortLabel = "Fast",
        description = "Lighter shadows and faster preview rendering"
    ),
    LOW_MEMORY(
        displayName = "Low Memory",
        shortLabel = "Low RAM",
        description = "Minimum RAM budget for 3GB–4GB devices"
    );

    companion object {
        fun fromName(name: String?): PerformanceProfileMode =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/**
 * Resolved internal performance tier driving memory budgets, preview sizes,
 * shadow rendering, and cache limits.
 *
 * IMPORTANT: Exported final photo quality (exportMaxDim = 2400, JPEG 96) is NEVER reduced.
 */
enum class EffectivePerformanceProfile(val displayName: String) {
    BALANCED("Balanced"),
    PERFORMANCE("Performance"),
    LOW_MEMORY("Low Memory")
}

/**
 * Normalized Android thermal pressure state derived from [PowerManager.getCurrentThermalStatus].
 */
enum class ThermalProtectionLevel {
    NONE,
    MODERATE,
    SEVERE
}

@Immutable
data class PerformanceConfig(
    val selectedMode: PerformanceProfileMode = PerformanceProfileMode.AUTO,
    val effectiveProfile: EffectivePerformanceProfile = EffectivePerformanceProfile.BALANCED,
    val totalRamMb: Long = 6144L,
    val isLowRamDevice: Boolean = false,
    val isPowerSaveActive: Boolean = false,
    val thermalProtectionLevel: ThermalProtectionLevel = ThermalProtectionLevel.NONE,
    val ejectionPreviewMaxDim: Int = 900,
    val editorPreviewMaxDim: Int = 1024,
    val galleryThumbnailPx: Int = 380,
    val detailViewerMaxDim: Int = 2048,
    val exportMaxDim: Int = 2400,
    val coilMemoryCachePercent: Double = 0.16,
    val coilDiskCacheMb: Long = 48L,
    val polaroidCardShadowDp: Float = 14f,
    val pillShadowDp: Float = 10f,
    val galleryTileShadowDp: Float = 4f,
    val enableAmbientPulse: Boolean = true,
    val enableCrossfade: Boolean = true,
    val editorDebounceMs: Long = 45L,
    val galleryPageSize: Int = 48,
    val maxUndoHistory: Int = 40
)

/**
 * Adaptive device-aware memory, Battery Saver, and thermal performance policy manager.
 */
class PerformanceManager(context: Context) {

    private val appContext = context.applicationContext
    private val hardwareInfo: HardwareMemoryInfo = inspectHardwareMemory(appContext)

    private var selectedMode: PerformanceProfileMode = PerformanceProfileMode.AUTO
    private var isPowerSaveActive: Boolean = readPowerSaveMode(appContext)
    private var thermalProtectionLevel: ThermalProtectionLevel = readThermalProtectionLevel(appContext)
    private var thermalStatusListener: Any? = null

    val isThermalListenerRegistered: Boolean
        get() = thermalStatusListener != null

    private val _config = MutableStateFlow(
        buildConfig(
            mode = selectedMode,
            totalRamBytes = hardwareInfo.totalRamBytes,
            isLowRamDevice = hardwareInfo.isLowRamDevice,
            isPowerSaveMode = isPowerSaveActive,
            thermalProtectionLevel = thermalProtectionLevel
        )
    )
    val config: StateFlow<PerformanceConfig> = _config.asStateFlow()

    val current: PerformanceConfig get() = _config.value

    fun updateMode(mode: PerformanceProfileMode) {
        selectedMode = mode
        isPowerSaveActive = readPowerSaveMode(appContext)
        thermalProtectionLevel = readThermalProtectionLevel(appContext)
        recomputeConfig()
    }

    /**
     * Refreshes Android Battery Saver and thermal state (e.g., on foreground resume) so RetroGrade
     * automatically curtails ambient animations and GPU overhead when power/thermal pressure rises.
     */
    fun refreshPowerSaveState(context: Context = appContext) {
        val nextPowerSave = readPowerSaveMode(context)
        val nextThermal = readThermalProtectionLevel(context)
        if (nextPowerSave != isPowerSaveActive || nextThermal != thermalProtectionLevel) {
            isPowerSaveActive = nextPowerSave
            thermalProtectionLevel = nextThermal
            recomputeConfig()
        }
    }

    /**
     * Registers a foreground-only Android thermal status listener (API 29+) and refreshes
     * Battery Saver + thermal status immediately. Must be paired with [stopBackgroundMonitoring].
     */
    fun startForegroundMonitoring(context: Context = appContext) {
        refreshPowerSaveState(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalStatusListener == null) {
            val pm = context.getSystemService(PowerManager::class.java) ?: return
            val listener = PowerManager.OnThermalStatusChangedListener { status ->
                val nextLevel = mapThermalStatus(status)
                if (nextLevel != thermalProtectionLevel) {
                    thermalProtectionLevel = nextLevel
                    recomputeConfig()
                }
            }
            runCatching {
                pm.addThermalStatusListener(listener)
                thermalStatusListener = listener
            }
        }
    }

    /**
     * Unregisters the Android thermal status listener immediately when the app enters the
     * background so ZERO system callbacks wake the app while minimized or locked.
     */
    fun stopBackgroundMonitoring(context: Context = appContext) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val listener = thermalStatusListener as? PowerManager.OnThermalStatusChangedListener
            if (listener != null) {
                runCatching {
                    context.getSystemService(PowerManager::class.java)
                        ?.removeThermalStatusListener(listener)
                }
                thermalStatusListener = null
            }
        }
    }

    private fun recomputeConfig() {
        val next = buildConfig(
            mode = selectedMode,
            totalRamBytes = hardwareInfo.totalRamBytes,
            isLowRamDevice = hardwareInfo.isLowRamDevice,
            isPowerSaveMode = isPowerSaveActive,
            thermalProtectionLevel = thermalProtectionLevel
        )
        if (_config.value != next) {
            _config.value = next
        }
    }

    private fun readPowerSaveMode(context: Context): Boolean = runCatching {
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    }.getOrDefault(false)

    private fun readThermalProtectionLevel(context: Context): ThermalProtectionLevel {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ThermalProtectionLevel.NONE
        val status = runCatching {
            context.getSystemService(PowerManager::class.java)?.currentThermalStatus
                ?: PowerManager.THERMAL_STATUS_NONE
        }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        return mapThermalStatus(status)
    }

    data class HardwareMemoryInfo(
        val totalRamBytes: Long,
        val isLowRamDevice: Boolean,
        val memoryClassMb: Int
    )

    companion object {
        private const val FOUR_GB_BYTES = 4L * 1024L * 1024L * 1024L
        private const val SIX_GB_BYTES = 6L * 1024L * 1024L * 1024L

        fun mapThermalStatus(status: Int): ThermalProtectionLevel = when {
            status >= PowerManager.THERMAL_STATUS_SEVERE -> ThermalProtectionLevel.SEVERE
            status >= PowerManager.THERMAL_STATUS_MODERATE -> ThermalProtectionLevel.MODERATE
            else -> ThermalProtectionLevel.NONE
        }

        fun inspectHardwareMemory(context: Context): HardwareMemoryInfo {
            val am = context.getSystemService(ActivityManager::class.java)
            if (am == null) {
                return HardwareMemoryInfo(
                    totalRamBytes = SIX_GB_BYTES,
                    isLowRamDevice = false,
                    memoryClassMb = 256
                )
            }
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val totalBytes = memInfo.totalMem.takeIf { it > 0L } ?: SIX_GB_BYTES
            return HardwareMemoryInfo(
                totalRamBytes = totalBytes,
                isLowRamDevice = am.isLowRamDevice,
                memoryClassMb = am.memoryClass
            )
        }

        fun resolveEffectiveProfile(
            mode: PerformanceProfileMode,
            totalRamBytes: Long,
            isLowRamDevice: Boolean
        ): EffectivePerformanceProfile {
            return when (mode) {
                PerformanceProfileMode.BALANCED -> EffectivePerformanceProfile.BALANCED
                PerformanceProfileMode.PERFORMANCE -> EffectivePerformanceProfile.PERFORMANCE
                PerformanceProfileMode.LOW_MEMORY -> EffectivePerformanceProfile.LOW_MEMORY
                PerformanceProfileMode.AUTO -> when {
                    isLowRamDevice || totalRamBytes <= FOUR_GB_BYTES -> EffectivePerformanceProfile.LOW_MEMORY
                    totalRamBytes < SIX_GB_BYTES -> EffectivePerformanceProfile.PERFORMANCE
                    else -> EffectivePerformanceProfile.BALANCED
                }
            }
        }

        fun buildConfig(
            mode: PerformanceProfileMode,
            totalRamBytes: Long,
            isLowRamDevice: Boolean,
            isPowerSaveMode: Boolean = false,
            thermalProtectionLevel: ThermalProtectionLevel = ThermalProtectionLevel.NONE
        ): PerformanceConfig {
            val baseEffective = resolveEffectiveProfile(mode, totalRamBytes, isLowRamDevice)
            val effective = when {
                isPowerSaveMode || thermalProtectionLevel == ThermalProtectionLevel.SEVERE ->
                    EffectivePerformanceProfile.LOW_MEMORY
                thermalProtectionLevel == ThermalProtectionLevel.MODERATE &&
                    baseEffective == EffectivePerformanceProfile.BALANCED ->
                    EffectivePerformanceProfile.PERFORMANCE
                else -> baseEffective
            }
            val ramMb = (totalRamBytes / (1024L * 1024L)).coerceAtLeast(512L)
            return when (effective) {
                EffectivePerformanceProfile.BALANCED -> PerformanceConfig(
                    selectedMode = mode,
                    effectiveProfile = effective,
                    totalRamMb = ramMb,
                    isLowRamDevice = isLowRamDevice,
                    isPowerSaveActive = isPowerSaveMode,
                    thermalProtectionLevel = thermalProtectionLevel,
                    ejectionPreviewMaxDim = 900,
                    editorPreviewMaxDim = 1024,
                    galleryThumbnailPx = 380,
                    detailViewerMaxDim = 2048,
                    exportMaxDim = 2400,
                    coilMemoryCachePercent = 0.16,
                    coilDiskCacheMb = 48L,
                    polaroidCardShadowDp = 14f,
                    pillShadowDp = 10f,
                    galleryTileShadowDp = 4f,
                    enableAmbientPulse = true,
                    enableCrossfade = true,
                    editorDebounceMs = 45L,
                    galleryPageSize = 48,
                    maxUndoHistory = 40
                )

                EffectivePerformanceProfile.PERFORMANCE -> PerformanceConfig(
                    selectedMode = mode,
                    effectiveProfile = effective,
                    totalRamMb = ramMb,
                    isLowRamDevice = isLowRamDevice,
                    isPowerSaveActive = isPowerSaveMode,
                    thermalProtectionLevel = thermalProtectionLevel,
                    ejectionPreviewMaxDim = 720,
                    editorPreviewMaxDim = 840,
                    galleryThumbnailPx = 320,
                    detailViewerMaxDim = 1600,
                    exportMaxDim = 2400,
                    coilMemoryCachePercent = 0.12,
                    coilDiskCacheMb = 32L,
                    polaroidCardShadowDp = 6f,
                    pillShadowDp = 4f,
                    galleryTileShadowDp = 2f,
                    enableAmbientPulse = true,
                    enableCrossfade = false,
                    editorDebounceMs = 65L,
                    galleryPageSize = 40,
                    maxUndoHistory = 30
                )

                EffectivePerformanceProfile.LOW_MEMORY -> PerformanceConfig(
                    selectedMode = mode,
                    effectiveProfile = effective,
                    totalRamMb = ramMb,
                    isLowRamDevice = isLowRamDevice,
                    isPowerSaveActive = isPowerSaveMode,
                    thermalProtectionLevel = thermalProtectionLevel,
                    ejectionPreviewMaxDim = 540,
                    editorPreviewMaxDim = 680,
                    galleryThumbnailPx = 256,
                    detailViewerMaxDim = 1280,
                    exportMaxDim = 2400,
                    coilMemoryCachePercent = 0.08,
                    coilDiskCacheMb = 20L,
                    polaroidCardShadowDp = 0f,
                    pillShadowDp = 0f,
                    galleryTileShadowDp = 0f,
                    enableAmbientPulse = false,
                    enableCrossfade = false,
                    editorDebounceMs = 85L,
                    galleryPageSize = 30,
                    maxUndoHistory = 20
                )
            }
        }
    }
}
