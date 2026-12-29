package com.example.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

sealed interface InstallSessionEvent {
    data object Succeeded : InstallSessionEvent
    data object AbortedByUser : InstallSessionEvent
    data class Failed(val message: String) : InstallSessionEvent
}

object UpdateInstallEventBus {
    private val _events = MutableSharedFlow<InstallSessionEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<InstallSessionEvent> = _events.asSharedFlow()

    internal fun emit(event: InstallSessionEvent) {
        _events.tryEmit(event)
    }
}

/**
 * Internal non-exported BroadcastReceiver delivering Android [PackageInstaller] session results.
 * Launches the system confirmation UI on [PackageInstaller.STATUS_PENDING_USER_ACTION] so the user
 * always explicitly approves installation — never silent, never root, never bypassing Android security.
 */
class UpdateInstallResultReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        val expectedAction = "${context.packageName}$ACTION_SUFFIX"
        if (intent.action != expectedAction) return

        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                        .onFailure {
                            UpdateInstallEventBus.emit(
                                InstallSessionEvent.Failed("Unable to open Android's package installer prompt.")
                            )
                        }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                UpdateInstallEventBus.emit(InstallSessionEvent.Succeeded)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                UpdateInstallEventBus.emit(InstallSessionEvent.AbortedByUser)
            }
            else -> {
                val rawMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                val friendly = when (status) {
                    PackageInstaller.STATUS_FAILURE_CONFLICT ->
                        "Installation blocked: signing certificate or package conflict with installed version."
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                        "Installation blocked: this APK is not compatible with your Android device."
                    PackageInstaller.STATUS_FAILURE_STORAGE ->
                        "Installation failed: insufficient device storage space."
                    PackageInstaller.STATUS_FAILURE_INVALID ->
                        "Installation failed: the downloaded APK package is invalid."
                    else -> rawMessage?.takeIf { it.isNotBlank() }
                        ?: "Android package installation did not complete."
                }
                UpdateInstallEventBus.emit(InstallSessionEvent.Failed(friendly))
            }
        }
    }

    companion object {
        const val ACTION_SUFFIX = ".ACTION_UPDATE_INSTALL_RESULT"
    }
}

/**
 * Handles Android's supported in-place APK installation permission flow and native
 * [PackageInstaller] session commit with clean FileProvider fallback.
 */
class ApkPackageInstaller(
    private val context: Context,
    private val canInstallProvider: () -> Boolean = {
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    },
    private val customInstallLauncher: (suspend (File) -> Result<Unit>)? = null
) {
    fun canRequestPackageInstalls(): Boolean = canInstallProvider()

    fun createUnknownAppSourcesSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = "package:${context.packageName}".toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun createBrowserIntent(url: String): Intent? {
        if (!VersionComparator.isTrustedGitHubHttpsUrl(url)) return null
        return Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Streams a verified APK file into an Android [PackageInstaller.Session] and commits it so
     * Android presents its native update confirmation prompt for in-place upgrade.
     */
    suspend fun launchNativeInstall(apkFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        if (!apkFile.exists() || !apkFile.isFile) {
            return@withContext Result.failure(IllegalStateException("Verified APK file is no longer available."))
        }
        if (!canRequestPackageInstalls()) {
            return@withContext Result.failure(SecurityException("Install unknown apps permission is required."))
        }
        customInstallLauncher?.let { launcher ->
            return@withContext launcher(apkFile)
        }

        // Primary path: Android's modern PackageInstaller session API
        val sessionAttempt = runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apkFile.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                }
            }
            val sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)
            try {
                FileInputStream(apkFile).use { input ->
                    session.openWrite("retrograde_update.apk", 0L, apkFile.length()).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                        session.fsync(output)
                    }
                }
                val callbackIntent = Intent(context, UpdateInstallResultReceiver::class.java).apply {
                    action = "${context.packageName}${UpdateInstallResultReceiver.ACTION_SUFFIX}"
                    setPackage(context.packageName)
                }
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val statusIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    callbackIntent,
                    flags
                )
                session.commit(statusIntent.intentSender)
            } catch (e: Exception) {
                runCatching { session.abandon() }
                throw e
            } finally {
                runCatching { session.close() }
            }
        }

        if (sessionAttempt.isSuccess) {
            return@withContext Result.success(Unit)
        }

        // Clean fallback: standard ACTION_VIEW via FileProvider URI
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
        }
    }
}
