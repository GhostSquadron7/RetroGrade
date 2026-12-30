package com.example

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.imaging.PresetThumbnailCache
import com.example.preset.PresetCategory
import com.example.preset.PresetRegistry
import com.example.ui.camera.CollapsibleFilmPresetDock
import com.example.ui.camera.PRESET_CAROUSEL_AUTO_COLLAPSE_MS
import com.example.ui.camera.PresetCarouselAutoHideState
import com.example.ui.camera.shouldPausePresetCarouselAutoCollapse
import com.example.ui.theme.SnaporaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Unit & Robolectric Compose UI verification for RetroGrade v1.3.3 Smart Auto-Hide
 * Film Preset Carousel:
 * - Default collapsed state on launch
 * - Manual expansion & instant manual collapse ("Hide")
 * - Exact 3-second inactivity auto-collapse
 * - Inactivity timer reset on preset tap / interaction
 * - Timer pause during Library browsing, dialogs, active capture, pointer press, scrolling, or accessibility focus
 * - Clean collapse on backgrounding while preserving the active film preset
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CollapsiblePresetCarouselTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun stateHolderDefaultsCollapsedResetsTimerOnlyWhenExpandedAndCollapsesOnBackground() {
        val state = PresetCarouselAutoHideState()
        assertFalse("Carousel must default to collapsed on launch", state.isExpanded)
        assertEquals(0L, state.inactivityToken)

        // Calling recordUserInteraction while collapsed must NEVER auto-expand
        state.recordUserInteraction()
        assertFalse(state.isExpanded)
        assertEquals(0L, state.inactivityToken)

        state.expand()
        assertTrue(state.isExpanded)
        assertEquals(1L, state.inactivityToken)

        state.recordUserInteraction()
        assertTrue(state.isExpanded)
        assertEquals(2L, state.inactivityToken)

        state.onBackgrounded()
        assertFalse("Backgrounding camera must return carousel to collapsed state", state.isExpanded)

        state.toggle()
        assertTrue(state.isExpanded)
        state.toggle()
        assertFalse(state.isExpanded)
    }

    @Test
    fun pausePredicateBlocksAutoCollapseForEveryActiveInteractionCondition() {
        assertFalse(
            shouldPausePresetCarouselAutoCollapse(
                isPointerPressed = false,
                isScrollInProgress = false,
                isLibraryOpen = false,
                isDialogOpen = false,
                isCaptureOrCameraBusy = false,
                hasAccessibilityFocus = false
            )
        )
        assertTrue(shouldPausePresetCarouselAutoCollapse(true, false, false, false, false, false))
        assertTrue(shouldPausePresetCarouselAutoCollapse(false, true, false, false, false, false))
        assertTrue(shouldPausePresetCarouselAutoCollapse(false, false, true, false, false, false))
        assertTrue(shouldPausePresetCarouselAutoCollapse(false, false, false, true, false, false))
        assertTrue(shouldPausePresetCarouselAutoCollapse(false, false, false, false, true, false))
        assertTrue(shouldPausePresetCarouselAutoCollapse(false, false, false, false, false, true))
    }

    @Test
    fun carouselStartsCollapsedExpandsAutoCollapsesAfter3SecondsAndPreservesSelectedPreset() {
        val state = PresetCarouselAutoHideState(initialExpanded = false)
        val thumbCache = PresetThumbnailCache(ApplicationProvider.getApplicationContext())
        val initialPreset = PresetRegistry.allPresets.first { !it.isNatural }
        var selectedPreset by mutableStateOf(initialPreset)
        var libraryOpenCalls = 0

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            SnaporaTheme {
                CollapsibleFilmPresetDock(
                    state = state,
                    presets = PresetRegistry.allPresets,
                    selectedPreset = selectedPreset,
                    activeCategory = PresetCategory.ALL,
                    favoriteIds = emptySet(),
                    thumbnailCache = thumbCache,
                    carouselListState = rememberLazyListState(),
                    isLibraryOpen = false,
                    isDialogOpen = false,
                    isCaptureOrCameraBusy = false,
                    onSelectPreset = { selectedPreset = it },
                    onOpenBrowser = { libraryOpenCalls++ },
                    autoCollapseDelayMs = PRESET_CAROUSEL_AUTO_COLLAPSE_MS
                )
            }
        }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        // 1. Default collapsed state: compact trigger pill shown, horizontal carousel hidden
        assertFalse(state.isExpanded)
        composeTestRule.onNodeWithTag("camera_preset_carousel_expand_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_preset_carousel").assertDoesNotExist()

        // 2. Tap expand -> carousel, Library tile, and manual Hide control appear
        composeTestRule.onNodeWithTag("camera_preset_carousel_expand_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(600L)
        assertTrue(state.isExpanded)
        composeTestRule.onNodeWithTag("camera_preset_carousel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_open_preset_browser").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_preset_carousel_collapse_button").assertIsDisplayed()

        // 3. After 1,500ms more (well under 3,000ms), select another preset -> resets 3s countdown!
        composeTestRule.mainClock.advanceTimeBy(1_500L)
        assertTrue("Carousel must remain expanded before 3 seconds elapse", state.isExpanded)
        val naturalPreset = PresetRegistry.naturalPreset
        composeTestRule.onNodeWithTag("preset_tile_${naturalPreset.id}").performClick()
        composeTestRule.mainClock.advanceTimeBy(1_800L)
        assertEquals(naturalPreset.id, selectedPreset.id)
        assertTrue("Selecting a preset must reset the 3-second inactivity countdown", state.isExpanded)

        // 4. Advance another 1,800ms (> 3,000ms since last tap) -> auto-collapses while preserving preset!
        composeTestRule.mainClock.advanceTimeBy(1_800L)
        composeTestRule.mainClock.advanceTimeBy(400L)
        assertFalse("Carousel must auto-collapse after 3 seconds of inactivity", state.isExpanded)
        assertEquals("Auto-collapse must preserve the active film preset", naturalPreset.id, selectedPreset.id)
        composeTestRule.onNodeWithTag("camera_preset_carousel_expand_button").assertIsDisplayed()

        // 5. Re-expand and immediately manually collapse via Hide button
        composeTestRule.onNodeWithTag("camera_preset_carousel_expand_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(500L)
        assertTrue(state.isExpanded)
        composeTestRule.onNodeWithTag("camera_preset_carousel_collapse_button").performClick()
        composeTestRule.mainClock.advanceTimeBy(400L)
        assertFalse("Manual Hide button must collapse immediately", state.isExpanded)
    }

    @Test
    fun carouselPausesAutoCollapseWhileLibraryOrCaptureIsActiveAndResumesWhenCleared() {
        val state = PresetCarouselAutoHideState(initialExpanded = true)
        val thumbCache = PresetThumbnailCache(ApplicationProvider.getApplicationContext())
        var isLibraryOpen by mutableStateOf(true)
        var isCaptureBusy by mutableStateOf(false)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            SnaporaTheme {
                CollapsibleFilmPresetDock(
                    state = state,
                    presets = PresetRegistry.allPresets,
                    selectedPreset = PresetRegistry.allPresets.first(),
                    activeCategory = PresetCategory.ALL,
                    favoriteIds = emptySet(),
                    thumbnailCache = thumbCache,
                    carouselListState = rememberLazyListState(),
                    isLibraryOpen = isLibraryOpen,
                    isDialogOpen = false,
                    isCaptureOrCameraBusy = isCaptureBusy,
                    onSelectPreset = {},
                    onOpenBrowser = {},
                    autoCollapseDelayMs = PRESET_CAROUSEL_AUTO_COLLAPSE_MS
                )
            }
        }
        composeTestRule.mainClock.advanceTimeBy(500L)

        // Even after 6 seconds while Preset Library sheet is open, carousel must NEVER collapse
        composeTestRule.mainClock.advanceTimeBy(6_000L)
        assertTrue("Carousel must stay open while Preset Library sheet is open", state.isExpanded)

        // Transition to active capture busy when Library closes -> still must NOT collapse
        composeTestRule.runOnUiThread {
            isLibraryOpen = false
            isCaptureBusy = true
            Snapshot.sendApplyNotifications()
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(5_000L)
        assertTrue("Carousel must stay open while photo capture or lens switch is active", state.isExpanded)

        // Once capture finishes, fresh 3-second inactivity timer runs and collapses cleanly
        composeTestRule.runOnUiThread {
            isCaptureBusy = false
            Snapshot.sendApplyNotifications()
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(2_000L)
        assertTrue("Carousel should remain open during fresh 3s countdown after capture completes", state.isExpanded)
        composeTestRule.mainClock.advanceTimeBy(1_500L)
        assertFalse("Carousel must collapse cleanly once 3 seconds pass after pause clears", state.isExpanded)
    }
}
