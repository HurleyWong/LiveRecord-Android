package com.hurleywong.liverecord

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

internal data class CatalogHit(
    val platform: Platform,
    val id: String,
    val title: String,
    val artist: String = "",
    val city: String = "",
    val venue: String = "",
    val dateText: String = "",
    val priceText: String = "",
    val image: String = ""
)

internal data class EnrichedResult(
    val platform: Platform,
    val data: Parsed,
    val picture: ByteArray?
)

/**
 * Queries Maoyan and LiveLab public H5 JSON endpoints to cross-check OCR typos
 * and fetch missing artist lineup and official HD posters.
 */
internal object OnlineCatalog {
    private val CLEAN_QUERY = Regex("""^[【\[][^】\]]{1,12}[】\]]\s*""")
    private val STRIP_PUNCT = Regex("""[【】\[\]（）()《》「」『』·—\-,:：、，。\s]+""")
    private const val UA = "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    @Volatile private var cachedLiveLabAt = 0L
    @Volatile private var cachedLiveLab: List<CatalogHit> = emptyList()

    suspend fun enrich(parsed: Parsed, downloadPoster: Boolean = true): EnrichedResult? = withContext(Dispatchers.IO) {
        val keyword = buildKeyword(parsed)
        if (keyword.length < 2) return@withContext null
        val candidates = mutableListOf<CatalogHit>()
        runCatching { candidates += searchMaoyan(keyword) }
        runCatching { candidates += loadLiveLabCatalog() }
        val best = matchBest(parsed, candidates) ?: return@withContext null
        val detailed = if (best.platform == Platform.LIVELAB && best.priceText.isBlank()) {
            runCatching { enrichLiveLabDetail(best) }.getOrDefault(best)
        } else best
        val merged = merge(parsed, detailed)
        val image = if (downloadPoster && detailed.image.isNotBlank() &&
            Source(detailed.platform, detailed.id).allowsImage(detailed.image)
        ) {
            runCatching { fetchBitmapJpeg(detailed.image, detailed.platform) }.getOrNull()
        } else null
        EnrichedResult(detailed.platform, merged, image)
    }

    internal fun buildKeyword(parsed: Parsed): String {
        val cleaned = parsed.title.replace(CLEAN_QUERY, "").trim()
        val primary = cleaned.replace(Regex("""\s*(?:演唱会|世界巡回演唱会|巡回演唱会|音乐节).*$"""), "").trim()
        return when {
            parsed.artist.isNotBlank() -> parsed.artist.substringBefore('、').trim()
            primary.length >= 2 -> primary.take(16)
            else -> cleaned.take(16)
        }
    }

    internal suspend fun searchMaoyan(keyword: String): List<CatalogHit> {
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val url = "https://show.maoyan.com/maoyansh/myshow/ajax/search/0;st=0;p=1;s=10;tft=0?k=$encoded&sellChannel=13&cityId=0"
        val body = getText(url, "https://show.maoyan.com/qqw")
        return parseMaoyanSearch(body)
    }

    internal suspend fun loadLiveLabCatalog(): List<CatalogHit> {
        val now = System.currentTimeMillis()
        if (cachedLiveLab.isNotEmpty() && now - cachedLiveLabAt < 10 * 60_000L) return cachedLiveLab
        val headers = mapOf("Origin" to "https://m.livelab.com.cn", "Referer" to "https://m.livelab.com.cn/")
        val modulesJson = getText("https://api.livelab.com.cn/appShow/app/homepage/modules?tabId=1", extra = headers)
        val moduleId = parseLiveLabAllModuleId(modulesJson) ?: 7
        val listJson = getText(
            "https://api.livelab.com.cn/appShow/app/homepage/projects?projectModuleId=$moduleId&pageNum=1&pageSize=100",
            extra = headers
        )
        val hits = parseLiveLabProjects(listJson)
        if (hits.isNotEmpty()) {
            cachedLiveLab = hits
            cachedLiveLabAt = now
        }
        return hits
    }

    private suspend fun enrichLiveLabDetail(hit: CatalogHit): CatalogHit {
        val headers = mapOf("Origin" to "https://m.livelab.com.cn", "Referer" to "https://m.livelab.com.cn/")
        val encoded = URLEncoder.encode(hit.id, "UTF-8")
        val body = getText(
            "https://api.livelab.com.cn/performance/app/project/h5/get_project_info?project_id=$encoded",
            extra = headers
        )
        val data = JSONObject(body).optJSONObject("data") ?: return hit
        val low = data.optDouble("lowPrice", -1.0)
        val high = data.optDouble("highPrice", -1.0)
        val range = when {
            low > 0 && high > low -> "¥${formatNum(low)}-${formatNum(high)}"
            low > 0 -> "¥${formatNum(low)}"
            else -> hit.priceText
        }
        val poster = data.optString("poster").ifBlank { hit.image }
        return hit.copy(
            priceText = range,
            dateText = data.optString("timeDisplay").ifBlank { hit.dateText },
            image = poster
        )
    }

    internal fun parseMaoyanSearch(body: String): List<CatalogHit> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val data = root.optJSONObject("data") ?: return emptyList()
        val list = data.optJSONArray("performanceVOList") ?: return emptyList()
        val out = mutableListOf<CatalogHit>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val id = o.optString("performanceId").ifBlank { o.optLong("performanceId", 0L).takeIf { it > 0L }?.toString().orEmpty() }
            val rawName = o.optString("name").trim()
            if (id.isBlank() || rawName.isBlank()) continue
            val city = o.optString("cityName").removeSuffix("市").trim()
            val name = rawName.replace(CLEAN_QUERY, "").trim().ifBlank { rawName }
            val celebs = o.optJSONArray("celebrityVOS")
            val artist = if (celebs != null) {
                (0 until celebs.length()).mapNotNull { celebs.optJSONObject(it)?.optString("celebrityName")?.trim()?.takeIf(String::isNotBlank) }
                    .distinct().joinToString("、")
            } else ""
            val poster = o.optString("posterUrl").trim()
                .let { if (it.startsWith("//")) "https:$it" else it }
                .replace(Regex("""\?imageMogr2/.*$"""), "")
            val price = o.optString("priceRange").trim().let { if (it.isNotBlank() && !it.startsWith("¥")) "¥$it" else it }
            out += CatalogHit(
                platform = Platform.MAOYAN,
                id = id,
                title = name,
                artist = artist,
                city = city,
                venue = o.optString("shopName").trim(),
                dateText = o.optString("showTimeRange").trim(),
                priceText = price,
                image = poster
            )
        }
        return out
    }

    internal fun parseLiveLabAllModuleId(body: String): Int? {
        val arr = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optInt("moduleType") == 7 || o.optString("moduleName") == "全部演出") {
                val id = o.optInt("id", -1)
                if (id > 0) return id
            }
        }
        return null
    }

    internal fun parseLiveLabProjects(body: String): List<CatalogHit> {
        val list = runCatching { JSONObject(body).optJSONObject("data")?.optJSONArray("list") }.getOrNull()
            ?: return emptyList()
        val out = mutableListOf<CatalogHit>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val id = o.optString("projectId").ifBlank { o.optLong("projectId", 0L).takeIf { it > 0L }?.toString().orEmpty() }
            val rawName = o.optString("name").trim()
            if (id.isBlank() || rawName.isBlank()) continue
            val city = o.optString("shortCity").ifBlank { o.optString("city") }.removeSuffix("市").trim()
            val name = rawName.replace(CLEAN_QUERY, "").trim().ifBlank { rawName }
            val artists = o.optJSONArray("artistNameList")
            val artist = if (artists != null) {
                (0 until artists.length()).mapNotNull { artists.optString(it)?.trim()?.takeIf(String::isNotBlank) }
                    .distinct().joinToString("、")
            } else ""
            val lowest = o.optDouble("lowestPrice", -1.0)
            val price = o.optString("projectPrice").trim().ifBlank {
                if (lowest > 0) "¥${formatNum(lowest)}起" else ""
            }
            val poster = o.optString("posterUrl").trim().let { if (it.startsWith("//")) "https:$it" else it }
            out += CatalogHit(
                platform = Platform.LIVELAB,
                id = id,
                title = name,
                artist = artist,
                city = city,
                venue = o.optString("venueName").trim(),
                dateText = o.optString("dateRange").trim(),
                priceText = price,
                image = poster
            )
        }
        return out
    }

    internal fun matchBest(parsed: Parsed, candidates: List<CatalogHit>): CatalogHit? {
        if (candidates.isEmpty() || parsed.title.isBlank()) return null
        val target = normalize(parsed.title)
        val city = parsed.city.removeSuffix("市").trim()
        val venue = normalize(parsed.venue)
        var best: CatalogHit? = null
        var bestScore = 0.0
        for (c in candidates) {
            val candTitle = normalize(c.title)
            if (candTitle.isEmpty()) continue
            val overlap = ImportDuplicate.overlapRatio(target, candTitle)
            if (overlap < 0.45) continue
            var score = overlap
            val sameCity = city.isNotBlank() && c.city.isNotBlank() && c.city.removeSuffix("市") == city
            val diffCity = city.isNotBlank() && c.city.isNotBlank() && !sameCity
            if (diffCity) continue
            if (sameCity) score += 0.25
            val candVenue = normalize(c.venue)
            if (venue.isNotBlank() && candVenue.isNotBlank() && (venue.contains(candVenue) || candVenue.contains(venue))) {
                score += 0.18
            }
            if (score > bestScore) {
                bestScore = score
                best = c
            }
        }
        return best.takeIf { bestScore >= 0.72 }
    }

    internal fun merge(original: Parsed, hit: CatalogHit): Parsed {
        val sameCity = original.city.isBlank() || hit.city.isBlank() ||
            original.city.removeSuffix("市") == hit.city.removeSuffix("市")
        val replaceTitle = sameCity && ImportDuplicate.overlapRatio(normalize(original.title), normalize(hit.title)) >= 0.65
        return original.copy(
            title = if (replaceTitle) hit.title else original.title,
            artist = original.artist.ifBlank { hit.artist },
            city = original.city.ifBlank { hit.city },
            venue = original.venue.ifBlank { hit.venue },
            dateText = original.dateText.ifBlank { hit.dateText },
            priceText = original.priceText.ifBlank { hit.priceText },
            image = original.image.ifBlank { hit.image }
        )
    }

    internal suspend fun fetchBitmapJpeg(url: String, platform: Platform): ByteArray? = withContext(Dispatchers.IO) {
        if (!Source(platform, "1").allowsImage(url)) return@withContext null
        val referer = if (platform == Platform.LIVELAB) "https://m.livelab.com.cn/" else "https://show.maoyan.com/qqw"
        val bytes = getBytes(url, max = 8 * 1024 * 1024, referer = referer)
        val bmp = decode(bytes, 1600) ?: return@withContext null
        try {
            ByteArrayOutputStream().use { out ->
                if (bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)) out.toByteArray() else null
            }
        } finally {
            bmp.recycle()
        }
    }

    private fun normalize(s: String) = s.replace(CLEAN_QUERY, "").lowercase().replace(STRIP_PUNCT, "")

    private fun formatNum(v: Double): String = v.toBigDecimal().stripTrailingZeros().toPlainString()

    private suspend fun getText(url: String, referer: String? = null, extra: Map<String, String> = emptyMap()): String =
        getBytes(url, max = 2 * 1024 * 1024, referer = referer, extra = extra).toString(Charsets.UTF_8)

    private suspend fun getBytes(
        address: String,
        max: Int,
        referer: String? = null,
        extra: Map<String, String> = emptyMap()
    ): ByteArray {
        currentCoroutineContext().ensureActive()
        val conn = (URL(address).openConnection() as? HttpsURLConnection) ?: throw IOException("HTTPS required")
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 5000
            conn.readTimeout = 7000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            referer?.let { conn.setRequestProperty("Referer", it) }
            extra.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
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
        } finally {
            conn.disconnect()
        }
    }
}
