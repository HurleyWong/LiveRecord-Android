package com.hurleywong.liverecord

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable fun Collection(
    vm: Journal,
    list: List<Entry>,
    wide: Boolean,
    focus: Entry?,
    pickBatch: () -> Unit,
    openMenu: () -> Unit
) {
    val album = vm.album
    val library = remember(vm.entries, album) { vm.entries.filter { it.album == album } }
    val focusManager = LocalFocusManager.current
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        if (vm.searching) SearchBar(vm)
        else Top(vm, openMenu)
        if (library.isNotEmpty()) Filters(vm, library)
        Line(0)
        when {
            library.isEmpty() -> Welcome(vm, pickBatch)
            list.isEmpty() -> Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 88.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.size(56.dp).background(colors.surfaceVariant, CircleShape)
                        .border(1.dp, colors.outlineVariant, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.SearchOff, null, Modifier.size(26.dp), tint = colors.onSurfaceVariant)
                }
                Spacer(Modifier.height(14.dp))
                Title("没有匹配的记录")
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { vm.filter = ""; vm.endSearch() },
                    shape = pillShape,
                    border = BorderStroke(1.dp, colors.outlineVariant)
                ) { Text("查看全部", color = colors.onSurface) }
            }
            else -> key(vm.tab, vm.wall, vm.filter, vm.query, vm.ascending) {
                val state = rememberLazyGridState()
                LaunchedEffect(state.isScrollInProgress) {
                    if (state.isScrollInProgress && vm.searching) focusManager.clearFocus()
                }
                LaunchedEffect(vm.selected) {
                    val index = list.indexOfFirst { it.id == vm.selected }
                    if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
                }
                val albumWall = wide && album && vm.wall
                val inset = if (vm.wall) 12.dp else 0.dp
                val gap = if (albumWall) 8.dp else if (vm.wall) 8.dp else 0.dp
                val columns = when {
                    albumWall -> GridCells.Adaptive(108.dp)
                    vm.wall -> GridCells.Adaptive(106.dp)
                    else -> GridCells.Fixed(1)
                }
                LazyVerticalGrid(
                    columns,
                    state = state,
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    contentPadding = PaddingValues(
                        start = inset,
                        end = inset,
                        top = inset,
                        bottom = if (vm.searching) 20.dp else 102.dp
                    )
                ) {
                    items(list, key = { it.id }) { e ->
                        val selected = e == focus
                        val tap = {
                            focusManager.clearFocus()
                            vm.selected = e.id
                            vm.stats = false
                        }
                        when {
                            albumWall -> AlbumTile(vm, e, selected, tap)
                            vm.wall -> Tile(vm, e, selected, tap)
                            else -> ListItem(vm, e, selected, tap)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Top(vm: Journal, openMenu: () -> Unit) {
    SectionBar(
        if (vm.album) "我的专辑" else "我的票夹",
        if (vm.album) Icons.Rounded.Album else Icons.Rounded.ConfirmationNumber,
        rotation = if (vm.album) 0f else -24f
    ) {
        Tool(Icons.Rounded.Search, "搜索") { vm.searching = true }
        Tool(Icons.Rounded.MoreVert, "更多", action = openMenu)
    }
}

@Composable fun Options(vm: Journal, modifier: Modifier, pickBatch: () -> Unit, dismiss: () -> Unit) {
    Surface(
        modifier.width(214.dp),
        shape = bubble,
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.outlineVariant),
        shadowElevation = 8.dp,
        tonalElevation = 0.dp
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            if (!vm.album) {
                DropdownMenuItem(
                    text = { Text("联网搜索演出", fontSize = 14.5.sp) },
                    leadingIcon = { Icon(Icons.Rounded.TravelExplore, null, Modifier.size(20.dp), tint = accentBlue) },
                    onClick = { dismiss(); vm.openConcertSearch(posterOnly = false) }
                )
                DropdownMenuItem(
                    text = { Text("批量识别历史截图", fontSize = 14.5.sp) },
                    leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant) },
                    onClick = { dismiss(); pickBatch() }
                )
                HorizontalDivider(Modifier.padding(vertical = 4.dp), thickness = 0.8.dp, color = colors.outlineVariant)
            }
            DropdownMenuItem(
                text = { Text(if (vm.wall) "切换列表" else if (vm.album) "专辑墙" else "海报墙", fontSize = 14.5.sp) },
                leadingIcon = {
                    Icon(
                        if (vm.wall) Icons.AutoMirrored.Rounded.ViewList else Icons.Outlined.GridView,
                        null,
                        Modifier.size(20.dp),
                        tint = colors.onSurfaceVariant
                    )
                },
                onClick = { dismiss(); vm.toggleWall() }
            )
            DropdownMenuItem(
                text = { Text(if (vm.ascending) "日期从新到旧" else "日期从旧到新", fontSize = 14.5.sp) },
                leadingIcon = {
                    Icon(
                        if (vm.ascending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                        null,
                        Modifier.size(20.dp),
                        tint = colors.onSurfaceVariant
                    )
                },
                onClick = { dismiss(); vm.ascending = !vm.ascending }
            )
            DropdownMenuItem(
                text = { Text(if (vm.album) "专辑统计" else "演出统计", fontSize = 14.5.sp) },
                leadingIcon = { Icon(Icons.Outlined.BarChart, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant) },
                onClick = { dismiss(); vm.stats = true }
            )
        }
    }
}

@Composable private fun SearchBar(vm: Journal) {
    val requester = remember { FocusRequester() }
    Row(
        Modifier.fillMaxWidth().background(colors.surface).heightIn(min = 58.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Tool(Icons.AutoMirrored.Rounded.ArrowBack, "退出搜索") { vm.endSearch() }
        BasicTextField(
            vm.query,
            { vm.query = it; vm.selected = null },
            Modifier.weight(1f).focusRequester(requester)
                .background(colors.surfaceVariant, pillShape)
                .border(1.dp, colors.outlineVariant, pillShape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            singleLine = true,
            textStyle = TextStyle(color = colors.onSurface, fontSize = 15.sp),
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { field ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                    Box(Modifier.weight(1f)) {
                        if (vm.query.isEmpty()) Muted(if (vm.album) "专辑、艺术家或曲目" else "演出、城市或演员")
                        field()
                    }
                }
            }
        )
        if (vm.query.isNotBlank()) Tool(Icons.Rounded.Close, "清空搜索", colors.onSurfaceVariant) {
            vm.query = ""; vm.selected = null
        }
        Spacer(Modifier.width(6.dp))
    }
    LaunchedEffect(Unit) { requester.requestFocus() }
}

// OpenUI SegmentedControl-style filter bar drawn in Draw phase (no BoxWithConstraints subcomposition).
@Composable private fun Filters(vm: Journal, all: List<Entry>) {
    val options = remember(vm.album) { listOf("") + statuses(vm.album) }
    val counts = remember(all) { all.groupingBy { it.status }.eachCount() }
    val raisedBg = if (night) colors.primaryContainer else colors.surface
    val borderCol = colors.outlineVariant
    val index = options.indexOf(vm.filter).coerceAtLeast(0)
    val activeSlot = animateFloatAsState(
        targetValue = index.toFloat(),
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 520f),
        label = "filter"
    )
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 10.dp)
            .background(colors.surfaceVariant, pillShape)
            .border(0.8.dp, borderCol.copy(.85f), pillShape)
            .padding(3.dp)
            .drawBehind {
                val segW = size.width / options.size
                val left = segW * activeSlot.value
                val r = size.height / 2f
                drawRoundRect(raisedBg, Offset(left, 0f), Size(segW, size.height), CornerRadius(r, r))
                drawRoundRect(borderCol, Offset(left, 0f), Size(segW, size.height), CornerRadius(r, r), style = Stroke(0.8.dp.toPx()))
            }
    ) {
        options.forEach { option ->
            val selected = vm.filter == option
            val count = if (option.isEmpty()) all.size else counts[option] ?: 0
            Row(
                Modifier.weight(1f).height(34.dp).clip(pillShape)
                    .selectable(selected, role = Role.Tab) {
                        vm.filter = option; vm.selected = null
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    option.ifEmpty { "全部" },
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    maxLines = 1
                )
                if (count > 0) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (count > 99) "99+" else "$count",
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        color = if (selected) colors.onSurfaceVariant else colors.outline,
                        style = tnumStyle,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable private fun ListItem(vm: Journal, e: Entry, selected: Boolean, tap: () -> Unit) {
    val badgeFg = when (e.status) {
        "已看", "拥有" -> statusGreen
        "待看" -> accentBlue
        else -> colors.onSurfaceVariant
    }
    val badgeBg = when (e.status) {
        "已看", "拥有" -> statusGreen.copy(alpha = if (night) .16f else .11f)
        "待看" -> accentBlue.copy(alpha = if (night) .16f else .11f)
        else -> colors.surfaceVariant
    }
    val thumbModifier = if (e.album) {
        Modifier.size(54.dp).border(0.8.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
    } else {
        Modifier.size(48.dp, 64.dp).border(0.8.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
    }
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) colors.surfaceVariant else colors.surface)
            .selectable(selected, onClick = tap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(14.dp), contentAlignment = Alignment.CenterStart) {
            if (selected) Spacer(Modifier.size(3.5.dp, 38.dp).background(colors.primary, CircleShape))
        }
        Cover(vm, e, thumbModifier, shape = RoundedCornerShape(10.dp))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Column(
                Modifier.padding(end = 16.dp, top = 11.dp, bottom = 11.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Title(e.title, Modifier.weight(1f).padding(end = 8.dp))
                    Muted(if (e.album) e.whenText else e.countdown())
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (e.album) e.artist else e.location,
                            fontSize = 13.5.sp,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!e.album) Muted(e.whenText.replace("-", "/"))
                        else if (e.rating > 0) Text("★".repeat(e.rating), color = ColorStar, fontSize = 12.5.sp)
                        else if (e.tracks.isNotBlank()) Muted(e.tracks.replace("\n", " · "))
                    }
                    Spacer(Modifier.width(8.dp))
                    Badge(e.status, fg = badgeFg, bg = badgeBg)
                }
            }
            Line(0)
        }
    }
}

// The entire sleeve and caption form the selection, keeping the artwork unobstructed.
@Composable private fun AlbumTile(vm: Journal, e: Entry, selected: Boolean, tap: () -> Unit) {
    val fill by animateColorAsState(
        if (selected) colors.primary else colors.surface,
        tween(150),
        label = "album selection"
    )
    val ink = if (selected) colors.onPrimary else colors.onSurface
    val cardShape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().clip(cardShape).background(fill)
            .border(1.dp, if (selected) colors.primary else colors.outlineVariant, cardShape)
            .selectable(selected, onClick = tap).padding(5.dp)
    ) {
        Cover(vm, e, Modifier.fillMaxWidth().aspectRatio(1f), shape = RoundedCornerShape(10.dp))
        Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 7.dp, bottom = 4.dp)) {
            Text(
                e.title,
                color = ink,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.15).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                e.artist.ifBlank { e.whenText },
                color = if (selected) ink.copy(.78f) else colors.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                style = tnumStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable private fun Tile(vm: Journal, e: Entry, selected: Boolean, tap: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.fillMaxWidth().aspectRatio(if (e.album) 1f else .73f)
            .clip(shape)
            .border(
                width = if (selected) 2.5.dp else 1.dp,
                color = if (selected) colors.primary else colors.outlineVariant,
                shape = shape
            )
            .clickable(onClick = tap)
    ) {
        Cover(vm, e, Modifier.fillMaxSize(), shape = shape)
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.78f))))
                .padding(start = 9.dp, end = 8.dp, top = 28.dp, bottom = 9.dp)
        ) {
            Text(
                e.title,
                fontSize = 13.5.sp,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (e.album) e.artist else e.whenText.take(10),
                fontSize = 11.5.sp,
                color = Color.White.copy(.85f),
                style = tnumStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selected) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(7.dp).size(22.dp)
                    .background(colors.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Check, "当前选择", Modifier.size(14.dp), tint = colors.onPrimary)
            }
        }
    }
}

@Composable private fun ColumnScope.Welcome(vm: Journal, pickBatch: () -> Unit) {
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp).padding(bottom = 94.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Emblem(vm.album, 124.dp)
        Spacer(Modifier.height(10.dp))
        Text(
            if (vm.album) "收藏第一张专辑" else "记录第一场演出",
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.5).sp,
            color = colors.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Muted(
            if (vm.album) "保存曲目、封面和听后感" else "把演出票根和散场后的感想留在这里",
            lines = 2
        )
        Spacer(Modifier.height(24.dp))
        Column(
            Modifier.widthIn(max = 280.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!vm.album) {
                Button(
                    onClick = { vm.openConcertSearch(posterOnly = false) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    shape = pillShape
                ) {
                    Icon(Icons.Rounded.TravelExplore, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("联网搜索演出与海报", fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                }
                OutlinedButton(
                    onClick = pickBatch,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                    shape = pillShape,
                    border = BorderStroke(1.dp, colors.outlineVariant)
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp), tint = colors.onSurface)
                    Spacer(Modifier.width(8.dp))
                    Text("批量识别历史截图", fontSize = 14.sp, color = colors.onSurface)
                }
            }
            OutlinedButton(
                onClick = { vm.edit(Entry(vm.album)); vm.importOpen = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                shape = pillShape,
                border = BorderStroke(1.dp, colors.outlineVariant)
            ) {
                Icon(Icons.Rounded.Link, null, Modifier.size(18.dp), tint = colors.onSurface)
                Spacer(Modifier.width(8.dp))
                Text("从链接导入", fontSize = 14.sp, color = colors.onSurface)
            }
            TextButton(onClick = { vm.edit(Entry(vm.album)) }, shape = pillShape) {
                Text(
                    if (vm.album) "手动添加专辑" else "手动添加演出",
                    color = colors.onSurfaceVariant,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
