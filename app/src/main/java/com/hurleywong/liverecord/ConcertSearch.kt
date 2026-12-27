package com.hurleywong.liverecord

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection

internal data class ConcertSearchQuery(
    val keyword: String = "",
    val artist: String = "",
    val city: String = "",
    val dateHint: String = ""
) {
    val isBlank: Boolean get() = listOf(keyword, artist, city, dateHint).all { it.isBlank() }

    /** Builds a clean natural query string combining non-blank user hints without duplicates. */
    fun combined(): String {
        val parts = mutableListOf<String>()
        fun add(v: String) {
            val t = v.trim()
            if (t.isNotBlank() && parts.none { it.contains(t, ignoreCase = true) }) parts += t
        }
        add(artist)
        add(keyword)
        add(city.removeSuffix("市"))
        add(dateHint)
        return parts.joinToString(" ")
    }

    /** Extracts a 4-digit year hint if provided in dateHint or keyword. */
    val yearHint: String get() =
        Regex("""\b(20\d{2})\b""").find("$dateHint $keyword")?.groupValues?.get(1).orEmpty()
}

internal data class PosterCandidate(
    val id: String,
    val fullUrl: String,
    val thumbUrl: String,
    val caption: String = "",
    val source: String = "",
    val portrait: Boolean = false
) {
    val displayUrl: String get() = thumbUrl.ifBlank { fullUrl }
}

internal data class ConcertCandidate(
    val id: String,
    val sourceLabel: String,
    val data: Parsed,
    val posterUrl: String = "",
    val thumbUrl: String = "",
    val detailHint: String = "",
    val candidateDates: List<String> = emptyList()
)

internal data class ConcertSearchResult(
    val query: String,
    val concerts: List<ConcertCandidate>,
    val posters: List<PosterCandidate>,
    val note: String = ""
)

internal data class WebSnippet(
    val title: String,
    val snippet: String,
    val url: String
)

/**
 * Multi-source online concert & poster search engine.
 * Combines:
 * 1. Ticket platform public JSON APIs (Maoyan, LiveLab/Fenwandao, Piaoxingqiu) for upcoming/recent shows.
 * 2. 360 Search (so.com) web index for historical/ended concerts (title, venue, dates, ticket prices).
 * 3. Bing CN Image Search (cn.bing.com/images/async) for official concert posters (both upcoming & historical).
 * 4. Optional user-configured LLM refinement when AI settings are enabled.
 */
internal object ConcertSearch {
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val CITY_PREFIX = Regex("""^[【\[]([^】\]]{1,12})[】\]]\s*""")
    private val SEO_TAIL = Regex(
        """(?:\s*[-_—|｜]\s*(?:大河票务网?|摩天轮票务|有票网?|票牛|黄河票务|[\p{IsHan}]{2,4}本地宝|本地宝|搜狐|新浪新闻|腾讯新闻|网易|今日头条|哔哩哔哩|bilibili|百度知道|爱奇艺|抖音|小红书|知乎).*$)|(?:[（(](?:附|含|门票|时间|演出|地点|场馆|票价|购票|座位|歌单|巡演|开售)[^）)]{0,45}[）)])|(?:(?:时间|地点|场馆|门票|票价|购票|开票|预售|抢票|座位图|歌单|攻略|安排表|时间表|官宣定档|演出详情|退票安排|最新消息|一览表|预告)+(?:\s*[+、/与及和]\s*(?:时间|地点|场馆|门票|票价|购票|开票|预售|抢票|座位图|歌单|攻略|安排表|时间表|官宣定档|演出详情|巡演排期|巡演介绍|交通|场次|入口|渠道|一览))+.*$)"""
    )
    private val PUBLISH_DATE = Regex("""^(?:20\d{2}年\d{1,2}月\d{1,2}日|20\d{2}[-./]\d{1,2}[-./]\d{1,2})\s*[-–—·\u00A0\s]+""")
    private val PRESALE_CLAUSE = Regex("""(?:预售|开票|开售|二次开票|抢票|售票|上传|发布|更新)\s*时间[^。；;!\n]{0,42}""")
    private val SHOW_TIME_EXPLICIT = Regex(
        """(?:演出时间|演出日期|观演时间|演唱会时间|时间)\s*[:：]\s*((?:20\d{2}[年./-])?\d{1,2}[月./-]\d{1,2}日?(?:\s*(?:[-~至—–/、]\s*(?:(?:20\d{2}[年./-])?\d{1,2}[月./-]\d{1,2}日?|\d{1,2}日?)))?(?:\s*(?:[(（][^）)]{1,10}[)）])?\s*\d{1,2}[:：]\d{2})?)"""
    )
    private val FULL_DATE_RANGE = Regex(
        """(20\d{2})\s*[年./-]\s*(\d{1,2})\s*[月./-]\s*(\d{1,2})\s*日?(?:\s*[-~至—–]\s*(?:(\d{1,2})\s*[月./-]\s*)?(\d{1,2})\s*日?)?(?:\s*(?:[(（][^）)]{1,10}[)）])?\s*(\d{1,2}[:：]\d{2}))?"""
    )
    private val MONTH_DAY_RANGE = Regex("""(\d{1,2})月(\d{1,2})日?(?:\s*[-~至—–]\s*(?:(\d{1,2})月)?(\d{1,2})日?)""")
    private val EXPLICIT_VENUE = Regex(
        """(?:演出场馆|演出场所|演出地点|举办场馆|场馆|地点)\s*[:：]\s*(?:[\p{IsHan}]{2,5}市?\s*[|｜·]\s*)?([\p{IsHan}A-Za-z0-9·\-（）()]{3,36}?(?:体育场|体育馆|体育中心|体育公园|文化体育中心|奥林匹克[\p{IsHan}]{0,6}|奥体中心[\p{IsHan}]{0,6}|大剧院|剧院|剧场|音乐厅|展览馆|会展中心|博览中心|国际博览[\p{IsHan}]{0,4}|艺术中心|文化中心|综艺馆|演艺中心|演艺馆|飞行营地|公园|音乐广场|live\s*house|livehouse|arena|stadium)(?:[（(][\p{IsHan}A-Za-z0-9]{1,8}[）)])?)""",
        RegexOption.IGNORE_CASE
    )
    private val INLINE_VENUE = Regex(
        """([\p{IsHan}A-Za-z0-9·\-]{2,22}?(?:奥体中心体育场|奥体中心体育馆|奥林匹克体育中心[\p{IsHan}]{0,4}|大运中心体育场|大运中心体育馆|海峡奥体中心[\p{IsHan}]{0,4}|梅赛德斯-?奔驰文化中心|东方体育中心|国家体育场(?:[（(]鸟巢[）)])?|工人体育场|体育中心主体育场|体育中心体育场|体育中心体育馆|体育场|体育馆|体育中心|大剧院|综艺馆|演艺中心|音乐厅|会展中心|世园公园[\p{IsHan}]{0,6}|live\s*house|livehouse))""",
        RegexOption.IGNORE_CASE
    )
    private val PRICE_CLAUSE = Regex(
        """(?:门票价格|演出票价|参考票价|票价|票档)\s*[:：]?\s*((?:(?:看台|内场|VIP|站票|座票)?\s*[¥￥]?\s*\d{2,5}(?:\.00)?\s*元?(?:\s*[/、,，；;\-~至]\s*)?){1,16})""",
        RegexOption.IGNORE_CASE
    )
    private val KNOWN_CITIES = listOf(
        "北京", "上海", "广州", "深圳", "杭州", "南京", "成都", "重庆", "武汉", "西安", "苏州", "天津",
        "长沙", "郑州", "青岛", "厦门", "福州", "合肥", "宁波", "无锡", "佛山", "东莞", "珠海", "济南",
        "沈阳", "大连", "哈尔滨", "长春", "昆明", "贵阳", "南宁", "海口", "三亚", "太原", "石家庄",
        "南昌", "常州", "温州", "泉州", "嘉兴", "绍兴", "金华", "台州", "徐州", "扬州", "南通", "惠州",
        "中山", "江门", "湛江", "汕头", "呼和浩特", "乌鲁木齐", "兰州", "银川", "西宁", "拉萨",
        "香港", "澳门", "台北", "高雄", "台中"
    )
    private val POSTER_TRUST_HOSTS = listOf(
        "alicdn.com", "pipi.cn", "meituan.net", "livelab.com.cn", "ticketmars.com",
        "showstart.com", "dahepiao.com", "tking.cn", "sinaimg.cn", "mm.bing.net"
    )
    private val QUOTED_TOUR_NAME = Regex("""[《「『“"]([^》」』”"]{2,36})[》」』”"]""")

    suspend fun search(
        query: ConcertSearchQuery,
        visionConfig: VisionConfig? = null,
        apiKey: String? = null
    ): ConcertSearchResult = withContext(Dispatchers.IO) {
        val text = query.combined()
        if (text.length < 2) return@withContext ConcertSearchResult(text, emptyList(), emptyList(), "请输入至少 2 个字的搜索词")
        val ticketQuery = query.artist.ifBlank { query.keyword.ifBlank { text } }.trim()
        val webQuery = buildWebQuery(query)

        coroutineScope {
            val maoyanDef = async { runCatching { OnlineCatalog.searchMaoyan(ticketQuery) }.getOrDefault(emptyList()) }
            val liveLabDef = async { runCatching { searchLiveLab(query) }.getOrDefault(emptyList()) }
            val pxqDef = async { runCatching { searchPiaoxingqiu(ticketQuery) }.getOrDefault(emptyList()) }
            val webDef = async { runCatching { searchWebSnippets(webQuery) }.getOrDefault(emptyList()) }
            val postersDef = async { runCatching { searchPostersMulti(query, page = 0) }.getOrDefault(emptyList()) }

            val platformHits = filterAndRankPlatformHits(
                query,
                maoyanDef.await() + liveLabDef.await() + pxqDef.await()
            )
            val webSnippets = webDef.await()
            val webPosters = postersDef.await()

            val posters = mergePosters(platformHits, webPosters, query.city)
            val topPoster = posters.firstOrNull()

            val concerts = mutableListOf<ConcertCandidate>()
            platformHits.take(8).forEach { hit ->
                concerts += ConcertCandidate(
                    id = "plat-${hit.platform.name}-${hit.id}",
                    sourceLabel = if (hit.id.startsWith("pxq-")) "票星球" else hit.platform.label,
                    data = Parsed(
                        title = hit.title,
                        artist = hit.artist.ifBlank { query.artist.trim() },
                        city = hit.city,
                        venue = hit.venue,
                        dateText = hit.dateText,
                        image = hit.image,
                        priceText = hit.priceText,
                        status = inferStatusFromDate(hit.dateText),
                        category = TicketText.inferCategory(hit.title)
                    ),
                    posterUrl = hit.image,
                    thumbUrl = hit.image,
                    detailHint = "官方在售/近期目录"
                )
            }

            if (webSnippets.isNotEmpty()) {
                val aiParsed = if (visionConfig?.active == true && !apiKey.isNullOrBlank()) {
                    runCatching {
                        withTimeout(14000) { refineSnippetsWithAi(query, webSnippets, visionConfig, apiKey) }
                    }.getOrNull()
                } else null
                val synthesized = aiParsed ?: synthesizeFromSnippets(query, webSnippets)
                if (synthesized != null) {
                    val label = if (aiParsed != null) "全网检索 · AI 整理" else "全网检索 · 智能汇总"
                    val candidateDates = extractCandidateDates(query, webSnippets)
                    concerts += ConcertCandidate(
                        id = "web-summary",
                        sourceLabel = label,
                        data = synthesized.copy(image = synthesized.image.ifBlank { topPoster?.fullUrl.orEmpty() }),
                        posterUrl = topPoster?.fullUrl.orEmpty(),
                        thumbUrl = topPoster?.displayUrl.orEmpty(),
                        detailHint = "综合 ${webSnippets.size} 条公开演出资讯",
                        candidateDates = candidateDates
                    )
                }
                extractIndividualWebCandidates(query, webSnippets, topPoster)
                    .filterNot { cand -> concerts.any { sameCandidate(it.data, cand.data) } }
                    .take(4)
                    .forEach(concerts::add)
            }

            // Even if no structured text matched, allow creating from user's own hints + found poster!
            if (concerts.isEmpty() && posters.isNotEmpty()) {
                val fallbackTitle = query.keyword.ifBlank {
                    listOf(query.artist, query.city.removeSuffix("市").takeIf(String::isNotBlank)?.let { "${it}站" }, "演唱会")
                        .filterNotNull().filter(String::isNotBlank).joinToString(" ")
                }
                concerts += ConcertCandidate(
                    id = "poster-fallback",
                    sourceLabel = "按输入生成",
                    data = Parsed(
                        title = fallbackTitle,
                        artist = query.artist.trim(),
                        city = query.city.removeSuffix("市").trim(),
                        dateText = query.dateHint.trim(),
                        image = topPoster?.fullUrl.orEmpty(),
                        status = inferStatusFromDate(query.dateHint),
                        category = TicketText.inferCategory(fallbackTitle)
                    ),
                    posterUrl = topPoster?.fullUrl.orEmpty(),
                    thumbUrl = topPoster?.displayUrl.orEmpty(),
                    detailHint = "已找到 ${posters.size} 张参考海报，可点选后补填场馆和日期"
                )
            }

            val note = when {
                concerts.isEmpty() && posters.isEmpty() -> "未找到相关结果，建议精简为「歌手 + 城市 + 年份」重试。"
                platformHits.isNotEmpty() && webSnippets.isNotEmpty() -> "已检索官方票务与全网历史演出资讯，找到 ${posters.size} 张候选海报。"
                webSnippets.isNotEmpty() -> "已检索全网历史演出资讯，找到 ${posters.size} 张候选海报。"
                else -> "已从官方票务目录检索到 ${concerts.size} 条匹配演出。"
            }
            ConcertSearchResult(text, concerts, posters, note)
        }
    }

    suspend fun searchPostersOnly(query: ConcertSearchQuery): List<PosterCandidate> = withContext(Dispatchers.IO) {
        val text = query.combined()
        if (text.length < 2) return@withContext emptyList()
        coroutineScope {
            val webDef = async { runCatching { searchPostersMulti(query, page = 0) }.getOrDefault(emptyList()) }
            val ticketQuery = query.artist.ifBlank { query.keyword.ifBlank { text } }.trim()
            val maoyanDef = async { runCatching { OnlineCatalog.searchMaoyan(ticketQuery) }.getOrDefault(emptyList()) }
            val liveLabDef = async { runCatching { searchLiveLab(query) }.getOrDefault(emptyList()) }
            val pxqDef = async { runCatching { searchPiaoxingqiu(ticketQuery) }.getOrDefault(emptyList()) }
            val hits = filterAndRankPlatformHits(query, maoyanDef.await() + liveLabDef.await() + pxqDef.await())
            mergePosters(hits, webDef.await(), query.city)
        }
    }

    suspend fun searchMorePosters(
        query: ConcertSearchQuery,
        page: Int,
        existing: List<PosterCandidate>
    ): List<PosterCandidate> = withContext(Dispatchers.IO) {
        if (query.combined().length < 2) return@withContext emptyList()
        val fetched = runCatching { searchPostersMulti(query, page = page) }.getOrDefault(emptyList())
        val seen = existing.flatMap { listOf(it.fullUrl, it.thumbUrl) }.filter(String::isNotBlank).toHashSet()
        fetched.filter { p ->
            val ok = (p.fullUrl.isNotBlank() && seen.add(p.fullUrl)) ||
                (p.thumbUrl.isNotBlank() && seen.add(p.thumbUrl))
            ok
        }.take(30)
    }

    /** Fast thumbnail load for grids/carousels: tries Bing CDN thumbUrl first for instant rendering. */
    suspend fun downloadThumbnail(candidate: PosterCandidate): ByteArray? = withContext(Dispatchers.IO) {
        val urls = listOf(candidate.thumbUrl, candidate.fullUrl).filter { allowsPosterDownload(it) }.distinct()
        for (u in urls) {
            val bytes = runCatching { fetchPosterJpeg(u, maxDim = 640, quality = 82) }.getOrNull()
            if (bytes != null) return@withContext bytes
        }
        null
    }

    /** Full-resolution download for zoom lightbox and saving into library: tries fullUrl first, falls back to thumbUrl. */
    suspend fun downloadPoster(candidate: PosterCandidate): ByteArray? = withContext(Dispatchers.IO) {
        val urls = listOf(candidate.fullUrl, candidate.thumbUrl).filter { allowsPosterDownload(it) }.distinct()
        for (u in urls) {
            val bytes = runCatching { fetchPosterJpeg(u, maxDim = 1600, quality = 90) }.getOrNull()
            if (bytes != null) return@withContext bytes
        }
        null
    }

    suspend fun downloadPosterUrl(primaryUrl: String, fallbackUrl: String = ""): ByteArray? =
        downloadPoster(PosterCandidate("direct", primaryUrl, fallbackUrl))

    internal fun allowsPosterDownload(url: String): Boolean = runCatching {
        val u = URI(url.trim())
        u.scheme == "https" && !u.host.isNullOrBlank() && u.userInfo == null &&
            u.port in listOf(-1, 443) && !isLocalHost(u.host)
    }.getOrDefault(false)

    private fun isLocalHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "localhost" || h == "127.0.0.1" || h == "::1" || h.startsWith("10.") ||
            h.startsWith("192.168.") || h.endsWith(".local")
    }

    private fun buildWebQuery(q: ConcertSearchQuery): String {
        val base = q.combined()
        val hasKind = Regex("演唱会|音乐节|巡演|音乐会|话剧|音乐剧|脱口秀|live", RegexOption.IGNORE_CASE).containsMatchIn(base)
        return buildString {
            append(base)
            if (!hasKind) append(" 演唱会")
            append(" 演出时间 场馆 票价")
        }
    }

    private fun buildPosterQuery(q: ConcertSearchQuery): String {
        val base = q.combined()
        val hasKind = Regex("演唱会|音乐节|巡演|音乐会|话剧|音乐剧|脱口秀|live", RegexOption.IGNORE_CASE).containsMatchIn(base)
        return buildString {
            append(base)
            if (!hasKind) append(" 演唱会")
            if (!base.contains("海报")) append(" 海报")
        }
    }

    private suspend fun searchLiveLab(query: ConcertSearchQuery): List<CatalogHit> {
        val all = OnlineCatalog.loadLiveLabCatalog()
        val tokens = tokenize(query.combined())
        if (tokens.isEmpty()) return emptyList()
        return all.filter { hit ->
            val hay = "${hit.title} ${hit.artist} ${hit.city} ${hit.venue} ${hit.dateText}".lowercase()
            tokens.count { hay.contains(it) } >= (if (tokens.size == 1) 1 else (tokens.size + 1) / 2)
        }.take(8)
    }

    internal suspend fun searchPiaoxingqiu(keyword: String): List<CatalogHit> {
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val url = "https://m.piaoxingqiu.com/cyy_gatewayapi/home/pub/v3/show_list/search?keyword=$encoded&length=10&offset=0&src=WEB"
        val body = getBytes(url, max = 1024 * 1024, ua = MOBILE_UA, referer = "https://m.piaoxingqiu.com/").toString(Charsets.UTF_8)
        return parsePiaoxingqiuSearch(body)
    }

    internal fun parsePiaoxingqiuSearch(body: String): List<CatalogHit> {
        val list = runCatching { JSONObject(body).optJSONObject("data")?.optJSONArray("searchData") }.getOrNull()
            ?: return emptyList()
        val out = mutableListOf<CatalogHit>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val id = o.optString("showId").ifBlank { o.optString("stdShowId") }.trim()
            val rawName = o.optString("showName").trim()
            if (id.isBlank() || rawName.isBlank()) continue
            val city = o.optString("cityName").removeSuffix("市").trim()
            val name = rawName.replace(CITY_PREFIX, "").trim().ifBlank { rawName }
            val poster = o.optString("posterUrl").trim().let { if (it.startsWith("//")) "https:$it" else it }
            val minPrice = o.optString("minOriginalPrice").ifBlank { o.optString("minPrice") }.trim()
            val price = if (minPrice.isNotBlank() && validPrice(minPrice)) "¥${minPrice}起" else ""
            val date = o.optString("showDate").ifBlank { o.optString("showTime") }.trim()
            out += CatalogHit(
                platform = Platform.SHOW, // generic label replaced below if needed
                id = "pxq-$id",
                title = name,
                city = city,
                venue = o.optString("venueName").trim(),
                dateText = date,
                priceText = price,
                image = poster
            )
        }
        return out
    }

    private suspend fun searchWebSnippets(query: String): List<WebSnippet> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://www.so.com/s?q=$encoded"
        val html = getBytes(url, max = 2 * 1024 * 1024, ua = DESKTOP_UA, referer = "https://www.so.com/").toString(Charsets.UTF_8)
        return parseSo360Html(html)
    }

    internal fun parseSo360Html(html: String): List<WebSnippet> {
        val doc = Jsoup.parse(html, "https://www.so.com/")
        val out = mutableListOf<WebSnippet>()
        for (li in doc.select("li.res-list")) {
            val linkEl = li.selectFirst("h3 a") ?: li.selectFirst("a[data-mdurl]")
            val titleEl = linkEl ?: li.selectFirst("h3")
            val title = titleEl?.text()?.trim().orEmpty()
            val url = linkEl?.attr("data-mdurl")?.takeIf(String::isNotBlank)
                ?: linkEl?.absUrl("href").orEmpty()
            val fullText = li.text().replace('\u00A0', ' ').replace(Regex("""\s+"""), " ").trim()
            if (fullText.length < 18 || fullText.startsWith("AI正在分析")) continue
            val snippet = fullText.removePrefix(title).trim().removeSuffix("反馈").trim()
            out += WebSnippet(title, snippet, url)
            if (out.size >= 10) break
        }
        return out
    }

    private fun buildPosterQueries(q: ConcertSearchQuery): List<String> {
        val primary = buildPosterQuery(q)
        val out = LinkedHashSet<String>()
        out += primary
        val artist = q.artist.trim()
        val kw = q.keyword.trim()
        val city = q.city.removeSuffix("市").trim()
        val year = q.yearHint
        // Variant 2: City official announcement (catches city-specific posters without the word "海报")
        if (city.isNotBlank()) {
            val core = listOf(artist, kw, city, year).filter(String::isNotBlank).distinct().joinToString(" ")
            out += "$core 演唱会 官宣"
        }
        // Variant 3: Broader tour/concert poster (ensures rich poster choices even for rare city stops)
        val tourCore = listOf(artist, kw, year).filter(String::isNotBlank).distinct().joinToString(" ")
        if (tourCore.length >= 2) {
            out += "$tourCore 巡回演唱会 海报"
        } else {
            out += "${q.combined()} 官宣 视觉海报"
        }
        return out.toList().take(3)
    }

    private suspend fun searchPostersMulti(query: ConcertSearchQuery, page: Int = 0): List<PosterCandidate> = coroutineScope {
        val queries = buildPosterQueries(query)
        val first = 1 + page * 35
        val activeQueries = if (page == 0) queries else queries.take(2)
        val batches = activeQueries.map { q ->
            async { runCatching { searchPosters(q, first = first, count = 35, cityHint = query.city) }.getOrDefault(emptyList()) }
        }.awaitAll()
        val seen = LinkedHashSet<String>()
        val combined = mutableListOf<PosterCandidate>()
        batches.forEachIndexed { bIdx, list ->
            list.forEach { p ->
                val key = p.fullUrl.ifBlank { p.thumbUrl }
                if (seen.add(key)) {
                    combined += p.copy(id = "bing-p${page}-b${bIdx}-${combined.size}")
                }
            }
        }
        combined.sortedByDescending { posterScore(it, query.city) }.take(45)
    }

    private suspend fun searchPosters(
        query: String,
        first: Int = 1,
        count: Int = 35,
        cityHint: String = ""
    ): List<PosterCandidate> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://cn.bing.com/images/async?q=$encoded&first=$first&count=$count&mmasync=1"
        val html = getBytes(url, max = 2 * 1024 * 1024, ua = DESKTOP_UA, referer = "https://cn.bing.com/images/search").toString(Charsets.UTF_8)
        return parseBingImagesHtml(html, cityHint = cityHint, limit = count)
    }

    internal fun parseBingImagesHtml(html: String, cityHint: String = "", limit: Int = 35): List<PosterCandidate> {
        val doc = Jsoup.parse(html, "https://cn.bing.com/")
        val seen = LinkedHashSet<String>()
        val raw = mutableListOf<PosterCandidate>()
        for (a in doc.select("a.iusc[m]")) {
            val obj = runCatching { JSONObject(a.attr("m")) }.getOrNull() ?: continue
            val murl = obj.optString("murl").trim().let { if (it.startsWith("//")) "https:$it" else it }
            val turl = obj.optString("turl").trim().let { if (it.startsWith("//")) "https:$it" else it }
            val full = murl.takeIf(::allowsPosterDownload).orEmpty()
            val thumb = turl.takeIf(::allowsPosterDownload).orEmpty()
            if (full.isBlank() && thumb.isBlank()) continue
            val key = full.ifBlank { thumb }
            if (!seen.add(key)) continue
            val w = a.selectFirst("img")?.attr("width")?.toIntOrNull() ?: 0
            val h = a.selectFirst("img")?.attr("height")?.toIntOrNull() ?: 0
            val portrait = (h > 0 && w > 0 && h >= w) || thumb.contains("HaK") || thumb.contains("HaL") || thumb.contains("HaJ") || thumb.contains("HaI")
            val caption = obj.optString("t").trim().take(120)
            val host = runCatching { URI(obj.optString("purl").ifBlank { full }).host.orEmpty() }.getOrDefault("")
            raw += PosterCandidate(
                id = "bing-${raw.size}",
                fullUrl = full.ifBlank { thumb },
                thumbUrl = thumb.ifBlank { full },
                caption = caption,
                source = host.removePrefix("www."),
                portrait = portrait
            )
            if (raw.size >= limit) break
        }
        return raw.sortedByDescending { posterScore(it, cityHint) }.take(limit)
    }

    private fun posterScore(p: PosterCandidate, cityHint: String = ""): Int {
        var score = 0
        val city = cityHint.removeSuffix("市").trim()
        if (city.isNotBlank() && p.caption.contains(city)) score += 25
        if (p.portrait) score += 20
        val u = p.fullUrl.lowercase()
        if (POSTER_TRUST_HOSTS.any { u.contains(it) }) score += 15
        if (p.caption.contains("海报") || p.caption.contains("官宣") || p.caption.contains("演唱会")) score += 8
        if (u.contains("bilibili") || u.contains("hdslb") || u.contains("vpic-cover")) score -= 12
        return score
    }

    private fun mergePosters(
        platformHits: List<CatalogHit>,
        webPosters: List<PosterCandidate>,
        cityHint: String = ""
    ): List<PosterCandidate> {
        val seen = LinkedHashSet<String>()
        val out = mutableListOf<PosterCandidate>()
        platformHits.forEach { hit ->
            val u = hit.image.takeIf(::allowsPosterDownload) ?: return@forEach
            if (seen.add(u)) {
                out += PosterCandidate(
                    id = "plat-${hit.id}",
                    fullUrl = u,
                    thumbUrl = u,
                    caption = hit.title,
                    source = if (hit.id.startsWith("pxq-")) "票星球" else hit.platform.label,
                    portrait = true
                )
            }
        }
        webPosters.sortedByDescending { posterScore(it, cityHint) }.forEach { p ->
            if (seen.add(p.fullUrl) && seen.add(p.thumbUrl)) out += p
        }
        return out.take(45)
    }

    private fun filterAndRankPlatformHits(query: ConcertSearchQuery, hits: List<CatalogHit>): List<CatalogHit> {
        val wantedCity = query.city.removeSuffix("市").trim()
        val wantedYear = query.yearHint
        val tokens = tokenize(query.combined())
        val dedup = LinkedHashMap<String, CatalogHit>()
        for (h in hits) {
            val k = "${h.title.lowercase()}|${h.city}|${h.dateText.take(10)}"
            if (k !in dedup) dedup[k] = h
        }
        return dedup.values.mapNotNull { hit ->
            val hay = "${hit.title} ${hit.artist} ${hit.city} ${hit.venue} ${hit.dateText}".lowercase()
            if (wantedCity.isNotBlank() && hit.city.isNotBlank() && hit.city.removeSuffix("市") != wantedCity) return@mapNotNull null
            if (wantedYear.isNotBlank() && hit.dateText.contains(Regex("20\\d{2}")) && !hit.dateText.contains(wantedYear)) return@mapNotNull null
            val score = tokens.count { hay.contains(it) } * 10 +
                (if (wantedCity.isNotBlank() && hit.city.removeSuffix("市") == wantedCity) 8 else 0) +
                (if (hit.image.isNotBlank()) 3 else 0)
            if (score <= 0) null else hit to score
        }.sortedByDescending { it.second }.map { it.first }
    }

    internal fun synthesizeFromSnippets(
        query: ConcertSearchQuery,
        snippets: List<WebSnippet>,
        today: LocalDate = LocalDate.now()
    ): Parsed? {
        if (snippets.isEmpty()) return null
        val cleanedTexts = snippets.map { stripPublishAndPresale(it.snippet) }
        val city = detectCity(query, snippets)
        val venue = detectVenue(snippets, cleanedTexts, city)
        val dates = extractCandidateDates(query, snippets)
        val dateText = dates.firstOrNull().orEmpty().ifBlank { query.dateHint.trim() }
        val prices = detectPrices(cleanedTexts)
        val title = detectBestTitle(query, snippets, city)
        if (title.isBlank()) return null
        val artist = detectArtist(query, title)
        val status = inferStatusFromDate(dateText, today)
        return Parsed(
            title = title,
            artist = artist,
            city = city,
            venue = venue,
            dateText = dateText,
            priceText = prices,
            status = status,
            category = TicketText.inferCategory(title)
        )
    }

    private fun extractIndividualWebCandidates(
        query: ConcertSearchQuery,
        snippets: List<WebSnippet>,
        topPoster: PosterCandidate?
    ): List<ConcertCandidate> {
        val out = mutableListOf<ConcertCandidate>()
        for ((idx, item) in snippets.withIndex()) {
            val cleaned = stripPublishAndPresale(item.snippet)
            val city = detectCity(query, listOf(item))
            val venue = detectVenue(listOf(item), listOf(cleaned), city)
            val dateText = extractDatesFromText(cleaned, query.yearHint).firstOrNull().orEmpty()
            val price = detectPrices(listOf(cleaned))
            if (venue.isBlank() && dateText.isBlank() && price.isBlank()) continue
            val title = cleanSnippetTitle(item.title, city)
            if (title.length < 4) continue
            val host = runCatching { URI(item.url).host.orEmpty().removePrefix("www.") }.getOrDefault("公开资讯")
            val parsed = Parsed(
                title = title,
                artist = detectArtist(query, title),
                city = city,
                venue = venue,
                dateText = dateText.ifBlank { query.dateHint.trim() },
                image = topPoster?.fullUrl.orEmpty(),
                priceText = price,
                status = inferStatusFromDate(dateText),
                category = TicketText.inferCategory(title)
            )
            out += ConcertCandidate(
                id = "web-$idx",
                sourceLabel = host.ifBlank { "公开资讯" },
                data = parsed,
                posterUrl = topPoster?.fullUrl.orEmpty(),
                thumbUrl = topPoster?.displayUrl.orEmpty(),
                detailHint = item.snippet.take(64)
            )
        }
        return out
    }

    private suspend fun refineSnippetsWithAi(
        query: ConcertSearchQuery,
        snippets: List<WebSnippet>,
        config: VisionConfig,
        apiKey: String
    ): Parsed? {
        if (!VisionConfig.validEndpoint(config.endpoint)) return null
        val evidence = snippets.take(6).mapIndexed { i, s ->
            "${i + 1}. 标题：${s.title}\n摘要：${s.snippet.take(260)}"
        }.joinToString("\n\n")
        val prompt = """根据以下公开网页搜索结果，整理用户要记录的那场演唱会/演出的最准确信息。
用户提供的线索：歌手=${query.artist}，名称/关键词=${query.keyword}，城市=${query.city}，时间=${query.dateHint}。
只返回单个 JSON 对象（不要任何多余文字）：
{"title":"完整演出名(去掉【城市】前缀和网站后缀)","artist":"歌手/乐队","city":"城市(不含市)","venue":"场馆","date":"YYYY-MM-DD HH:mm 或 YYYY-MM-DD","category":"演唱会","facePrice":"票档如 380/680/980"}
要求：严禁把文章发布日期或开票预售日期当成演出日期；无法确定的字段填 ""。

搜索结果：
$evidence"""
        val payload = JSONObject().apply {
            put("model", config.model.trim())
            put("temperature", 0.1)
            put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        }
        val body = postJson(config.endpoint.trim(), apiKey.trim(), payload.toString())
        val parsed = VisionImport.parseResponse(body).firstOrNull()?.data ?: return null
        return parsed.copy(
            artist = parsed.artist.ifBlank { query.artist.trim() },
            city = parsed.city.ifBlank { query.city.removeSuffix("市").trim() },
            status = inferStatusFromDate(parsed.dateText)
        )
    }

    internal fun stripPublishAndPresale(snippet: String): String {
        val noPub = snippet.trim().replace(PUBLISH_DATE, "")
        return noPub.replace(PRESALE_CLAUSE, " ")
    }

    private fun detectCity(query: ConcertSearchQuery, snippets: List<WebSnippet>): String {
        val explicit = query.city.removeSuffix("市").trim()
        if (explicit.isNotBlank()) return explicit
        val qMatch = KNOWN_CITIES.firstOrNull { query.keyword.contains(it) }
        if (qMatch != null) return qMatch
        val counts = mutableMapOf<String, Int>()
        for (s in snippets) {
            val combined = "${s.title} ${s.snippet}"
            for (c in KNOWN_CITIES) {
                if (combined.contains("${c}站") || combined.contains("${c}演唱会") ||
                    combined.contains("${c}奥体") || combined.contains("${c}本地宝") || combined.contains("【$c】")
                ) {
                    counts[c] = (counts[c] ?: 0) + 3
                } else if (combined.contains(c)) {
                    counts[c] = (counts[c] ?: 0) + 1
                }
            }
        }
        return counts.maxByOrNull { it.value }?.key.orEmpty()
    }

    private fun detectVenue(snippets: List<WebSnippet>, cleanedTexts: List<String>, city: String): String {
        val votes = mutableMapOf<String, Int>()
        for (i in snippets.indices) {
            val text = "${snippets[i].title} ${cleanedTexts[i]}"
            EXPLICIT_VENUE.findAll(text).forEach { m ->
                val v = cleanVenue(m.groupValues[1], city)
                if (v.length >= 4) votes[v] = (votes[v] ?: 0) + 5
            }
            INLINE_VENUE.findAll(text).forEach { m ->
                val v = cleanVenue(m.groupValues[1], city)
                if (v.length >= 4) votes[v] = (votes[v] ?: 0) + 2
            }
        }
        return votes.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key.length })
            .firstOrNull()?.key.orEmpty()
    }

    private fun cleanVenue(raw: String, city: String): String {
        var v = raw.trim().replace(Regex("""^(?:将在|将于|在|位于|地点|场馆)\s*"""), "")
            .replace(Regex("""^.*?[，,。；;：:\s]"""), "")
            .trim()
        if (city.isNotBlank() && v.startsWith("${city}市")) v = city + v.removePrefix("${city}市")
        return v.take(40)
    }

    internal fun extractCandidateDates(query: ConcertSearchQuery, snippets: List<WebSnippet>): List<String> {
        val yearHint = query.yearHint
        val found = LinkedHashSet<String>()
        for (s in snippets) {
            val cleaned = stripPublishAndPresale(s.snippet)
            extractDatesFromText(cleaned, yearHint).forEach(found::add)
        }
        return found.take(6).toList()
    }

    internal fun extractDatesFromText(text: String, yearHint: String = ""): List<String> {
        val out = LinkedHashSet<String>()
        val normalized = text.replace(Regex("""(?<=\d)\s*([./-])\s*(?=\d)"""), "$1")
            .replace(Regex("""(?<=\d)\s+([年月日])"""), "$1")
            .replace(Regex("""([年月日])\s+(?=\d)"""), "$1")

        SHOW_TIME_EXPLICIT.findAll(normalized).forEach { m ->
            val chunk = m.groupValues[1]
            parseDateChunk(chunk, yearHint).forEach(out::add)
        }
        FULL_DATE_RANGE.findAll(normalized).forEach { m ->
            val y = m.groupValues[1]
            if (yearHint.isNotBlank() && y != yearHint) return@forEach
            val mo = m.groupValues[2].toIntOrNull() ?: return@forEach
            val d1 = m.groupValues[3].toIntOrNull() ?: return@forEach
            val mo2 = m.groupValues[4].toIntOrNull() ?: mo
            val d2 = m.groupValues[5].toIntOrNull()
            val tm = m.groupValues[6].replace('：', ':')
            formatValidDate(y.toInt(), mo, d1, tm)?.let(out::add)
            if (d2 != null && d2 != d1) formatValidDate(y.toInt(), mo2, d2, tm)?.let(out::add)
        }
        if (out.isEmpty() && yearHint.isNotBlank()) {
            val y = yearHint.toIntOrNull()
            if (y != null) {
                MONTH_DAY_RANGE.findAll(normalized).forEach { m ->
                    val mo = m.groupValues[1].toIntOrNull() ?: return@forEach
                    val d1 = m.groupValues[2].toIntOrNull() ?: return@forEach
                    val mo2 = m.groupValues[3].toIntOrNull() ?: mo
                    val d2 = m.groupValues[4].toIntOrNull()
                    formatValidDate(y, mo, d1, "")?.let(out::add)
                    if (d2 != null && d2 != d1) formatValidDate(y, mo2, d2, "")?.let(out::add)
                }
            }
        }
        return out.toList()
    }

    private fun parseDateChunk(chunk: String, yearHint: String): List<String> {
        val out = mutableListOf<String>()
        val full = FULL_DATE_RANGE.find(chunk)
        if (full != null) {
            val y = full.groupValues[1].toInt()
            val mo = full.groupValues[2].toInt()
            val d1 = full.groupValues[3].toInt()
            val mo2 = full.groupValues[4].toIntOrNull() ?: mo
            val d2 = full.groupValues[5].toIntOrNull()
            val tm = full.groupValues[6].replace('：', ':')
            formatValidDate(y, mo, d1, tm)?.let(out::add)
            if (d2 != null && d2 != d1) formatValidDate(y, mo2, d2, tm)?.let(out::add)
            return out
        }
        val y = yearHint.toIntOrNull() ?: return out
        val md = MONTH_DAY_RANGE.find(chunk) ?: return out
        val mo = md.groupValues[1].toInt()
        val d1 = md.groupValues[2].toInt()
        val mo2 = md.groupValues[3].toIntOrNull() ?: mo
        val d2 = md.groupValues[4].toIntOrNull()
        formatValidDate(y, mo, d1, "")?.let(out::add)
        if (d2 != null && d2 != d1) formatValidDate(y, mo2, d2, "")?.let(out::add)
        return out
    }

    private fun formatValidDate(y: Int, m: Int, d: Int, time: String): String? {
        val date = runCatching { LocalDate.of(y, m, d) }.getOrNull() ?: return null
        return if (time.isNotBlank()) "$date $time" else date.toString()
    }

    private fun detectPrices(cleanedTexts: List<String>): String {
        val tiers = LinkedHashSet<Int>()
        for (text in cleanedTexts) {
            PRICE_CLAUSE.findAll(text).forEach { m ->
                Regex("""\d{2,5}""").findAll(m.groupValues[1]).forEach { num ->
                    val v = num.value.toIntOrNull() ?: return@forEach
                    if (v in 50..20000 && v !in 2015..2035) tiers += v
                }
            }
        }
        if (tiers.isEmpty()) return ""
        return tiers.sorted().take(10).joinToString("/") + "元"
    }

    private fun detectBestTitle(query: ConcertSearchQuery, snippets: List<WebSnippet>, city: String): String {
        // 1. Prefer an official tour/concert phrase explicitly appearing inside snippets
        val artist = query.artist.trim()
        val quotedTour = snippets.firstNotNullOfOrNull { s ->
            val combined = "${s.title} ${s.snippet}"
            QUOTED_TOUR_NAME.findAll(combined).map { it.groupValues[1].trim() }
                .firstOrNull { it.length in 3..32 && !Regex("门票|购票|本地宝|大河|时间|价格|座位").containsMatchIn(it) }
        }
        val officialLine = snippets.flatMap { s ->
            val clean = stripPublishAndPresale(s.snippet)
            Regex("""([\p{IsHan}A-Za-z0-9&·\-「」《》“”"\s]{3,48}(?:世界巡回演唱会|巡回演唱会|周年演唱会|演唱会|音乐节)(?:[—\-·\s]{0,3}[\p{IsHan}]{2,5}站)?)""")
                .findAll(clean).map { it.groupValues[1].trim() }.toList()
        }.filter {
            it.length in 6..56 && !Regex("时间|地点|门票|购票|预售|开票|本地宝|大河|指南|攻略|新闻|视频").containsMatchIn(it)
        }.maxByOrNull { cand ->
            var score = cand.length.coerceAtMost(30)
            if (cand.contains("世界巡回演唱会")) score += 25
            else if (cand.contains("巡回演唱会")) score += 20
            else if (cand.contains("周年演唱会")) score += 18
            if (artist.isNotBlank() && cand.contains(artist, ignoreCase = true)) score += 12
            if (city.isNotBlank() && cand.contains(city)) score += 6
            if (Regex("[A-Za-z]{3,}|[「《“\"]").containsMatchIn(cand)) score += 10
            score
        }
        if (officialLine != null) {
            return normalizeConcertTitle(officialLine, artist, city)
        }
        if (quotedTour != null && artist.isNotBlank()) {
            val base = if (quotedTour.contains("演唱会") || quotedTour.contains("音乐节")) {
                if (quotedTour.contains(artist)) quotedTour else "$artist $quotedTour"
            } else {
                "$artist「$quotedTour」巡回演唱会"
            }
            return normalizeConcertTitle(base, artist, city)
        }
        val fromTitles = snippets.map { cleanSnippetTitle(it.title, city) }
            .filter { it.length in 5..46 }
            .sortedByDescending { t ->
                var s = 0
                if (artist.isNotBlank() && t.contains(artist, ignoreCase = true)) s += 5
                if (city.isNotBlank() && t.contains(city)) s += 3
                if (t.contains("巡回") || t.contains("演唱会") || t.contains("音乐节")) s += 4
                if (t.contains("?") || t.contains("？") || t.contains("为什么") || t.contains("什么时候")) s -= 10
                s
            }
            .firstOrNull()
        if (!fromTitles.isNullOrBlank()) return fromTitles
        return listOf(artist, query.keyword.trim(), city.takeIf(String::isNotBlank)?.let { "${it}站" })
            .filterNotNull().filter(String::isNotBlank).distinct().joinToString(" ")
    }

    private fun normalizeConcertTitle(raw: String, artist: String, city: String): String {
        var t = raw.replace(CITY_PREFIX, "").replace(Regex("""\s+"""), " ").trim()
        if (artist.isNotBlank() && !t.contains(artist, ignoreCase = true)) t = "$artist $t"
        if (city.isNotBlank() && !t.contains(city)) t = "$t - ${city}站"
        return t.take(120)
    }

    internal fun cleanSnippetTitle(raw: String, city: String): String {
        var t = raw.trim()
            .replace(CITY_PREFIX, "")
            .replace(Regex("""\[抢先购[^\]]*]"""), "")
            .replace(SEO_TAIL, "")
            .replace(Regex("""[-_—|｜\s]+$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (city.isNotBlank() && t.startsWith("【$city】")) t = t.removePrefix("【$city】").trim()
        return t.take(100)
    }

    private fun detectArtist(query: ConcertSearchQuery, title: String): String {
        if (query.artist.isNotBlank()) return query.artist.trim()
        val m = Regex("""^(?:20\d{2}\s*)?([\p{IsHan}A-Za-z·&]{2,12}?)(?:\s*(?:20\d{2}|巡回|世界巡回|演唱会|「|《|“|FEAR|Soul|N/A))""").find(title)
        val candidate = m?.groupValues?.get(1)?.trim().orEmpty()
        return candidate.takeUnless { it in KNOWN_CITIES || it.endsWith("站") }.orEmpty()
    }

    private fun inferStatusFromDate(dateText: String, today: LocalDate = LocalDate.now()): String {
        val day = Parsed("x", dateText = dateText).day ?: return ""
        return if (day.isBefore(today)) "已看" else "待看"
    }

    private fun sameCandidate(a: Parsed, b: Parsed): Boolean =
        a.title.equals(b.title, ignoreCase = true) && a.city == b.city && a.venue == b.venue

    private fun tokenize(s: String): List<String> =
        s.lowercase().split(Regex("""[\s,，、/·\-—【】\[\]()（）《》]+""")).filter { it.length >= 2 }.distinct()

    private suspend fun fetchPosterJpeg(url: String, maxDim: Int = 1600, quality: Int = 90): ByteArray? {
        val bytes = getBytes(url, max = 8 * 1024 * 1024, ua = DESKTOP_UA, referer = "https://cn.bing.com/")
        val bmp = decode(bytes, maxDim) ?: return null
        return try {
            ByteArrayOutputStream().use { out ->
                if (bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, out)) out.toByteArray() else null
            }
        } finally {
            bmp.recycle()
        }
    }

    private suspend fun getBytes(address: String, max: Int, ua: String, referer: String? = null): ByteArray {
        var url = URL(address)
        repeat(3) {
            currentCoroutineContext().ensureActive()
            val conn = (url.openConnection() as? HttpsURLConnection) ?: throw IOException("HTTPS required")
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 6000
                conn.readTimeout = 9000
                conn.setRequestProperty("User-Agent", ua)
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                referer?.let { conn.setRequestProperty("Referer", it) }
                when (conn.responseCode) {
                    in 301..308 -> {
                        val next = URL(url, conn.getHeaderField("Location") ?: throw IOException("Bad redirect"))
                        if (!allowsPosterDownload(next.toString())) throw IOException("Blocked redirect")
                        url = next
                    }
                    200 -> {
                        if (conn.contentLengthLong > max) throw IOException("Response too large")
                        return conn.inputStream.use { input ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(16384)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                if (out.size() + n > max) throw IOException("Response too large")
                                out.write(buf, 0, n)
                            }
                            out.toByteArray()
                        }
                    }
                    else -> throw IOException("HTTP ${conn.responseCode}")
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private suspend fun postJson(endpoint: String, apiKey: String, jsonBody: String): String {
        currentCoroutineContext().ensureActive()
        val conn = (URL(endpoint).openConnection() as? HttpsURLConnection) ?: throw IOException("HTTPS required")
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }
}
