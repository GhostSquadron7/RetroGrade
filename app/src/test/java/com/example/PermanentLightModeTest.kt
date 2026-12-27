package com.example

import android.content.Context
import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SoundAndHapticsEngine
import com.example.data.local.SettingsRepository
import com.example.data.model.PhotoFormat
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.CameraChassisDark
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.SnaporaLightColorScheme
import com.example.ui.theme.SnaporaTheme
import com.example.ui.theme.TerracottaCoral
import com.example.ui.theme.WarmCream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PermanentLightModeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    @Config(sdk = [36], qualifiers = "night")
    fun `SnaporaTheme ignores Android system Dark Mode and preserves warm cream light palette`() {
        var capturedBg: Color = Color.Unspecified
        var capturedOnBg: Color = Color.Unspecified
        var capturedPrimary: Color = Color.Unspecified

        composeTestRule.setContent {
            SnaporaTheme {
                capturedBg = MaterialTheme.colorScheme.background
                capturedOnBg = MaterialTheme.colorScheme.onBackground
                capturedPrimary = MaterialTheme.colorScheme.primary
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(WarmCream, capturedBg)
        assertEquals(EspressoCharcoal, capturedOnBg)
        assertEquals(TerracottaCoral, capturedPrimary)
        assertTrue("Background must remain light even in OS night mode", capturedBg.luminance() > 0.85f)
        assertTrue("Camera hardware body stays intentionally dark", CameraChassisDark.luminance() < 0.05f)
    }

    @Test
    @Config(sdk = [36], qualifiers = "night")
    fun `MainActivity disables Force Dark and enforces light system bars under system Dark Mode`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        assertFalse(
            "Force Dark must be disabled on decorView",
            activity.window.decorView.isForceDarkAllowed
        )
        val insetsController = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        assertTrue("Status bar icons must remain dark-on-light", insetsController.isAppearanceLightStatusBars)
        assertTrue("Navigation bar icons must remain dark-on-light", insetsController.isAppearanceLightNavigationBars)

        // Simulate runtime system switch into Night Mode while app is running
        val nightConfig = Configuration(activity.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        activity.onConfigurationChanged(nightConfig)

        assertFalse(activity.window.decorView.isForceDarkAllowed)
        assertTrue(insetsController.isAppearanceLightStatusBars)
        assertTrue(insetsController.isAppearanceLightNavigationBars)

        controller.pause().stop().destroy()
    }

    @Test
    fun `SettingsScreen does not expose any Dark Mode or theme toggle`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settingsRepository = SettingsRepository(context)
        val soundAndHaptics = SoundAndHapticsEngine(context)

        composeTestRule.setContent {
            SnaporaTheme {
                SettingsScreen(
                    settingsRepository = settingsRepository,
                    soundAndHaptics = soundAndHaptics,
                    onBack = {},
                    onOpenPrivacyPolicy = {},
                    onReplayOnboarding = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("setting_dark_theme_toggle").assertDoesNotExist()
        composeTestRule.onNodeWithText("Darkroom Theme").assertDoesNotExist()
    }

    @Test
    fun `legacy preferences migration runs safely and keeps Square default format`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        repo.migrateLegacyPreferencesIfNeeded()
        val loaded = repo.settingsFlow.first()
        assertEquals(PhotoFormat.SQUARE_INSTANT, loaded.defaultFormat)
        assertEquals(WarmCream, SnaporaLightColorScheme.background)
    }
}
