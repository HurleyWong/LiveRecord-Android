package com.hurleywong.liverecord

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import java.io.File
import java.util.Locale

private const val CREATE_TOKEN =
    "https://github.com/settings/personal-access-tokens/new?name=LiveRecord-Android&target_name=HurleyWong&contents=read"

@Composable internal fun UpdateDialog(updates: AppUpdates) {
    val state = updates.screen ?: return
    val ctx = LocalContext.current
    val requestInstallPerm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updates.onInstallPermissionReturned()
    }
    fun open(url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (_: Exception) {
            Toast.makeText(ctx, "未能打开 GitHub，请检查浏览器。", Toast.LENGTH_SHORT).show()
        }
    }
    fun launchInstaller(release: AppRelease, file: File) {
        if (!file.exists()) {
            updates.markInstallFailed("安装包已失效，请重新下载。", file)
            return
        }
        if (!updates.canInstallPackages()) {
            try {
                requestInstallPerm.launch(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${ctx.packageName}".toUri())
                )
            } catch (_: Exception) {
                Toast.makeText(ctx, "请前往系统设置允许 LiveRecord 安装应用。", Toast.LENGTH_LONG).show()
            }
            return
        }
        try {
            ctx.startActivity(updates.installIntent(file))
            updates.markInstalling(release, file)
        } catch (_: Exception) {
            updates.markInstallFailed("无法调起系统安装器，请前往 GitHub 手动下载安装。", file)
        }
    }

    LaunchedEffect(state) {
        if (state is UpdateScreen.Ready && state.autoLaunch) {
            launchInstaller(state.release, state.file)
        }
    }

    val result = (state as? UpdateScreen.Result)?.release
    val comparison = result?.let { GitHubReleases.compare(it.version, BuildConfig.VERSION_NAME) } ?: 0
    val newer = comparison > 0
    val scroll = remember(state::class) { ScrollState(0) }
    val access = state is UpdateScreen.Access
    val loading = state == UpdateScreen.Checking || state is UpdateScreen.Downloading
    // Do not put a token into saved instance state, logs, or a navigation URL.
    var token by remember(access) { mutableStateOf("") }
    val valid = token.startsWith("github_pat_") && token.length in 20..255 &&
        token.matches(Regex("[a-zA-Z0-9_]+"))
    val heading = when (state) {
        UpdateScreen.Checking -> "正在检查更新"
        is UpdateScreen.Access -> "GitHub 授权"
        is UpdateScreen.Result -> when {
            newer -> "发现新版本 v" + state.release.version
            comparison == 0 -> "已是最新版本"
            else -> "当前版本较新"
        }
        is UpdateScreen.Downloading -> if (state.percent < 100) "正在下载安装包" else "正在验证安装包"
        is UpdateScreen.NeedPermission -> "需要安装应用权限"
        is UpdateScreen.Ready -> "安装包验证通过"
        is UpdateScreen.Installing -> "正在调用系统安装器"
        is UpdateScreen.Error -> "更新未完成"
    }
    AlertDialog(
        onDismissRequest = updates::close, shape = dialogShape, tonalElevation = 0.dp, containerColor = colors.surfaceContainerHigh,
        properties = DialogProperties(securePolicy = if (access) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit),
        icon = {
            Glyph(
                when {
                    access -> Icons.Rounded.Key
                    state is UpdateScreen.Error -> Icons.Rounded.ErrorOutline
                    state is UpdateScreen.NeedPermission -> Icons.Rounded.AdminPanelSettings
                    state is UpdateScreen.Ready || state is UpdateScreen.Installing -> Icons.Rounded.CheckCircle
                    else -> Icons.Rounded.SystemUpdate
                },
                when {
                    state is UpdateScreen.Error -> colors.error
                    state is UpdateScreen.Ready || state is UpdateScreen.Installing || access -> tones[2]
                    else -> tones[0]
                },
                44.dp
            )
        },
        title = { Title(heading) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (state) {
                    is UpdateScreen.Access -> {
                        Text(state.warning ?: "授权后，可在应用内检查并下载私有仓库的更新。", color = colors.onSurface)
                        OutlinedButton(
                            { open(GitHubReleases.WEB + "/latest") },
                            Modifier.fillMaxWidth(),
                            shape = pillShape,
                            border = BorderStroke(1.dp, colors.outlineVariant)
                        ) {
                            Text("直接查看 GitHub 发布页", color = colors.onSurface)
                        }
                        HorizontalDivider(thickness = 0.8.dp, color = colors.outlineVariant)
                        Text("创建细粒度令牌时，仅选择 LiveRecord-Android 仓库，将 Contents 设为只读。")
                        TextButton({ open(CREATE_TOKEN) }, shape = pillShape) { Text("前往 GitHub 创建令牌", color = accentBlue) }
                        OutlinedTextField(
                            token, { token = it.trim().take(256) }, Modifier.fillMaxWidth(),
                            label = { Text("细粒度访问令牌") }, singleLine = true,
                            shape = inputShape, colors = openUIFieldColors(),
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            isError = token.isNotBlank() && !valid
                        )
                        Muted(
                            if (token.isNotEmpty() && !valid) "请粘贴以 github_pat_ 开头的完整令牌。"
                            else "验证成功后仅加密保存在本机，可随时移除。",
                            lines = 3
                        )
                        if (updates.authorized) TextButton(updates::forget) { Text("移除本机授权", color = colors.error) }
                    }
                    UpdateScreen.Checking -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("正在从 GitHub 获取最新正式版…")
                    }
                    is UpdateScreen.Result -> {
                        val release = state.release
                        Text("当前版本  v" + BuildConfig.VERSION_NAME)
                        if (comparison != 0) Text("GitHub 正式版  v" + release.version)
                        if (newer) {
                            Text("安装包  " + String.format(Locale.ROOT, "%.1f MiB", release.size / 1048576.0))
                            if (release.digest == null) Text("此版本缺少校验值，请在 GitHub 查看。", color = colors.error)
                            if (release.notes.isNotBlank()) {
                                HorizontalDivider()
                                Title("更新内容")
                                Text(release.notes.replace(Regex("(?m)^#{1,6} +"), "").replace("**", ""))
                            }
                            Muted("下载并校验通过后将直接调起系统安装器，安装完成后自动删除安装包。", lines = 3)
                        }
                        TextButton({ open(release.page) }, shape = pillShape) { Text("在 GitHub 查看", color = accentBlue) }
                    }
                    is UpdateScreen.Downloading -> {
                        LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                        Text(if (state.percent < 100) state.percent.toString() + "%" else "核对文件、版本和应用签名…")
                    }
                    is UpdateScreen.NeedPermission -> {
                        Text(state.release.fileName)
                        Text("文件校验和应用签名均已通过验证。首次应用内直接更新需要授予 LiveRecord「安装未知应用」权限，授权返回后将自动调起安装器。")
                    }
                    is UpdateScreen.Ready -> {
                        Text(state.release.fileName)
                        Text("校验通过，正在调起系统安装器…")
                    }
                    is UpdateScreen.Installing -> {
                        Text(state.release.fileName)
                        Text("已调起系统安装器，请按系统提示完成覆盖安装。安装完成后会自动清理临时安装包。")
                        Muted("如果刚才不小心关闭了系统安装界面，可点下方「重新调起安装」；取消后会立即删除临时安装包。", lines = 3)
                    }
                    is UpdateScreen.Error -> {
                        Text(state.reason)
                        TextButton({ open(GitHubReleases.WEB + "/latest") }, shape = pillShape) { Text("在 GitHub 查看", color = accentBlue) }
                    }
                }
            }
        },
        confirmButton = {
            when {
                access -> Button({ updates.check(token) }, enabled = valid, shape = pillShape) { Text("保存并检查") }
                newer && result?.digest != null -> Button({ updates.download(result) }, shape = pillShape) { Text("下载并安装") }
                state is UpdateScreen.NeedPermission -> Button({ launchInstaller(state.release, state.file) }, shape = pillShape) { Text("前往授权") }
                state is UpdateScreen.Ready -> Button({ launchInstaller(state.release, state.file) }, shape = pillShape) { Text("立即安装") }
                state is UpdateScreen.Installing -> Button({ launchInstaller(state.release, state.file) }, shape = pillShape) { Text("重新调起安装") }
                state is UpdateScreen.Error -> Button({ updates.check() }, shape = pillShape) { Text("重新检查") }
                !loading -> Button(updates::close, shape = pillShape) { Text("完成") }
            }
        },
        dismissButton = {
            if (loading || access || newer || state is UpdateScreen.NeedPermission ||
                state is UpdateScreen.Ready || state is UpdateScreen.Installing || state is UpdateScreen.Error
            ) {
                OutlinedButton(
                    updates::close,
                    shape = pillShape,
                    border = BorderStroke(1.dp, colors.outlineVariant)
                ) {
                    Text(
                        when {
                            newer -> "稍后"
                            state is UpdateScreen.Installing -> "取消并清理"
                            else -> "取消"
                        },
                        color = colors.onSurface
                    )
                }
            }
        }
    )
}
