package com.hurleywong.liverecord

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*

@Composable private fun Field(label: String, value: String, multi: Boolean = false, amount: Boolean = false, set: (String) -> Unit) {
    val bad = amount && !validPrice(value) && !value.endsWith(".")
    BasicTextField(
        value,
        set,
        Modifier.fillMaxWidth(),
        singleLine = !multi,
        minLines = if (multi) 3 else 1,
        textStyle = TextStyle(
            fontSize = 15.5.sp,
            color = if (bad) colors.error else colors.onSurface,
            lineHeight = 22.sp,
            fontFeatureSettings = if (amount) "tnum" else null
        ),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (amount) KeyboardType.Decimal else KeyboardType.Text,
            imeAction = if (multi) ImeAction.Default else ImeAction.Next
        ),
        decorationBox = { field ->
            Column(
                Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.Center
            ) {
                if (value.isNotEmpty()) Muted(label, Modifier.padding(bottom = 2.dp))
                Box {
                    if (value.isEmpty()) Text(label, color = colors.onSurfaceVariant, fontSize = 15.5.sp)
                    field()
                }
                if (bad) Text("请填写非负金额，最多两位小数", color = colors.error, fontSize = 12.sp)
            }
        }
    )
}

@Composable private fun Choose(title: String, options: List<String>, current: String, set: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Cell(title, value = current, action = { open = true })
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        shape = dialogShape,
        tonalElevation = 0.dp,
        containerColor = colors.surfaceContainerHigh,
        title = { Title(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEachIndexed { idx, option ->
                    val active = current == option
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable { set(option); open = false }
                            .heightIn(min = 46.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            option,
                            Modifier.weight(1f),
                            fontSize = 15.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) colors.onSurface else colors.onSurfaceVariant
                        )
                        if (active) Icon(Icons.Rounded.Check, "已选", Modifier.size(19.dp), tint = colors.onSurface)
                    }
                    if (idx < options.lastIndex) Line(8)
                }
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = { open = false },
                shape = pillShape,
                border = BorderStroke(1.dp, colors.outlineVariant)
            ) { Text("取消", color = colors.onSurface) }
        }
    )
}

@Composable fun Editor(vm: Journal, back: () -> Unit) {
    val e = vm.draft ?: return
    val screenshot = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::readScreenshot) }
    if (vm.importOpen) ImportDialog(vm, e) { screenshot.launch("image/*") }
    vm.dateChoice?.let { choice ->
        DateSheet(choice, { vm.dateChoice = null }) { selected ->
            vm.draft = e.copy(date = selected)
            vm.dateChoice = null
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::pick) }
    val album = e.album
    Column(Modifier.fillMaxSize()) {
        Bar((if (e.id == 0L) "添加" else "编辑") + if (album) "专辑" else "演出", back) {
            Tool(Icons.Rounded.Check, "保存", colors.onSurface) { vm.save() }
        }
        Line(0)
        Column(
            Modifier.fillMaxSize().background(colors.background).verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp).padding(top = 14.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Block {
                val posterShape = RoundedCornerShape(12.dp)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Cover(
                        vm,
                        e,
                        (if (album) Modifier.size(66.dp) else Modifier.size(56.dp, 74.dp))
                            .border(1.dp, colors.outlineVariant, posterShape)
                            .clip(posterShape)
                            .clickable { pick.launch("image/*") },
                        edit = true,
                        shape = posterShape
                    )
                    Column(Modifier.weight(1f).padding(start = 15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (album) "专辑封面" else "演出海报",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = pillShape,
                                color = colors.surfaceVariant,
                                border = BorderStroke(0.8.dp, colors.outlineVariant),
                                modifier = Modifier.clip(pillShape).clickable { pick.launch("image/*") }
                            ) {
                                Text(
                                    if ((e.hasImage && !vm.removePhoto) || vm.newImage != null) "更换图片" else "选择图片",
                                    Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                    color = colors.onSurface,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            if (!album) {
                                Surface(
                                    shape = pillShape,
                                    color = accentBlue.copy(alpha = if (night) .16f else .10f),
                                    border = BorderStroke(0.8.dp, accentBlue.copy(.22f)),
                                    modifier = Modifier.clip(pillShape).clickable { vm.openConcertSearch(posterOnly = true) }
                                ) {
                                    Text(
                                        "在线搜海报",
                                        Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                        color = accentBlue,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                    if (vm.newImage != null || (e.hasImage && !vm.removePhoto)) {
                        Tool(Icons.Outlined.Delete, "移除图片", colors.error) { vm.newImage = null; vm.removePhoto = true }
                    }
                }
                Line()
                if (!album) {
                    Cell("联网搜索演出并补全", Icons.Rounded.TravelExplore, value = "含海报", tone = tones[0]) {
                        vm.openConcertSearch(posterOnly = false)
                    }
                    Line(60)
                    Cell(
                        "识别演出截图",
                        Icons.Rounded.DocumentScanner,
                        value = if (vm.visionConfig.active) vm.visionConfig.provider.label else "",
                        tone = tones[1]
                    ) { screenshot.launch("image/*") }
                    Line(60)
                }
                Cell("导入链接", Icons.Rounded.Link, tone = tones[2]) { vm.importOpen = true }
            }
            Block(if (album) "专辑信息" else "演出信息") {
                Field(if (album) "专辑名称 *" else "演出名称 *", e.title) { vm.draft = e.copy(title = it) }
                Line()
                if (album) Field("艺术家 *", e.artist) { vm.draft = e.copy(artist = it) }
                else {
                    Field("城市 *", e.city) { vm.draft = e.copy(city = it) }
                    Line()
                    Field("场馆", e.venue) { vm.draft = e.copy(venue = it) }
                    Line()
                    Field("演员 / 阵容", e.artist) { vm.draft = e.copy(artist = it) }
                }
            }
            Block {
                Cell(if (album) "发行日期" else "演出时间", value = e.whenText.ifBlank { "选择日期" }) {
                    vm.dateChoice = DateChoice(e)
                }
                if (!album) {
                    Line()
                    Choose("演出类型", categories, e.category) { vm.draft = e.copy(category = it) }
                } else if (e.date != null) {
                    TextButton({ vm.draft = e.copy(date = null) }, Modifier.padding(start = 6.dp), shape = pillShape) {
                        Text("清除日期", color = colors.onSurfaceVariant)
                    }
                }
                Line()
                Choose("状态", statuses(album), e.status) { vm.draft = e.copy(status = it) }
            }
            if (album) Block("曲目") {
                Field("每行一首", e.tracks, multi = true) { vm.draft = e.copy(tracks = it) }
            }
            Block(if (album) "购买信息" else "票务信息") {
                if (!album) {
                    Field("座位号", e.seat) { vm.draft = e.copy(seat = it) }
                    Line()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            Field("售卖票价（元）", e.face, amount = true) { vm.draft = e.copy(face = it) }
                        }
                        TextButton({ vm.priceOnly = true; vm.importOpen = true }, Modifier.padding(end = 8.dp), shape = pillShape) {
                            Text("导入票价", color = accentBlue, fontWeight = FontWeight.Medium)
                        }
                    }
                    Line()
                }
                Field("实付金额（元）", e.price, amount = true) { vm.draft = e.copy(price = it) }
                if (!album) {
                    Line()
                    Field("其他费用（元）", e.extra, amount = true) { vm.draft = e.copy(extra = it) }
                }
            }
            Block("我的评分") {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp).horizontalScroll(rememberScrollState())) {
                    (1..5).forEach { n ->
                        IconButton({ vm.draft = e.copy(rating = if (e.rating == n) 0 else n) }) {
                            Icon(
                                if (n <= e.rating) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                "$n 星",
                                Modifier.size(28.dp),
                                tint = if (n <= e.rating) ColorStar else colors.outline
                            )
                        }
                    }
                }
                Line()
                Field("备注", e.notes, multi = true) { vm.draft = e.copy(notes = it) }
            }
            Button(
                onClick = vm::save,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = pillShape,
                enabled = !vm.busy
            ) {
                Text("保存", fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
