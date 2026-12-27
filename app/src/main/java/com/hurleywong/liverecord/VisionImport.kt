package com.hurleywong.liverecord

import android.graphics.Bitmap
import android.util.Base64
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection

internal data class VisionItem(
    val data: Parsed,
    val refunded: Boolean = false,
    val note: String = ""
)

internal object VisionImport {
    private val CITY_PREFIX = Regex("""^[【\[]([^】\]]{1,12})[】\]]\s*""")
    private val FENCE = Regex("""```(?:json)?\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)

    private const val SYSTEM_PROMPT = """你是一个精准的演出票务记录提取助手，专门解析猫眼、纷玩岛（LiveLab）、大麦、秀动等平台的演出详情页、订单详情页、电子票、以及历史订单/票夹列表截图。
严格要求：
1. 只返回合法 JSON，不要输出任何额外说明或 Markdown 以外的文字。
2. JSON 顶层格式必须为：
{"items":[{"title":"","artist":"","city":"","venue":"","date":"","category":"演唱会","status":"","facePrice":"","paidPrice":"","seat":"","refunded":false}]}
3. 如果截图是「我的订单/票夹」列表，包含多场演出，请把截图中能辨认的每一场都依次放入 items 数组。
4. 字段规则：
- title: 演出完整名称，去掉开头的【城市】前缀。
- artist: 歌手/乐队/阵容，多人用顿号「、」分隔；无法确定留空。
- city: 城市名（不含「市」，如「上海」「澳门」）。
- venue: 场馆名称（如「梅赛德斯-奔驰文化中心」）。
- date: 演出开场日期时间，格式「YYYY-MM-DD HH:mm」或「YYYY-MM-DD」。切勿把「下单时间」「支付时间」「开售时间」当成演出时间！
- category: 仅限：演唱会、音乐节、Livehouse、话剧、脱口秀、展览、音乐会、音乐剧、其他。
- status: 仅限：已看、待看、想看、或留空。订单标注已完成/已验票/演出日期已过填「已看」，待观演/待出票/未来已购票填「待看」，演出详情页（未购票）留空。
- facePrice: 票面单价或票档（纯数字如 "580" 或区间如 "380-1380"）。
- paidPrice: 订单实付金额（仅数字如 "580" 或 "1160"，无订单实付信息则留空）。
- seat: 座位号（如 "看台 305区 8排 12座" 或 "内场A区"，没有则留空）。
- refunded: 若明确显示已退款/已退票/交易关闭/支付超时/未支付则为 true，否则 false。
5. 未出现在截图里的字段请填 ""，不要编造。"""

    suspend fun recognize(
        bitmap: Bitmap,
        config: VisionConfig,
        apiKey: String,
        priceOnly: Boolean = false
    ): List<VisionItem> = withContext(Dispatchers.IO) {
        if (!VisionConfig.validEndpoint(config.endpoint)) throw IOException("视觉模型接口地址必须为有效的 HTTPS 地址")
        if (config.model.isBlank() || apiKey.isBlank()) throw IOException("请先填写模型名称和 API Key")
        val jpeg = encodeJpeg(bitmap)
        val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        val userPrompt = if (priceOnly) {
            "请从这张演出票档或订单截图中提取所有票面价格（放入 facePrice，用 / 分隔）及实付金额（放入 paidPrice），按约定 JSON 格式返回。"
        } else {
            "请提取这张截图中所有的演唱会/演出记录信息，按约定 JSON 格式返回。"
        }
        val payload = JSONObject().apply {
            put("model", config.model.trim())
            put("temperature", 0.1)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
                put(JSONObject().put("role", "user").put("content", JSONArray().apply {
                    put(JSONObject().put("type", "text").put("text", userPrompt))
                    put(JSONObject().put("type", "image_url").put("image_url", JSONObject()
                        .put("url", "data:image/jpeg;base64,$b64")))
                }))
            })
        }
        val body = postJson(config.endpoint.trim(), apiKey.trim(), payload.toString(), readTimeoutMs = 45000)
        parseResponse(body, priceOnly = priceOnly)
    }

    suspend fun testConnection(config: VisionConfig, apiKey: String): String = withContext(Dispatchers.IO) {
        if (!VisionConfig.validEndpoint(config.endpoint)) throw IOException("接口地址必须为有效的 HTTPS 地址")
        if (config.model.isBlank() || apiKey.isBlank()) throw IOException("请填写模型名称和 API Key")
        val payload = JSONObject().apply {
            put("model", config.model.trim())
            put("max_tokens", 16)
            put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", "Reply OK")
            ))
        }
        val body = postJson(config.endpoint.trim(), apiKey.trim(), payload.toString(), readTimeoutMs = 15000)
        val content = extractContent(body)
        if (content.isBlank()) throw IOException("接口返回内容为空")
        "连接成功（${config.model.trim()}）"
    }

    private fun encodeJpeg(bitmap: Bitmap): ByteArray {
        val limit = 1600
        val scale = maxOf(bitmap.width, bitmap.height) / limit.toFloat()
        val target = if (scale > 1f) {
            bitmap.scale(
                (bitmap.width / scale).toInt().coerceAtLeast(1),
                (bitmap.height / scale).toInt().coerceAtLeast(1)
            )
        } else bitmap
        return try {
            ByteArrayOutputStream().use { out ->
                check(target.compress(Bitmap.CompressFormat.JPEG, 85, out))
                out.toByteArray()
            }
        } finally {
            if (target !== bitmap) target.recycle()
        }
    }

    private suspend fun postJson(endpoint: String, apiKey: String, jsonBody: String, readTimeoutMs: Int): String {
        currentCoroutineContext().ensureActive()
        val conn = (URL(endpoint).openConnection() as? HttpsURLConnection)
            ?: throw IOException("仅支持 HTTPS 视觉模型接口")
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = readTimeoutMs
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16384)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > 2 * 1024 * 1024) throw IOException("响应过大")
                    out.write(buf, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching {
                    val err = JSONObject(text).optJSONObject("error")
                    err?.optString("message").orEmpty().ifBlank { JSONObject(text).optString("message") }
                }.getOrDefault("")
                throw IOException(if (msg.isNotBlank()) "HTTP $code: ${msg.take(120)}" else "HTTP $code")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    internal fun extractContent(body: String): String {
        val root = JSONObject(body)
        val choice = root.optJSONArray("choices")?.optJSONObject(0) ?: return ""
        val message = choice.optJSONObject("message") ?: return ""
        val raw = message.opt("content") ?: return ""
        return when (raw) {
            is String -> raw.trim()
            is JSONArray -> buildString {
                for (i in 0 until raw.length()) {
                    val part = raw.optJSONObject(i) ?: continue
                    val t = part.optString("text")
                    if (t.isNotBlank()) append(t)
                }
            }.trim()
            else -> raw.toString().trim()
        }
    }

    internal fun parseResponse(
        body: String,
        priceOnly: Boolean = false,
        today: LocalDate = LocalDate.now()
    ): List<VisionItem> {
        val content = extractContent(body).ifBlank { body.trim() }
        val jsonText = extractJsonBlock(content) ?: return emptyList()
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
        val array = root.optJSONArray("items") ?: JSONArray().put(root)
        val results = mutableListOf<VisionItem>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            parseItem(item, priceOnly, today)?.let(results::add)
        }
        return results
    }

    private fun extractJsonBlock(text: String): String? {
        val fenced = FENCE.find(text)?.groupValues?.get(1)?.trim()
        val candidate = fenced ?: text.trim()
        val start = candidate.indexOf('{')
        val end = candidate.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return candidate.substring(start, end + 1)
    }

    private fun parseItem(o: JSONObject, priceOnly: Boolean, today: LocalDate): VisionItem? {
        val rawTitle = cleanString(o.optString("title")).take(500)
        val rawCity = cleanString(o.optString("city")).removeSuffix("市").take(40)
        val prefix = CITY_PREFIX.find(rawTitle)
        val city = rawCity.ifBlank { prefix?.groupValues?.get(1)?.removeSuffix("市").orEmpty() }
        val title = if (prefix != null && (city.isBlank() || prefix.groupValues[1].removeSuffix("市") == city)) {
            rawTitle.removePrefix(prefix.value).trim()
        } else rawTitle
        val artist = cleanString(o.optString("artist")).take(500)
        val venue = cleanString(o.optString("venue")).take(160)
        val dateText = cleanString(o.optString("date")).ifBlank { cleanString(o.optString("dateText")) }.take(80)
        val face = cleanPriceText(o.optString("facePrice").ifBlank { o.optString("priceText") })
        val paid = cleanAmount(o.optString("paidPrice").ifBlank { o.optString("actualPrice") })
        val seat = cleanString(o.optString("seat")).take(120)
        val refunded = o.optBoolean("refunded", false)

        if (priceOnly) {
            val combined = listOf(face, paid).filter(String::isNotBlank).distinct().joinToString(" / ")
            if (combined.isBlank()) return null
            return VisionItem(
                Parsed("售卖票价", priceText = combined, paidPrice = paid),
                refunded = refunded
            )
        }
        if (title.isBlank()) return null
        val rawCategory = cleanString(o.optString("category"))
        val category = rawCategory.takeIf { it in categories } ?: TicketText.inferCategory(title)
        val day = Parsed(title, dateText = dateText).day
        val rawStatus = cleanString(o.optString("status"))
        val status = when {
            rawStatus in statuses(false) -> rawStatus
            (paid.isNotBlank() || seat.isNotBlank()) && day != null -> if (day.isBefore(today)) "已看" else "待看"
            else -> ""
        }
        val parsed = Parsed(
            title = title,
            artist = artist,
            city = city,
            venue = venue,
            dateText = dateText,
            priceText = face,
            paidPrice = paid,
            seat = seat,
            status = status,
            category = category
        )
        return VisionItem(parsed, refunded = refunded, note = if (refunded) "已退款/关闭" else "")
    }

    private fun cleanString(s: String): String {
        val trimmed = s.trim()
        return if (trimmed.equals("null", true) || trimmed == "无" || trimmed == "未知") "" else trimmed
    }

    private fun cleanAmount(raw: String): String {
        val cleaned = cleanString(raw).replace(Regex("""[^\d.]"""), "")
        val bd = cleaned.toBigDecimalOrNull() ?: return ""
        return bd.stripTrailingZeros().toPlainString().takeIf(::validPrice).orEmpty()
    }

    private fun cleanPriceText(raw: String): String {
        val cleaned = cleanString(raw)
        if (cleaned.isBlank()) return ""
        val nums = TicketText.prices(cleaned)
        if (nums.isEmpty()) return ""
        return cleaned.take(240)
    }
}
