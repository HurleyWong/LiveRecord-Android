package com.hurleywong.liverecord

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ConcertSearchSession(
    val initial: ConcertSearchQuery = ConcertSearchQuery(),
    val posterOnly: Boolean = false,
    val autoSearch: Boolean = false
)

@Composable
internal fun ConcertSearchScreen(
    vm: Journal,
    session: ConcertSearchSession,
    close: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    var artist by remember(session) { mutableStateOf(session.initial.artist) }
    var keyword by remember(session) { mutableStateOf(session.initial.keyword) }
    var city by remember(session) { mutableStateOf(session.initial.city) }
    var dateHint by remember(session) { mutableStateOf(session.initial.dateHint) }
    var loading by remember { mutableStateOf(false) }
    var loadingMorePosters by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ConcertSearchResult?>(null) }
    var posters by remember { mutableStateOf<List<PosterCandidate>>(emptyList()) }
    var posterPage by remember { mutableIntStateOf(0) }
    var hasMorePosters by remember { mutableStateOf(true) }
    var expandPosterGrid by remember { mutableStateOf(false) }
    var selectedPosterId by remember { mutableStateOf<String?>(null) }
    var previewIndex by remember { mutableStateOf<Int?>(null) }
    var usePoster by remember { mutableStateOf(true) }
    var chosenDates by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var chosenFaces by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val thumbCache = remember { mutableStateMapOf<String, ByteArray>() }
    val fullCache = remember { mutableStateMapOf<String, ByteArray>() }

    fun currentQuery() = ConcertSearchQuery(
        keyword = keyword.trim(),
        artist = artist.trim(),
        city = city.trim(),
        dateHint = dateHint.trim()
    )

    fun runSearch() {
        val q = currentQuery()
        if (q.isBlank) {
            error = "请至少填写歌手、演出名称或城市中的一项"
            return
        }
        keyboard?.hide()
        loading = true
        error = ""
        previewIndex = null
        scope.launch {
            try {
                if (session.posterOnly) {
                    val found = ConcertSearch.searchPostersOnly(q)
                    posters = found
                    posterPage = 0
                    hasMorePosters = found.isNotEmpty()
                    selectedPosterId = found.firstOrNull()?.id
                    if (found.isEmpty()) error = "未找到相关海报，建议简化为「歌手 + 城市 + 年份」重试。"
                } else {
                    val cfg = vm.visionConfig
                    val key = if (cfg.active) withContext(Dispatchers.IO) {
                        runCatching { vm.visionAccess.readKey() }.getOrNull()
                    } else null
                    val res = ConcertSearch.search(q, cfg, key)
                    result = res
                    posters = res.posters
                    posterPage = 0
                    hasMorePosters = res.posters.isNotEmpty()
                    selectedPosterId = res.posters.firstOrNull()?.id
                    usePoster = res.posters.isNotEmpty()
                    chosenDates = emptyMap()
                    chosenFaces = emptyMap()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "联网搜索失败，请检查网络后重试。"
            } finally {
                loading = false
            }
        }
    }

    fun loadMorePosters() {
        if (loadingMorePosters || loading || !hasMorePosters) return
        val q = currentQuery()
        if (q.isBlank) return
        loadingMorePosters = true
        scope.launch {
            try {
                val nextPage = posterPage + 1
                val added = ConcertSearch.searchMorePosters(q, nextPage, posters)
                if (added.isEmpty()) {
                    hasMorePosters = false
                    vm.notifyUser("没有更多相关海报了")
                } else {
                    posters = posters + added
                    posterPage = nextPage
                    if (nextPage >= 3) hasMorePosters = false
                    vm.notifyUser("已加载 ${added.size} 张新海报")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                vm.notifyUser("加载更多海报失败，请重试")
            } finally {
                loadingMorePosters = false
            }
        }
    }

    LaunchedEffect(session) {
        if (session.autoSearch && !session.initial.isBlank) runSearch()
    }

    fun applyCandidate(candidate: ConcertCandidate) {
        if (applying) return
        applying = true
        scope.launch {
            try {
                val chosenDate = chosenDates[candidate.id].orEmpty()
                val chosenFace = chosenFaces[candidate.id] ?: candidate.data.singlePrice.orEmpty()
                val finalData = if (chosenDate.isNotBlank()) {
                    candidate.data.copy(dateText = chosenDate)
                } else candidate.data
                val posterBytes = if (usePoster) {
                    val chosenPoster = posters.firstOrNull { it.id == selectedPosterId }
                    when {
                        chosenPoster != null -> fullCache[chosenPoster.id]
                            ?: ConcertSearch.downloadPoster(chosenPoster)?.also { fullCache[chosenPoster.id] = it }
                            ?: thumbCache[chosenPoster.id]
                        candidate.posterUrl.isNotBlank() || candidate.thumbUrl.isNotBlank() ->
                            ConcertSearch.downloadPosterUrl(candidate.posterUrl, candidate.thumbUrl)
                        else -> null
                    }
                } else null
                vm.applyConcertSearch(finalData, chosenFace, posterBytes)
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                vm.notifyUser("补全失败，请重试")
            } finally {
                applying = false
            }
        }
    }

    fun applyPosterOnly(poster: PosterCandidate) {
        if (applying) return
        applying = true
        previewIndex = null
        scope.launch {
            try {
                val bytes = fullCache[poster.id]
                    ?: ConcertSearch.downloadPoster(poster)?.also { fullCache[poster.id] = it }
                    ?: thumbCache[poster.id]
                if (bytes != null) {
                    vm.applySearchedPoster(bytes)
                    close()
                } else {
                    vm.notifyUser("这张海报下载失败，请换选另一张")
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                applying = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Bar(if (session.posterOnly) "在线搜索海报" else "联网搜索演出", back = { if (!applying) close() })
        Line(0)
        Column(
            Modifier.weight(1f).background(colors.background).verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Block("输入任意已知线索") {
                Column(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val fieldColors = openUIFieldColors()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = artist,
                            onValueChange = { artist = it.take(60); error = "" },
                            modifier = Modifier.weight(1f),
                            label = { Text("歌手 / 艺人") },
                            placeholder = { Text("如：陈奕迅") },
                            singleLine = true,
                            shape = inputShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                        )
                        OutlinedTextField(
                            value = city,
                            onValueChange = { city = it.take(30); error = "" },
                            modifier = Modifier.weight(.82f),
                            label = { Text("城市 / 地点") },
                            placeholder = { Text("如：杭州") },
                            singleLine = true,
                            shape = inputShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = keyword,
                            onValueChange = { keyword = it.take(100); error = "" },
                            modifier = Modifier.weight(1.25f),
                            label = { Text("演唱会名称 / 关键词") },
                            placeholder = { Text("选填，如：嘉年华") },
                            singleLine = true,
                            shape = inputShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                        )
                        OutlinedTextField(
                            value = dateHint,
                            onValueChange = { dateHint = it.take(24); error = "" },
                            modifier = Modifier.weight(.85f),
                            label = { Text("年份 / 日期") },
                            placeholder = { Text("如：2024") },
                            singleLine = true,
                            shape = inputShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runSearch() })
                        )
                    }
                    Button(
                        onClick = ::runSearch,
                        enabled = !loading && !applying && !currentQuery().isBlank,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                        shape = pillShape
                    ) {
                        if (loading) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.onPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("正在全网检索…", fontWeight = FontWeight.Medium)
                        } else {
                            Icon(Icons.Rounded.TravelExplore, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(if (session.posterOnly) "搜索官方海报" else "联网搜索演出与海报", fontWeight = FontWeight.Medium)
                        }
                    }
                    if (error.isNotBlank()) Text(error, color = colors.error, fontSize = 13.sp)
                    Muted(
                        "同时检索猫眼/纷玩岛/票星球目录、全网历史演出资讯与官方海报。点击任意海报可放大预览核对城市和日期。",
                        lines = 3
                    )
                }
            }

            if (applying) {
                Block {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("正在下载高清海报并补全表单…")
                    }
                }
            }

            if (session.posterOnly) {
                if (posters.isNotEmpty()) {
                    Block("共 ${posters.size} 张候选海报 · 点击放大核对城市") {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            PosterGrid(
                                posters = posters,
                                selectedPosterId = selectedPosterId,
                                thumbCache = thumbCache,
                                onPreview = { idx -> previewIndex = idx },
                                onSelect = { p -> selectedPosterId = p.id }
                            )
                            if (hasMorePosters) {
                                OutlinedButton(
                                    onClick = ::loadMorePosters,
                                    enabled = !loadingMorePosters && !applying,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = pillShape,
                                    border = BorderStroke(1.dp, colors.outlineVariant)
                                ) {
                                    if (loadingMorePosters) {
                                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("正在加载更多海报…", color = colors.onSurface)
                                    } else {
                                        Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(18.dp), tint = colors.onSurface)
                                        Spacer(Modifier.width(6.dp))
                                        Text("加载更多海报", color = colors.onSurface)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val res = result
                if (res != null) {
                    if (res.note.isNotBlank()) {
                        Muted(res.note, Modifier.padding(horizontal = 6.dp), lines = 3)
                    }
                    if (posters.isNotEmpty()) {
                        Block("选择演出海报（共 ${posters.size} 张 · 点击放大核对城市）") {
                            Column(
                                Modifier.padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("填入表单时使用选中海报", Modifier.weight(1f), fontSize = 14.sp)
                                    Switch(usePoster, { usePoster = it })
                                }
                                if (usePoster) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Muted("点图可双指缩放查看大图", lines = 1)
                                        TextButton({ expandPosterGrid = !expandPosterGrid }, shape = pillShape) {
                                            Text(
                                                if (expandPosterGrid) "收起为横滑" else "展开全部 (${posters.size})",
                                                color = accentBlue,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                    if (expandPosterGrid) {
                                        Column(
                                            Modifier.padding(horizontal = 12.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            PosterGrid(
                                                posters = posters,
                                                selectedPosterId = selectedPosterId,
                                                thumbCache = thumbCache,
                                                onPreview = { idx -> previewIndex = idx },
                                                onSelect = { p -> selectedPosterId = p.id }
                                            )
                                            if (hasMorePosters) {
                                                OutlinedButton(
                                                    onClick = ::loadMorePosters,
                                                    enabled = !loadingMorePosters && !applying,
                                                    modifier = Modifier.fillMaxWidth(),
                                                    shape = pillShape,
                                                    border = BorderStroke(1.dp, colors.outlineVariant)
                                                ) {
                                                    Text(if (loadingMorePosters) "正在加载更多海报…" else "加载更多海报", color = colors.onSurface)
                                                }
                                            }
                                        }
                                    } else {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 14.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            itemsIndexed(posters, key = { _, p -> p.id }) { idx, poster ->
                                                PosterTile(
                                                    poster = poster,
                                                    selected = selectedPosterId == poster.id,
                                                    thumbCache = thumbCache,
                                                    modifier = Modifier.width(102.dp).height(138.dp),
                                                    onPreview = { previewIndex = idx },
                                                    onQuickSelect = { selectedPosterId = poster.id }
                                                )
                                            }
                                            if (hasMorePosters) {
                                                item("load-more") {
                                                    Box(
                                                        Modifier.width(96.dp).height(138.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(colors.surfaceVariant)
                                                            .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
                                                            .clickable(enabled = !loadingMorePosters) { loadMorePosters() },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        if (loadingMorePosters) {
                                                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                                                        } else {
                                                            Column(
                                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                                verticalArrangement = Arrangement.spacedBy(5.dp)
                                                            ) {
                                                                Icon(Icons.Rounded.AddPhotoAlternate, null, tint = accentBlue)
                                                                Text("加载更多", fontSize = 12.sp, color = accentBlue, fontWeight = FontWeight.Medium)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (res.concerts.isNotEmpty()) {
                        Block("匹配到的演出记录（点「填入表单」自动补全）") {
                            res.concerts.forEachIndexed { idx, item ->
                                val d = item.data
                                val activeDate = chosenDates[item.id] ?: d.dateText
                                val activeFace = chosenFaces[item.id] ?: d.singlePrice.orEmpty()
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Badge(
                                            item.sourceLabel,
                                            fg = accentBlue,
                                            bg = accentBlue.copy(alpha = if (night) .16f else .10f)
                                        )
                                        if (d.status.isNotBlank()) {
                                            Badge(d.status)
                                        }
                                        if (item.detailHint.isNotBlank()) {
                                            Muted(item.detailHint, Modifier.weight(1f), lines = 1)
                                        }
                                    }
                                    Text(d.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
                                    if (d.artist.isNotBlank()) Muted("艺人：${d.artist}", lines = 1)
                                    val place = listOf(d.city, d.venue).filter(String::isNotBlank).joinToString(" · ")
                                    if (place.isNotBlank()) Text(place, fontSize = 14.sp, color = colors.onSurface)
                                    if (activeDate.isNotBlank()) Text("时间：$activeDate", fontSize = 14.sp, color = accentBlue, style = tnumStyle)
                                    if (item.candidateDates.size > 1) {
                                        Row(
                                            Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            item.candidateDates.forEach { dayOpt ->
                                                FilterChip(
                                                    selected = activeDate == dayOpt,
                                                    onClick = { chosenDates = chosenDates + (item.id to dayOpt) },
                                                    label = { Text(dayOpt, fontSize = 12.sp) }
                                                )
                                            }
                                        }
                                    }
                                    if (d.ticketPrices.isNotEmpty()) {
                                        Muted("参考票档：${d.priceText}", lines = 1)
                                        Row(
                                            Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            d.ticketPrices.take(8).forEach { price ->
                                                FilterChip(
                                                    selected = activeFace == price,
                                                    onClick = {
                                                        val next = if (activeFace == price) "" else price
                                                        chosenFaces = chosenFaces + (item.id to next)
                                                    },
                                                    label = { Text("¥$price", fontSize = 12.sp) }
                                                )
                                            }
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        Button(
                                            onClick = { applyCandidate(item) },
                                            enabled = !applying && !loading,
                                            shape = pillShape
                                        ) {
                                            Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("填入表单", fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }
                                if (idx < res.concerts.lastIndex) Line(16)
                            }
                        }
                    }
                }
            }
        }
    }

    val activePreview = previewIndex
    if (activePreview != null && activePreview in posters.indices) {
        PosterLightboxDialog(
            posters = posters,
            index = activePreview,
            selectedPosterId = selectedPosterId,
            thumbCache = thumbCache,
            fullCache = fullCache,
            onNavigate = { nextIdx -> previewIndex = nextIdx },
            onUse = { poster ->
                selectedPosterId = poster.id
                usePoster = true
                if (session.posterOnly) applyPosterOnly(poster)
                else {
                    previewIndex = null
                    vm.notifyUser("已选中该海报，请点下方演出卡片「填入表单」")
                }
            },
            onDismiss = { previewIndex = null }
        )
    }
}

@Composable
private fun PosterGrid(
    posters: List<PosterCandidate>,
    selectedPosterId: String?,
    thumbCache: MutableMap<String, ByteArray>,
    onPreview: (Int) -> Unit,
    onSelect: (PosterCandidate) -> Unit
) {
    posters.chunked(3).forEachIndexed { rowIdx, row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEachIndexed { colIdx, poster ->
                val idx = rowIdx * 3 + colIdx
                PosterTile(
                    poster = poster,
                    selected = selectedPosterId == poster.id,
                    thumbCache = thumbCache,
                    modifier = Modifier.weight(1f).aspectRatio(.73f),
                    onPreview = { onPreview(idx) },
                    onQuickSelect = { onSelect(poster) }
                )
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun PosterTile(
    poster: PosterCandidate,
    selected: Boolean,
    thumbCache: MutableMap<String, ByteArray>,
    modifier: Modifier,
    onPreview: () -> Unit,
    onQuickSelect: () -> Unit
) {
    var failed by remember(poster.id) { mutableStateOf(false) }
    val bmp by produceState<ImageBitmap?>(null, poster.id) {
        failed = false
        val loaded = withContext(Dispatchers.IO) {
            val bytes = thumbCache[poster.id]
                ?: ConcertSearch.downloadThumbnail(poster)?.also { thumbCache[poster.id] = it }
            bytes?.let { runCatching { decode(it, 480)?.asImageBitmap() }.getOrNull() }
        }
        value = loaded
        if (loaded == null) failed = true
    }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(shape)
            .background(colors.surfaceVariant)
            .border(
                width = if (selected) 2.5.dp else 0.8.dp,
                color = if (selected) accentBlue else colors.outlineVariant,
                shape = shape
            )
            .clickable(onClick = onPreview),
        contentAlignment = Alignment.Center
    ) {
        val art = bmp
        when {
            art != null -> Image(art, poster.caption.ifBlank { "海报" }, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            failed -> Icon(Icons.Rounded.BrokenImage, "加载失败", tint = colors.outline)
            else -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        if (poster.source.isNotBlank()) {
            Text(
                poster.source,
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Color.Black.copy(.55f))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                color = Color.White,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(if (selected) Color.White else Color.Black.copy(.42f))
                .clickable(onClick = onQuickSelect),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                if (selected) "已选中海报" else "选中此海报",
                Modifier.size(20.dp),
                tint = if (selected) accentBlue else Color.White.copy(.9f)
            )
        }
    }
}

@Composable
private fun PosterLightboxDialog(
    posters: List<PosterCandidate>,
    index: Int,
    selectedPosterId: String?,
    thumbCache: MutableMap<String, ByteArray>,
    fullCache: MutableMap<String, ByteArray>,
    onNavigate: (Int) -> Unit,
    onUse: (PosterCandidate) -> Unit,
    onDismiss: () -> Unit
) {
    val poster = posters[index]
    var scale by remember(poster.id) { mutableFloatStateOf(1f) }
    var offset by remember(poster.id) { mutableStateOf(Offset.Zero) }
    var loadingHd by remember(poster.id) { mutableStateOf(fullCache[poster.id] == null) }
    val image by produceState<ImageBitmap?>(null, poster.id) {
        // Show already-cached thumbnail immediately while loading full high-resolution poster.
        val cachedFull = fullCache[poster.id]
        if (cachedFull != null) {
            value = withContext(Dispatchers.IO) { runCatching { decode(cachedFull, 1600)?.asImageBitmap() }.getOrNull() }
            loadingHd = false
            return@produceState
        }
        val cachedThumb = thumbCache[poster.id]
        if (cachedThumb != null) {
            value = withContext(Dispatchers.IO) { runCatching { decode(cachedThumb, 640)?.asImageBitmap() }.getOrNull() }
        }
        loadingHd = true
        val fullBytes = withContext(Dispatchers.IO) {
            ConcertSearch.downloadPoster(poster)?.also { fullCache[poster.id] = it }
        }
        if (fullBytes != null) {
            val fullBmp = withContext(Dispatchers.IO) { runCatching { decode(fullBytes, 1600)?.asImageBitmap() }.getOrNull() }
            if (fullBmp != null) value = fullBmp
        }
        loadingHd = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(poster.id) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = nextScale
                            offset = if (nextScale > 1.02f) offset + pan else Offset.Zero
                        }
                    }
                    .pointerInput(poster.id) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                val bmp = image
                if (bmp != null) {
                    Image(
                        bmp,
                        poster.caption.ifBlank { "海报预览" },
                        Modifier.fillMaxSize()
                            .padding(top = 56.dp, bottom = 148.dp)
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            ),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    CircularProgressIndicator(color = Color.White)
                }
            }

            // Top overlay bar
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Color.Black.copy(.65f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "关闭预览", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "海报预览  ${index + 1} / ${posters.size}",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (loadingHd) "正在加载高清原图…（支持双指缩放）" else "双击或双指缩放可查看城市与场次小字",
                        color = Color.White.copy(.75f),
                        fontSize = 12.sp
                    )
                }
                if (scale > 1.05f) {
                    TextButton({ scale = 1f; offset = Offset.Zero }) {
                        Text("还原", color = Color.White)
                    }
                }
            }

            // Bottom caption & action controls
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color.Black.copy(.78f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (poster.caption.isNotBlank()) {
                    Text(
                        poster.caption,
                        color = Color.White,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (poster.source.isNotBlank()) {
                    Text(
                        "来源：${poster.source}",
                        color = Color.White.copy(.65f),
                        fontSize = 12.sp
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { if (index > 0) onNavigate(index - 1) },
                        enabled = index > 0,
                        shape = pillShape,
                        border = BorderStroke(1.dp, Color.White.copy(if (index > 0) .35f else .15f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一张", Modifier.size(20.dp))
                        Text("上一张")
                    }
                    Button(
                        onClick = { onUse(poster) },
                        modifier = Modifier.weight(1f),
                        shape = pillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF0D0D0D)
                        )
                    ) {
                        Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (selectedPosterId == poster.id) "已选中 · 使用此海报" else "使用这张海报", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { if (index < posters.lastIndex) onNavigate(index + 1) },
                        enabled = index < posters.lastIndex,
                        shape = pillShape,
                        border = BorderStroke(1.dp, Color.White.copy(if (index < posters.lastIndex) .35f else .15f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) {
                        Text("下一张")
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一张", Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}
