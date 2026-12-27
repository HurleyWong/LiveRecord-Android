package com.hurleywong.liverecord

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume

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

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MaoyanOrdersScreen(vm: Journal, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageTitle by remember { mutableStateOf("同步猫眼订单") }
    var pageProgress by remember { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf(false) }
    var statusTip by remember { mutableStateOf("请登录猫眼账号，看到订单列表后点「读取全部历史订单」。") }
    var orders by remember { mutableStateOf<List<MaoyanOrder>?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var splitPerTicket by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importProgress by remember { mutableStateOf("") }
    val today = remember { LocalDate.now() }
    val existing = remember(vm.entries) { vm.entries.filter { !it.album } }

    fun clearMaoyanSession(reload: Boolean) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        if (reload) webView?.loadUrl(MaoyanOrderParser.ORDER_LIST_URL)
        vm.notifyUser("已清除猫眼本机登录状态")
    }

    fun readOrders() {
        val view = webView ?: return
        if (reading) return
        reading = true
        statusTip = "正在分页读取猫眼历史订单…"
        scope.launch {
            try {
                suspendCancellableCoroutine<String?> { cont ->
                    view.evaluateJavascript(MaoyanOrderParser.FETCH_ORDERS_JS) { cont.resume(it) }
                }
                var payloadJson: String? = null
                repeat(60) {
                    delay(400)
                    val raw = suspendCancellableCoroutine<String?> { cont ->
                        view.evaluateJavascript("(function(){return window.__lrMaoyanSync && window.__lrMaoyanSync.state==='done' ? window.__lrMaoyanSync.payload : null;})()") {
                            cont.resume(it)
                        }
                    }
                    if (!raw.isNullOrBlank() && raw != "null") {
                        payloadJson = JSONTokener(raw).nextValue() as? String
                        return@repeat
                    }
                }
                if (payloadJson == null) {
                    statusTip = "读取超时，请确认已登录猫眼并停留在订单列表页后重试。"
                    return@launch
                }
                val parsed = withContext(Dispatchers.Default) { MaoyanOrderParser.parsePayload(payloadJson) }
                when {
                    !parsed.loggedIn -> {
                        statusTip = parsed.error.ifBlank { "尚未检测到猫眼登录状态，请先在上方页面登录。" }
                    }
                    parsed.orders.isEmpty() -> {
                        statusTip = parsed.error.ifBlank { "未读取到演出订单。如列表中已有订单，请先向下滑动加载再试。" }
                    }
                    else -> {
                        orders = parsed.orders
                        selectedIds = parsed.orders.filter { order ->
                            order.validPaid && !ImportDuplicate.matches(existing, order.toParsed(splitPerTicket, today))
                        }.map { it.orderId }.toSet()
                        statusTip = "已读取 ${parsed.orders.size} 条猫眼订单"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                statusTip = "读取猫眼订单失败，请刷新页面后重试。"
            } finally {
                reading = false
            }
        }
    }

    fun doImport() {
        val list = orders ?: return
        val chosen = list.filter { it.orderId in selectedIds }
        if (chosen.isEmpty() || importing) return
        importing = true
        scope.launch {
            try {
                val candidates = chosen.map { order ->
                    ImportCandidate(
                        data = order.toParsed(splitPerTicket, today),
                        imageUrl = order.posterUrl,
                        sourceLabel = "猫眼订单",
                        tag = order.statusLabel,
                        duplicate = false,
                        defaultSelected = true
                    )
                }
                val count = vm.importCandidates(candidates) { done, total ->
                    importProgress = "正在下载海报并写入票夹 ($done/$total)…"
                }
                vm.notifyUser("已导入 $count 条猫眼历史订单")
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                vm.notifyUser("导入失败，请稍后重试")
            } finally {
                importing = false
                importProgress = ""
            }
        }
    }

    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Bar(if (orders != null) "选择要导入的猫眼订单" else pageTitle, back = {
            if (orders != null && !importing) orders = null else close()
        }) {
            if (orders == null) {
                Tool(Icons.Rounded.Refresh, "刷新") { webView?.reload() }
                Tool(Icons.AutoMirrored.Rounded.Logout, "清除登录") { clearMaoyanSession(reload = true) }
            } else if (!importing) {
                TextButton({ clearMaoyanSession(reload = false) }) { Text("退出猫眼") }
            }
        }
        Line(0)
        val loaded = orders
        if (loaded == null) {
            if (pageProgress in 1..99 || reading) {
                LinearProgressIndicator(
                    progress = { if (reading) 1f else pageProgress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Surface(color = colors.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                Muted(statusTip, Modifier.padding(horizontal = 14.dp, vertical = 9.dp), lines = 3)
            }
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            userAgentString = "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        }
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                pageProgress = newProgress
                            }
                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) pageTitle = "猫眼 · ${title.take(12)}"
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val u = request.url.toString()
                                // Block custom app schemes (maoyan://, imeituan://, intent://) and untrusted hosts.
                                return !MaoyanOrderParser.allowsHost(u)
                            }
                        }
                        webView = this
                        loadUrl(MaoyanOrderParser.ORDER_LIST_URL)
                    }
                },
                onRelease = { view ->
                    if (webView === view) webView = null
                    view.stopLoading()
                    view.destroy()
                }
            )
            Line(0)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { webView?.loadUrl(MaoyanOrderParser.ORDER_LIST_URL) },
                    enabled = !reading
                ) { Text("订单页") }
                Button(
                    onClick = ::readOrders,
                    enabled = !reading,
                    modifier = Modifier.weight(1f),
                    shape = bubble
                ) {
                    if (reading) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.onPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("读取中…")
                    } else {
                        Icon(Icons.Rounded.CloudDownload, null, Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("读取全部历史订单")
                    }
                }
            }
        } else {
            val dupIds = remember(loaded, existing, splitPerTicket) {
                loaded.filter { ImportDuplicate.matches(existing, it.toParsed(splitPerTicket, today)) }
                    .map { it.orderId }.toSet()
            }
            Column(Modifier.weight(1f).background(colors.background).verticalScroll(rememberScrollState())
                .padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Block {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("共读取 ${loaded.size} 条订单，已选 ${selectedIds.size} 条", fontWeight = FontWeight.SemiBold)
                        Muted("已自动过滤未支付/已退款订单及票夹中疑似重复的场次，你也可以手动勾选。", lines = 3)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("多张票按单张均摊实付", Modifier.weight(1f), fontSize = 14.sp)
                            Switch(splitPerTicket, { splitPerTicket = it }, enabled = !importing)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton({
                                selectedIds = loaded.filter { it.validPaid && it.orderId !in dupIds }.map { it.orderId }.toSet()
                            }, enabled = !importing) { Text("仅选有效新订单") }
                            TextButton({
                                selectedIds = loaded.map { it.orderId }.toSet()
                            }, enabled = !importing) { Text("全选") }
                            TextButton({ selectedIds = emptySet() }, enabled = !importing) { Text("全不选") }
                        }
                    }
                }
                if (importing) {
                    Block {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(importProgress.ifBlank { "正在导入…" })
                        }
                    }
                }
                Block("订单列表") {
                    loaded.forEachIndexed { idx, order ->
                        val parsed = order.toParsed(splitPerTicket, today)
                        val checked = order.orderId in selectedIds
                        val dup = order.orderId in dupIds
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !importing) {
                                selectedIds = if (checked) selectedIds - order.orderId else selectedIds + order.orderId
                            }.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(parsed.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                val place = listOf(parsed.city, parsed.venue).filter(String::isNotBlank).joinToString(" · ")
                                if (place.isNotBlank()) Muted(place, lines = 2)
                                val meta = buildList {
                                    if (parsed.dateText.isNotBlank()) add(parsed.dateText)
                                    if (parsed.paidPrice.isNotBlank()) {
                                        val countNote = if (order.ticketCount > 1) "（${order.ticketCount}张）" else ""
                                        add("实付 ¥${parsed.paidPrice}$countNote")
                                    }
                                }.joinToString("  ·  ")
                                if (meta.isNotBlank()) Muted(meta, lines = 2)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (order.statusLabel.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = (if (order.validPaid) colors.primary else colors.error).copy(.12f)
                                        ) {
                                            Text(
                                                order.statusLabel,
                                                Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                fontSize = 11.sp,
                                                color = if (order.validPaid) colors.primary else colors.error
                                            )
                                        }
                                    }
                                    if (dup) {
                                        Surface(shape = RoundedCornerShape(6.dp), color = colors.surfaceVariant) {
                                            Text("票夹已有", Modifier.padding(horizontal = 7.dp, vertical = 2.dp), fontSize = 11.sp, color = colors.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                        if (idx < loaded.lastIndex) Line(14)
                    }
                }
            }
            Line(0)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton({ orders = null }, enabled = !importing) { Text("返回网页") }
                Button(
                    onClick = ::doImport,
                    enabled = selectedIds.isNotEmpty() && !importing,
                    modifier = Modifier.weight(1f),
                    shape = bubble
                ) { Text("导入已选 (${selectedIds.size})") }
            }
        }
    }
}
