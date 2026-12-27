package com.hurleywong.liverecord

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class MaoyanOrder(
    val orderId: String,
    val projectId: String,
    val title: String,
    val city: String,
    val venue: String,
    val dateText: String,
    val totalPrice: String,
    val ticketCount: Int,
    val posterUrl: String,
    val statusCode: Int,
    val statusLabel: String,
    val seat: String = ""
) {
    val validPaid: Boolean get() =
        statusCode !in MaoyanOrderParser.INVALID_STATUSES &&
            !Regex("退款|退票|关闭|取消|超时|失败|待支付").containsMatchIn(statusLabel)

    fun toParsed(splitPerTicket: Boolean = false, today: LocalDate = LocalDate.now()): Parsed {
        val cleanTitle = cleanCityPrefix(title, city)
        val paid = computePrice(totalPrice, ticketCount, splitPerTicket)
        val face = computePrice(totalPrice, ticketCount, splitPerTicket = true).takeIf { ticketCount > 1 }.orEmpty()
        val inferredDay = Parsed(cleanTitle, dateText = dateText).day
        val status = when {
            inferredDay != null && inferredDay.isBefore(today) -> "已看"
            inferredDay != null -> "待看"
            statusCode == 5 || statusLabel.contains("已完成") -> "已看"
            else -> "待看"
        }
        return Parsed(
            title = cleanTitle,
            city = city.removeSuffix("市").trim(),
            venue = venue.trim(),
            dateText = dateText.trim(),
            image = posterUrl,
            priceText = face,
            paidPrice = paid,
            seat = seat.trim(),
            status = status,
            category = TicketText.inferCategory(cleanTitle)
        )
    }

    companion object {
        private val cityPrefix = Regex("""^[【\[]([^】\]]{1,12})[】\]]\s*""")

        private fun cleanCityPrefix(raw: String, city: String): String {
            val trimmed = raw.trim()
            val m = cityPrefix.find(trimmed) ?: return trimmed
            val tag = m.groupValues[1].removeSuffix("市")
            return if (city.isBlank() || tag == city.removeSuffix("市")) trimmed.removePrefix(m.value).trim() else trimmed
        }

        internal fun computePrice(total: String, count: Int, splitPerTicket: Boolean): String {
            val amount = total.toBigDecimalOrNull()?.takeIf { it >= BigDecimal.ZERO } ?: return ""
            val value = if (splitPerTicket && count > 1) {
                amount.divide(BigDecimal(count), 2, RoundingMode.HALF_UP)
            } else amount
            val text = value.stripTrailingZeros().toPlainString()
            return text.takeIf(::validPrice).orEmpty()
        }
    }
}

internal data class MaoyanSyncPayload(
    val loggedIn: Boolean,
    val orders: List<MaoyanOrder>,
    val error: String = ""
)

internal object MaoyanOrderParser {
    const val ORDER_LIST_URL = "https://show.maoyan.com/qqw#/order-list"

    internal val INVALID_STATUSES = setOf(1, 6, 7, 8, 10, 11, 61, 67, 68, 70, 71, 73, 74)

    private val STATUS_LABELS = mapOf(
        1 to "待支付", 2 to "支付成功", 3 to "出票中", 4 to "购买成功", 5 to "已完成",
        6 to "出票失败", 7 to "退款中", 8 to "已退款", 9 to "退款失败", 10 to "支付超时",
        11 to "交易关闭", 12 to "支付成功", 13 to "待使用", 41 to "预订成功", 42 to "预售待出票",
        43 to "待发货", 61 to "出票失败", 62 to "出票中", 63 to "已出票", 64 to "已发货",
        65 to "已收货", 66 to "已取票", 67 to "已改签", 68 to "已退票", 70 to "待支付",
        71 to "拼单关闭", 72 to "拼单中", 73 to "拼单取消", 74 to "拼单失败", 75 to "拼单中"
    )

    private val ALLOWED_HOSTS = listOf(
        "maoyan.com", "meituan.com", "meituan.net", "dianping.com",
        "dpfile.com", "pipi.cn", "sankuai.com", "geetest.com", "gtimg.cn"
    )

    private val CITY_PREFIX = Regex("""^[【\[]([^】\]]{1,12})[】\]]""")
    private val DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun allowsHost(url: String): Boolean = runCatching {
        val u = URI(url)
        u.scheme == "https" && u.userInfo == null && u.port in listOf(-1, 443) &&
            ALLOWED_HOSTS.any { u.host?.inDomain(it) == true }
    }.getOrDefault(false)

    fun allowsPoster(url: String): Boolean = Source(Platform.MAOYAN, "1").allowsImage(url)

    fun parsePayload(rawJson: String): MaoyanSyncPayload {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return MaoyanSyncPayload(true, emptyList(), "返回数据格式无效")
        val error = root.optString("error").trim()
        if (root.optBoolean("unlogin", false)) {
            return MaoyanSyncPayload(false, emptyList(), error.ifBlank { "请先登录猫眼账号" })
        }
        val list = root.optJSONArray("orders") ?: JSONArray()
        val seen = LinkedHashSet<String>()
        val orders = mutableListOf<MaoyanOrder>()
        for (i in 0 until list.length()) {
            val obj = list.optJSONObject(i) ?: continue
            val item = parseOrderObject(obj) ?: continue
            val key = item.orderId.ifBlank { "${item.title}|${item.dateText}|${item.venue}" }
            if (seen.add(key)) orders += item
        }
        return MaoyanSyncPayload(true, orders, error)
    }

    internal fun parseOrderObject(o: JSONObject): MaoyanOrder? {
        if (o.optBoolean("couponPackageOrder", false)) return null
        val title = firstNonBlank(
            o.optString("performanceName"),
            o.optString("projectName"),
            o.optString("projectShortName"),
            o.optString("name"),
            o.optString("title")
        )
        if (title.isBlank()) return null
        val city = firstNonBlank(
            o.optString("dpCityName"),
            o.optString("cityName"),
            CITY_PREFIX.find(title)?.groupValues?.get(1).orEmpty(),
            o.optString("address").substringBefore(' ').takeIf { it.length in 2..6 }.orEmpty()
        ).removeSuffix("市").trim()
        val venue = firstNonBlank(
            o.optString("shopName"),
            o.optString("venueName"),
            o.optString("address").substringAfter(' ', "").trim()
        )
        val dateText = formatOrderDate(o)
        val rawPrice = when {
            o.has("totalPrice") && !o.isNull("totalPrice") -> normalizeAmount(o.opt("totalPrice")?.toString().orEmpty())
            o.has("paymentAmount") && !o.isNull("paymentAmount") -> normalizeAmount(o.opt("paymentAmount")?.toString().orEmpty())
            o.has("actualPrice") && !o.isNull("actualPrice") -> normalizeAmount(o.opt("actualPrice")?.toString().orEmpty())
            else -> ""
        }
        val count = listOf(
            o.optInt("ticketCount", 0),
            o.optInt("salesPlanCount", 0),
            o.optInt("totalCounts", 0),
            o.optInt("count", 0)
        ).firstOrNull { it > 0 } ?: 1
        val rawPoster = firstNonBlank(
            o.optString("postUrl"),
            o.optString("posterUrl"),
            o.optString("imgUrl")
        ).let { if (it.startsWith("//")) "https:$it" else it }
            .replace(Regex("""@\d+w_\d+h.*$"""), "")
            .replace(Regex("""\?imageMogr2/.*$"""), "")
        val poster = rawPoster.takeIf(::allowsPoster).orEmpty()
        val statusCode = o.optInt("statusForList", o.optInt("status", 0))
        val statusLabel = firstNonBlank(
            o.optString("statusDesc"),
            o.optString("statusText"),
            STATUS_LABELS[statusCode].orEmpty()
        )
        val seat = firstNonBlank(o.optString("seat"), o.optString("seatInfo"), o.optString("seatName"))
        return MaoyanOrder(
            orderId = o.optString("orderId").ifBlank { o.optLong("orderId", 0L).takeIf { it > 0L }?.toString().orEmpty() },
            projectId = o.optString("projectId").ifBlank { o.optString("performanceId") },
            title = title,
            city = city,
            venue = venue,
            dateText = dateText,
            totalPrice = rawPrice,
            ticketCount = count,
            posterUrl = poster,
            statusCode = statusCode,
            statusLabel = statusLabel,
            seat = seat
        )
    }

    private fun formatOrderDate(o: JSONObject): String {
        val d = o.optString("startTimeDateFormatted").trim()
        val t = o.optString("startTimeTimeFormatted").trim()
        if (d.isNotBlank()) return listOf(d, t).filter(String::isNotBlank).joinToString(" ")
        val direct = firstNonBlank(o.optString("showtime"), o.optString("dateText"), o.optString("showTime"))
        if (direct.isNotBlank()) return direct
        val ms = listOf(o.optLong("startTime", 0L), o.optLong("showStartTime", 0L)).firstOrNull { it > 1_000_000_000_000L }
        if (ms != null) {
            return runCatching {
                Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDateTime().format(DATE_FMT)
            }.getOrDefault("")
        }
        return ""
    }

    private fun normalizeAmount(raw: String): String {
        val cleaned = raw.replace(Regex("""[^\d.]"""), "")
        val bd = cleaned.toBigDecimalOrNull()?.takeIf { it >= BigDecimal.ZERO } ?: return ""
        return bd.stripTrailingZeros().toPlainString().takeIf(::validPrice).orEmpty()
    }

    private fun firstNonBlank(vararg values: String) =
        values.firstOrNull { it.isNotBlank() && it != "null" }?.trim().orEmpty()

    /**
     * Runs inside https://show.maoyan.com in same-origin context using the user's own session cookies.
     * Results are polled from window.__lrMaoyanSync without exposing any Android JS bridge.
     */
    const val FETCH_ORDERS_JS = """(function(){
      if(window.__lrMaoyanSync && window.__lrMaoyanSync.state === 'loading') return 'loading';
      window.__lrMaoyanSync = { state: 'loading', payload: null };
      (async function(){
        try {
          if(!/maoyan\.com$/i.test(location.hostname) || location.hostname === 'passport.maoyan.com') {
            window.__lrMaoyanSync = { state: 'done', payload: JSON.stringify({ unlogin: true, orders: [], error: '请先完成猫眼登录并进入订单列表' }) };
            return;
          }
          const all = [];
          const seen = new Set();
          let cursor = Date.now();
          let unlogin = false;
          for(let page = 1; page <= 20; page++) {
            const url = '/maoyansh/myshow/ajax/tx/order/list?needCouponPackageOrder=true&startCreateTime=' + cursor + '&pageNo=' + page + '&pageSize=20&orderIdList=';
            const resp = await fetch(url, { credentials: 'include', headers: { 'Accept': 'application/json' } });
            if(resp.status === 401 || resp.status === 403) { unlogin = true; break; }
            const text = await resp.text();
            let json = null;
            try { json = JSON.parse(text); } catch(_) { break; }
            if(!json || json.code === 401 || json.code === 1001 || json.code === 1002 || /登录/.test(json.msg || '')) {
              if(page === 1 && all.length === 0) { unlogin = true; }
              break;
            }
            const rows = Array.isArray(json.data) ? json.data : (json.data && (json.data.orderList || json.data.list || json.data.orders)) || [];
            if(!Array.isArray(rows) || rows.length === 0) break;
            let added = 0;
            for(const row of rows) {
              const id = String(row.orderId || row.myOrderId || (row.performanceName || row.projectName || '') + '|' + (row.startTimeDateFormatted || ''));
              if(!seen.has(id)) { seen.add(id); all.push(row); added++; }
            }
            const last = rows[rows.length - 1];
            const nextCursor = last && last.createTime ? last.createTime : 0;
            if(!nextCursor || nextCursor === cursor || rows.length < 20 || added === 0) break;
            cursor = nextCursor;
          }
          if(all.length === 0 && !unlogin) {
            const cards = document.querySelectorAll('.order-item, [class*="order-item"], [class*="orderItem"]');
            cards.forEach((card, idx) => {
              const name = (card.querySelector('.main-title, .title, [class*="title"], [class*="name"]') || {}).innerText || '';
              const time = (card.querySelector('.show-time, [class*="time"]') || {}).innerText || '';
              const addr = (card.querySelector('.show-address, [class*="address"], [class*="venue"]') || {}).innerText || '';
              const price = (card.querySelector('.price-total-price, [class*="price"]') || {}).innerText || '';
              const status = (card.querySelector('.status, [class*="status"]') || {}).innerText || '';
              const img = (card.querySelector('img.main-img, img') || {}).src || '';
              if(name.trim()) {
                all.push({ orderId: 'dom-' + idx, performanceName: name.trim(), showtime: time.trim(), address: addr.trim(), totalPrice: price.trim(), statusDesc: status.trim(), postUrl: img });
              }
            });
          }
          window.__lrMaoyanSync = { state: 'done', payload: JSON.stringify({ unlogin: unlogin, orders: all }) };
        } catch(e) {
          window.__lrMaoyanSync = { state: 'done', payload: JSON.stringify({ unlogin: false, orders: [], error: String(e && e.message || e) }) };
        }
      })();
      return 'started';
    })()"""
}

internal object ImportDuplicate {
    private val strip = Regex("""[【】\[\]（）()《》「」『』·—\-—,:：、，。\s]+""")

    private fun norm(s: String) = s.lowercase().replace(strip, "")

    fun matches(existing: List<Entry>, candidate: Parsed): Boolean {
        val day = candidate.day ?: return false
        val target = norm(candidate.title)
        val venue = norm(candidate.venue)
        val city = candidate.city.removeSuffix("市").trim()
        if (target.isEmpty()) return false
        return existing.any { e ->
            if (e.album || e.date?.toLocalDate() != day) return@any false
            val t = norm(e.title)
            val sameTitle = t == target || (minOf(t.length, target.length) >= 4 && (t.contains(target) || target.contains(t)))
            val samePlace = city.isNotEmpty() && e.city.removeSuffix("市") == city &&
                (venue.isEmpty() || norm(e.venue).let { v -> v.isEmpty() || v == venue || v.contains(venue) || venue.contains(v) })
            sameTitle || (samePlace && overlapRatio(t, target) >= 0.45)
        }
    }

    internal fun overlapRatio(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val sa = a.toSet()
        val sb = b.toSet()
        return sa.intersect(sb).size.toDouble() / minOf(sa.size, sb.size).coerceAtLeast(1)
    }
}

