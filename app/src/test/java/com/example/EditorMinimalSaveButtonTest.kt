package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.ui.editor.EditorSaveCheckButton
import com.example.ui.theme.SnaporaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric Compose UI verification for RetroGrade v1.3.3 Minimal Checkmark Save Button:
 * - "Save" text is completely removed (icon-only white checkmark)
 * - Accessibility content description is "Save edits"
 * - Compact 48dp x 48dp rounded-square touch target
 * - Triggers save callback when enabled and blocks duplicate taps while saving
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EditorMinimalSaveButtonTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun minimalCheckmarkSaveButtonHasNoSaveTextHasAccessibleLabel48dpTouchTargetAndBlocksDuplicateSaves() {
        var saveClicks = 0
        var isSaving by mutableStateOf(false)

        composeTestRule.setContent {
            SnaporaTheme {
                EditorSaveCheckButton(
                    enabled = true,
                    isSaving = isSaving,
                    onClick = { saveClicks++ }
                )
            }
        }

        // 1. "Save" text must be completely absent
        composeTestRule.onNodeWithText("Save", substring = true, ignoreCase = true).assertDoesNotExist()

        // 2. Button is displayed, enabled, >= 48dp x 48dp, and announces "Save edits"
        val button = composeTestRule.onNodeWithTag("editor_save_button")
        button.assertIsDisplayed()
        button.assertIsEnabled()
        button.assertWidthIsAtLeast(48.dp)
        button.assertHeightIsAtLeast(48.dp)
        button.assertContentDescriptionEquals("Save edits")

        // 3. Clicking triggers save callback
        button.performClick()
        assertEquals(1, saveClicks)

        // 4. While saving, button disables & shows progress indicator to prevent duplicate saves
        isSaving = true
        composeTestRule.waitForIdle()
        button.assertIsNotEnabled()
        composeTestRule.onNodeWithTag("editor_save_progress").assertIsDisplayed()
        button.performClick()
        assertEquals("Duplicate save tap must be ignored while saving", 1, saveClicks)
    }
}
