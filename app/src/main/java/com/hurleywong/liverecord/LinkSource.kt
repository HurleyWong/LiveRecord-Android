package com.hurleywong.liverecord

import java.net.URI
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalTime

enum class Platform(val label: String, val album: Boolean, val images: List<String>) {
    DAMAI("大麦",false,listOf("alicdn.com","damai.cn","damai.com.cn")),
    SHOW("秀动",false,listOf("showstart.com","showstart.cn")),
    LIVELAB("纷玩岛",false,listOf("livelab.com.cn")),
    MAOYAN("猫眼",false,listOf("pipi.cn","meituan.net","maoyan.com")),
    DOUBAN("豆瓣音乐",true,listOf("doubanio.com","douban.com")),
    APPLE("Apple Music",true,listOf("mzstatic.com"))
}

fun String.inDomain(domain: String) = equals(domain,true) || endsWith(".$domain",true)

data class Source(val platform: Platform, val id: String, val country: String = "cn") {
    val page get() = when(platform) {
        Platform.DAMAI -> "https://m.damai.cn/shows/item.html?itemId=$id"
        Platform.SHOW -> "https://www.showstart.com/event/$id"
        Platform.LIVELAB -> "https://m.livelab.com.cn/hppreview/pages/concert/detail?id="+
            URLEncoder.encode(id,"UTF-8")+"&type=1"
        Platform.MAOYAN -> "https://show.maoyan.com/qqw#/detail/$id"
        Platform.DOUBAN -> "https://music.douban.com/subject/$id/"
        Platform.APPLE -> "https://music.apple.com/$country/album/$id"
    }
    val mobile get() = if(platform == Platform.SHOW)
        "https://wap.showstart.com/pages/activity/detail/detail?activityId=$id" else page

    fun allowsImage(url: String): Boolean = runCatching {
        val u = URI(url)
        u.scheme == "https" && u.userInfo == null && u.port in listOf(-1,443) &&
            platform.images.any { u.host?.inDomain(it) == true }
    }.getOrDefault(false)

    companion object {
        // Keep only the validated project ID or storefront, never the original navigation URL.
        private val links = Regex("""(?:https?|douban)://[^\s<>"'【】，。！？、（）“”「」『』《》\u200B]+""",RegexOption.IGNORE_CASE)
        private val number = Regex("""[1-9]\d{0,18}""")
        private val liveToken = Regex("""[A-Za-z0-9+/_-]{16,192}={0,2}""")
        private val maoyanDetail = Regex("""(?:qqw/|myshow/|show/)?detail/([1-9]\d{0,18})""")
        // With no target tab, choose the first recognizable detail link in the share.
        fun find(text: String, album: Boolean? = null): Source? = links.findAll(text.take(8192))
            .mapNotNull { parse(it.value.trimEnd('.',',',')',']','!',';','；','：'),automatic=album==null) }
            .firstOrNull { album == null || it.platform.album == album }

        // App shares can carry /music/{id} in the dispatch path or its URI parameter.
        // Keep only the numeric ID and always fetch the canonical music page.
        private fun doubanMusic(route: String): Source? {
            val parts = route.substringBefore('?').trim('/').split('/')
            if (parts.size != 2 || parts.first() != "music") return null
            return parts.last().takeIf(number::matches)?.let { Source(Platform.DOUBAN,it) }
        }

        private fun parse(link: String, automatic:Boolean): Source? {
            val u = runCatching { URI(link) }.getOrNull() ?: return null
            val host = u.host?.lowercase() ?: return null
            if (u.userInfo != null || u.port !in listOf(-1,443,80)) return null
            if (u.scheme.equals("douban",true)) {
                return if (host=="douban.com" && u.port == -1) doubanMusic(u.path) else null
            }
            val path = u.path.trim('/').split('/')
            fun param(key: String) = u.rawQuery.orEmpty().split('&')
                .firstOrNull { it.substringBefore('=').equals(key,true) }
                ?.substringAfter('=')?.takeIf(number::matches)
            val last = path.last().removePrefix("id").takeIf(number::matches)
            return when {
                host=="m.livelab.com.cn" && path.first()=="hppreview" -> {
                    val route=u.fragment?.takeIf { it.startsWith("/") }
                    val page=route?.substringBefore('?')?.trim('/') ?: path.drop(1).joinToString("/")
                    if (page !in setOf("","pages/concert/detail","pages/buyTickets/step1")) return null
                    // URI.query decodes %2B and %2F but does not turn a literal '+' into a space.
                    val query=route?.substringAfter('?',u.query.orEmpty()) ?: u.query.orEmpty()
                    query.split('&').firstOrNull { it.startsWith("id=") }?.removePrefix("id=")
                        ?.takeIf { number.matches(it) || liveToken.matches(it) }?.let { Source(Platform.LIVELAB,it) }
                }
                host=="show.maoyan.com" || (host=="m.maoyan.com" && path.first()=="myshow") -> {
                    val route=if(path.first()=="qqw" && u.fragment!=null)
                        u.fragment.substringBefore('?').trim('/') else path.joinToString("/")
                    val id=maoyanDetail.matchEntire(route)?.groupValues?.get(1)
                        ?: if(route=="qqw" || route=="detail") param("showId") else null
                    id?.let { Source(Platform.MAOYAN,it) }
                }
                host.inDomain("damai.cn") -> {
                    // Other Damai pages also use generic numeric IDs (e.g. orders and artist pages).
                    val detail=path.any { it.substringBefore('.').lowercase() in setOf("item","project","show","shows") }
                    val id=param("itemId") ?: if(!automatic || detail) param("id") ?: path.firstOrNull(number::matches) else null
                    id?.let { Source(Platform.DAMAI,it) }
                }
                host.inDomain("showstart.com") ->
                    (param("activityId") ?: last?.takeIf { path.first()=="event" })?.let { Source(Platform.SHOW,it) }
                host=="music.douban.com" && path.size==2 && path.first()=="subject" ||
                    host=="m.douban.com" && path.size==3 && path.take(2)==listOf("music","subject") ->
                    path.last().takeIf(number::matches)?.let { Source(Platform.DOUBAN,it) }
                host in setOf("www.douban.com","douban.com","m.douban.com") &&
                    path.take(2)==listOf("doubanapp","dispatch") -> {
                    val route = if (path.size==2) {
                        u.query.orEmpty().split('&').firstOrNull { it.startsWith("uri=") }
                            ?.removePrefix("uri=")?.removePrefix("douban://douban.com/") ?: return null
                    } else path.drop(2).joinToString("/")
                    doubanMusic(route)
                }
                host=="music.apple.com" && path.getOrNull(1)=="album" && path.first().matches(Regex("[A-Za-z]{2}")) ->
                    last?.let { Source(Platform.APPLE,it,path.first().lowercase()) }
                else -> null
            }
        }
    }
}

data class Parsed(
    val title: String, val artist: String = "", val city: String = "", val venue: String = "",
    val dateText: String = "", val tracks: List<String> = emptyList(), val image: String = "",
    val priceText: String = "", val paidPrice: String = "", val seat: String = "",
    val status: String = "", val category: String = ""
) {
    private val dayMatch = Regex("""(?<!\d)(\d{4})[年./-](\d{1,2})[月./-](\d{1,2})(?!\d)""").find(dateText)
    val day = dayMatch?.destructured?.let { (y,m,d) ->
        runCatching { LocalDate.of(y.toInt(),m.toInt(),d.toInt()) }.getOrNull()
    }
    val time = dayMatch?.let {
        Regex("""^[日\sT（(]*(?:(?:周|星期)[一二三四五六日天][)）]?)?\s*(\d{1,2})[:：](\d{2})""")
            .find(dateText.substring(it.range.last+1))?.destructured?.let { (h,m) ->
                runCatching { LocalTime.of(h.toInt(),m.toInt()) }.getOrNull()
            }
    }
    val ticketPrices get() = TicketText.prices(priceText)
    val singlePrice get() = ticketPrices.singleOrNull()?.takeIf { !priceText.contains("起") }
    fun applyTo(e: Entry,face:String=""): Entry {
        val cleanFace = face.takeIf { !e.album && it.isNotBlank() && validPrice(it) }
        val cleanPaid = paidPrice.takeIf { !e.album && it.isNotBlank() && validPrice(it) }
        val cleanSeat = seat.trim().take(120)
        val cleanCategory = category.takeIf { !e.album && it in categories }
        val cleanStatus = status.takeIf { !e.album && e.id == 0L && it in statuses(false) }
        return e.copy(
            face=cleanFace ?: e.face,
            price=cleanPaid ?: e.price,
            seat=cleanSeat.ifBlank { e.seat },
            category=cleanCategory ?: e.category,
            status=cleanStatus ?: e.status,
            title=title.ifBlank { e.title }, artist=artist.ifBlank { e.artist },
            city=city.ifBlank { e.city }, venue=venue.ifBlank { e.venue },
            date=day?.atTime(if(e.album) LocalTime.MIDNIGHT else time ?: e.date?.toLocalTime() ?: LocalTime.of(19,30)) ?: e.date,
            tracks=tracks.joinToString("\n").ifBlank { e.tracks }
        )
    }
}
