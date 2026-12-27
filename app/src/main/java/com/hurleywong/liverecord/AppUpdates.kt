package com.hurleywong.liverecord

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONException
import java.io.File
import java.net.SocketTimeoutException

internal sealed interface UpdateScreen {
    data object Checking : UpdateScreen
    data class Access(val warning: String? = null) : UpdateScreen
    data class Result(val release: AppRelease) : UpdateScreen
    data class Downloading(val percent: Int) : UpdateScreen
    data class NeedPermission(val release: AppRelease, val file: File) : UpdateScreen
    data class Ready(val release: AppRelease, val file: File, val autoLaunch: Boolean = true) : UpdateScreen
    data class Installing(val release: AppRelease, val file: File) : UpdateScreen
    data class Error(val reason: String) : UpdateScreen
}

internal class AppUpdates(private val context: Context, private val scope: CoroutineScope) {
    private val access = UpdateAccess(context)
    private var job: Job? = null
    var authorized by mutableStateOf(access.saved)
        private set
    var screen by mutableStateOf<UpdateScreen?>(null)
        private set

    init {
        // Delete any leftover cached update APKs on app launch (e.g., right after an update finishes).
        scope.launch(Dispatchers.IO) { cleanupStaleFiles(context.cacheDir) }
    }

    fun configure() { screen = UpdateScreen.Access() }

    fun forget() {
        access.clear()
        authorized = false
        screen = null
    }

    fun close() {
        job?.cancel()
        val file = when (val s = screen) {
            is UpdateScreen.Ready -> s.file
            is UpdateScreen.NeedPermission -> s.file
            is UpdateScreen.Installing -> s.file
            else -> null
        }
        file?.delete()
        if (file != null) scope.launch(Dispatchers.IO) { cleanupStaleFiles(context.cacheDir) }
        screen = null
    }

    private fun start(initial: UpdateScreen, action: suspend () -> UpdateScreen) {
        if (job?.isActive == true) return
        screen = initial
        job = scope.launch {
            val next = try {
                action()
            } catch (e: Exception) {
                when (e) {
                    is CancellationException -> throw e
                    is UpdateError -> if (e.authorization) UpdateScreen.Access(e.reason) else UpdateScreen.Error(e.reason)
                    is SocketTimeoutException -> UpdateScreen.Error("连接 GitHub 超时，请稍后重试。")
                    is JSONException -> UpdateScreen.Error("无法识别 GitHub 返回的版本信息。")
                    else -> UpdateScreen.Error(
                        when (initial) {
                            is UpdateScreen.Downloading -> "下载失败，请检查网络和可用空间。"
                            else -> "无法连接 GitHub，请检查网络后重试。"
                        }
                    )
                }
            }
            if (isActive) screen = next
        }
    }

    fun check(token: String? = null) = start(UpdateScreen.Checking) {
        val result = withContext(Dispatchers.IO) {
            val release = GitHubReleases.latest(token ?: access.read())
            ensureActive()
            if (token != null) access.save(token)
            release
        }
        authorized = access.saved
        UpdateScreen.Result(result)
    }

    fun download(release: AppRelease) = start(UpdateScreen.Downloading(0)) {
        val dir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
        val file = File(dir, release.fileName)
        try {
            withContext(Dispatchers.IO) {
                cleanupStaleFiles(context.cacheDir)
                dir.mkdirs()
                GitHubReleases.download(release, access.read(), file) { percent ->
                    withContext(Dispatchers.Main.immediate) { screen = UpdateScreen.Downloading(percent) }
                }
                ensureActive()
                GitHubReleases.verifyPackage(context, file, release)
            }
            if (canInstallPackages()) UpdateScreen.Ready(release, file, autoLaunch = true)
            else UpdateScreen.NeedPermission(release, file)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    fun canInstallPackages(): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(true)

    fun installIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".share", file)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun markInstalling(release: AppRelease, file: File) {
        screen = UpdateScreen.Installing(release, file)
    }

    fun markInstallFailed(reason: String, file: File) {
        file.delete()
        screen = UpdateScreen.Error(reason)
    }

    fun onInstallPermissionReturned() {
        val current = screen as? UpdateScreen.NeedPermission ?: return
        if (!current.file.exists()) {
            screen = UpdateScreen.Error("安装包已失效，请重新检查更新。")
            return
        }
        if (canInstallPackages()) {
            screen = UpdateScreen.Ready(current.release, current.file, autoLaunch = true)
        }
    }

    companion object {
        const val UPDATES_DIR = "updates"

        /** Removes cached update APKs inside cacheDir/updates and any legacy update-*.apk files. */
        fun cleanupStaleFiles(cacheDir: File): Int {
            var deleted = 0
            val folder = File(cacheDir, UPDATES_DIR)
            if (folder.isDirectory) {
                folder.listFiles()?.forEach { f ->
                    if (f.isFile && f.delete()) deleted++
                }
            }
            cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("update-") && f.name.endsWith(".apk") && f.delete()) {
                    deleted++
                }
            }
            return deleted
        }
    }
}
