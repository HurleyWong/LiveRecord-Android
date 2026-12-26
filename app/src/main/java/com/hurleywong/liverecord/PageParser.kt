package com.hurleywong.liverecord

import org.jsoup.Jsoup
import org.jsoup.nodes.Document

object PageParser {
    fun read(source: Source, html: String): Parsed? {
        val doc = Jsoup.parse(html,source.page)
        val result = when(source.platform) {
            Platform.DOUBAN -> douban(doc)
            Platform.APPLE -> apple(doc)
            Platform.DAMAI -> event(doc,true)
            Platform.SHOW -> event(doc,false)
            Platform.MAOYAN -> maoyan(doc)
            Platform.LIVELAB -> liveLab(doc)
        }
        return result.takeIf { it.title.isNotBlank() && it.title.length<=500 &&
            it.title !in listOf("商品详情","演出详情","访问验证","安全验证","验证码","登录") }
    }

    private fun Document.firstText(vararg selectors: String) = selectors.firstNotNullOfOrNull {
        selectFirst(it)?.text()?.trim()?.takeIf(String::isNotBlank)
    }.orEmpty()

    private fun Document.cover() = selectFirst("meta[property=og:image]")?.absUrl("content").orEmpty()

    private fun liveLab(doc:Document):Parsed {
        val name=doc.firstText("#projectInfo .project-info-des .flex-sub > .txt-primary",
            ".project-info-des .txt-28:not(.u-line-1)")
        val place=doc.firstText("#projectInfo .txt-op6.txt-24",".project-info .txt-op6.txt-24")
        return TicketText.event(name,place,doc.firstText(".project-info-des .white-pre"),
            doc.firstText(".project-info-des .txt-28.u-line-1"),
            image=doc.selectFirst(".project-info-des .poster img")?.absUrl("src").orEmpty())
    }

    private fun maoyan(doc:Document):Parsed {
        val title=doc.firstText("#basic-info-wrap .rTop .name")
        val city=doc.firstText(".adressDetail").substringBefore(' ')
        val venue=doc.firstText(".showName")
        val artist=doc.select(".artistInfo .name,.roster-name").eachText().distinct().joinToString("、")
        val poster=doc.selectFirst("#basic-info-wrap .detail-poster img")
        val image=poster?.absUrl("large").orEmpty().ifBlank { poster?.absUrl("src").orEmpty() }
        val price=doc.firstText("#basic-info-wrap .priceInfo .num","#basic-info-wrap .priceNum")
        return TicketText.event(title,"$city | $venue",doc.firstText(".show-time"),price,artist,image)
    }

    private fun douban(doc: Document): Parsed {
        val info = doc.selectFirst("#info")?.wholeText().orEmpty().replace('\u00a0',' ')
        fun field(label: String) = Regex("$label\\s*[:：]\\s*([^\\r\\n]+)").find(info)?.groupValues?.get(1)?.trim().orEmpty()
        val artists = doc.select("#info .pl").firstOrNull { it.text().startsWith("表演者") }
            ?.select("a")?.eachText()?.joinToString("、").orEmpty()
        val tracks = doc.select(".track-list li, li.indent[data-track-order], #track-list li.indent, li.indent")
            .eachText().map { it.replaceFirst(Regex("""^\d+\.\s*"""),"").removeSurrounding("《","》") }
        val title = doc.firstText("h1 span","h1")
        return Parsed(if(info.isEmpty() && tracks.isEmpty()) "" else title,
            artists.ifBlank { field("表演者") },dateText=field("发行时间"),tracks=tracks,
            image=doc.selectFirst("a.nbg")?.absUrl("href").orEmpty().ifBlank { doc.cover() })
    }

    private fun apple(doc: Document): Parsed {
        val tracks = doc.select("[data-testid=track-list-item]").mapNotNull {
            it.selectFirst("[data-testid=track-title], .songs-list-row__song-name")?.text()
                ?: it.attr("aria-label").takeIf(String::isNotBlank)
        }
        val artist = doc.select("[data-testid=product-subtitles] a").eachText().joinToString("、")
        return Parsed(if(artist.isBlank()) "" else doc.firstText("h1.headings__title span","h1"),
            artist, dateText=doc.firstText("[data-testid=tracklist-footer-description]").take(80),
            tracks=tracks, image=doc.cover())
    }

    private fun event(doc: Document, damai: Boolean): Parsed {
        val notices = doc.select(".notice-overflow").eachText()
        val rows = doc.select(".show-detail .describe p")
        fun row(prefix: String) = rows.firstOrNull { it.text().startsWith(prefix) }?.text()
            ?.removePrefix(prefix)?.trimStart('：',':',' ').orEmpty()
        val title = if(damai) doc.firstText(".title-container-title",".bui-show-title",".perform__title")
            else doc.firstText(".show-detail .describe .title",".title span")
        val cityPrefix = Regex("""^【([^】]{1,12})】""").find(title)
        val place = if(damai) doc.firstText(".bui-show-city-services-address-title",".perform__info__addr")
            .ifBlank { notices.getOrNull(1).orEmpty() }
            else doc.firstText(".site-name").ifBlank { row("场地") }
        val parts = place.split(if(damai) Regex("""\s*[|｜·]\s*""") else Regex("""\s+"""),limit=2)
        val city = if(parts.size==2) parts[0].removeSuffix("市") else cityPrefix?.groupValues?.get(1).orEmpty()
        val venue = parts.last().takeUnless { it==city }.orEmpty()
        val time = if(damai) doc.firstText(".show-time",".perform__info__time").ifBlank { notices.firstOrNull().orEmpty() }
            else doc.firstText(".time").ifBlank { row("演出时间") }
        val artist = if(damai) doc.firstText(".bui-show-attention-card-title-desc",".dm-single-card-section-text")
            else row("艺人").ifBlank { doc.firstText(".name") }
        val poster = doc.selectFirst(".pic-container-pic img, .poster img, .product .image img")
            ?.absUrl("src").orEmpty().takeUnless { it.contains("showstartlogo") }.orEmpty()
        val bg = doc.selectFirst(".pic-container-pic[style], .poster[style*=url], .poster [style*=url]")
            ?.attr("style").orEmpty()
        val cssImage = Regex("""url\(["']?([^"')]+)""").find(bg)?.groupValues?.get(1).orEmpty()
        val ssImage = if(damai) "" else doc.select("script").firstNotNullOfOrNull {
            Regex("""\bposter\s*:\s*"([^"]{1,2000})"""").find(it.data())?.groupValues?.get(1)
        }.orEmpty().replace("\\u002F","/",true)
        val image = sequenceOf(poster,cssImage,ssImage,doc.cover()).firstOrNull { it.isNotBlank() }.orEmpty()
        return Parsed(if(damai && cityPrefix!=null) title.removePrefix(cityPrefix.value).trim() else title,
            artist.take(500),city,venue,time.take(160),image=if(image.startsWith("//")) "https:$image" else image)
    }
}
