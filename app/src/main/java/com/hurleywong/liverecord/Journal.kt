package com.hurleywong.liverecord

import android.app.Application
import android.net.Uri
import android.util.LruCache
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.LocalTime

class Journal(app: Application) : AndroidViewModel(app) {
    val db = Library(app)
    internal val updates = AppUpdates(app, viewModelScope)
    internal val visionAccess = VisionAccess(app)
    private val prefs = app.getSharedPreferences("appearance", 0)
    internal val clipboardLinks = ClipboardLinks(prefs)
    var clipboardEnabled by mutableStateOf(prefs.getBoolean("clipboardEnabled", true))
        private set

    internal var visionConfig by mutableStateOf(visionAccess.config())
        private set
    var visionDialogOpen by mutableStateOf(false)
    internal var concertSearch by mutableStateOf<ConcertSearchSession?>(null)
    internal var batchImport by mutableStateOf<BatchImportState?>(null)
    internal var sharePreview by mutableStateOf<ShareCardPreview?>(null)
    private var batchJob: Job? = null

    // In-memory decoded bitmap cache (up to 32 MiB) so list scrolling & tab switching render covers on frame 0.
    private val coverCache = object : LruCache<String, ImageBitmap>(
        ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt().coerceIn(8192, 32768)
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
    }

    private fun coverKey(album: Boolean, id: Long, large: Boolean) =
        "${if (album) 1 else 0}:$id:${if (large) 1 else 0}"

    internal fun cachedCover(e: Entry, large: Boolean): ImageBitmap? =
        if (e.id > 0L && e.hasImage) coverCache.get(coverKey(e.album, e.id, large)) else null

    internal fun loadCover(e: Entry, large: Boolean): ImageBitmap? {
        if (e.id <= 0L || !e.hasImage) return null
        val key = coverKey(e.album, e.id, large)
        coverCache.get(key)?.let { return it }
        val maxDim = if (large) 1600 else 320
        val img = runCatching { db.image(e)?.let { decode(it, maxDim)?.asImageBitmap() } }.getOrNull() ?: return null
        coverCache.put(key, img)
        return img
    }

    private fun evictCover(album: Boolean, id: Long) {
        coverCache.remove(coverKey(album, id, false))
        coverCache.remove(coverKey(album, id, true))
    }

    fun openConcertSearch(posterOnly: Boolean = false) {
        val e = draft?.takeIf { !it.album }
        val today = LocalDate.now()
        val yearHint = e?.date?.toLocalDate()?.takeIf { e.id != 0L || it != today }?.year?.toString().orEmpty()
        val initial = ConcertSearchQuery(
            keyword = e?.title.orEmpty(),
            artist = e?.artist.orEmpty(),
            city = e?.city.orEmpty(),
            dateHint = yearHint
        )
        concertSearch = ConcertSearchSession(
            initial = initial,
            posterOnly = posterOnly,
            autoSearch = !initial.isBlank
        )
    }

    internal fun applyConcertSearch(data: Parsed, face: String, poster: ByteArray?) {
        if (draft == null || draft!!.album) {
            switch(0)
            edit(Entry(false))
        }
        val current = draft ?: return
        draft = data.applyTo(current, face)
        if (poster != null) {
            newImage = poster
            removePhoto = false
        }
        notifyUser(if (poster != null) "已补全演出信息与海报" else "已补全演出信息")
    }

    internal fun applySearchedPoster(poster: ByteArray) {
        if (draft == null) return
        newImage = poster
        removePhoto = false
        notifyUser("已更新演出海报")
    }

    internal fun saveVisionConfig(enabled: Boolean, provider: VisionProvider, endpoint: String, model: String, newKey: String?) {
        try {
            visionAccess.saveConfig(enabled, provider, endpoint, model, newKey)
            visionConfig = visionAccess.config()
            notifyUser(if (visionConfig.active) "已启用 AI 视觉识别" else "已保存 AI 视觉识别设置")
        } catch (_: Exception) {
            notifyUser("无法加密保存 API Key，请重试")
        }
    }

    fun clearVisionKey() {
        visionAccess.clearKey()
        visionConfig = visionAccess.config()
        notifyUser("已移除本机 AI 密钥")
    }

    fun toggleClipboard(enabled: Boolean) {
        clipboardEnabled = enabled
        prefs.edit().putBoolean("clipboardEnabled", enabled).apply()
    }

    internal fun addFromClipboard(item: ClipboardLink) {
        if (busy || draft != null || importOpen || concertSearch != null || batchImport != null || !clipboardEnabled) return
        switch(if (item.platform.album) 1 else 0)
        edit(Entry(item.platform.album))
        link = item.link
        importOpen = true
        if (!item.mini) parseLink()
    }

    var theme by mutableIntStateOf(prefs.getInt("theme", 0))
    var tab by mutableIntStateOf(0)
    val album get() = tab == 1
    var wall by mutableStateOf(prefs.getBoolean("wall0", false))
    var ascending by mutableStateOf(false)
    var searching by mutableStateOf(false)
    fun endSearch() {
        searching = false
        query = ""
    }
    var query by mutableStateOf("")
    var filter by mutableStateOf("")
    var selected by mutableStateOf<Long?>(null)
    var entries by mutableStateOf(emptyList<Entry>())
    var dateChoice by mutableStateOf<DateChoice?>(null)
    var draft by mutableStateOf<Entry?>(null)
    var newImage by mutableStateOf<ByteArray?>(null)
    var removePhoto by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var revision by mutableIntStateOf(0)
    var stats by mutableStateOf(false)

    init { runJob { reload() } }

    fun appearance(i: Int) {
        theme = i
        prefs.edit().putInt("theme", i).apply()
    }
    fun toggleWall() {
        wall = !wall
        prefs.edit().putBoolean("wall$tab", wall).apply()
    }
    fun switch(i: Int) {
        if (busy || draft != null) return
        tab = i
        selected = null
        stats = false
        endSearch()
        filter = ""
        wall = prefs.getBoolean("wall$i", false)
    }

    var importOpen by mutableStateOf(false)
    var link by mutableStateOf("")
    var preview by mutableStateOf<Preview?>(null)
    var linkError by mutableStateOf("")
    var loadingLink by mutableStateOf(false)
    var readingScreenshot by mutableStateOf(false)
    var enrichingPreview by mutableStateOf(false)
    var useOnlineImage by mutableStateOf(false)
    var importFace by mutableStateOf("")
    var priceOnly by mutableStateOf(false)
    private var linkJob: Job? = null
    private var priceFallback = false

    fun resetPreview() {
        preview = null
        enrichingPreview = false
        if (priceFallback) priceOnly = false
        priceFallback = false
    }

    fun closeImport() {
        linkJob?.cancel()
        linkJob = null
        loadingLink = false
        readingScreenshot = false
        enrichingPreview = false
        importOpen = false
        priceOnly = false
        importFace = ""
        link = ""
        resetPreview()
        linkError = ""
    }

    fun readScreenshot(uri: Uri) {
        val e = draft ?: return
        if (e.album || loadingLink || uri.scheme != "content") return
        val onlyPrice = priceOnly
        importOpen = true
        linkError = ""
        loadingLink = true
        readingScreenshot = true
        val cfg = visionConfig
        linkJob = viewModelScope.launch {
            try {
                val recognized = withContext(Dispatchers.IO) {
                    val bitmap = readBitmap(getApplication(), uri, 2800)
                    try {
                        var vlmItems: List<VisionItem>? = null
                        var vlmError: String? = null
                        if (cfg.active) {
                            val key = runCatching { visionAccess.readKey() }.getOrNull()
                            if (!key.isNullOrBlank()) {
                                runCatching {
                                    withTimeout(48000) { VisionImport.recognize(bitmap, cfg, key, onlyPrice) }
                                }.onSuccess { vlmItems = it }.onFailure { err ->
                                    if (err is CancellationException) throw err
                                    vlmError = err.message
                                }
                            }
                        }
                        if (!vlmItems.isNullOrEmpty()) {
                            Triple(vlmItems!!, "AI 视觉识别", vlmError)
                        } else {
                            val text = TicketScreenshot.recognize(bitmap)
                            val event = if (onlyPrice) null else TicketText.parse(text, screenshot = true)
                            val fallback = if (event != null) listOf(VisionItem(event)) to false
                            else TicketText.parse(text, priceOnly = true, screenshot = true)?.let { listOf(VisionItem(it)) to true }
                                ?: (emptyList<VisionItem>() to onlyPrice)
                            val label = if (fallback.second && !onlyPrice) "price-only" else "截图识别"
                            Triple(fallback.first, label, vlmError)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
                val (items, label, vlmErr) = recognized
                if (vlmErr != null && items.isNotEmpty() && label != "AI 视觉识别") {
                    notifyUser("AI 识别未响应，已自动回退离线 OCR")
                }
                if (items.size > 1 && !onlyPrice) {
                    val existing = entries.filter { !it.album }
                    val candidates = items.map { item ->
                        val dup = ImportDuplicate.matches(existing, item.data)
                        ImportCandidate(
                            data = item.data,
                            sourceLabel = label,
                            tag = item.note,
                            duplicate = dup,
                            defaultSelected = !item.refunded && !dup
                        )
                    }
                    closeImport()
                    edit(null)
                    switch(0)
                    batchImport = BatchImportState(
                        title = "识别到 ${candidates.size} 条演出记录",
                        items = candidates,
                        selectedIds = candidates.filter { it.defaultSelected }.map { it.id }.toSet()
                    )
                } else if (items.isNotEmpty()) {
                    val justPrice = label == "price-only" || onlyPrice
                    priceFallback = justPrice && !onlyPrice
                    priceOnly = justPrice
                    val heading = if (label == "AI 视觉识别") "AI 视觉识别" else "截图识别"
                    showPreview(Preview(heading, items.first().data, null, screenshot = true), e)
                } else {
                    linkError = when {
                        vlmErr != null -> "AI 识别失败（${vlmErr.take(60)}），离线 OCR 也未识别到有效演出，请检查截图或密钥配置。"
                        onlyPrice -> "没有识别到票价，请选择包含金额和 ¥ 或「元」的截图。"
                        else -> "没有识别到演出，请截取包含演出名称、日期、场馆或订单详情的区域。"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                linkError = "未获得这张截图的读取权限，请点「选择截图」重新选择。"
            } catch (_: Exception) {
                linkError = "无法读取截图，请重选清晰的演出详情或订单截图。"
            } finally {
                if (isActive) {
                    readingScreenshot = false
                    loadingLink = false
                }
            }
        }
    }

    fun enrichCurrentPreview() {
        val current = preview ?: return
        val e = draft ?: return
        if (enrichingPreview || loadingLink || e.album) return
        enrichingPreview = true
        linkError = ""
        linkJob = viewModelScope.launch {
            try {
                val enriched = withTimeout(18000) {
                    val catalogHit = OnlineCatalog.enrich(current.data, downloadPoster = !priceOnly)
                    if (catalogHit != null) {
                        Triple("${current.label} · 已匹配${catalogHit.platform.label}", catalogHit.data, catalogHit.picture)
                    } else {
                        val q = ConcertSearchQuery(
                            keyword = current.data.title,
                            artist = current.data.artist,
                            city = current.data.city,
                            dateHint = current.data.day?.year?.toString().orEmpty()
                        )
                        val cfg = visionConfig
                        val key = if (cfg.active) runCatching { visionAccess.readKey() }.getOrNull() else null
                        val webRes = ConcertSearch.search(q, cfg, key)
                        val bestConcert = webRes.concerts.firstOrNull()?.data
                        val posterBytes = if (!priceOnly) {
                            webRes.posters.firstOrNull()?.let { ConcertSearch.downloadPoster(it) }
                        } else null
                        if (bestConcert == null && posterBytes == null) null
                        else {
                            val merged = if (bestConcert != null) {
                                current.data.copy(
                                    title = current.data.title.ifBlank { bestConcert.title },
                                    artist = current.data.artist.ifBlank { bestConcert.artist },
                                    city = current.data.city.ifBlank { bestConcert.city },
                                    venue = current.data.venue.ifBlank { bestConcert.venue },
                                    dateText = current.data.dateText.ifBlank { bestConcert.dateText },
                                    priceText = current.data.priceText.ifBlank { bestConcert.priceText }
                                )
                            } else current.data
                            Triple("${current.label} · 全网补全", merged, posterBytes)
                        }
                    }
                }
                if (enriched == null) {
                    notifyUser("未匹配到相关信息，可尝试「联网搜索演出」手动检索")
                } else {
                    val (label, merged, pic) = enriched
                    showPreview(current.copy(label = label, data = merged, picture = pic ?: current.picture), e)
                    notifyUser(if (pic != null) "已补全官方信息与海报" else "已补全演出信息")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notifyUser("联网匹配失败，请检查网络")
            } finally {
                if (isActive) enrichingPreview = false
            }
        }
    }

    fun readBatchScreenshots(uris: List<Uri>) {
        val valid = uris.filter { it.scheme == "content" }.take(20)
        if (valid.isEmpty()) return
        if (valid.size == 1 && draft != null && !draft!!.album) {
            readScreenshot(valid.first())
            return
        }
        batchJob?.cancel()
        if (draft != null) edit(null)
        switch(0)
        val cfg = visionConfig
        val mode = if (cfg.active) "AI 视觉识别" else "离线 OCR"
        batchImport = BatchImportState(
            title = "批量识别历史截图",
            running = true,
            progressText = "准备用 $mode 识别 ${valid.size} 张截图…"
        )
        batchJob = viewModelScope.launch {
            val existing = entries.filter { !it.album }
            val key = if (cfg.active) runCatching { visionAccess.readKey() }.getOrNull() else null
            val all = mutableListOf<ImportCandidate>()
            var failed = 0
            try {
                valid.forEachIndexed { idx, uri ->
                    ensureActive()
                    batchImport = batchImport?.copy(
                        progressText = "正在用 $mode 识别第 ${idx + 1} / ${valid.size} 张截图…"
                    )
                    val parsedList = withContext(Dispatchers.IO) {
                        val bitmap = readBitmap(getApplication(), uri, 2400)
                        try {
                            var vlm: List<VisionItem>? = null
                            if (cfg.active && !key.isNullOrBlank()) {
                                vlm = runCatching {
                                    withTimeout(45000) { VisionImport.recognize(bitmap, cfg, key, priceOnly = false) }
                                }.getOrNull()
                            }
                            if (!vlm.isNullOrEmpty()) {
                                vlm.map { it to "AI 视觉识别" }
                            } else {
                                val text = TicketScreenshot.recognize(bitmap)
                                val parsed = TicketText.parse(text, screenshot = true)
                                if (parsed != null) listOf(VisionItem(parsed) to "截图识别") else emptyList()
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    if (parsedList.isEmpty()) {
                        failed++
                    } else {
                        parsedList.forEach { (item, src) ->
                            val dup = ImportDuplicate.matches(existing, item.data) ||
                                all.any { ImportDuplicate.matches(listOf(it.data.applyTo(Entry(false))), item.data) }
                            all += ImportCandidate(
                                data = item.data,
                                sourceLabel = src,
                                tag = item.note,
                                duplicate = dup,
                                defaultSelected = !item.refunded && !dup
                            )
                        }
                    }
                }
                batchImport = batchImport?.copy(
                    items = all,
                    selectedIds = all.filter { it.defaultSelected }.map { it.id }.toSet(),
                    running = false,
                    progressText = "",
                    failedCount = failed,
                    error = if (all.isEmpty()) "未从所选截图中识别到有效演出记录。建议截取订单详情页，或在设置中启用 AI 视觉识别。" else ""
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                batchImport = batchImport?.copy(
                    items = all,
                    selectedIds = all.filter { it.defaultSelected }.map { it.id }.toSet(),
                    running = false,
                    progressText = "",
                    error = "部分截图读取失败，请确认图片清晰并重试。"
                )
            }
        }
    }

    fun toggleBatchCandidate(id: String) {
        val state = batchImport ?: return
        val next = if (id in state.selectedIds) state.selectedIds - id else state.selectedIds + id
        batchImport = state.copy(selectedIds = next)
    }

    fun selectBatchCandidates(ids: Set<String>) {
        batchImport = batchImport?.copy(selectedIds = ids)
    }

    fun enrichBatchCandidates() {
        val state = batchImport ?: return
        if (state.running || state.enriching || state.saving) return
        batchImport = state.copy(enriching = true, progressText = "正在匹配猫眼/纷玩岛官方信息与海报…")
        batchJob = viewModelScope.launch {
            try {
                val updated = state.items.toMutableList()
                var matched = 0
                for (i in updated.indices) {
                    ensureActive()
                    val item = updated[i]
                    if (item.picture != null) continue
                    batchImport = batchImport?.copy(progressText = "正在联网匹配第 ${i + 1} / ${updated.size} 条…")
                    val hit = runCatching { withTimeout(10000) { OnlineCatalog.enrich(item.data, downloadPoster = true) } }.getOrNull()
                    if (hit != null) {
                        updated[i] = item.copy(
                            data = hit.data,
                            picture = hit.picture ?: item.picture,
                            sourceLabel = "${item.sourceLabel} · ${hit.platform.label}"
                        )
                        matched++
                    } else {
                        val q = ConcertSearchQuery(
                            keyword = item.data.title,
                            artist = item.data.artist,
                            city = item.data.city,
                            dateHint = item.data.day?.year?.toString().orEmpty()
                        )
                        val poster = runCatching {
                            withTimeout(10000) {
                                ConcertSearch.searchPostersOnly(q).firstOrNull()?.let { ConcertSearch.downloadPoster(it) }
                            }
                        }.getOrNull()
                        if (poster != null) {
                            updated[i] = item.copy(picture = poster, sourceLabel = "${item.sourceLabel} · 已配海报")
                            matched++
                        }
                    }
                }
                batchImport = batchImport?.copy(items = updated, enriching = false, progressText = "")
                notifyUser(if (matched > 0) "已为 $matched 条记录补全官方信息与海报" else "未在当前在售目录中找到匹配海报")
            } catch (e: CancellationException) {
                throw e
            } finally {
                batchImport = batchImport?.copy(enriching = false, progressText = "")
            }
        }
    }

    fun saveSelectedBatch() {
        val state = batchImport ?: return
        val chosen = state.items.filter { it.id in state.selectedIds }
        if (chosen.isEmpty() || state.saving) return
        batchImport = state.copy(saving = true, progressText = "正在保存 ${chosen.size} 条记录…")
        batchJob = viewModelScope.launch {
            try {
                val count = importCandidates(chosen) { done, total ->
                    batchImport = batchImport?.copy(progressText = "正在写入票夹 ($done/$total)…")
                }
                closeBatchImport()
                notifyUser("已导入 $count 条演出记录")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                batchImport = batchImport?.copy(saving = false, progressText = "", error = "保存失败，请检查存储空间")
            }
        }
    }

    fun closeBatchImport() {
        batchJob?.cancel()
        batchJob = null
        batchImport = null
    }

    internal suspend fun importCandidates(
        candidates: List<ImportCandidate>,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Int {
        val today = LocalDate.now()
        var savedCount = 0
        var lastKey: Long? = null
        withContext(Dispatchers.IO) {
            candidates.forEachIndexed { idx, item ->
                ensureActive()
                onProgress(idx + 1, candidates.size)
                val parsed = item.data
                val face = parsed.singlePrice.orEmpty()
                val base = Entry(
                    album = false,
                    date = today.atTime(LocalTime.of(19, 30)),
                    status = if (parsed.day != null && parsed.day.isBefore(today)) "已看" else "待看"
                )
                var entry = parsed.applyTo(base, face)
                if (entry.city.isBlank()) entry = entry.copy(city = "待补填")
                val photo = item.picture ?: item.imageUrl.takeIf(String::isNotBlank)?.let { url ->
                    val platform = if (url.contains("livelab.com.cn")) Platform.LIVELAB else Platform.MAOYAN
                    runCatching { OnlineCatalog.fetchBitmapJpeg(url, platform) }.getOrNull()
                }
                lastKey = db.save(
                    entry.copy(title = entry.title.trim(), city = entry.city.trim(), artist = entry.artist.trim()),
                    photo
                )
                savedCount++
            }
        }
        if (savedCount > 0) {
            stats = false
            selected = lastKey
            filter = ""
            endSearch()
            reload()
        }
        return savedCount
    }

    fun parseLink() {
        val e = draft ?: return
        if (loadingLink) return
        val source = Source.find(link, e.album)
        if (source == null) {
            if (!e.album) {
                val text = TicketText.parse(link, priceOnly)
                if (text != null) {
                    showPreview(Preview(TicketText.platform(link)?.label ?: "演出文字", text, null), e)
                    return
                }
            }
            linkError = if (e.album) "请粘贴豆瓣 App 的专辑分享链接、豆瓣音乐详情页或 Apple Music 专辑链接。"
            else if (TicketText.platform(link) != null) "微信短链无法直接解析。推荐使用「联网搜索演出与海报」，或截取详情/订单页后点「选择截图」。"
            else if (priceOnly) "请粘贴纷玩岛、猫眼网页链接或带有「票价」的文字。"
            else "请粘贴纷玩岛、猫眼、大麦或秀动的演出详情链接。短链接请先在浏览器中展开。"
            return
        }
        if (priceOnly && source.platform !in setOf(Platform.MAOYAN, Platform.LIVELAB)) {
            linkError = "票价导入支持纷玩岛和猫眼。"
            return
        }
        linkError = ""
        loadingLink = true
        linkJob = viewModelScope.launch {
            try {
                val result = withTimeout(35000) { OnlineImport(getApplication()).load(source, withImage = !priceOnly) }
                showPreview(result, e)
            } catch (_: TimeoutCancellationException) {
                linkError = "访问超时，请检查网络后重试。"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                linkError = "未能读取${source.platform.label}详情。请检查网络和链接，若页面已下架或需要验证，请手动填写。"
            } finally {
                if (isActive) loadingLink = false
            }
        }
    }

    private fun showPreview(result: Preview, e: Entry) {
        if (priceOnly && result.data.priceText.isBlank()) {
            linkError = "详情页没有可用票价，请手动填写。"
            return
        }
        importFace = if (e.face.isBlank() || priceOnly) result.data.singlePrice.orEmpty() else ""
        useOnlineImage = !priceOnly && newImage == null && (!e.hasImage || removePhoto)
        preview = result
    }

    fun applyPreview() {
        val item = preview ?: return
        val current = draft ?: return
        if (!validPrice(importFace) || (priceOnly && importFace.isBlank())) return
        draft = if (priceOnly) current.copy(face = importFace) else item.data.applyTo(current, importFace)
        if (useOnlineImage && item.picture != null) {
            newImage = item.picture
            removePhoto = false
        }
        closeImport()
    }

    fun edit(e: Entry?) {
        closeImport()
        dateChoice = null
        draft = e
        newImage = null
        removePhoto = false
    }
    fun notifyUser(message: String) = Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
    private fun runJob(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { notifyUser("操作失败，请检查文件格式和存储空间") }
            finally { busy = false }
        }
    }
    private suspend fun reload() {
        entries = withContext(Dispatchers.IO) { db.all() }
        revision++
    }
    fun save() {
        val e = draft ?: return
        e.error()?.let { notifyUser(it); return }
        runJob {
            val changedPhoto = newImage != null || removePhoto
            val key = withContext(Dispatchers.IO) {
                db.save(e.copy(title = e.title.trim(), city = e.city.trim(), artist = e.artist.trim()), newImage, removePhoto)
            }
            if (changedPhoto) evictCover(e.album, key)
            edit(null)
            stats = false
            selected = key
            filter = ""
            endSearch()
            reload()
        }
    }
    fun delete(e: Entry) = runJob {
        withContext(Dispatchers.IO) { db.delete(e) }
        evictCover(e.album, e.id)
        selected = null
        reload()
    }
    fun pick(uri: Uri) = runJob {
        newImage = withContext(Dispatchers.IO) { readPicture(getApplication(), uri) }
        removePhoto = false
    }
    fun backup(uri: Uri) = runJob {
        withContext(Dispatchers.IO) { db.exportTo(uri) }
        notifyUser("备份已导出")
    }
    fun restore(uri: Uri) = runJob {
        try {
            val n = withContext(Dispatchers.IO) { db.merge(uri) }
            coverCache.evictAll()
            reload()
            notifyUser("已导入 $n 条，重复记录已跳过")
        } catch (e: UnsupportedBackupException) {
            notifyUser(e.message ?: "仅支持导入本应用导出的备份文件")
        }
    }
    fun share(e: Entry) = runJob {
        val app = getApplication<Application>()
        val file = withContext(Dispatchers.IO) {
            val bmp = renderCardBitmap(app, e, db.image(e))
            saveCardFile(app, bmp)
        }
        sharePreview = ShareCardPreview(e, file)
    }
    fun sendSharePreview() {
        val preview = sharePreview ?: return
        val app = getApplication<Application>()
        if (!preview.file.exists()) {
            sharePreview = null
            notifyUser("分享图已失效，请重新生成")
            return
        }
        app.startActivity(cardShareIntent(app, preview.file).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    fun saveSharePreviewToGallery() = runJob {
        val preview = sharePreview ?: return@runJob
        val ok = withContext(Dispatchers.IO) { saveCardToGallery(getApplication(), preview.file, preview.entry) }
        notifyUser(if (ok) "已保存到相册 · Pictures/LiveRecord" else "当前系统请点「分享图片」保存")
    }
    override fun onCleared() {
        batchJob?.cancel()
        coverCache.evictAll()
        updates.close()
        db.close()
    }
}
