package com.hurleywong.liverecord

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun VisionDialog(vm: Journal, close: () -> Unit) {
    val current = vm.visionConfig
    var enabled by remember { mutableStateOf(current.enabled) }
    var provider by remember { mutableStateOf(current.provider) }
    var endpoint by remember { mutableStateOf(current.endpoint) }
    var model by remember { mutableStateOf(current.model) }
    // Keep secret key out of saved instance state.
    var apiKey by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val scope = rememberCoroutineScope()

    val hasAnyKey = apiKey.isNotBlank() || current.hasKey
    val endpointValid = VisionConfig.validEndpoint(endpoint)
    val canSave = !enabled || (endpointValid && model.isNotBlank() && hasAnyKey)

    AlertDialog(
        onDismissRequest = { if (!testing) close() },
        shape = dialogShape,
        tonalElevation = 0.dp,
        containerColor = colors.surfaceContainerHigh,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        icon = { Glyph(Icons.Rounded.AutoAwesome, tones[1], 44.dp) },
        title = { Title("AI 视觉识别设置") },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Muted(
                    "可选功能。启用后，识别猫眼/纷玩岛订单、电子票与长截图将直连你配置的视觉模型，大幅提升准确率并支持提取实付金额与座位。密钥使用 Android Keystore 加密存本机，不经过任何中转服务器。",
                    lines = 6
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("启用 AI 视觉识别", Modifier.weight(1f))
                    Switch(enabled, { enabled = it; testResult = null })
                }
                HorizontalDivider(thickness = 0.8.dp, color = colors.outlineVariant)
                Muted("快速预设")
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VisionProvider.entries.forEach { preset ->
                        FilterChip(
                            selected = provider == preset,
                            onClick = {
                                provider = preset
                                if (preset.defaultEndpoint.isNotBlank()) endpoint = preset.defaultEndpoint
                                if (preset.defaultModel.isNotBlank()) model = preset.defaultModel
                                testResult = null
                            },
                            label = { Text(preset.label) }
                        )
                    }
                }
                Muted(provider.hint, lines = 3)
                val fieldColors = openUIFieldColors()
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it.trim().take(512); testResult = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("接口地址（HTTPS）") },
                    singleLine = true,
                    isError = endpoint.isNotBlank() && !endpointValid,
                    shape = inputShape,
                    colors = fieldColors
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it.trim().take(128); testResult = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("模型名称 / 接入点 ID") },
                    singleLine = true,
                    shape = inputShape,
                    colors = fieldColors
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it.trim().take(512); testResult = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (current.hasKey) "API Key（留空保持已存密钥）" else "API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    shape = inputShape,
                    colors = fieldColors
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(
                        onClick = {
                            if (testing) return@OutlinedButton
                            testing = true
                            testResult = null
                            scope.launch {
                                try {
                                    val key = apiKey.ifBlank { vm.visionAccess.readKey().orEmpty() }
                                    val msg = VisionImport.testConnection(
                                        VisionConfig(true, provider, endpoint, model, true),
                                        key
                                    )
                                    testResult = true to msg
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    testResult = false to (e.message?.take(120) ?: "连接失败")
                                } finally {
                                    testing = false
                                }
                            }
                        },
                        enabled = !testing && endpointValid && model.isNotBlank() && hasAnyKey,
                        shape = pillShape,
                        border = BorderStroke(1.dp, colors.outlineVariant)
                    ) {
                        Text(if (testing) "测试中…" else "测试连接", color = colors.onSurface)
                    }
                    if (current.hasKey) {
                        TextButton(
                            onClick = {
                                vm.clearVisionKey()
                                apiKey = ""
                                enabled = false
                                testResult = null
                            },
                            enabled = !testing,
                            shape = pillShape
                        ) { Text("移除密钥", color = colors.error) }
                    }
                }
                testResult?.let { (ok, msg) ->
                    Text(msg, color = if (ok) statusGreen else colors.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalEnabled = enabled || (apiKey.isNotBlank() && !current.hasKey && endpointValid && model.isNotBlank())
                    vm.saveVisionConfig(finalEnabled, provider, endpoint, model, apiKey.ifBlank { null })
                    close()
                },
                enabled = !testing && canSave,
                shape = pillShape
            ) { Text("保存") }
        },
        dismissButton = {
            OutlinedButton(
                onClick = close,
                enabled = !testing,
                shape = pillShape,
                border = BorderStroke(1.dp, colors.outlineVariant)
            ) { Text("取消", color = colors.onSurface) }
        }
    )
}
