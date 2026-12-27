package com.hurleywong.liverecord

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlin.math.abs

internal object TicketScreenshot {
    internal data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
        val centerY get() = (top + bottom) / 2
    }

    internal data class Line(val text: String, val box: Box)

    private val PAIR_LABELS = setOf(
        "实付款", "实付金额", "实付", "支付金额", "已支付", "合计", "订单总额",
        "票面价", "票面价格", "票价", "单价", "档位",
        "座位", "座位号", "座位信息", "坐席",
        "场次", "演出时间", "观演时间", "时间", "日期",
        "场馆", "演出场馆", "地点", "演出地点", "城市", "演出名称", "艺人", "阵容", "状态", "订单状态"
    )

    private val NAV_STOPWORDS = setOf(
        "演出详情", "项目详情", "订单详情", "我的订单", "我的票夹", "电子票", "票夹",
        "猫眼演出", "纷玩岛", "猫眼", "演出", "详情", "分享", "返回",
        "已出票", "已完成", "已验票", "已核销", "待观演", "待使用", "待出票",
        "购买成功", "支付成功", "申请开票", "查看电子票", "退票说明", "联系客服"
    )

    // Blocking call for the IO dispatcher. The Chinese model is bundled with the APK.
    fun recognize(bitmap: Bitmap): String {
        val reader = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            val page = Tasks.await(reader.process(InputImage.fromBitmap(bitmap, 0)))
            val lines = page.textBlocks.flatMap { block ->
                block.lines.mapNotNull { line ->
                    line.boundingBox?.let { r -> Line(clean(line.text), Box(r.left, r.top, r.right, r.bottom)) }
                }
            }.filter { it.text.isNotBlank() }.sortedWith(compareBy({ it.box.centerY }, { it.box.left }))
            return details(lines, bitmap.width)
        } finally {
            reader.close()
        }
    }

    internal fun clean(text: String) = text.trim()
        .replace(Regex("""^[yY￥]\s*(?=\d)"""), "¥")
        .replace("休育馆", "体育馆")
        .replace("休育场", "体育场")
        .replace("体肓", "体育")
        .replace("演明会", "演唱会")
        .replace("巡回演唱合", "巡回演唱会")
        .replace(Regex("""(?<=\d)\s*([.:：/-])\s*(?=\d)"""), "$1")
        .trimEnd('>', '〉', ' ')

    internal fun details(rawLines: List<Line>, width: Int): String {
        val lines = mergeSameRowPairs(rawLines, width)
        val date = lines.firstOrNull { TicketText.isShowDateLine(it.text) }
        // Use the price closest to the show date, ignoring prominent numbers on the poster.
        val offers = lines.filter { TicketText.priceIn(it.text) != null }
        val offer = if (date == null) offers.firstOrNull() else offers.minByOrNull {
            abs(it.box.centerY - date.box.centerY)
        }
        val anchor = listOfNotNull(offer, date).minByOrNull { it.box.top }
        val title = anchor?.let { titleAbove(it, lines, width) }.orEmpty()
        val rows = lines.mapIndexed { index, line ->
            val next = lines.getOrNull(index + 1)
            if (line == date && next != null && !line.text.contains(':') && !line.text.contains('：') &&
                next.text.matches(Regex("""(?:周[一二三四五六日天]\s*)?\d{1,2}[:：]\d{2}""")) &&
                next.box.top - line.box.bottom < width / 12
            ) {
                line.text + " " + next.text
            } else if (line.text in listOf("¥", "￥", "Y", "y") && next != null &&
                next.box.top - line.box.bottom < width / 14
            ) {
                "¥" + next.text
            } else if (line.text.length in 2..6 && next != null && next.box.left > line.box.right &&
                abs(next.box.centerY - line.box.centerY) < maxOf(line.box.height, next.box.height) / 2 &&
                line.text.all { it in '\u4e00'..'\u9fff' } && next.text.contains(Regex("馆|场|院|中心|公园"))
            ) {
                line.text + "|" + next.text
            } else line.text
        }
        return buildList {
            if (title.isNotBlank()) add("演出名称：$title")
            if (offer != null) add(offer.text)
            addAll(rows)
        }.joinToString("\n").take(8192)
    }

    /** Merge horizontal label + value pairs (e.g. "实付款" on left and "¥580.00" on right). */
    private fun mergeSameRowPairs(lines: List<Line>, width: Int): List<Line> {
        val sorted = lines.sortedWith(compareBy({ it.box.centerY }, { it.box.left }))
        val consumed = BooleanArray(sorted.size)
        val merged = mutableListOf<Line>()
        for (i in sorted.indices) {
            if (consumed[i]) continue
            val a = sorted[i]
            val key = a.text.trimEnd(':', '：', ' ')
            if (key in PAIR_LABELS) {
                val j = sorted.indices.firstOrNull { idx ->
                    idx != i && !consumed[idx] &&
                        sorted[idx].box.left > a.box.right - width / 40 &&
                        abs(sorted[idx].box.centerY - a.box.centerY) <=
                        maxOf(a.box.height, sorted[idx].box.height).coerceAtLeast(16) * 0.7f
                }
                if (j != null) {
                    val b = sorted[j]
                    consumed[j] = true
                    val union = Box(
                        minOf(a.box.left, b.box.left),
                        minOf(a.box.top, b.box.top),
                        maxOf(a.box.right, b.box.right),
                        maxOf(a.box.bottom, b.box.bottom)
                    )
                    merged += Line("$key：${b.text}", union)
                    continue
                }
            }
            merged += a
        }
        return merged.sortedBy { it.box.centerY }
    }

    // Both ticket apps wrap names into 2–3 lines to the right of a poster, or full-width on order pages.
    private fun titleAbove(anchor: Line, lines: List<Line>, width: Int): String {
        val rightColumn = anchor.box.left > width * 0.24f
        val parts = mutableListOf<String>()
        var top = anchor.box.top
        for (line in lines.asReversed()) {
            val box = line.box
            if (box.bottom > top + 6) continue
            if (rightColumn) {
                // Ignore text rendered inside the small left-hand poster thumbnail.
                if (box.right < anchor.box.left - width / 20) continue
                if (abs(box.left - anchor.box.left) > width / 6) continue
            } else {
                // Full-width order or e-ticket page: skip tiny poster captions far left if another column exists.
                if (box.width < width * 0.18f && box.right < width * 0.34f && parts.isNotEmpty()) continue
            }
            val maxGap = width / (if (parts.isEmpty()) 3 else 11)
            if (top - box.bottom > maxGap) break
            if (box.height < anchor.box.height * 0.62 || line.text.length < 2) continue
            if (line.text.contains("://") || TicketText.priceIn(line.text) != null ||
                TicketText.date.containsMatchIn(line.text) ||
                line.text in NAV_STOPWORDS ||
                line.text.matches(Regex("""^\d{1,2}[:：]\d{2}$"""))
            ) break
            parts.add(0, line.text)
            top = box.top
            if (parts.size == 4 || line.text.startsWith("【")) break
        }
        return parts.joinToString(" ").replace(Regex("""(?<=[\p{IsHan}])\s+(?=[\p{IsHan}])"""), "")
    }
}
