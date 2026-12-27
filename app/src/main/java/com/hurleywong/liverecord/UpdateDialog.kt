package com.hurleywong.liverecord

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.net.toUri
import java.util.Locale

private const val CREATE_TOKEN="https://github.com/settings/personal-access-tokens/new?name=LiveRecord-Android&target_name=HurleyWong&contents=read"

@Composable internal fun UpdateDialog(updates:AppUpdates) {
    val state=updates.screen ?: return
    val ctx=LocalContext.current
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")) {
        it?.let(updates::save)
    }
    fun open(url:String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW,url.toUri()))
        } catch(_:Exception) {
            Toast.makeText(ctx,"未能打开 GitHub，请检查浏览器。",Toast.LENGTH_SHORT).show()
        }
    }
    val result=(state as? UpdateScreen.Result)?.release
    val comparison=result?.let { GitHubReleases.compare(it.version,BuildConfig.VERSION_NAME) } ?: 0
    val newer=comparison>0
    val scroll=remember(state::class) { ScrollState(0) }
    val access=state is UpdateScreen.Access
    val loading=state==UpdateScreen.Checking || state is UpdateScreen.Downloading || state==UpdateScreen.Saving
    // Do not put a token into saved instance state, logs, or a navigation URL.
    var token by remember(access) { mutableStateOf("") }
    val valid=token.startsWith("github_pat_") && token.length in 20..255 &&
        token.matches(Regex("[a-zA-Z0-9_]+"))
    val heading=when(state) {
        UpdateScreen.Checking -> "正在检查更新"
        is UpdateScreen.Access -> "GitHub 授权"
        is UpdateScreen.Result -> when {
            newer -> "发现新版本 v"+state.release.version
            comparison==0 -> "已是最新版本"
            else -> "当前版本较新"
        }
        is UpdateScreen.Downloading -> if(state.percent<100) "正在下载安装包" else "正在验证安装包"
        is UpdateScreen.Ready -> "安装包验证通过"
        UpdateScreen.Saving -> "正在保存安装包"
        UpdateScreen.Saved -> "已保存安装包"
        is UpdateScreen.Error -> "更新未完成"
    }
    AlertDialog(onDismissRequest=updates::close,shape=bubble,containerColor=colors.surfaceContainerHigh,
        properties=DialogProperties(securePolicy=if(access) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit),
        icon={ Glyph(when {
            access -> Icons.Rounded.Key
            state is UpdateScreen.Error -> Icons.Rounded.ErrorOutline
            state is UpdateScreen.Ready || state==UpdateScreen.Saved -> Icons.Rounded.CheckCircle
            else -> Icons.Rounded.SystemUpdate
        },if(access) tones[2] else tones[0],44.dp) },
        title={Title(heading)},
        text={
            Column(Modifier.fillMaxWidth().verticalScroll(scroll),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                when(state) {
                    is UpdateScreen.Access -> {
                        Text(state.warning ?: "授权后，可在应用内检查并下载私有仓库的更新。",color=colors.onSurface)
                        OutlinedButton({open(GitHubReleases.WEB+"/latest")},Modifier.fillMaxWidth()) {
                            Text("直接查看 GitHub 发布页")
                        }
                        HorizontalDivider()
                        Text("创建细粒度令牌时，仅选择 LiveRecord-Android 仓库，将 Contents 设为只读。")
                        TextButton({open(CREATE_TOKEN)}) { Text("前往 GitHub 创建令牌") }
                        OutlinedTextField(token,{token=it.trim().take(256)},Modifier.fillMaxWidth(),
                            label={Text("细粒度访问令牌")},singleLine=true,
                            visualTransformation=PasswordVisualTransformation(),
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                            isError=token.isNotBlank() && !valid)
                        Muted(if(token.isNotEmpty() && !valid) "请粘贴以 github_pat_ 开头的完整令牌。"
                            else "验证成功后仅加密保存在本机，可随时移除。",lines=3)
                        if(updates.authorized) TextButton(updates::forget) { Text("移除本机授权",color=colors.error) }
                    }
                    UpdateScreen.Checking -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("正在从 GitHub 获取最新正式版…")
                    }
                    is UpdateScreen.Result -> {
                        val release=state.release
                        Text("当前版本  v"+BuildConfig.VERSION_NAME)
                        if(comparison!=0) Text("GitHub 正式版  v"+release.version)
                        if(newer) {
                            Text("安装包  "+String.format(Locale.ROOT,"%.1f MiB",release.size/1048576.0))
                            if(release.digest==null) Text("此版本缺少校验值，请在 GitHub 查看。",color=colors.error)
                            if(release.notes.isNotBlank()) {
                                HorizontalDivider()
                                Title("更新内容")
                                Text(release.notes.replace(Regex("(?m)^#{1,6} +"),"").replace("**",""))
                            }
                        }
                        TextButton({open(release.page)}) { Text("在 GitHub 查看") }
                    }
                    is UpdateScreen.Downloading -> {
                        LinearProgressIndicator(progress={state.percent/100f},modifier=Modifier.fillMaxWidth())
                        Text(if(state.percent<100) state.percent.toString()+"%" else "核对文件、版本和应用签名…")
                    }
                    is UpdateScreen.Ready -> {
                        Text(state.release.fileName)
                        Text("文件校验和应用签名均已通过验证，请选择安装包的保存位置。")
                    }
                    UpdateScreen.Saving -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    UpdateScreen.Saved -> Text("请在文件管理中打开刚保存的 APK，按系统提示完成覆盖安装。")
                    is UpdateScreen.Error -> {
                        Text(state.reason)
                        TextButton({open(GitHubReleases.WEB+"/latest")}) { Text("在 GitHub 查看") }
                    }
                }
            }
        },
        confirmButton={
            when {
                access -> Button({updates.check(token)},enabled=valid){Text("保存并检查")}
                newer && result?.digest!=null -> Button({updates.download(result)}){Text("下载 APK")}
                state is UpdateScreen.Ready -> Button({save.launch(state.release.fileName)}){Text("保存到手机")}
                state is UpdateScreen.Error -> Button({updates.check()}){Text("重新检查")}
                !loading -> Button(updates::close){Text("完成")}
            }
        },
        dismissButton={
            if(state!=UpdateScreen.Saving && (loading || access || newer || state is UpdateScreen.Ready || state is UpdateScreen.Error))
                TextButton(updates::close){Text(if(newer)"稍后" else "取消")}
        })
}
