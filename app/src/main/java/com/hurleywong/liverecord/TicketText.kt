package com.hurleywong.liverecord

import java.time.LocalDate

/** Fields visible on a ticket/order page, also usable with text copied from a mini program. */
internal object TicketText {
    private val mini = Regex("""#小程序://(纷玩岛|缤玩岛|猫眼[^\s/]{0,24})/[A-Za-z0-9_-]+""")
    private val prefix = Regex("""^[【\[]([^】\]]{1,15})[】\]]""")
    internal val date = Regex("""\d{4}[年./-]\d{1,2}[月./-]\d{1,2}""")
    private val amount = Regex("""(?<![\d.])\d{1,9}(?:\.\d{1,2})?(?![\d.])""")
    private val priceLine = Regex("""^(?:[¥￥]\s*)?\d[\d.,，、/ ¥￥~至起元～—–-]*$""")
    private val venueName = Regex(
        """体育场|体育馆|体育中心|体育公园|文化体育中心|奥林匹克|奥体中心|大剧院|剧院|剧场|剧团|音乐厅|音乐广场|展览馆|会展中心|博览中心|国际博览|艺术中心|文化中心|文化广场|综艺馆|大舞台|演艺中心|演艺馆|梅赛德斯|东方体育|工人体育|国家体育|红磡|红馆|小巨蛋|银河综艺|大莲花|鸟巢|春茧|公园|live\s*house|livehouse|arena|stadium|mao|omni|疆进酒|育音堂|响现场|声音共和|太空间|福浪|瓦肆|万代南梦宫|摩登天空""",
        RegexOption.IGNORE_CASE
    )
    private val pricePrefix = Regex("""^(?:票价|价格|票面价格|票面价|票档|档位|单价|看台|内场|站票|座票|VIP)\s*[:：]?\s*""", RegexOption.IGNORE_CASE)
    private val priceSuffix = Regex("""\s*(?:[(（]?(?:缺货登记|缺货|已售罄|售罄|余票不足|无票)[)）]?|[x×*]\s*\d+\s*张?|\d+\s*张)$""", RegexOption.IGNORE_CASE)
    private val priceRange = Regex("""\d{2,5}(?:\.00)?\s*[-~至～—–]\s*\d{2,5}(?:\.00)?""")
    private val dateNoise = Regex("""开售|预售|开票|抢票|下单|支付|付款|创建|出票|退款|退票|有效期|截至|截止""")
    private val paidLabel = Regex("""(?:实付款|实付金额|实付|支付金额|已支付|订单总额|订单总价|合计|共支付)\s*[:：]?\s*[¥￥]?\s*(\d{1,7}(?:\.\d{1,2})?)""")
    private val paidNoise = Regex("""优惠|立减|满减|抵扣|折扣|运费|快递""")
    private val seatLabel = Regex("""^(?:座位号|座位信息|座位|坐席|座次)\s*[:：]?\s*(.+)""")
    private val seatPattern = Regex("""(?:(?:内场|看台|楼层|池座|楼座|包厢|VIP|VVIP|[A-Z0-9一二三四五]+区)\s*[\p{IsHan}A-Za-z0-9\-/ ]{0,18}(?:\d+\s*排|\d+\s*[座号]|区|站票|连座)|\d+\s*排\s*\d+\s*[座号])""", RegexOption.IGNORE_CASE)
    private val orderCue = Regex("""实付|订单编号|订单号|已出票|已完成|已验票|已核销|电子票|待观演|待使用|观演人|我的票夹""")
    private val doneCue = Regex("""已完成|已验票|已核销|已观演|已结束|已检票""")
    private val upcomingCue = Regex("""待观演|待使用|待开演|待出票|已出票""")
    private val knownCities = listOf(
        "北京", "上海", "广州", "深圳", "杭州", "南京", "成都", "重庆", "武汉", "西安", "苏州", "天津",
        "长沙", "郑州", "青岛", "厦门", "福州", "合肥", "宁波", "无锡", "佛山", "东莞", "珠海", "济南",
        "沈阳", "大连", "哈尔滨", "长春", "昆明", "贵阳", "南宁", "海口", "三亚", "太原", "石家庄",
        "南昌", "常州", "温州", "泉州", "嘉兴", "绍兴", "金华", "台州", "徐州", "扬州", "南通", "惠州",
        "中山", "江门", "湛江", "汕头", "呼和浩特", "乌鲁木齐", "兰州", "银川", "西宁", "拉萨",
        "香港", "澳门", "台北", "高雄", "台中"
    )

    internal fun priceIn(line: String): String? {
        if (paidNoise.containsMatchIn(line) || paidLabel.containsMatchIn(line)) return null
        val value = line.replace(pricePrefix, "").replace(priceSuffix, "").trim()
        if (!priceLine.matches(value) || date.containsMatchIn(value)) return null
        if (!pricePrefix.containsMatchIn(line) && value.none { it in "¥￥元" } && !priceRange.matches(value)) return null
        return value.takeIf { prices(it).isNotEmpty() }
    }

    internal fun isShowDateLine(line: String): Boolean =
        date.containsMatchIn(line) && !dateNoise.containsMatchIn(line)

    fun inferCategory(title: String): String = when {
        title.contains("音乐节") -> "音乐节"
        title.contains("livehouse", ignoreCase = true) || title.contains("专场") -> "Livehouse"
        title.contains("音乐剧") -> "音乐剧"
        title.contains("话剧") || title.contains("舞台剧") -> "话剧"
        title.contains("脱口秀") || title.contains("喜剧") || title.contains("单口") -> "脱口秀"
        title.contains("音乐会") || title.contains("交响") || title.contains("独奏") -> "音乐会"
        title.contains("展览") || title.contains("特展") || title.contains("艺术展") -> "展览"
        title.contains("演唱会") || title.contains("巡演") || title.contains("live", ignoreCase = true) -> "演唱会"
        else -> "演唱会"
    }

    fun platform(text: String): Platform? = mini.find(text)?.let {
        if (it.groupValues[1].startsWith("猫眼")) Platform.MAOYAN else Platform.LIVELAB
    }

    fun miniLink(text: String) = mini.find(text)?.value

    fun prices(text: String): List<String> = amount.findAll(text)
        .map { it.value.toBigDecimal().stripTrailingZeros().toPlainString() }
        .distinct().take(12).toList()

    fun event(
        name: String,
        place: String,
        time: String,
        price: String,
        artist: String = "",
        image: String = "",
        paidPrice: String = "",
        seat: String = "",
        status: String = "",
        category: String = ""
    ): Parsed {
        val parts = place.split(Regex("""\s*[|｜丨·]\s*"""), limit = 2)
        val tag = prefix.find(name)
        val city = parts.first().takeIf { parts.size == 2 && it.isNotBlank() }
            ?: tag?.groupValues?.get(1).orEmpty()
        val title = if (tag != null && tag.groupValues[1].removeSuffix("市") == city.removeSuffix("市"))
            name.removePrefix(tag.value).trim() else name
        val ticket = price.replace(Regex("""\s+"""), " ").trim().takeIf { it.length <= 240 }.orEmpty()
        val cleanPaid = paidPrice.trim().takeIf { it.isNotBlank() && validPrice(it) }.orEmpty()
        val cleanCat = category.takeIf { it in categories } ?: inferCategory(title)
        return Parsed(
            title = title,
            artist = artist.take(500),
            city = city.removeSuffix("市"),
            venue = parts.last().trim(),
            dateText = time.trim().take(160),
            image = image,
            priceText = ticket.takeIf(priceLine::matches).orEmpty(),
            paidPrice = cleanPaid,
            seat = seat.trim().take(120),
            status = status.takeIf { it in statuses(false) }.orEmpty(),
            category = cleanCat
        )
    }

    fun parse(text: String, priceOnly: Boolean = false, screenshot: Boolean = false, today: LocalDate = LocalDate.now()): Parsed? {
        val lines = mini.replace(text.take(8192), "").lines().map { it.trim() }
            .filter { it.isNotBlank() && !it.contains("://") }
        fun field(label: String): String? {
            val pattern = Regex("""^(?:$label)\s*[:：]\s*(.+)""")
            return lines.firstNotNullOfOrNull { pattern.matchEntire(it)?.groupValues?.get(1)?.trim() }
        }
        val paid = lines.firstNotNullOfOrNull { line ->
            if (paidNoise.containsMatchIn(line)) null
            else paidLabel.find(line)?.groupValues?.get(1)?.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString()
        }.orEmpty()
        val offers = lines.mapNotNull(::priceIn).distinct()
        val price = if (priceOnly) {
            (offers + listOfNotNull(paid.takeIf(String::isNotBlank))).distinct().take(12).joinToString(" / ")
        } else offers.firstOrNull().orEmpty()
        if (priceOnly) return if (price.isEmpty()) null else event("售卖票价", "", "", price, paidPrice = paid)

        val time = field("演出时间|演出日期|观演时间|场次|时间|日期")
            ?.takeIf { date.containsMatchIn(it) }
            ?: lines.firstOrNull(::isShowDateLine).orEmpty()
        val timeIndex = lines.indexOfFirst { it == time || (time.isNotBlank() && it.contains(time)) }
        val location = lines.drop((timeIndex + 1).coerceAtLeast(0)).take(8)
        val place = field("场馆|演出场馆|地点|演出地点")
            ?: lines.firstOrNull { it.matches(Regex("""[\p{IsHan} ]{2,10}[|｜丨].{2,64}""")) }
            ?: location.firstOrNull { it.length in 3..64 && !it.startsWith("演出名称") && venueName.containsMatchIn(it) }
            ?: lines.firstOrNull { it != time && it.length in 3..64 && !it.startsWith("演出名称") && venueName.containsMatchIn(it) }.orEmpty()
        val name = field("演出名称|名称|项目名称")
            ?: lines.firstOrNull {
                it != time && it != place && !orderCue.matches(it) &&
                    (it.contains("演唱会") || it.contains("音乐节") || it.contains("巡演") ||
                        it.contains("音乐会") || it.contains("话剧") || it.contains("音乐剧") ||
                        it.contains("脱口秀") || prefix.containsMatchIn(it))
            } ?: return null
        val seat = field("座位号|座位信息|座位|坐席|座次")
            ?: lines.firstNotNullOfOrNull { line ->
                if (line == name || line == time || line == place || line.startsWith("演出名称")) null
                else seatLabel.matchEntire(line)?.groupValues?.get(1)?.trim()
                    ?: seatPattern.find(line)?.value?.takeIf { line.length <= 48 && !date.containsMatchIn(line) }
            }.orEmpty()
        val city = field("城市|观演城市")
            ?: prefix.find(name)?.groupValues?.get(1)
            ?: cityFromAddress(lines, place)
            ?: Regex("""(?:演唱会|巡演|音乐节|[-—· ]+)([\p{IsHan}]{2,5})站$""").find(name)?.groupValues?.get(1)
            ?: knownCities.firstOrNull { place.startsWith(it) || name.contains("【$it】") || name.contains("${it}站") }
        val address = if (city != null && place.none { it in "|｜丨·" }) "$city | $place" else place
        val isOrder = screenshot && (paid.isNotBlank() || seat.isNotBlank() || lines.any { orderCue.containsMatchIn(it) })
        val rawStatus = field("状态|订单状态").orEmpty()
        val draftDay = Parsed(name, dateText = time).day
        val status = when {
            rawStatus in statuses(false) -> rawStatus
            isOrder && (lines.any { doneCue.containsMatchIn(it) } || (draftDay != null && draftDay.isBefore(today))) -> "已看"
            isOrder && (lines.any { upcomingCue.containsMatchIn(it) } || draftDay != null) -> "待看"
            else -> ""
        }
        val data = event(
            name = name,
            place = address,
            time = time,
            price = price,
            artist = field("艺人|演员|阵容").orEmpty(),
            paidPrice = paid,
            seat = seat,
            status = status
        )
        if (data.title.length !in 1..500) return null
        if (!screenshot && (place.isBlank() || data.day == null)) return null
        return data.takeIf { it.day != null || it.venue.isNotBlank() || it.priceText.isNotBlank() || it.paidPrice.isNotBlank() }
    }

    private fun cityFromAddress(lines: List<String>, place: String): String? {
        val i = lines.indexOf(place)
        if (i < 0) return null
        val address = lines.getOrNull(i + 1) ?: return null
        return Regex("""^([\p{IsHan}]{2,6}?)市(?:[\p{IsHan}]|$)|^([\p{IsHan}]{2,5})\s+.+(?:路|街|道|区|号)|^(北京|上海|天津|重庆|香港|澳门)""")
            .find(address)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
    }
}
