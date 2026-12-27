package com.hurleywong.liverecord

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ConcertSearchTest {
    private val today = LocalDate.of(2026, 12, 27)

    @Test fun queryCombinesWithoutDuplication() {
        val q = ConcertSearchQuery(keyword = "陈奕迅 杭州", artist = "陈奕迅", city = "杭州市", dateHint = "2024")
        assertEquals("陈奕迅 陈奕迅 杭州 2024", q.combined())
        assertEquals("2024", q.yearHint)
        val q2 = ConcertSearchQuery(artist = "周杰伦", city = "杭州", dateHint = "2024-04-18")
        assertEquals("周杰伦 杭州 2024-04-18", q2.combined())
        assertEquals("2024", q2.yearHint)
    }

    @Test fun parsePiaoxingqiuJson() {
        val json = """{"statusCode":200,"data":{"searchData":[{
          "showId":"6b00ff536baff80001f3c91c",
          "showName":"【深圳】汪苏泷2026「明日世界」世界巡回演唱会-深圳站",
          "cityName":"深圳市",
          "venueName":"深圳大运中心体育场",
          "showDate":"2026.12.31",
          "minPrice":"380",
          "posterUrl":"https://cdn.ticketmars.com/image/PROD/demo.jpeg"
        }]}}"""
        val hits = ConcertSearch.parsePiaoxingqiuSearch(json)
        assertEquals(1, hits.size)
        val hit = hits.first()
        assertEquals("汪苏泷2026「明日世界」世界巡回演唱会-深圳站", hit.title)
        assertEquals("深圳", hit.city)
        assertEquals("深圳大运中心体育场", hit.venue)
        assertEquals("¥380起", hit.priceText)
        assertEquals("https://cdn.ticketmars.com/image/PROD/demo.jpeg", hit.image)
    }

    @Test fun parseSo360AndSynthesizeHistoricalConcert() {
        val html = """<ul>
          <li class="res-list"><p>AI正在分析...</p></li>
          <li class="res-list">
            <h3><a data-mdurl="https://www.dahepiao.com/news1/yanchu/20240812481606.html">2024陈奕迅杭州演唱会时间表一览(附巡演安排+门票开售)_大河票务网</a></h3>
            <p>2024年8月12日 - 陈奕迅杭州演唱会将于9月28-30日、10月4-6日在杭州奥体中心体育馆举办。陈奕迅 FEAR and DREAMS 巡回演唱会—杭州站 时间:2024.09.28-10.06。门票价格:680,980,1580,1980,2580元。预售时间:2024年3月26日 10:00。</p>
          </li>
          <li class="res-list">
            <h3><a data-mdurl="https://hz.bendibao.com/xiuxian/2024326/156099.shtm">2024陈奕迅杭州演唱会购票时间+座位图-杭州本地宝</a></h3>
            <p>2024年3月26日 - 演出场馆：杭州奥体中心体育馆。陈奕迅 FEAR and DREAMS 巡回演唱会—杭州站。</p>
          </li>
        </ul>"""
        val snippets = ConcertSearch.parseSo360Html(html)
        assertEquals(2, snippets.size)
        assertEquals("https://www.dahepiao.com/news1/yanchu/20240812481606.html", snippets.first().url)

        val query = ConcertSearchQuery(artist = "陈奕迅", city = "杭州", dateHint = "2024")
        val parsed = ConcertSearch.synthesizeFromSnippets(query, snippets, today = today)!!
        assertTrue(parsed.title.contains("陈奕迅"))
        assertTrue(parsed.title.contains("FEAR and DREAMS"))
        assertEquals("陈奕迅", parsed.artist)
        assertEquals("杭州", parsed.city)
        assertEquals("杭州奥体中心体育馆", parsed.venue)
        // Must pick concert date (2024-09-28), NOT article publish date (2024-08-12) or presale date (2024-03-26)!
        assertEquals(LocalDate.of(2024, 9, 28), parsed.day)
        assertEquals("已看", parsed.status)
        assertEquals(listOf("680", "980", "1580", "1980", "2580"), parsed.ticketPrices)
    }

    @Test fun synthesizeWithJayChouAndJJLinSnippets() {
        val jay = ConcertSearch.synthesizeFromSnippets(
            ConcertSearchQuery(artist = "周杰伦", city = "杭州", dateHint = "2024"),
            listOf(
                WebSnippet(
                    "2024周杰伦杭州演唱会(门票票价+时间场次)_大河票务网",
                    "2024年1月20日 - 周杰伦杭州演唱会时间: 2024-04-18至04-21。场馆: 杭州市 | 杭州奥体中心体育场(大莲花)。预售时间: 2024年2月2日 10:00。",
                    "https://www.dahepiao.com/news1/yanchu/20240120443010.html"
                )
            ),
            today = today
        )!!
        assertEquals("杭州", jay.city)
        assertTrue(jay.venue.contains("杭州奥体中心体育场"))
        assertEquals(LocalDate.of(2024, 4, 18), jay.day)
        assertEquals("已看", jay.status)

        val jj = ConcertSearch.synthesizeFromSnippets(
            ConcertSearchQuery(artist = "林俊杰", city = "深圳", dateHint = "2024"),
            listOf(
                WebSnippet(
                    "2024林俊杰深圳演唱会时间+地点+门票-深圳本地宝",
                    "2024年3月1日 - 演出时间: 2024.05.04-05.05(周六、周日)。演出场馆: 深圳大运中心体育场。门票价格:看台380/680/980元,内场1380/1580/1880元。",
                    "https://m.bendibao.com/show969549.html"
                )
            ),
            today = today
        )!!
        assertEquals("深圳", jj.city)
        assertEquals("深圳大运中心体育场", jj.venue)
        assertEquals(LocalDate.of(2024, 5, 4), jj.day)
        assertEquals(listOf("380", "680", "980", "1380", "1580", "1880"), jj.ticketPrices)
    }

    @Test fun parseBingImagesAndPrioritizePortraitPosters() {
        val html = """
          <a class="iusc" m='{"t":"视频截图","purl":"https://www.bilibili.com/v/1","murl":"https://i2.hdslb.com/a.jpg","turl":"https://ts1.mm.bing.net/th?id=OIP.wide"}'>
            <img width="300" height="180">
          </a>
          <a class="iusc" m='{"t":"陈奕迅杭州演唱会海报官宣","purl":"https://www.dahepiao.com/1","murl":"https://img.alicdn.com/poster.jpg","turl":"https://ts3.mm.bing.net/th?id=OIP.abcHaI5"}'>
            <img width="200" height="280">
          </a>
          <a class="iusc" m='{"t":"本地测试","murl":"http://127.0.0.1/evil.jpg","turl":"http://localhost/evil.jpg"}'>
            <img width="200" height="280">
          </a>
        """
        val posters = ConcertSearch.parseBingImagesHtml(html)
        assertEquals(2, posters.size)
        // Portrait official poster must rank first!
        assertEquals("https://img.alicdn.com/poster.jpg", posters.first().fullUrl)
        assertTrue(posters.first().portrait)
        assertEquals("https://ts3.mm.bing.net/th?id=OIP.abcHaI5", posters.first().thumbUrl)

        assertTrue(ConcertSearch.allowsPosterDownload("https://ts3.mm.bing.net/th?id=OIP.abc"))
        assertFalse(ConcertSearch.allowsPosterDownload("http://example.com/a.jpg"))
        assertFalse(ConcertSearch.allowsPosterDownload("https://127.0.0.1/a.jpg"))
        assertFalse(ConcertSearch.allowsPosterDownload("https://user@example.com/a.jpg"))
    }

    @Test fun cityHintRanksMatchingCityPosterFirst() {
        val html = """
          <a class="iusc" m='{"t":"陈奕迅北京演唱会官宣海报","purl":"https://www.dahepiao.com/1","murl":"https://img.alicdn.com/bj.jpg","turl":"https://ts1.mm.bing.net/th?id=OIP.bjHaI5"}'>
            <img width="200" height="280">
          </a>
          <a class="iusc" m='{"t":"陈奕迅杭州演唱会官宣海报","purl":"https://www.dahepiao.com/2","murl":"https://img.alicdn.com/hz.jpg","turl":"https://ts2.mm.bing.net/th?id=OIP.hzHaI5"}'>
            <img width="200" height="280">
          </a>
        """
        val posters = ConcertSearch.parseBingImagesHtml(html, cityHint = "杭州")
        assertEquals(2, posters.size)
        assertEquals("https://img.alicdn.com/hz.jpg", posters.first().fullUrl)
    }
}
