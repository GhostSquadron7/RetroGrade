package com.example

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.UiModeManager
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.local.UserSettings
import com.example.data.model.FilmFilter
import com.example.data.model.PhotoFormat
import com.example.ui.camera.CameraScreen
import com.example.ui.camera.CameraViewModel
import com.example.ui.develop.DevelopScreen
import com.example.ui.develop.DevelopViewModel
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.EditorViewModel
import com.example.ui.gallery.GalleryScreen
import com.example.ui.gallery.GalleryViewModel
import com.example.ui.gallery.PhotoDetailScreen
import com.example.ui.screens.AnimatedSplashOverlay
import com.example.ui.screens.OnboardingScreen
import com.example.ui.settings.CameraHardwareDiagnosticsScreen
import com.example.ui.settings.PrivacyPolicyScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.system.ImmersiveFullscreenController
import com.example.ui.system.RestoreImmersiveFullscreenEffect
import com.example.ui.theme.SnaporaTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object SnaporaRoutes {
    const val ONBOARDING = "onboarding"
    const val CAMERA = "camera"
    const val DEVELOP = "develop?path={path}&format={format}&filter={filter}"
    const val EDITOR = "editor/{photoId}"
    const val GALLERY = "gallery"
    const val PHOTO_DETAIL = "photo_detail/{photoId}"
    const val SETTINGS = "settings"
    const val CAMERA_DIAGNOSTICS = "camera_diagnostics"
    const val PRIVACY = "privacy"

    fun developRoute(path: String, format: PhotoFormat, filter: FilmFilter): String =
        "develop?path=${Uri.encode(path)}&format=${format.name}&filter=${filter.name}"

    fun editorRoute(photoId: Long): String = "editor/$photoId"
    fun photoDetailRoute(photoId: Long): String = "photo_detail/$photoId"
}

class MainActivity : ComponentActivity() {
    private lateinit var appContainer: AppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        enforcePermanentLightNightMode()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                scrim = AndroidColor.TRANSPARENT,
                darkScrim = AndroidColor.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                scrim = AndroidColor.TRANSPARENT,
                darkScrim = AndroidColor.TRANSPARENT
            )
        )
        ImmersiveFullscreenController.configureImmersiveWindow(window)
        appContainer = (application as? SnaporaApplication)?.appContainer
            ?: AppContainer(applicationContext)

        setContent {
            SnaporaApp(appContainer = appContainer)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::appContainer.isInitialized) {
            appContainer.volumeButtonController.onActivityResumed(true)
        }
        ImmersiveFullscreenController.applyImmersiveMode(window)
    }

    override fun onPause() {
        if (::appContainer.isInitialized) {
            appContainer.volumeButtonController.onActivityResumed(false)
        }
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::appContainer.isInitialized) {
            appContainer.volumeButtonController.onWindowFocusChanged(hasFocus)
        }
        if (hasFocus) {
            ImmersiveFullscreenController.applyImmersiveMode(window)
        }
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (::appContainer.isInitialized) {
            val isDeviceLocked = runCatching {
                getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
            }.getOrDefault(false)
            if (appContainer.volumeButtonController.dispatchKeyEvent(event, isDeviceLocked = isDeviceLocked)) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enforcePermanentLightNightMode()
        ImmersiveFullscreenController.applyImmersiveMode(window)
    }

    private fun enforcePermanentLightNightMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                getSystemService(UiModeManager::class.java)
                    ?.setApplicationNightMode(UiModeManager.MODE_NIGHT_NO)
            }
        }
    }
}

@Composable
fun SnaporaApp(appContainer: AppContainer) {
    val settings by appContainer.settingsRepository.settingsFlow
        .collectAsStateWithLifecycle(initialValue = UserSettings())
    val scope = rememberCoroutineScope()

    var initialStartRoute by remember { mutableStateOf<String?>(null) }
    var showSplash by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        runCatching { appContainer.settingsRepository.migrateLegacyPreferencesIfNeeded() }
        val loaded = appContainer.settingsRepository.settingsFlow.first()
        appContainer.soundAndHaptics.soundEnabled = loaded.soundEnabled
        appContainer.soundAndHaptics.hapticsEnabled = loaded.hapticsEnabled
        appContainer.performanceManager.updateMode(loaded.performanceMode)
        initialStartRoute = if (loaded.hasCompletedOnboarding) {
            SnaporaRoutes.CAMERA
        } else {
            SnaporaRoutes.ONBOARDING
        }
    }

    LaunchedEffect(
        settings.performanceMode,
        settings.soundEnabled,
        settings.hapticsEnabled,
        settings.volumeButtonAction
    ) {
        appContainer.performanceManager.updateMode(settings.performanceMode)
        appContainer.soundAndHaptics.soundEnabled = settings.soundEnabled
        appContainer.soundAndHaptics.hapticsEnabled = settings.hapticsEnabled
        appContainer.volumeButtonController.setAction(settings.volumeButtonAction)
    }

    LaunchedEffect(showSplash) {
        appContainer.volumeButtonController.setSplashVisible(showSplash)
    }

    SnaporaTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            val startRoute = initialStartRoute
            if (startRoute != null) {
                val navController = rememberNavController()
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route

                LaunchedEffect(currentRoute) {
                    appContainer.volumeButtonController.setCameraRouteActive(
                        currentRoute == SnaporaRoutes.CAMERA
                    )
                }

                // Restore true immersive fullscreen whenever returning to Camera or switching screens
                RestoreImmersiveFullscreenEffect(currentRoute, showSplash)

                NavHost(
                    navController = navController,
                    startDestination = startRoute
                ) {
                    composable(SnaporaRoutes.ONBOARDING) {
                        OnboardingScreen(
                            onFinish = {
                                scope.launch {
                                    appContainer.settingsRepository.setOnboardingCompleted(true)
                                }
                                navController.navigate(SnaporaRoutes.CAMERA) {
                                    popUpTo(navController.graph.id) { inclusive = true }
                                    launchSingleTop = true
                                }
                            },
                            onButtonTap = { appContainer.soundAndHaptics.playButtonTap() }
                        )
                    }

                    composable(SnaporaRoutes.CAMERA) {
                        val cameraViewModel: CameraViewModel = viewModel(
                            factory = CameraViewModel.factory(
                                photoRepository = appContainer.photoRepository,
                                settingsRepository = appContainer.settingsRepository,
                                imageProcessor = appContainer.imageProcessor,
                                soundAndHaptics = appContainer.soundAndHaptics,
                                performanceManager = appContainer.performanceManager,
                                hardwareStateStore = appContainer.cameraHardwareStateStore
                            )
                        )
                        CameraScreen(
                            viewModel = cameraViewModel,
                            presetThumbnailCache = appContainer.presetThumbnailCache,
                            volumeButtonController = appContainer.volumeButtonController,
                            onOpenGallery = {
                                navController.navigate(SnaporaRoutes.GALLERY)
                            },
                            onOpenSettings = {
                                navController.navigate(SnaporaRoutes.SETTINGS)
                            },
                            onOpenEditor = { photoId ->
                                navController.navigate(SnaporaRoutes.editorRoute(photoId))
                            }
                        )
                    }

                    composable(
                        route = SnaporaRoutes.DEVELOP,
                        arguments = listOf(
                            navArgument("path") { type = NavType.StringType; defaultValue = "" },
                            navArgument("format") { type = NavType.StringType; defaultValue = PhotoFormat.SQUARE_INSTANT.name },
                            navArgument("filter") { type = NavType.StringType; defaultValue = FilmFilter.POLAROID_600.name }
                        )
                    ) { backStackEntry ->
                        val rawPath = backStackEntry.arguments?.getString("path").orEmpty()
                        val decodedPath = Uri.decode(rawPath)
                        val format = PhotoFormat.fromName(backStackEntry.arguments?.getString("format"))
                        val filter = FilmFilter.fromName(backStackEntry.arguments?.getString("filter"))

                        val developViewModel: DevelopViewModel = viewModel(
                            factory = DevelopViewModel.factory(
                                capturePath = decodedPath,
                                format = format,
                                filter = filter,
                                photoRepository = appContainer.photoRepository,
                                settingsRepository = appContainer.settingsRepository,
                                imageProcessor = appContainer.imageProcessor,
                                soundAndHaptics = appContainer.soundAndHaptics,
                                performanceManager = appContainer.performanceManager
                            )
                        )
                        DevelopScreen(
                            viewModel = developViewModel,
                            onSavedToCamera = {
                                navController.popBackStack()
                            },
                            onSavedToEditor = { photoId ->
                                navController.navigate(SnaporaRoutes.editorRoute(photoId)) {
                                    popUpTo(SnaporaRoutes.CAMERA)
                                }
                            },
                            onDiscarded = {
                                navController.popBackStack()
                            }
                        )
                    }

                    composable(
                        route = SnaporaRoutes.EDITOR,
                        arguments = listOf(navArgument("photoId") { type = NavType.LongType })
                    ) { backStackEntry ->
                        val photoId = backStackEntry.arguments?.getLong("photoId") ?: 0L
                        val editorViewModel: EditorViewModel = viewModel(
                            factory = EditorViewModel.factory(
                                photoId = photoId,
                                photoRepository = appContainer.photoRepository,
                                imageProcessor = appContainer.imageProcessor,
                                soundAndHaptics = appContainer.soundAndHaptics,
                                performanceManager = appContainer.performanceManager,
                                settingsRepository = appContainer.settingsRepository,
                                presetThumbnailCache = appContainer.presetThumbnailCache
                            )
                        )
                        EditorScreen(
                            viewModel = editorViewModel,
                            presetThumbnailCache = appContainer.presetThumbnailCache,
                            frameRenderer = appContainer.imageProcessor.frameRenderer,
                            frameThumbnailCache = appContainer.frameThumbnailCache,
                            onBack = { navController.popBackStack() },
                            onSaved = {
                                val cameFromDetail = navController.previousBackStackEntry
                                    ?.destination?.route == SnaporaRoutes.PHOTO_DETAIL
                                if (cameFromDetail) {
                                    // Preserve GALLERY -> PHOTO_DETAIL stack; Room Flow refreshes detail live
                                    navController.popBackStack()
                                } else {
                                    navController.navigate(SnaporaRoutes.photoDetailRoute(photoId)) {
                                        popUpTo(SnaporaRoutes.CAMERA)
                                    }
                                }
                            }
                        )
                    }

                    composable(SnaporaRoutes.GALLERY) { backStackEntry ->
                        val galleryViewModel: GalleryViewModel = viewModel(
                            viewModelStoreOwner = backStackEntry,
                            factory = GalleryViewModel.factory(
                                photoRepository = appContainer.photoRepository,
                                settingsRepository = appContainer.settingsRepository,
                                soundAndHaptics = appContainer.soundAndHaptics,
                                performanceManager = appContainer.performanceManager
                            )
                        )
                        GalleryScreen(
                            viewModel = galleryViewModel,
                            onBack = { navController.popBackStack() },
                            onPhotoClick = { photoId ->
                                navController.navigate(SnaporaRoutes.photoDetailRoute(photoId))
                            },
                            onOpenEditor = { photoId ->
                                navController.navigate(SnaporaRoutes.editorRoute(photoId))
                            }
                        )
                    }

                    composable(
                        route = SnaporaRoutes.PHOTO_DETAIL,
                        arguments = listOf(navArgument("photoId") { type = NavType.LongType })
                    ) { backStackEntry ->
                        val photoId = backStackEntry.arguments?.getLong("photoId") ?: 0L
                        val galleryOwner = remember(backStackEntry) {
                            runCatching { navController.getBackStackEntry(SnaporaRoutes.GALLERY) }
                                .getOrDefault(backStackEntry)
                        }
                        val galleryViewModel: GalleryViewModel = viewModel(
                            viewModelStoreOwner = galleryOwner,
                            factory = GalleryViewModel.factory(
                                photoRepository = appContainer.photoRepository,
                                settingsRepository = appContainer.settingsRepository,
                                soundAndHaptics = appContainer.soundAndHaptics,
                                performanceManager = appContainer.performanceManager
                            )
                        )
                        PhotoDetailScreen(
                            photoId = photoId,
                            viewModel = galleryViewModel,
                            onBack = { navController.popBackStack() },
                            onEdit = { id ->
                                navController.navigate(SnaporaRoutes.editorRoute(id))
                            }
                        )
                    }

                    composable(SnaporaRoutes.SETTINGS) {
                        SettingsScreen(
                            settingsRepository = appContainer.settingsRepository,
                            soundAndHaptics = appContainer.soundAndHaptics,
                            onBack = { navController.popBackStack() },
                            onOpenPrivacyPolicy = {
                                navController.navigate(SnaporaRoutes.PRIVACY)
                            },
                            onOpenCameraDiagnostics = {
                                navController.navigate(SnaporaRoutes.CAMERA_DIAGNOSTICS)
                            },
                            onReplayOnboarding = {
                                navController.navigate(SnaporaRoutes.ONBOARDING)
                            },
                            performanceManager = appContainer.performanceManager,
                            hardwareStateStore = appContainer.cameraHardwareStateStore,
                            updateManager = appContainer.appUpdateManager
                        )
                    }

                    composable(SnaporaRoutes.CAMERA_DIAGNOSTICS) {
                        CameraHardwareDiagnosticsScreen(
                            hardwareStateStore = appContainer.cameraHardwareStateStore,
                            soundAndHaptics = appContainer.soundAndHaptics,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(SnaporaRoutes.PRIVACY) {
                        PrivacyPolicyScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }

            AnimatedSplashOverlay(
                visible = showSplash,
                onFinished = { showSplash = false }
            )
        }
    }
}
