package com.hurleywong.liverecord

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToInt

internal data class ShareCardPreview(val entry: Entry, val file: File)

@Composable private fun Page(modifier: Modifier = Modifier, bottom: Int = 28, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = bottom.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content
    )
}

@Composable private fun Info(icon: ImageVector, label: String, value: String, openMap: (() -> Unit)? = null) {
    if (value.isBlank()) return
    val link = if (openMap == null) Modifier else Modifier.clickable(
        role = Role.Button,
        onClickLabel = "在地图中查看",
        onClick = openMap
    )
    Row(
        Modifier.fillMaxWidth().then(link).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (openMap == null) colors.onSurfaceVariant else accentBlue)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                value,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                style = tnumStyle,
                color = if (openMap == null) colors.onSurface else accentBlue
            )
            Muted(label)
        }
        if (openMap != null) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = colors.outline)
    }
}

@Composable private fun AlbumSleeve(vm: Journal, e: Entry, zoom: () -> Unit) {
    val slide = remember { Animatable(0f) }
    LaunchedEffect(Unit) { slide.animateTo(1f, tween(320)) }
    val jacket = RoundedCornerShape(12.dp)
    val label = accentBlue
    Box(
        Modifier.width(222.dp).padding(vertical = 5.dp)
            .then(if (e.hasImage) Modifier.clickable(onClickLabel = "查看专辑封面", onClick = zoom) else Modifier),
        contentAlignment = Alignment.CenterStart
    ) {
        Canvas(
            Modifier.offset { IntOffset((82.dp.toPx() * slide.value).roundToInt(), 0) }
                .size(140.dp).shadow(4.dp, CircleShape)
        ) {
            val r = size.minDimension / 2f
            val black = Color(0xFF141416)
            val shine = Color(0xFF43434A)
            drawCircle(Brush.sweepGradient(listOf(black, shine, black, black, shine, black, black)))
            repeat(24) { i ->
                drawCircle(Color.White.copy(if (i % 6 == 0) .18f else .08f), r * (.39f + .024f * i), style = Stroke(.55.dp.toPx()))
            }
            drawCircle(label, r * .34f)
            drawCircle(Color.White.copy(.5f), r * .28f, style = Stroke(.7.dp.toPx()))
            drawCircle(black, r * .054f)
        }
        Cover(
            vm,
            e,
            Modifier.size(148.dp).shadow(6.dp, jacket).border(1.dp, colors.outlineVariant, jacket),
            shape = jacket,
            large = true
        )
    }
}

@Composable fun Details(vm: Journal, e: Entry, wide: Boolean, back: () -> Unit) = key(e.album, e.id) {
    val context = LocalContext.current
    var delete by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(false) }
    val statusFg = when (e.status) {
        "已看", "拥有" -> statusGreen
        "待看" -> accentBlue
        else -> colors.onSurfaceVariant
    }
    val statusBg = when (e.status) {
        "已看", "拥有" -> statusGreen.copy(alpha = if (night) .16f else .11f)
        "待看" -> accentBlue.copy(alpha = if (night) .16f else .11f)
        else -> colors.surfaceVariant
    }
    Column(Modifier.fillMaxSize()) {
        Bar(if (e.album) "专辑详情" else "演出详情", if (wide) null else back) {
            Tool(Icons.Outlined.Share, "分享图片") { vm.share(e) }
            Tool(Icons.Outlined.Edit, "编辑") { vm.edit(e) }
            Tool(Icons.Outlined.Delete, "删除记录", colors.error) { delete = true }
        }
        Line(0)
        Box(Modifier.weight(1f)) {
            MusicPaper(Modifier.fillMaxSize())
            Page {
                Block {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val posterShape = RoundedCornerShape(14.dp)
                        if (wide && e.album) {
                            AlbumSleeve(vm, e) { zoom = true }
                        } else if (e.hasImage) {
                            Cover(
                                vm,
                                e,
                                Modifier.width(if (e.album) 148.dp else 124.dp)
                                    .aspectRatio(if (e.album) 1f else .74f)
                                    .shadow(4.dp, posterShape)
                                    .border(1.dp, colors.outlineVariant, posterShape)
                                    .clickable { zoom = true },
                                shape = posterShape,
                                large = true
                            )
                        } else {
                            Cover(
                                vm,
                                e,
                                Modifier.size(84.dp).border(1.dp, colors.outlineVariant, RoundedCornerShape(16.dp)),
                                shape = RoundedCornerShape(16.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            e.title,
                            fontSize = 21.sp,
                            lineHeight = 28.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.45).sp,
                            color = colors.onSurface,
                            textAlign = TextAlign.Center
                        )
                        if (e.artist.isNotBlank()) {
                            Text(
                                e.artist,
                                Modifier.padding(top = 4.dp),
                                color = colors.onSurfaceVariant,
                                fontSize = 14.5.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Badge(e.status, fg = statusFg, bg = statusBg)
                            val cd = e.countdown()
                            if (cd.isNotBlank()) {
                                Badge(cd, fg = colors.onSurfaceVariant, bg = colors.surfaceVariant)
                            }
                        }
                        if (e.rating > 0) {
                            Text(
                                "★".repeat(e.rating),
                                Modifier.padding(top = 7.dp),
                                color = ColorStar,
                                fontSize = 15.sp,
                                letterSpacing = 2.sp
                            )
                        }
                    }
                    if (e.whenText.isNotEmpty()) {
                        Line(16)
                        Info(Icons.Outlined.Event, if (e.album) "发行日期" else "演出时间", e.whenText)
                    }
                    if (!e.album) {
                        Info(Icons.Outlined.LocationOn, "地点 · 在地图中查看", e.location) { openVenue(context, e) }
                        Info(Icons.Outlined.ConfirmationNumber, "座位", e.seat)
                        Info(Icons.Outlined.Category, "类型", e.category)
                    }
                }
                if (e.album && e.tracks.isNotBlank()) AlbumTracks(e)
                if (listOf(e.face, e.price, e.extra).any(String::isNotBlank)) Block("费用") {
                    if (e.face.isNotBlank()) Cell("票面价格", value = "¥ " + e.face)
                    if (e.price.isNotBlank()) Cell("实付金额", value = "¥ " + e.price)
                    if (e.extra.isNotBlank()) {
                        Cell("其他费用", value = "¥ " + e.extra)
                        Line()
                        Cell("合计", value = "¥ " + e.spent.toPlainString())
                    }
                }
                if (e.notes.isNotBlank()) Block("备注") {
                    Text(
                        e.notes,
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        fontSize = 14.5.sp,
                        lineHeight = 23.sp,
                        color = colors.onSurface
                    )
                }
                Block {
                    Cell("分享图片", Icons.Outlined.Share, action = { vm.share(e) })
                    if (!e.album) Muted("不包含座位、费用和备注", Modifier.padding(start = 49.dp, end = 14.dp, bottom = 10.dp), 2)
                }
            }
        }
    }
    if (zoom) Dialog(onDismissRequest = { zoom = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable { zoom = false }) {
            Cover(vm, e, Modifier.fillMaxSize(), shape = RectangleShape, large = true, fit = true)
            IconButton(
                onClick = { zoom = false },
                modifier = Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(12.dp).size(40.dp).background(Color.Black.copy(.55f), CircleShape)
                    .border(1.dp, Color.White.copy(.22f), CircleShape)
            ) {
                Icon(Icons.Rounded.Close, "关闭", tint = Color.White)
            }
        }
    }
    if (delete) Confirm("删除这条记录？", e.title, "删除", { delete = false }) { delete = false; vm.delete(e) }
}

@Composable internal fun ShareCardDialog(vm: Journal, preview: ShareCardPreview, dismiss: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, preview.file.path) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                android.graphics.BitmapFactory.decodeFile(preview.file.path)?.asImageBitmap()
            }.getOrNull()
        }
    }
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.fillMaxSize()
                .background(Color(0xFF0E1019))
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = dismiss) {
                    Icon(Icons.Rounded.Close, "关闭预览", tint = Color.White)
                }
                Text(
                    if (preview.entry.album) "专辑典藏卡" else "演出纪念票",
                    Modifier.weight(1f),
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.3).sp
                )
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    IconButton(onClick = vm::saveSharePreviewToGallery, enabled = !vm.busy) {
                        Icon(Icons.Outlined.CloudDownload, "保存到相册", tint = Color.White)
                    }
                }
                IconButton(onClick = vm::sendSharePreview, enabled = !vm.busy) {
                    Icon(Icons.Outlined.Share, "分享图片", tint = Color.White)
                }
            }
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = image
                if (bmp != null) {
                    Image(
                        bmp,
                        if (preview.entry.album) "专辑分享图预览" else "演出纪念票预览",
                        Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    CircularProgressIndicator(color = Color.White)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    OutlinedButton(
                        onClick = vm::saveSharePreviewToGallery,
                        enabled = !vm.busy,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = pillShape,
                        border = BorderStroke(1.dp, Color.White.copy(.28f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) {
                        Icon(Icons.Outlined.CloudDownload, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("保存到相册", fontWeight = FontWeight.Medium)
                    }
                }
                Button(
                    onClick = vm::sendSharePreview,
                    enabled = !vm.busy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = pillShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0D0D0D)
                    )
                ) {
                    Icon(Icons.Outlined.Share, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text("分享图片", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable fun Statistics(vm: Journal, back: (() -> Unit)?) {
    val list = vm.entries.filter { it.album == vm.album }
    val album = vm.album
    val groups = list.groupingBy { if (album) it.artist else it.city }.eachCount().toList().sortedByDescending { it.second }
    val segments = statuses(album).map { s -> list.count { it.status == s } }
    // OpenUI chart hues: purple (想看/想要), blue (待看), emerald (已看/拥有)
    val hues = listOf(tones[1], tones[0], tones[2])
    Column(Modifier.fillMaxSize()) {
        Bar(if (album) "专辑统计" else "演出统计", back)
        Line(0)
        Page(Modifier.background(colors.background)) {
            Block("状态分布") {
                Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                    val track = colors.surfaceVariant
                    Canvas(Modifier.size(158.dp)) {
                        val stroke = Stroke(14.dp.toPx())
                        drawCircle(track, style = stroke)
                        var start = -90f
                        segments.forEachIndexed { i, n ->
                            val sweep = 360f * n / list.size.coerceAtLeast(1)
                            if (n > 0) drawArc(
                                hues[i],
                                start,
                                if (sweep == 360f) sweep else (sweep - 2.5f).coerceAtLeast(.8f),
                                false,
                                style = stroke
                            )
                            start += sweep
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            list.size.toString(),
                            fontSize = 34.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-1.0).sp,
                            style = tnumStyle,
                            color = colors.onSurface
                        )
                        Muted(if (album) "专辑总数" else "演出总数")
                    }
                }
                Line(16)
                statuses(album).forEachIndexed { i, s ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(10.dp).background(hues[i], CircleShape))
                        Text(s, Modifier.weight(1f).padding(start = 12.dp), fontSize = 15.sp, color = colors.onSurface)
                        Text(
                            segments[i].toString(),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = tnumStyle,
                            color = colors.onSurface
                        )
                    }
                    if (i < statuses(album).lastIndex) Line(16)
                }
            }
            Block("累计支出") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(
                        "¥ " + list.sumOf { it.spent }.toPlainString(),
                        fontSize = 30.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.8).sp,
                        style = tnumStyle,
                        color = colors.onSurface
                    )
                    Muted("实付金额与其他费用之和", Modifier.padding(top = 4.dp))
                }
            }
            if (groups.isNotEmpty()) {
                val maxGroup = groups.maxOf { it.second }.coerceAtLeast(1)
                Block(if (album) "艺术家" else "城市足迹") {
                    groups.forEachIndexed { idx, (label, n) ->
                        CountRow(label, n, maxGroup, tones[0])
                        if (idx < groups.lastIndex) Line(16)
                    }
                }
            }
            if (!album && list.isNotEmpty()) {
                val cats = list.groupingBy { it.category }.eachCount().toList().sortedByDescending { it.second }
                val maxCat = cats.maxOf { it.second }.coerceAtLeast(1)
                Block("演出类型") {
                    cats.forEachIndexed { idx, (label, n) ->
                        CountRow(label, n, maxCat, tones[2])
                        if (idx < cats.lastIndex) Line(16)
                    }
                }
            }
        }
    }
}

@Composable private fun CountRow(label: String, n: Int, max: Int, barTone: Color) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 14.5.sp, color = colors.onSurface)
            Text(
                n.toString(),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                style = tnumStyle,
                color = colors.onSurface
            )
        }
        Box(Modifier.fillMaxWidth().height(4.dp).clip(pillShape).background(colors.surfaceVariant)) {
            Box(
                Modifier.fillMaxWidth((n.toFloat() / max).coerceIn(0.06f, 1f))
                    .fillMaxHeight()
                    .background(barTone, pillShape)
            )
        }
    }
}

@Composable fun Settings(vm: Journal, wide: Boolean, pickBatch: () -> Unit) {
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let(vm::backup) }
    val merge = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::restore) }
    var confirm by remember { mutableStateOf(false) }
    val liveCount = remember(vm.entries) { vm.entries.count { !it.album } }
    val albumCount = remember(vm.entries) { vm.entries.count { it.album } }
    Column(Modifier.fillMaxSize()) {
        SectionBar("设置", Icons.Rounded.Settings)
        Line(0)
        // Use LazyColumn so below-the-fold sections (backup, help tips) don't block the tab-switch frame.
        LazyColumn(
            Modifier.fillMaxSize().background(colors.background),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item("header") {
                if (!wide) {
                    Block {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Emblem(false, 58.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "LiveRecord",
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = (-0.35).sp,
                                        color = colors.onSurface
                                    )
                                    Badge("v" + BuildConfig.VERSION_NAME)
                                }
                                Muted("演出 $liveCount 场  ·  专辑 $albumCount 张")
                            }
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Badge("演出 $liveCount 场")
                        Badge("专辑 $albumCount 张")
                    }
                }
            }
            item("updates") {
                Block("应用更新") {
                    Cell("检查更新", Icons.Rounded.SystemUpdate, "v" + BuildConfig.VERSION_NAME, tones[0]) { vm.updates.check() }
                    Line(60)
                    Cell("GitHub 授权", Icons.Outlined.Key, if (vm.updates.authorized) "已保存" else "未设置", tones[2]) {
                        vm.updates.configure()
                    }
                }
            }
            item("appearance") {
                Block("外观") {
                    ThemeSegmentedControl(vm.theme, vm::appearance)
                }
            }
            item("import") {
                Block("导入") {
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(vm.clipboardEnabled, role = Role.Switch, onValueChange = vm::toggleClipboard)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Glyph(Icons.Outlined.ContentPaste, tones[1])
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("自动识别剪贴板链接", fontSize = 15.sp, color = colors.onSurface)
                            Muted("仅在前台提示新增演出或专辑，确认后再联网。", lines = 4)
                        }
                        Switch(checked = vm.clipboardEnabled, onCheckedChange = null)
                    }
                    Line(60)
                    Cell("联网搜索演出与海报", Icons.Rounded.TravelExplore, tone = tones[0]) {
                        vm.openConcertSearch(posterOnly = false)
                    }
                    Line(60)
                    Cell("AI 视觉识别", Icons.Rounded.AutoAwesome, vm.visionConfig.summary, tones[1]) {
                        vm.visionDialogOpen = true
                    }
                    Line(60)
                    Cell("批量识别历史截图", Icons.Rounded.PhotoLibrary, tone = tones[3]) {
                        pickBatch()
                    }
                    Line(60)
                    Cell("同步猫眼网页订单", Icons.Rounded.CloudSync, tone = tones[2]) {
                        vm.maoyanSyncOpen = true
                    }
                }
            }
            item("data") {
                Block("本机数据") {
                    Cell("导出备份", Icons.Outlined.CloudDownload, tone = tones[2]) { backup.launch("LiveRecord-${LocalDate.now()}.sqlite") }
                    Line(60)
                    Cell("导入备份或 iOS 数据库", Icons.Outlined.FolderOpen, tone = tones[0]) { confirm = true }
                }
            }
            item("backup_note") {
                Muted("卸载前请先备份。备份文件包含图片和个人记录，请妥善保存。", Modifier.fillMaxWidth().padding(horizontal = 6.dp), 4)
            }
            if (!wide) {
                item("help") { Help() }
                item("version") { Muted("LiveRecord Android  v" + BuildConfig.VERSION_NAME) }
            }
        }
    }
    if (confirm) Confirm(
        "合并记录",
        "请选择可信的 LiveRecord .sqlite 文件。现有记录将保留，相同字段的记录会跳过。",
        "选择文件",
        { confirm = false }
    ) {
        confirm = false; merge.launch(arrayOf("*/*"))
    }
}

@Composable private fun ThemeSegmentedControl(current: Int, select: (Int) -> Unit) {
    val modes = remember {
        listOf(
            "跟随系统" to Icons.Outlined.BrightnessAuto,
            "浅色" to Icons.Outlined.LightMode,
            "深色" to Icons.Outlined.DarkMode
        )
    }
    val raisedBg = if (night) colors.primaryContainer else colors.surface
    val borderCol = colors.outlineVariant
    val activeSlot = animateFloatAsState(
        targetValue = current.coerceIn(0, 2).toFloat(),
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 520f),
        label = "theme"
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
            .background(colors.surfaceVariant, pillShape)
            .border(0.8.dp, borderCol.copy(.85f), pillShape)
            .padding(3.dp)
            .drawBehind {
                val segW = size.width / modes.size
                val left = segW * activeSlot.value
                val r = size.height / 2f
                drawRoundRect(raisedBg, Offset(left, 0f), Size(segW, size.height), CornerRadius(r, r))
                drawRoundRect(borderCol, Offset(left, 0f), Size(segW, size.height), CornerRadius(r, r), style = Stroke(0.8.dp.toPx()))
            }
    ) {
        modes.forEachIndexed { i, (label, icon) ->
            val selected = current == i
            val tint = if (selected) colors.onSurface else colors.onSurfaceVariant
            Row(
                Modifier.weight(1f).height(38.dp).clip(pillShape)
                    .selectable(selected, role = Role.RadioButton) { select(i) },
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, Modifier.size(16.dp), tint = tint)
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = tint
                )
            }
        }
    }
}

@Composable fun About() {
    Column(Modifier.fillMaxSize()) {
        Bar("关于 LiveRecord")
        Line(0)
        Box(Modifier.weight(1f)) {
            MusicPaper(Modifier.fillMaxSize())
            Page {
                Block {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Emblem(false, 114.dp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "LiveRecord",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 22.sp,
                            letterSpacing = (-0.5).sp,
                            color = colors.onSurface
                        )
                        Spacer(Modifier.height(6.dp))
                        Badge("Android  v" + BuildConfig.VERSION_NAME)
                    }
                }
                Help()
            }
        }
    }
}

@Composable private fun Help() {
    Block("使用提示") {
        Info(Icons.Outlined.Edit, "添加记录", "轻触底部铅笔按钮，手动填写或导入链接。")
        Line(50)
        Info(Icons.Outlined.Link, "支持的平台", "演出支持纷玩岛、猫眼、大麦和秀动，专辑支持豆瓣音乐和 Apple Music。")
        Line(50)
        Info(Icons.Outlined.TravelExplore, "联网搜索补全", "不限购票平台，输入歌手、名称、城市或年份即可联网检索在售与历史演唱会，自动补全信息并挑选官方海报。")
        Line(50)
        Info(Icons.Outlined.DocumentScanner, "截图与海报", "添加演出时也可点「在线搜海报」单独补齐海报，或用截图识别与 AI 视觉识别导入。")
        Line(50)
        Info(Icons.Outlined.PlayCircle, "播放歌曲", "点曲目后，网易云音乐和 QQ 音乐会按歌名与艺人联网匹配，实际播放由播放器决定。")
        Line(50)
        Info(Icons.Outlined.GridView, "浏览方式", "点右上角菜单切换视图、调整排序或查看统计。")
        Line(50)
        Info(Icons.Outlined.ViewWeek, "折叠屏", "展开时可在列表旁查看和编辑记录。")
    }
}
