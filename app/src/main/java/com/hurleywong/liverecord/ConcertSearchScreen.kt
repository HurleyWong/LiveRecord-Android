package com.hurleywong.liverecord

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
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
    var applying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ConcertSearchResult?>(null) }
    var postersOnlyResult by remember { mutableStateOf<List<PosterCandidate>?>(null) }
    var selectedPosterId by remember { mutableStateOf<String?>(null) }
    var usePoster by remember { mutableStateOf(true) }
    var chosenDates by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var chosenFaces by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val posterCache = remember { mutableStateMapOf<String, ByteArray>() }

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
        scope.launch {
            try {
                if (session.posterOnly) {
                    val found = ConcertSearch.searchPostersOnly(q)
                    postersOnlyResult = found
                    selectedPosterId = found.firstOrNull()?.id
                    if (found.isEmpty()) error = "未找到相关海报，建议简化为「歌手 + 城市 + 年份」重试。"
                } else {
                    val cfg = vm.visionConfig
                    val key = if (cfg.active) withContext(Dispatchers.IO) {
                        runCatching { vm.visionAccess.readKey() }.getOrNull()
                    } else null
                    val res = ConcertSearch.search(q, cfg, key)
                    result = res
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
                    val chosenPoster = result?.posters?.firstOrNull { it.id == selectedPosterId }
                    when {
                        chosenPoster != null -> posterCache[chosenPoster.id]
                            ?: ConcertSearch.downloadPoster(chosenPoster)?.also { posterCache[chosenPoster.id] = it }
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
        scope.launch {
            try {
                val bytes = posterCache[poster.id]
                    ?: ConcertSearch.downloadPoster(poster)?.also { posterCache[poster.id] = it }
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
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Block("输入任意已知线索") {
                Column(
                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = artist,
                            onValueChange = { artist = it.take(60); error = "" },
                            modifier = Modifier.weight(1f),
                            label = { Text("歌手 / 艺人") },
                            placeholder = { Text("如：陈奕迅") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                        )
                        OutlinedTextField(
                            value = city,
                            onValueChange = { city = it.take(30); error = "" },
                            modifier = Modifier.weight(.82f),
                            label = { Text("城市 / 地点") },
                            placeholder = { Text("如：杭州") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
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
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                        )
                        OutlinedTextField(
                            value = dateHint,
                            onValueChange = { dateHint = it.take(24); error = "" },
                            modifier = Modifier.weight(.85f),
                            label = { Text("年份 / 日期") },
                            placeholder = { Text("如：2024") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runSearch() })
                        )
                    }
                    Button(
                        onClick = ::runSearch,
                        enabled = !loading && !applying && !currentQuery().isBlank,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                        shape = bubble
                    ) {
                        if (loading) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.onPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("正在全网检索…")
                        } else {
                            Icon(Icons.Rounded.TravelExplore, null, Modifier.size(19.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (session.posterOnly) "搜索官方海报" else "联网搜索演出与海报")
                        }
                    }
                    if (error.isNotBlank()) Text(error, color = colors.error, fontSize = 13.sp)
                    Muted(
                        "同时检索猫眼/纷玩岛/票星球目录、全网历史演出资讯与官方海报，不限购票渠道、已结束的老演出也能查到。",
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
                        Text("正在下载所选海报并补全表单…")
                    }
                }
            }

            if (session.posterOnly) {
                val posters = postersOnlyResult
                if (posters != null && posters.isNotEmpty()) {
                    Block("点选一张海报（共 ${posters.size} 张）") {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            posters.chunked(3).forEach { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEach { poster ->
                                        PosterTile(
                                            poster = poster,
                                            selected = selectedPosterId == poster.id,
                                            cache = posterCache,
                                            modifier = Modifier.weight(1f).aspectRatio(.73f),
                                            onClick = {
                                                selectedPosterId = poster.id
                                                applyPosterOnly(poster)
                                            }
                                        )
                                    }
                                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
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
                    if (res.posters.isNotEmpty()) {
                        Block("选择演出海报（${res.posters.size} 张可选）") {
                            Column(
                                Modifier.padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("填入表单时同时使用选中海报", Modifier.weight(1f), fontSize = 14.sp)
                                    Switch(usePoster, { usePoster = it })
                                }
                                if (usePoster) {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        items(res.posters, key = { it.id }) { poster ->
                                            PosterTile(
                                                poster = poster,
                                                selected = selectedPosterId == poster.id,
                                                cache = posterCache,
                                                modifier = Modifier.width(96.dp).height(130.dp),
                                                onClick = { selectedPosterId = poster.id }
                                            )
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
                                        Surface(shape = RoundedCornerShape(6.dp), color = colors.primary.copy(.12f)) {
                                            Text(
                                                item.sourceLabel,
                                                Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                fontSize = 11.sp,
                                                color = colors.primary,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                        if (d.status.isNotBlank()) {
                                            Surface(shape = RoundedCornerShape(6.dp), color = colors.surfaceVariant) {
                                                Text(
                                                    d.status,
                                                    Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                    fontSize = 11.sp,
                                                    color = colors.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (item.detailHint.isNotBlank()) {
                                            Muted(item.detailHint, Modifier.weight(1f), lines = 1)
                                        }
                                    }
                                    Text(d.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    if (d.artist.isNotBlank()) Muted("艺人：${d.artist}", lines = 1)
                                    val place = listOf(d.city, d.venue).filter(String::isNotBlank).joinToString(" · ")
                                    if (place.isNotBlank()) Text(place, fontSize = 14.sp, color = colors.onSurface)
                                    if (activeDate.isNotBlank()) Text("时间：$activeDate", fontSize = 14.sp, color = colors.primary)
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
                                        FilledTonalButton(
                                            onClick = { applyCandidate(item) },
                                            enabled = !applying && !loading
                                        ) {
                                            Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(17.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("填入表单")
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
}

@Composable
private fun PosterTile(
    poster: PosterCandidate,
    selected: Boolean,
    cache: MutableMap<String, ByteArray>,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val bmp by produceState<ImageBitmap?>(null, poster.id) {
        value = withContext(Dispatchers.IO) {
            val cached = cache[poster.id]
            val bytes = cached ?: ConcertSearch.downloadPoster(poster)?.also { cache[poster.id] = it }
            bytes?.let { runCatching { decode(it, 480)?.asImageBitmap() }.getOrNull() }
        }
    }
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceVariant)
            .then(if (selected) Modifier.border(2.5.dp, colors.primary, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val art = bmp
        if (art != null) {
            Image(art, poster.caption.ifBlank { "海报" }, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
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
        if (selected) {
            Icon(
                Icons.Rounded.CheckCircle,
                "已选中海报",
                Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp)
                    .background(Color.White, CircleShape),
                tint = colors.primary
            )
        }
    }
}
