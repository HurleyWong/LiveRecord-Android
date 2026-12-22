package com.hurleywong.liverecord

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class ImportTest {
    @Test fun sharedMessages() {
        val damai = Source(Platform.DAMAI,"123")
        assertEquals(damai,Source.find("【大麦】 https://detail.damai.cn/item.htm?id=123&spm=tracking。",false))
        assertEquals(damai,Source.find("https://m.damai.cn/shows/item.html?itemId=123",false))
        assertEquals(damai,Source.find("http://damai.cn/item/123/",false))
        assertEquals(Source(Platform.SHOW,"456"),Source.find("【秀动】活动 https://wap.showstart.com/pages/activity/detail/detail?activityId=456，快来",false))
        assertEquals(Source(Platform.SHOW,"456"),Source.find("https://www.showstart.com/event/456",false))
        assertEquals(Source(Platform.DOUBAN,"123"),Source.find("听过 https://music.douban.com/subject/123/?x=9",true))
        assertEquals(Source(Platform.DOUBAN,"123"),Source.find("https://m.douban.com/music/subject/123/",true))
        assertEquals(Source(Platform.APPLE,"654","us"),Source.find("https://music.apple.com/us/album/乐队/654?i=999",true))
    }

    @Test fun doubanAppShares() {
        val link = "https://www.douban.com/doubanapp/dispatch/music/25930767"
        val album = Source(Platform.DOUBAN,"25930767")
        for (text in listOf(link, "《吉姆餐厅》 $link/?dt_dapp=1 来自@豆瓣App",
            "听过（$link）。", "https://douban.com/doubanapp/dispatch?uri=/music/25930767/",
            "https://www.douban.com/doubanapp/dispatch?from=share&uri=%2Fmusic%2F25930767%2F",
            "https://www.douban.com/doubanapp/dispatch?uri=douban%3A%2F%2Fdouban.com%2Fmusic%2F25930767",
            "douban://douban.com/music/25930767")) {
            assertEquals(text,album,Source.find(text,true))
        }
        assertEquals("https://music.douban.com/subject/25930767/",Source.find(link,true)?.page)
        assertNull(Source.find(link,false))
    }

    @Test fun rejectUnrelatedDoubanShares() {
        val root = "https://www.douban.com/doubanapp/dispatch"
        for (text in listOf("$root/book/25930767","$root/movie/25930767","$root/music/25930767/reviews/1",
            "$root/music/-123","$root/music/123a","$root?uri=/movie/25930767/",
            "$root?uri=https%3A%2F%2Fexample.org%2Fmusic%2F25930767",
            "https://www.douban.com.example.org/doubanapp/dispatch/music/25930767",
            "https://user@www.douban.com/doubanapp/dispatch/music/25930767",
            "douban://music.apple.com/us/album/654","douban://douban.com/book/25930767",
            "https://music.douban.com/subject/25930767/reviews/1")) {
            assertNull(text,Source.find(text,true))
        }
    }

    @Test fun rejectUnrelatedPages() {
        for (link in listOf("https://fakedamai.cn/item?id=123","https://damai.cn.example.com/?id=123",
            "https://user@damai.cn/item?id=123","https://m.damai.cn/page?itemId=12z",
            "https://music.douban.com/subject/123/","file:///damai.cn/123")) assertNull(Source.find(link,false))
        assertNull(Source.find("https://music.apple.com/us/playlist/name/123",true))
        assertNull(Source.find("https://movie.douban.com/subject/123",true))
        val source = Source(Platform.APPLE,"123")
        assertTrue(source.allowsImage("https://is1-ssl.mzstatic.com/test"))
        assertFalse(source.allowsImage("https://mzstatic.com.example.com/test"))
        assertFalse(source.allowsImage("http://mzstatic.com/test"))
    }

    @Test fun damai() {
        val data = PageParser.read(Source(Platform.DAMAI,"123"),"""
            <div class="title-container-title">【北京】夏天</div>
            <p class="notice-overflow">2026.06.28 周日 19:00</p>
            <p class="notice-overflow">北京市 | 小剧场</p>
            <div class="bui-show-attention-card-title-desc">乐团</div>
            <div class="pic-container-pic" style="background-image:url('//img.alicdn.com/img.jpg')"></div>""")!!
        assertEquals("夏天",data.title)
        assertEquals("北京市".removeSuffix("市"),data.city)
        assertEquals("小剧场",data.venue)
        assertEquals("乐团",data.artist)
        assertEquals("https://img.alicdn.com/img.jpg",data.image)
        val draft = Entry(false,price="88",notes="私密",seat="5",status="已看",rating=4)
        val result = data.applyTo(draft)
        assertEquals(draft.copy(title="夏天",artist="乐团",city="北京",venue="小剧场",
            date=LocalDateTime.of(2026,6,28,19,0)),result)
    }

    @Test fun showStart() {
        val source = Source(Platform.SHOW,"123")
        val data = PageParser.read(source,"""<div class="title"><span>夏夜</span></div>
            <div class="site-name">上海市 Wave Live House</div><div class="name">Mira</div>
            <div class="time">2026-01-25 20:30</div><div class="poster"><img src="https://s2.showstart.com/poster.png"></div>""")!!
        assertEquals("上海",data.city)
        assertEquals("Wave Live House",data.venue)
        assertEquals("2026-01-25 20:30",data.applyTo(Entry(false)).whenText)
        val desktop=PageParser.read(source,"""<div class="show-detail"><div class="describe">
          <div class="title">夜空</div><p>场地：成都 小剧场</p><p>艺人：测试</p><p>演出时间：05月01日 19:00</p>
          </div></div><script>var a={poster:"https://s2.showstart.com/abc.png"}</script>""")!!
        assertEquals("https://s2.showstart.com/abc.png",desktop.image)
        assertEquals("成都",desktop.city)
        assertNull(desktop.day)
    }

    @Test fun album() {
        val data = PageParser.read(Source(Platform.DOUBAN,"123"),"""
            <h1><span>蓝</span></h1><div id="info"><span class="pl">表演者: <a>A</a><a>B</a></span><br>
            <span class="pl">发行时间:</span>&nbsp;2026-02-28<br></div>
            <a class="nbg" href="https://img.doubanio.com/1.jpg"></a>
            <div class="track-list"><li class="indent">1. 一</li><li class="indent">2. 二</li></div>""")!!
        assertEquals("A、B",data.artist)
        assertEquals("2026-02-28",data.applyTo(Entry(true)).whenText)
        assertEquals("一\n二",data.applyTo(Entry(true)).tracks)
        assertNull(PageParser.read(Source(Platform.DOUBAN,"123"),"<h1>验证</h1>"))
        val apple = PageParser.read(Source(Platform.APPLE,"123"),"""
            <h1 class="headings__title"><span>蓝</span></h1><div data-testid="product-subtitles"><a>A</a></div>
            <p data-testid="tracklist-footer-description">2026年3月2日</p>
            <div data-testid="track-list-item" aria-label="一"></div>""")!!
        assertEquals("2026-03-02",apple.applyTo(Entry(true)).whenText)
        assertEquals(listOf("一"),apple.tracks)
    }

    @Test fun missingFieldsAndRanges() {
        val old = Entry(false,title="旧",artist="原阵容",date=LocalDateTime.of(2024,2,1,18,0))
        val data = Parsed("新",dateText="2025.03.28-04.06")
        assertEquals("2025-03-28 18:00",data.applyTo(old).whenText)
        assertEquals(old.copy(title="新"),data.copy(dateText="2025.02.29").applyTo(old))
    }
}
