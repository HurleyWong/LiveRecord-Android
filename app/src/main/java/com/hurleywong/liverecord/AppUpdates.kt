package com.hurleywong.liverecord

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.File
import java.net.SocketTimeoutException
import org.json.JSONException

internal sealed interface UpdateScreen {
    data object Checking:UpdateScreen
    data class Access(val warning:String?=null):UpdateScreen
    data class Result(val release:AppRelease):UpdateScreen
    data class Downloading(val percent:Int):UpdateScreen
    data class Ready(val release:AppRelease,val file:File):UpdateScreen
    data object Saving:UpdateScreen
    data object Saved:UpdateScreen
    data class Error(val reason:String):UpdateScreen
}

internal class AppUpdates(private val context:Context,private val scope:CoroutineScope) {
    private val access=UpdateAccess(context)
    private var job:Job?=null
    var authorized by mutableStateOf(access.saved)
        private set
    var screen by mutableStateOf<UpdateScreen?>(null)
        private set

    fun configure() { screen=UpdateScreen.Access() }

    fun forget() {
        access.clear()
        authorized=false
        screen=null
    }

    fun close() {
        if(screen==UpdateScreen.Saving) return
        job?.cancel()
        (screen as? UpdateScreen.Ready)?.file?.delete()
        screen=null
    }

    private fun start(initial:UpdateScreen, action:suspend ()->UpdateScreen) {
        if(job?.isActive==true) return
        screen=initial
        job=scope.launch {
            val next=try {
                action()
            } catch(e:Exception) {
                when(e) {
                    is CancellationException -> throw e
                    is UpdateError -> if(e.authorization) UpdateScreen.Access(e.reason) else UpdateScreen.Error(e.reason)
                    is SocketTimeoutException -> UpdateScreen.Error("连接 GitHub 超时，请稍后重试。")
                    is JSONException -> UpdateScreen.Error("无法识别 GitHub 返回的版本信息。")
                    else -> UpdateScreen.Error(when(initial) {
                        UpdateScreen.Saving -> "保存失败，请检查可用空间和文件夹权限。"
                        is UpdateScreen.Downloading -> "下载失败，请检查网络和可用空间。"
                        else -> "无法连接 GitHub，请检查网络后重试。"
                    })
                }
            }
            if(isActive) screen=next
        }
    }

    fun check(token:String?=null) = start(UpdateScreen.Checking) {
        val result=withContext(Dispatchers.IO) {
            val release=GitHubReleases.latest(token ?: access.read())
            ensureActive()
            if(token!=null) access.save(token)
            release
        }
        authorized=access.saved
        UpdateScreen.Result(result)
    }

    fun download(release:AppRelease) = start(UpdateScreen.Downloading(0)) {
        val file=File.createTempFile("update-", ".apk",context.cacheDir)
        try {
            withContext(Dispatchers.IO) {
                GitHubReleases.download(release,access.read(),file) { percent ->
                    withContext(Dispatchers.Main.immediate) { screen=UpdateScreen.Downloading(percent) }
                }
                ensureActive()
                GitHubReleases.verifyPackage(context,file,release)
            }
            UpdateScreen.Ready(release,file)
        } catch(e:Exception) {
            file.delete()
            throw e
        }
    }

    fun save(uri:Uri) {
        val ready=screen as? UpdateScreen.Ready ?: return
        start(UpdateScreen.Saving) {
            try {
                withContext(Dispatchers.IO) {
                    check(uri.scheme=="content")
                    checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { out ->
                        ready.file.inputStream().use { input -> check(input.copyTo(out)==ready.release.size) }
                    }
                }
                UpdateScreen.Saved
            } finally { ready.file.delete() }
        }
    }
}
