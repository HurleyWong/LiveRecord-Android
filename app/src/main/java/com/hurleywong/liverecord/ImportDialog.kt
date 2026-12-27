package com.hurleywong.liverecord

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*

@Composable
fun ImportDialog(vm: Journal, draft: Entry, chooseScreenshot: () -> Unit) {
    val preview = vm.preview
    val keyboard = LocalSoftwareKeyboardController.current
    val ctx = LocalContext.current
    val album = draft.album
    AlertDialog(
        onDismissRequest = vm::closeImport, shape = dialogShape, tonalElevation = 0.dp,
        containerColor = colors.surfaceContainerHigh,
        icon = {
            if (preview == null) Glyph(
                if (vm.readingScreenshot) Icons.Rounded.DocumentScanner else Icons.Rounded.Link,
                tones[0],
                44.dp
            )
        },
        title = {
            Title(
                when {
                    preview != null -> "${preview.label} · 预览"
                    vm.readingScreenshot -> if (vm.visionConfig.active) "AI 识别演出截图" else "识别演出截图"
                    vm.priceOnly -> "导入票价"
                    else -> "导入演出"
                }
            )
        },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (vm.readingScreenshot) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        if (vm.visionConfig.active) "正在使用 ${vm.visionConfig.provider.label} 识别截图…"
                        else "正在本机识别截图…"
                    )
                } else if (preview == null) {
                    if (!album && !vm.loadingLink) {
                        Muted(
                            if (vm.priceOnly) "微信小程序可直接截取票档或订单页，选择截图后识别。"
                            else "纷玩岛、猫眼支持截取「演出详情 / 我的订单 / 电子票」或长图识别（${vm.visionConfig.summary}）。",
                            lines = 5
                        )
                        FilledTonalButton({ keyboard?.hide(); chooseScreenshot() }, Modifier.fillMaxWidth(), shape = pillShape) {
                            Icon(Icons.Rounded.DocumentScanner, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("选择截图")
                        }
                        if (!vm.priceOnly) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton({
                                    keyboard?.hide()
                                    vm.closeImport()
                                    vm.openConcertSearch(posterOnly = false)
                                }, shape = pillShape) { Text("联网搜索演出与海报", color = accentBlue) }
                                TextButton({
                                    keyboard?.hide()
                                    vm.visionDialogOpen = true
                                }, shape = pillShape) { Text(if (vm.visionConfig.active) "AI 识别已开启" else "配置 AI 识别", color = accentBlue) }
                            }
                        }
                        HorizontalDivider(thickness = 0.8.dp, color = colors.outlineVariant)
                    }
                    Text(
                        when {
                            album -> "支持豆瓣音乐、Apple Music 专辑链接"
                            vm.priceOnly -> "支持纷玩岛和猫眼，仅填写售卖票价"
                            else -> "支持纷玩岛、猫眼、大麦和秀动演出链接"
                        }
                    )
                    OutlinedTextField(
                        vm.link, {
                            vm.link = it.take(8192)
                            vm.linkError = ""
                        }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 5, readOnly = vm.loadingLink,
                        label = { Text("粘贴链接或分享文字") }, shape = inputShape,
                        colors = openUIFieldColors()
                    )
                    if (vm.loadingLink) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("正在读取详情和图片…")
                    } else {
                        if (vm.linkError.isNotEmpty()) Text(vm.linkError, color = colors.error)
                        val mini = TicketText.miniLink(vm.link)
                        if (!album && mini != null && Source.find(vm.link, false) == null) {
                            Muted("微信短链无法直接解析。推荐使用上方「联网搜索演出与海报」直接补全详情与海报，或截图后点「选择截图」。", lines = 4)
                            TextButton({
                                val launch = ctx.packageManager.getLaunchIntentForPackage("com.tencent.mm")
                                if (launch == null) vm.notifyUser("未找到微信，请粘贴演出网页链接或详情文字")
                                else try {
                                    val clipboard = ctx.getSystemService(ClipboardManager::class.java)
                                    clipboard.setPrimaryClip(ClipData.newPlainText("微信小程序", mini))
                                    vm.clipboardLinks.ignoreOwnCopy(clipboard)
                                    ctx.startActivity(launch)
                                } catch (_: ActivityNotFoundException) {
                                    vm.notifyUser("无法打开微信")
                                } catch (_: SecurityException) {
                                    vm.notifyUser("系统未允许打开微信")
                                }
                            }) { Text("复制短链并打开微信") }
                        } else Muted(
                            if (album) "可直接粘贴豆瓣 App 的专辑分享文字。点击解析后会联网读取专辑。"
                            else "网页链接将联网读取，演出详情文字在本机解析。", lines = 4
                        )
                    }
                } else {
                    val data = preview.data
                    val art = remember(preview) { preview.picture?.let { decode(it, 400)?.asImageBitmap() } }
                    if (!vm.priceOnly && art != null) {
                        Image(art, "导入图片", Modifier.height(138.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)))
                        Row(
                            Modifier.fillMaxWidth().toggleable(vm.useOnlineImage) { vm.useOnlineImage = it },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Switch(vm.useOnlineImage, null)
                            Text(if (album) "  使用此封面" else "  使用此海报")
                        }
                    } else if (preview.screenshot && !vm.priceOnly) {
                        Muted("请核对识别结果。截图本身不会保存为海报，可联网匹配官方海报与纠错。", lines = 3)
                        if (vm.enrichingPreview) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Muted("正在全网匹配演出信息与官方海报…")
                        } else {
                            OutlinedButton(
                                onClick = vm::enrichCurrentPreview,
                                modifier = Modifier.fillMaxWidth(),
                                shape = pillShape,
                                border = BorderStroke(1.dp, colors.outlineVariant)
                            ) {
                                Icon(Icons.Rounded.TravelExplore, null, Modifier.size(18.dp), tint = colors.onSurface)
                                Spacer(Modifier.width(6.dp))
                                Text("全网匹配信息与官方海报", color = colors.onSurface)
                            }
                        }
                    } else if (!vm.priceOnly) Muted("未获取到图片，可在编辑页手动选择。", lines = 2)
                    Text(data.title, style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
                    if (data.artist.isNotBlank()) Text(data.artist)
                    val place = listOf(data.city, data.venue).filter(String::isNotBlank).joinToString(" · ")
                    if (place.isNotEmpty()) Text(place, color = colors.onSurface)
                    if (data.dateText.isNotBlank()) Text(data.dateText, color = colors.onSurface)
                    if (!album && !vm.priceOnly) {
                        if (data.seat.isNotBlank()) Text("座位：${data.seat}", color = colors.onSurface)
                        if (data.paidPrice.isNotBlank()) Text("实付：¥${data.paidPrice}", color = accentBlue, style = tnumStyle)
                        val meta = listOf(data.category, data.status).filter(String::isNotBlank).joinToString(" · ")
                        if (meta.isNotBlank()) Muted(meta)
                    }
                    if (!album && !vm.priceOnly && (data.day == null || data.time == null)) {
                        Text(
                            if (data.day == null) "未识别到完整日期，将保留原日期和时间，请手动核对。"
                            else "仅填入首个日期，保留原时间，请核对场次。", color = colors.error
                        )
                    }
                    if (!album && data.priceText.isNotBlank()) {
                        HorizontalDivider()
                        Title("页面票价  " + data.priceText)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            data.ticketPrices.forEach { amount ->
                                FilterChip(vm.importFace == amount, {
                                    vm.importFace = if (vm.importFace == amount) "" else amount
                                }, label = { Text("¥$amount") })
                            }
                        }
                        OutlinedTextField(
                            vm.importFace, { vm.importFace = it.trim().take(12) }, Modifier.fillMaxWidth(),
                            label = { Text("售卖票价（元）") }, singleLine = true, isError = !validPrice(vm.importFace),
                            shape = inputShape, colors = openUIFieldColors(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        )
                        Muted(
                            "可选页面标价或手动填入票面金额。" + (if (vm.priceOnly) "其他字段保持不变。" else "留空保留原值。"),
                            lines = 4
                        )
                    }
                    if (data.tracks.isNotEmpty()) {
                        HorizontalDivider()
                        Title("曲目 · ${data.tracks.size} 首")
                        Text(data.tracks.joinToString("\n"))
                    }
                    if (!vm.priceOnly) {
                        HorizontalDivider()
                        Muted("只替换以上已识别的字段。填入后仍可修改，点击保存才会写入记录。", lines = 4)
                    }
                }
            }
        },
        confirmButton = {
            if (preview != null) Button(
                { vm.applyPreview() },
                shape = pillShape,
                enabled = !vm.enrichingPreview && validPrice(vm.importFace) && (!vm.priceOnly || vm.importFace.isNotBlank())
            ) {
                Text(if (vm.priceOnly) "填入票价" else "填入表单")
            }
            else if (!album && !vm.readingScreenshot && TicketText.miniLink(vm.link) == vm.link.trim())
                Button({ keyboard?.hide(); chooseScreenshot() }, shape = pillShape, enabled = !vm.loadingLink) { Text("选择截图") }
            else if (!vm.readingScreenshot) Button(
                { keyboard?.hide(); vm.parseLink() },
                shape = pillShape,
                enabled = vm.link.isNotBlank() && !vm.loadingLink
            ) { Text("解析") }
        },
        dismissButton = {
            if (preview?.screenshot == true) OutlinedButton({
                vm.resetPreview(); chooseScreenshot()
            }, shape = pillShape, border = BorderStroke(1.dp, colors.outlineVariant), enabled = !vm.enrichingPreview) {
                Text("重选截图", color = colors.onSurface)
            }
            else if (preview != null) OutlinedButton(vm::resetPreview, shape = pillShape, border = BorderStroke(1.dp, colors.outlineVariant)) {
                Text("重新输入", color = colors.onSurface)
            }
            else OutlinedButton(vm::closeImport, shape = pillShape, border = BorderStroke(1.dp, colors.outlineVariant)) {
                Text("取消", color = colors.onSurface)
            }
        }
    )
}
