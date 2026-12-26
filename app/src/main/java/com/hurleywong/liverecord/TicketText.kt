package com.hurleywong.liverecord

/** Fields visible on a ticket page, also usable with text copied from a mini program. */
internal object TicketText {
    private val mini = Regex("""#小程序://(纷玩岛|缤玩岛|猫眼[^\s/]*)/\S+""")
    private val prefix = Regex("""^【([^】]{1,15})】""")
    private val date = Regex("""\d{4}[年./-]\d{1,2}[月./-]\d{1,2}""")
    private val amount = Regex("""(?<![\d.])\d{1,9}(?:\.\d{1,2})?(?![\d.])""")
    private val priceLine = Regex("""^(?:[¥￥]\s*)?\d[\d.,，、/ ¥￥~至起元～—-]*$""")

    fun platform(text:String):Platform? = mini.find(text)?.let {
        if(it.groupValues[1].startsWith("猫眼")) Platform.MAOYAN else Platform.LIVELAB
    }

    fun miniLink(text:String) = mini.find(text)?.value

    fun prices(text:String):List<String> = amount.findAll(text)
        .map { it.value.toBigDecimal().stripTrailingZeros().toPlainString() }
        .distinct().take(12).toList()

    fun event(name:String,place:String,time:String,price:String,artist:String="",image:String=""):Parsed {
        val parts=place.split(Regex("""\s*[|｜·]\s*"""),limit=2)
        val tag=prefix.find(name)
        val city=parts.first().takeIf { parts.size==2 && it.isNotBlank() }
            ?: tag?.groupValues?.get(1).orEmpty()
        val title=if(tag!=null && tag.groupValues[1].removeSuffix("市")==city.removeSuffix("市"))
            name.removePrefix(tag.value).trim() else name
        val ticket=price.replace(Regex("""\s+""")," ").trim().take(96)
        return Parsed(title,artist.take(500),city.removeSuffix("市"),parts.last().trim(),
            time.trim().take(160),image=image,priceText=ticket.takeIf(priceLine::matches).orEmpty())
    }

    fun parse(text:String,priceOnly:Boolean=false):Parsed? {
        val lines=mini.replace(text.take(8192),"").lines().map { it.trim() }
            .filter { it.isNotBlank() && !it.contains("://") }
        fun field(label:String):String? {
            val pattern=Regex("""^(?:$label)\s*[:：]\s*(.+)""")
            return lines.firstNotNullOfOrNull { pattern.matchEntire(it)?.groupValues?.get(1) }
        }
        val price=field("票价|价格|票面价格|票档")
            ?: lines.firstOrNull { priceLine.matches(it) && it.any { c->c in "¥￥元" } }.orEmpty()
        if(priceOnly && priceLine.matches(price)) return event("复制的票价","","",price)
        val time=field("演出时间|演出日期|时间|日期")
            ?: lines.firstOrNull { date.containsMatchIn(it) && !it.contains("开售") && !it.contains("预售") } ?: return null
        if(!date.containsMatchIn(time)) return null
        val place=field("场馆|演出场馆|地点|演出地点")
            ?: lines.firstOrNull { it.contains('|') || it.contains('｜') } ?: return null
        val name=field("演出名称|名称|项目名称")
            ?: lines.firstOrNull { it!=time && it!=place && (it.contains("演唱会") || it.contains("音乐节") ||
                it.contains("巡演") || prefix.containsMatchIn(it)) }
            ?: return null
        val city=field("城市")
        val address=if(city!=null && !place.contains('|') && !place.contains('｜')) "$city | $place" else place
        return event(name,address,time,price,field("艺人|演员|阵容").orEmpty())
            .takeIf { it.title.length in 1..500 && it.day!=null }
    }
}
