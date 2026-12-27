package com.example.ui.gallery

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.PhotoEntity
import com.example.data.local.PhotoRepository
import com.example.data.local.SettingsRepository
import com.example.performance.PerformanceConfig
import com.example.performance.PerformanceManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class GallerySortOrder { NEWEST, OLDEST }

@Immutable
data class GalleryUiState(
    val photos: List<PhotoEntity> = emptyList(),
    val totalCount: Int = 0,
    val sortOrder: GallerySortOrder = GallerySortOrder.NEWEST,
    val favoritesOnly: Boolean = false,
    val hasMore: Boolean = false,
    val statusMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class GalleryViewModel(
    private val photoRepository: PhotoRepository,
    private val settingsRepository: SettingsRepository,
    val soundAndHaptics: SoundAndHapticsEngine,
    private val performanceManager: PerformanceManager? = null
) : ViewModel() {

    val performanceConfig: StateFlow<PerformanceConfig> =
        performanceManager?.config ?: MutableStateFlow(PerformanceConfig()).asStateFlow()

    private val pageSize: Int get() = performanceConfig.value.galleryPageSize

    private val sortOrderFlow = MutableStateFlow(GallerySortOrder.NEWEST)
    private val favoritesOnlyFlow = MutableStateFlow(false)
    private val loadedLimitFlow = MutableStateFlow(performanceConfig.value.galleryPageSize)
    private val statusMessageFlow = MutableStateFlow<String?>(null)

    private val queryKeyFlow = combine(
        sortOrderFlow,
        favoritesOnlyFlow,
        loadedLimitFlow
    ) { sortOrder, favoritesOnly, limit ->
        Triple(sortOrder, favoritesOnly, limit)
    }

    private val pagedPhotosFlow = queryKeyFlow.flatMapLatest { (sortOrder, favoritesOnly, limit) ->
        photoRepository.observePage(
            newestFirst = sortOrder == GallerySortOrder.NEWEST,
            favoritesOnly = favoritesOnly,
            limit = limit
        )
    }

    private val totalCountFlow = favoritesOnlyFlow.flatMapLatest { favoritesOnly ->
        photoRepository.observeCount(favoritesOnly)
    }

    val uiState: StateFlow<GalleryUiState> = combine(
        pagedPhotosFlow,
        totalCountFlow,
        sortOrderFlow,
        favoritesOnlyFlow,
        statusMessageFlow
    ) { photos, totalCount, sortOrder, favoritesOnly, message ->
        GalleryUiState(
            photos = photos,
            totalCount = totalCount,
            sortOrder = sortOrder,
            favoritesOnly = favoritesOnly,
            hasMore = photos.size < totalCount,
            statusMessage = message
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GalleryUiState()
    )

    fun loadNextPage() {
        val current = uiState.value
        if (!current.hasMore) return
        loadedLimitFlow.update { it + pageSize }
    }

    fun setSortOrder(order: GallerySortOrder) {
        if (sortOrderFlow.value == order) return
        soundAndHaptics.playButtonTap()
        loadedLimitFlow.value = pageSize
        sortOrderFlow.value = order
    }

    fun setFavoritesOnly(only: Boolean) {
        if (favoritesOnlyFlow.value == only) return
        soundAndHaptics.playButtonTap()
        loadedLimitFlow.value = pageSize
        favoritesOnlyFlow.value = only
    }

    fun toggleFavorite(photoId: Long) {
        soundAndHaptics.playButtonTap()
        viewModelScope.launch {
            photoRepository.toggleFavorite(photoId)
        }
    }

    fun deletePhoto(photo: PhotoEntity, onDeleted: () -> Unit = {}) {
        soundAndHaptics.playButtonTap()
        viewModelScope.launch {
            photoRepository.deletePhoto(photo)
            statusMessageFlow.value = "Print removed"
            onDeleted()
        }
    }

    fun saveToDeviceGallery(photo: PhotoEntity) {
        soundAndHaptics.playButtonTap()
        viewModelScope.launch {
            val result = photoRepository.exportToAndroidGallery(photo)
            result.onSuccess {
                soundAndHaptics.playDevelopComplete()
                statusMessageFlow.value = "Saved to Android Gallery (Pictures/RetroGrade)"
            }.onFailure { err ->
                statusMessageFlow.value = "Export failed: ${err.message ?: "check storage space"}"
            }
        }
    }

    fun importFromPicker(uri: Uri, onImported: (Long) -> Unit) {
        viewModelScope.launch {
            val settings = settingsRepository.settingsFlow.first()
            val result = photoRepository.importFromUri(
                uri = uri,
                format = settings.defaultFormat,
                showDateStamp = settings.showDateStamp
            )
            result.onSuccess { entity ->
                soundAndHaptics.playButtonTap()
                onImported(entity.id)
            }.onFailure { err ->
                statusMessageFlow.value = err.message ?: "Unable to import photo."
            }
        }
    }

    fun buildShareIntent(photo: PhotoEntity): Intent? = photoRepository.buildShareIntent(photo)

    fun observePhoto(photoId: Long) = photoRepository.observeById(photoId)

    fun clearStatusMessage() {
        statusMessageFlow.update { null }
    }

    companion object {
        fun factory(
            photoRepository: PhotoRepository,
            settingsRepository: SettingsRepository,
            soundAndHaptics: SoundAndHapticsEngine,
            performanceManager: PerformanceManager? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return GalleryViewModel(
                    photoRepository = photoRepository,
                    settingsRepository = settingsRepository,
                    soundAndHaptics = soundAndHaptics,
                    performanceManager = performanceManager
                ) as T
            }
        }
    }
}
