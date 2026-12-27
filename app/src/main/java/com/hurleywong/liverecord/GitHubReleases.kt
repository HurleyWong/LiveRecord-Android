package com.hurleywong.liverecord

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal class UpdateError(val reason:String,val authorization:Boolean=false):IOException(reason)

internal data class AppRelease(
    val tag:String, val version:String, val notes:String,
    val assetId:Long, val size:Long, val digest:String?
) {
    val fileName get()="LiveRecord-Android-$version.apk"
    val page get()=GitHubReleases.WEB+"/tag/"+tag
}

internal object GitHubReleases {
    const val REPO="HurleyWong/LiveRecord-Android"
    const val WEB="https://github.com/$REPO/releases"
    private const val API="https://api.github.com/repos/$REPO/releases"
    private const val MAX_APK=256L*1024*1024
    private val stable=Regex("""[vV]?(\d{1,9})\.(\d{1,9})\.(\d{1,9})""")
    private val assetHosts=setOf("release-assets.githubusercontent.com","objects.githubusercontent.com",
        "github-releases.githubusercontent.com")

    private fun parts(version:String)=stable.matchEntire(version)?.groupValues?.drop(1)?.map(String::toInt)
        ?: throw UpdateError("无法识别正式版本号，请在 GitHub 查看。")

    fun compare(a:String,b:String):Int {
        val left=parts(a)
        val right=parts(b)
        for(i in left.indices) if(left[i]!=right[i]) return left[i].compareTo(right[i])
        return 0
    }

    fun parse(json:String):AppRelease {
        val release=JSONObject(json)
        if(release.optBoolean("draft",true) || release.optBoolean("prerelease",true))
            throw UpdateError("未找到已发布的正式版本。")
        val tag=release.getString("tag_name")
        parts(tag)
        val version=tag.removePrefix("v").removePrefix("V")
        val assets=release.getJSONArray("assets")
        for(i in 0 until assets.length()) {
            val asset=assets.getJSONObject(i)
            if(asset.optString("name")!="LiveRecord-Android-$version.apk" || asset.optString("state")!="uploaded") continue
            val size=asset.optLong("size")
            val id=asset.optLong("id")
            if(size !in 1L..MAX_APK || id<=0) throw UpdateError("安装包信息异常，请在 GitHub 核对。")
            val digest=asset.optString("digest").lowercase().takeIf { it.matches(Regex("sha256:[a-f0-9]{64}")) }
                ?.substringAfter(':')
            return AppRelease(tag,version,release.optString("body","").take(4000).trim(),id,size,digest)
        }
        throw UpdateError("GitHub 已发布 $tag，暂未找到对应的 APK，请稍后重试。")
    }

    fun allowedRedirect(url:String):Boolean = runCatching {
        val uri=URI(url)
        uri.scheme=="https" && uri.host?.lowercase() in assetHosts && uri.port in listOf(-1,443) &&
            uri.rawUserInfo==null && uri.rawFragment==null
    }.getOrDefault(false)

    private fun failure(connection:HttpsURLConnection,api:Boolean,hasToken:Boolean):UpdateError {
        val code=connection.responseCode
        return when {
            code==429 || code==403 && connection.getHeaderField("X-RateLimit-Remaining")=="0" ->
                UpdateError("GitHub 请求次数已达上限，请稍后重试。")
            api && code in listOf(401,403,404) -> UpdateError(when {
                !hasToken -> "当前仓库为私有仓库。应用内检查和下载需要只读授权。"
                code==401 -> "令牌无效或已过期，请更换令牌。"
                else -> "无法访问此版本。请核对仓库权限，或前往 GitHub 确认发布状态。"
            },true)
            else -> UpdateError("GitHub 请求失败（HTTP $code），请稍后重试。")
        }
    }

    // Auth is sent only on the initial request to our fixed API. GitHub asset URLs are signed.
    private suspend fun <T> fetch(token:String?,asset:Long?,read:suspend (InputStream)->T):T {
        var url=if(asset==null) "$API/latest" else "$API/assets/$asset"
        repeat(4) { hop ->
            currentCoroutineContext().ensureActive()
            val connection=URL(url).openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects=false
                connection.useCaches=false
                connection.connectTimeout=8000
                connection.readTimeout=15000
                connection.setRequestProperty("User-Agent","LiveRecord-Android/"+BuildConfig.VERSION_NAME)
                if(hop==0) {
                    connection.setRequestProperty("Accept",if(asset==null) "application/vnd.github+json" else "application/octet-stream")
                    connection.setRequestProperty("X-GitHub-Api-Version","2026-03-10")
                    if(token!=null) connection.setRequestProperty("Authorization","Bearer $token")
                }
                when(connection.responseCode) {
                    200 -> return connection.inputStream.use { read(it) }
                    301,302,303,307,308 -> {
                        val next=connection.getHeaderField("Location")
                        if(asset==null || next==null || !allowedRedirect(next))
                            throw UpdateError("GitHub 返回了不支持的跳转地址，已停止请求。")
                        url=next
                    }
                    else -> throw failure(connection,hop==0,token!=null)
                }
            } finally { connection.disconnect() }
        }
        throw UpdateError("下载地址跳转次数过多，请稍后再试。")
    }

    suspend fun latest(token:String?):AppRelease=fetch(token,null) { stream ->
        val output=java.io.ByteArrayOutputStream()
        val buf=ByteArray(16384)
        while(true) {
            currentCoroutineContext().ensureActive()
            val n=stream.read(buf)
            if(n<0) break
            if(output.size()+n>1024*1024) throw UpdateError("版本信息过大，请在 GitHub 查看。")
            output.write(buf,0,n)
        }
        parse(output.toString("UTF-8"))
    }

    suspend fun download(release:AppRelease,token:String?,file:File,progress:suspend (Int)->Unit) {
        fetch(token,release.assetId) { input -> copyVerified(input,release,file,progress) }
    }

    suspend fun copyVerified(input:InputStream,release:AppRelease,file:File,progress:suspend (Int)->Unit) {
        val expected=release.digest ?: throw UpdateError("此版本没有可用的 SHA-256 校验值。")
        val hash=MessageDigest.getInstance("SHA-256")
        var total=0L
        var percent=-1
        file.outputStream().buffered().use { output ->
            val buf=ByteArray(65536)
            while(true) {
                currentCoroutineContext().ensureActive()
                val n=input.read(buf)
                if(n<0) break
                total+=n
                if(total>release.size) throw UpdateError("安装包大小异常，已取消下载。")
                hash.update(buf,0,n)
                output.write(buf,0,n)
                val next=(100*total/release.size).toInt()
                if(next!=percent) { percent=next; progress(next) }
            }
        }
        if(total!=release.size || hash.digest().joinToString("") { "%02x".format(it) }!=expected)
            throw UpdateError("安装包校验失败，请重新下载。")
    }

    @Suppress("DEPRECATION")
    fun verifyPackage(context:Context,file:File,release:AppRelease) {
        val pm=context.packageManager
        val flags=if(Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed=pm.getPackageInfo(context.packageName,flags)
        val candidate=pm.getPackageArchiveInfo(file.path,flags) ?: throw UpdateError("无法验证 APK，请重新下载。")
        fun PackageInfo.signers()=if(Build.VERSION.SDK_INT>=28) signingInfo?.apkContentsSigners?.toSet() else signatures?.toSet()
        fun PackageInfo.code()=if(Build.VERSION.SDK_INT>=28) longVersionCode else versionCode.toLong()
        val signers=installed.signers()
        if(candidate.packageName!=installed.packageName || candidate.versionName!=release.version ||
            candidate.code()<=installed.code() || signers.isNullOrEmpty() || candidate.signers()!=signers)
            throw UpdateError("安装包的应用标识、版本或签名不匹配，已停止保存。")
    }
}
