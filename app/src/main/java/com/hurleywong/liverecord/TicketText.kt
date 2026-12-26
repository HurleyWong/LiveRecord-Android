package com.hurleywong.liverecord

/** Fields visible on a ticket page, also usable with text copied from a mini program. */
internal object TicketText {
    private val mini = Regex("""#小程序://(纷玩岛|缤玩岛|猫眼[^\s/]{0,24})/[A-Za-z0-9_-]+""")
    private val prefix = Regex("""^【([^】]{1,15})】""")
    internal val date = Regex("""\d{4}[年./-]\d{1,2}[月./-]\d{1,2}""")
    private val amount = Regex("""(?<![\d.])\d{1,9}(?:\.\d{1,2})?(?![\d.])""")
    private val priceLine = Regex("""^(?:[¥￥]\s*)?\d[\d.,，、/ ¥￥~至起元～—–-]*$""")
    private val venueName=Regex("""体育场|体育馆|体育中心|体育公园|剧院|剧场|剧团|音乐厅|展览馆|会展中心|艺术中心|文化中心|综艺馆|大舞台|演艺中心|演艺馆|博览中心|奥体中心|公园|live\s*house|arena|stadium""",RegexOption.IGNORE_CASE)
    private val pricePrefix=Regex("""^(?:票价|价格|票面价格|票档|看台|内场|站票|座票|VIP)\s*[:：]?\s*""",RegexOption.IGNORE_CASE)
    private val priceSuffix=Regex("""\s*[(（]?(?:缺货登记|缺货|已售罄|售罄|余票不足|无票)[)）]?$""")
    private val priceRange=Regex("""\d{2,5}(?:\.00)?\s*[-~至～—–]\s*\d{2,5}(?:\.00)?""")

    internal fun priceIn(line:String):String? {
        val value=line.replace(pricePrefix,"").replace(priceSuffix,"").trim()
        if(!priceLine.matches(value) || date.containsMatchIn(value)) return null
        if(!pricePrefix.containsMatchIn(line) && value.none { it in "¥￥元" } && !priceRange.matches(value)) return null
        return value.takeIf { prices(it).isNotEmpty() }
    }

    fun platform(text:String):Platform? = mini.find(text)?.let {
        if(it.groupValues[1].startsWith("猫眼")) Platform.MAOYAN else Platform.LIVELAB
    }

    fun miniLink(text:String) = mini.find(text)?.value

    fun prices(text:String):List<String> = amount.findAll(text)
        .map { it.value.toBigDecimal().stripTrailingZeros().toPlainString() }
        .distinct().take(12).toList()

    fun event(name:String,place:String,time:String,price:String,artist:String="",image:String=""):Parsed {
        val parts=place.split(Regex("""\s*[|｜丨·]\s*"""),limit=2)
        val tag=prefix.find(name)
        val city=parts.first().takeIf { parts.size==2 && it.isNotBlank() }
            ?: tag?.groupValues?.get(1).orEmpty()
        val title=if(tag!=null && tag.groupValues[1].removeSuffix("市")==city.removeSuffix("市"))
            name.removePrefix(tag.value).trim() else name
        val ticket=price.replace(Regex("""\s+""")," ").trim().takeIf { it.length<=240 }.orEmpty()
        return Parsed(title,artist.take(500),city.removeSuffix("市"),parts.last().trim(),
            time.trim().take(160),image=image,priceText=ticket.takeIf(priceLine::matches).orEmpty())
    }

    fun parse(text:String,priceOnly:Boolean=false,screenshot:Boolean=false):Parsed? {
        val lines=mini.replace(text.take(8192),"").lines().map { it.trim() }
            .filter { it.isNotBlank() && !it.contains("://") }
        fun field(label:String):String? {
            val pattern=Regex("""^(?:$label)\s*[:：]\s*(.+)""")
            return lines.firstNotNullOfOrNull { pattern.matchEntire(it)?.groupValues?.get(1) }
        }
        val offers=lines.mapNotNull(::priceIn).distinct()
        val price=if(priceOnly) offers.take(12).joinToString(" / ") else offers.firstOrNull().orEmpty()
        if(priceOnly) return if(price.isEmpty()) null else event("售卖票价","","",price)
        val time=field("演出时间|演出日期|时间|日期")
            ?: lines.firstOrNull { date.containsMatchIn(it) && !it.contains("开售") &&
                !it.contains("预售") && !it.contains("开票") }.orEmpty()
        val location=lines.drop((lines.indexOf(time)+1).coerceAtLeast(0)).take(6)
        val place=field("场馆|演出场馆|地点|演出地点")
            ?: lines.firstOrNull { it.matches(Regex("""[\p{IsHan} ]{2,10}[|｜丨].{2,64}""")) }
            ?: location.firstOrNull { it.length in 3..60 && !it.startsWith("演出名称") && venueName.containsMatchIn(it) }.orEmpty()
        val name=field("演出名称|名称|项目名称")
            ?: lines.firstOrNull { it!=time && it!=place && (it.contains("演唱会") || it.contains("音乐节") ||
                it.contains("巡演") || prefix.containsMatchIn(it)) } ?: return null
        val city=field("城市") ?: prefix.find(name)?.groupValues?.get(1)
            ?: cityFromAddress(lines,place)
            ?: Regex("""(?:演唱会|巡演|[-—· ]+)([\p{IsHan}]{2,5})站$""").find(name)?.groupValues?.get(1)
        val address=if(city!=null && place.none { it in "|｜丨·" }) "$city | $place" else place
        val data=event(name,address,time,price,field("艺人|演员|阵容").orEmpty())
        if(data.title.length !in 1..500) return null
        if(!screenshot && (place.isBlank() || data.day==null)) return null
        return data.takeIf { it.day!=null || it.venue.isNotBlank() || it.priceText.isNotBlank() }
    }

    private fun cityFromAddress(lines:List<String>,place:String):String? {
        val i=lines.indexOf(place)
        if(i<0) return null
        val address=lines.getOrNull(i+1) ?: return null
        return Regex("""^([\p{IsHan}]{2,6}?)市(?:[\p{IsHan}]|$)|^([\p{IsHan}]{2,5})\s+.+(?:路|街|道|区|号)|^(北京|上海|天津|重庆|香港|澳门)""")
            .find(address)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
    }
}
