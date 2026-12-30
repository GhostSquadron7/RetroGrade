package com.example.ui.camera

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.imaging.PresetThumbnailCache
import com.example.preset.FilmPreset
import com.example.preset.PresetCategory
import com.example.preset.PresetRegistry
import com.example.ui.components.PresetThumbnailCarousel
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PaperIvory
import com.example.ui.theme.TerracottaCoral
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Default inactivity window (3 seconds) before an idle expanded Film Preset Carousel
 * automatically collapses back to its compact trigger pill.
 */
const val PRESET_CAROUSEL_AUTO_COLLAPSE_MS: Long = 3_000L

/**
 * Duration of the smooth expand / collapse carousel transition when system animations are enabled.
 */
private const val CAROUSEL_TRANSITION_MS: Int = 250

/**
 * State holder for RetroGrade's Smart Auto-Hide Film Preset Carousel.
 *
 * Defaults to collapsed on launch and whenever the camera screen returns from the background,
 * while never resetting or mutating the active film preset.
 */
@Stable
class PresetCarouselAutoHideState(
    initialExpanded: Boolean = false
) {
    var isExpanded: Boolean by mutableStateOf(initialExpanded)
        private set

    /**
     * Monotonic interaction counter used to cleanly restart the single cancellable
     * inactivity coroutine whenever the user opens or interacts with the carousel.
     */
    var inactivityToken: Long by mutableLongStateOf(0L)
        private set

    fun expand() {
        isExpanded = true
        inactivityToken += 1L
    }

    fun collapse() {
        isExpanded = false
    }

    fun toggle() {
        if (isExpanded) {
            collapse()
        } else {
            expand()
        }
    }

    /**
     * Resets the 3-second auto-collapse timer ONLY if the carousel is currently expanded.
     * Calling this while collapsed will never auto-expand the carousel.
     */
    fun recordUserInteraction() {
        if (isExpanded) {
            inactivityToken += 1L
        }
    }

    /**
     * Cancels active expansion on background / navigation away so the camera resumes cleanly
     * in its clutter-free default collapsed state.
     */
    fun onBackgrounded() {
        isExpanded = false
    }
}

/**
 * Pure predicate deciding whether the 3-second inactivity auto-collapse countdown must be
 * suspended to guarantee the carousel never closes mid-gesture, mid-browse, or mid-capture.
 */
internal fun shouldPausePresetCarouselAutoCollapse(
    isPointerPressed: Boolean,
    isScrollInProgress: Boolean,
    isLibraryOpen: Boolean,
    isDialogOpen: Boolean,
    isCaptureOrCameraBusy: Boolean,
    hasAccessibilityFocus: Boolean
): Boolean = isPointerPressed ||
    isScrollInProgress ||
    isLibraryOpen ||
    isDialogOpen ||
    isCaptureOrCameraBusy ||
    hasAccessibilityFocus

/**
 * Respects Android's Reduce Motion / Animator Duration Scale accessibility setting.
 */
internal fun isReducedMotionEnabled(context: Context): Boolean =
    runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) <= 0f
    }.getOrDefault(false)

/**
 * Collapsible Film Preset Carousel dock embedded cleanly inside the bottom of RetroGrade's
 * dark camera chassis.
 *
 * - Collapsed (default): hides horizontal thumbnails and the large Library tile to reclaim
 *   viewfinder space, displaying a compact, accessible "Film Presets · 26" trigger pill.
 * - Expanded: reveals the full horizontal preset carousel + Library button + compact "Hide"
 *   collapse button, and automatically collapses after [autoCollapseDelayMs] of inactivity
 *   when no interaction, scroll, Library sheet, dialog, capture, or accessibility focus is active.
 */
@Composable
fun CollapsibleFilmPresetDock(
    state: PresetCarouselAutoHideState,
    presets: List<FilmPreset>,
    selectedPreset: FilmPreset,
    activeCategory: PresetCategory,
    favoriteIds: Set<String>,
    thumbnailCache: PresetThumbnailCache,
    carouselListState: LazyListState,
    isLibraryOpen: Boolean,
    isDialogOpen: Boolean,
    isCaptureOrCameraBusy: Boolean,
    onSelectPreset: (FilmPreset) -> Unit,
    onOpenBrowser: () -> Unit,
    modifier: Modifier = Modifier,
    autoCollapseDelayMs: Long = PRESET_CAROUSEL_AUTO_COLLAPSE_MS
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var reducedMotion by remember(context) { mutableStateOf(isReducedMotionEnabled(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                reducedMotion = isReducedMotionEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var isPointerPressed by remember { mutableStateOf(false) }
    var hasAccessibilityFocus by remember { mutableStateOf(false) }

    val isAutoCollapsePaused = shouldPausePresetCarouselAutoCollapse(
        isPointerPressed = isPointerPressed,
        isScrollInProgress = carouselListState.isScrollInProgress,
        isLibraryOpen = isLibraryOpen,
        isDialogOpen = isDialogOpen,
        isCaptureOrCameraBusy = isCaptureOrCameraBusy,
        hasAccessibilityFocus = hasAccessibilityFocus
    )

    // Single cancellable lifecycle-aware inactivity timer: restarts automatically on every
    // carousel interaction or when a pause condition clears, and cancels immediately on collapse
    // or disposal (zero leaked timers or background wakeups).
    LaunchedEffect(
        state.isExpanded,
        state.inactivityToken,
        isAutoCollapsePaused,
        autoCollapseDelayMs
    ) {
        if (!state.isExpanded || isAutoCollapsePaused) return@LaunchedEffect
        delay(autoCollapseDelayMs)
        state.collapse()
    }

    val sizeSpec = remember(reducedMotion) {
        if (reducedMotion) {
            snap<IntSize>()
        } else {
            tween<IntSize>(durationMillis = CAROUSEL_TRANSITION_MS, easing = FastOutSlowInEasing)
        }
    }
    val fadeSpec = remember(reducedMotion) {
        if (reducedMotion) {
            snap<Float>()
        } else {
            tween<Float>(durationMillis = CAROUSEL_TRANSITION_MS, easing = FastOutSlowInEasing)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("camera_collapsible_preset_dock"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Collapsed State — compact sleek expansion control in the reclaimed bottom strip
        AnimatedVisibility(
            visible = !state.isExpanded,
            enter = fadeIn(fadeSpec) + expandVertically(expandFrom = Alignment.Bottom, animationSpec = sizeSpec),
            exit = fadeOut(fadeSpec) + shrinkVertically(shrinkTowards = Alignment.Bottom, animationSpec = sizeSpec)
        ) {
            CollapsedFilmPresetsTriggerPill(
                activePresetName = selectedPreset.shortName,
                totalPresetCount = PresetRegistry.allPresets.size,
                onExpand = { state.expand() }
            )
        }

        // Expanded State — full horizontal preset carousel + Library button + manual Hide action
        AnimatedVisibility(
            visible = state.isExpanded,
            enter = fadeIn(fadeSpec) + expandVertically(expandFrom = Alignment.Bottom, animationSpec = sizeSpec),
            exit = fadeOut(fadeSpec) + shrinkVertically(shrinkTowards = Alignment.Bottom, animationSpec = sizeSpec)
        ) {
            DisposableEffect(Unit) {
                onDispose {
                    isPointerPressed = false
                    hasAccessibilityFocus = false
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focusState ->
                        hasAccessibilityFocus = focusState.hasFocus
                        if (focusState.hasFocus) {
                            state.recordUserInteraction()
                        }
                    }
                    .pointerInput(Unit) {
                        try {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val anyPressed = event.changes.any { it.pressed }
                                    if (anyPressed != isPointerPressed) {
                                        isPointerPressed = anyPressed
                                        if (!anyPressed && state.isExpanded) {
                                            state.recordUserInteraction()
                                        }
                                    }
                                }
                            }
                        } finally {
                            isPointerPressed = false
                        }
                    }
                    .testTag("camera_preset_carousel_expanded_container")
            ) {
                // Compact expanded header bar with active film look & instant manual Hide control
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MustardGold,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = selectedPreset.name.uppercase(Locale.US),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PaperIvory,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "• ${PresetRegistry.allPresets.size}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            color = Color(0xFFB5AA9E)
                        )
                    }

                    val hideCd = stringResource(R.string.camera_film_presets_collapse_cd)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) { state.collapse() }
                            .semantics { contentDescription = hideCd }
                            .testTag("camera_preset_carousel_collapse_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.09f))
                                .border(
                                    width = 0.7.dp,
                                    color = Color.White.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.camera_film_presets_hide),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFE7DDD1)
                            )
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = Color(0xFFE7DDD1),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                PresetThumbnailCarousel(
                    presets = presets,
                    selectedPresetId = selectedPreset.id,
                    favoriteIds = favoriteIds,
                    thumbnailCache = thumbnailCache,
                    activeCategory = activeCategory,
                    listState = carouselListState,
                    onUserInteraction = { state.recordUserInteraction() },
                    onSelectPreset = { preset ->
                        state.recordUserInteraction()
                        onSelectPreset(preset)
                    },
                    onOpenBrowser = {
                        state.recordUserInteraction()
                        onOpenBrowser()
                    },
                    darkChassis = true,
                    thumbSize = 50.dp
                )
            }
        }
    }
}

@Composable
private fun CollapsedFilmPresetsTriggerPill(
    activePresetName: String,
    totalPresetCount: Int,
    onExpand: () -> Unit
) {
    val expandCd = stringResource(R.string.camera_film_presets_expand_cd)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onExpand)
            .semantics { contentDescription = expandCd }
            .testTag("camera_preset_carousel_expand_button")
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF201C19),
            border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.16f))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MustardGold,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = stringResource(R.string.camera_film_presets_pill_label, totalPresetCount),
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PaperIvory,
                    maxLines = 1
                )
                Box(
                    modifier = Modifier
                        .size(width = 1.dp, height = 10.dp)
                        .background(Color.White.copy(alpha = 0.22f))
                )
                Text(
                    text = activePresetName,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = TerracottaCoral,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(1.dp))
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = null,
                    tint = Color(0xFFE7DDD1),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}
