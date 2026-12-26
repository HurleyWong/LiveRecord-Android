package com.hurleywong.liverecord

import org.junit.Assert.*
import org.junit.Test

class TicketTest {
    private val base="https://m.livelab.com.cn/hppreview"
    private val mao=Source(Platform.MAOYAN,"488799")

    @Test fun projectLinks() {
        val id="a0b1c2d3e4f5g6h7+/="
        val route="$base/pages/concert/detail?id=a0b1c2d3e4f5g6h7%2B%2F%3D"
        val concert=Source(Platform.LIVELAB,id)
        assertEquals(concert,Source.find("纷玩岛 $route&type=1&channel=weibo。",false))
        assertEquals("$route&type=1",concert.page)
        assertEquals(concert,Source.find("$base/#/pages/concert/detail?id=$id",false))
        assertEquals(Source(Platform.LIVELAB,"692"),Source.find("$base/pages/buyTickets/step1?id=692",false))
        assertEquals(mao,Source.find("【猫眼演出】 https://show.maoyan.com/qqw?nonce=abc#/detail/488799?from=share",false))
        assertEquals(mao,Source.find("https://m.maoyan.com/myshow/detail/488799",false))
        assertEquals(mao,Source.find(mao.page,false))
        assertNull(Source.find(mao.page,true))
        assertTrue(mao.allowsImage("https://p0.pipi.cn/poster.jpg"))
        assertFalse(mao.allowsImage("https://p0.pipi.cn.example.org/poster.jpg"))
        for(link in listOf("https://show.maoyan.com.fake.com/qqw#/detail/488799",
            "https://show.maoyan.com/qqw#/detail/488799bad","https://m.maoyan.com/movie/488799",
            "$base/orders?id=55","$base/pages/concert/detail?id=https%3A%2F%2Fevil.example",
            "https://user@show.maoyan.com/qqw#/detail/488799")) assertNull(link,Source.find(link,false))
    }

    @Test fun maoyanLayouts() {
        val html="""<div id="basic-info-wrap"><div class="rTop"><div class="name">初夏巡演</div></div>
            <div class="priceInfo"><div class="num">￥980-1680</div></div>
            <div class="detail-poster"><img large="https://p0.pipi.cn/p.jpg" src="thumb.jpg"></div></div>
            <div class="show-time">2026.08.01 18:00 周六</div><div class="showName">东岸剧院</div>
            <div class="adressDetail">澳门 路凼连贯公路</div>
            <div class="artistInfo"><div class="name">夏日乐队</div></div>"""
        val data=PageParser.read(mao,html)!!
        assertEquals("夏日乐队",data.artist)
        assertEquals("澳门",data.city)
        assertEquals("东岸剧院",data.venue)
        assertEquals("https://p0.pipi.cn/p.jpg",data.image)
        assertEquals(listOf("980","1680"),data.ticketPrices)
        assertNull(data.singlePrice)
        val old=Entry(false,face="480",price="470",seat="A5",notes="保留")
        assertEquals("480",data.applyTo(old).face)
        assertEquals("2026-08-01 18:00",data.applyTo(old).whenText)
        assertEquals(data.applyTo(old).copy(face="980"),data.applyTo(old,"980"))
        val single=PageParser.read(mao,html.replace("priceInfo","priceNum").replace("￥980-1680","399元"))!!
        assertEquals("399",single.singlePrice)
        assertNull(single.copy(priceText="399元起").singlePrice)
        assertNull(PageParser.read(mao,"<p>项目不存在或已下架</p>"))
    }

    @Test fun liveLabDetail() {
        val data=PageParser.read(Source(Platform.LIVELAB,"692"),"""
            <div id="projectInfo" class="project-info"><div class="project-info-des">
            <div class="poster"><img src="https://livelabassets.livelab.com.cn/ad.jpg"></div>
            <div class="flex-sub"><div class="txt-primary txt-28">【上海】夏日演唱会</div>
            <div class="txt-28 u-line-1">¥380.00 - 780.00</div><div class="white-pre">2025.11.01-2025.11.02</div>
            </div></div><div class="txt-op6 txt-24">上海 | 文化中心</div></div>""")!!
        assertEquals("夏日演唱会",data.title)
        assertEquals("文化中心",data.venue)
        assertEquals("上海",data.city)
        assertEquals(listOf("380","780"),data.ticketPrices)
        assertEquals("2025-11-01 19:30",data.applyTo(Entry(false)).whenText)
    }

    @Test fun miniProgramAndLocalText() {
        val link="#小程序://纷玩岛/abcXYZ123456"
        assertNull(Source.find(link,false))
        assertNull(TicketText.parse(link))
        assertEquals(Platform.LIVELAB,TicketText.platform(link))
        val data=TicketText.parse("""$link
            【武汉】夏夜演唱会
            票价：380/580/780元
            2026.09.01 20:00
            武汉 | 体育中心""")!!
        assertEquals("夏夜演唱会",data.title)
        assertEquals("武汉",data.city)
        assertEquals("体育中心",data.venue)
        assertEquals(listOf("380","580","780"),data.ticketPrices)
        assertEquals("580",TicketText.parse("票价：￥580.00",true)?.singlePrice)
    }

    @Test fun screenshotText() {
        val mao=TicketText.parse("""演出名称：2027 SEA OF LIGHT IN MACAU
            ¥980-1680
            2027.08.01 周六 18:00
            约150分钟（以现场为准）
            星海综艺馆
            澳门路氹连贯公路
            座位图 路线""",screenshot=true)!!
        assertEquals("澳门",mao.city)
        assertEquals("星海综艺馆",mao.venue)
        assertEquals("2027-08-01 18:00",mao.applyTo(Entry(false)).whenText)
        assertEquals(listOf("980","1680"),mao.ticketPrices)
        val fen=TicketText.parse("""【上海】小岛乐队巡回演唱会
            ￥580.00 - 1380.00
            2027.11.22
            上海丨上海体育馆
            上海市徐汇区示例路""",screenshot=true)!!
        assertEquals("上海",fen.city)
        assertEquals("上海体育馆",fen.venue)
        assertEquals(listOf("580","1380"),fen.ticketPrices)
        assertNull(fen.singlePrice)
        assertNull(fen.time)
        val partial=TicketText.parse("【广州】海边音乐节\n￥230元起\n星空公园",screenshot=true)!!
        assertNull(partial.day)
        assertNull(partial.singlePrice)
        assertEquals("星空公园",partial.venue)
        assertNull(TicketText.parse("#小程序://猫眼演出/abc123456",screenshot=true))
        assertNull(TicketText.parse("2027-08-01\n19:30\n演出详情",true,screenshot=true))
        assertEquals(listOf("280","380","580"),
            TicketText.parse("选择票档\n看台280元\n看台380元\n内场 ¥580\n开售时间 2026-11-12",true,screenshot=true)!!.ticketPrices)
    }
}
