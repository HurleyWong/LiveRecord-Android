package com.hurleywong.liverecord

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class HistoryImportTest {
    private val today = LocalDate.of(2026, 12, 27)

    @Test fun maoyanOrderParsingAndFiltering() {
        val raw = """{
          "unlogin": false,
          "orders": [
            {
              "orderId": "1001",
              "projectId": "488799",
              "performanceName": "【上海】夏夜巡回演唱会",
              "dpCityName": "上海市",
              "shopName": "梅赛德斯-奔驰文化中心",
              "startTimeDateFormatted": "2025.08.16",
              "startTimeTimeFormatted": "19:30",
              "totalPrice": 1160.00,
              "ticketCount": 2,
              "postUrl": "https://p0.pipi.cn/poster.jpg?imageMogr2/quality/80",
              "statusForList": 5,
              "statusDesc": "已完成"
            },
            {
              "orderId": "1002",
              "performanceName": "【杭州】未来音乐节",
              "dpCityName": "杭州",
              "shopName": "奥体中心体育场",
              "startTimeDateFormatted": "2027.05.01",
              "startTimeTimeFormatted": "18:00",
              "totalPrice": 480,
              "ticketCount": 1,
              "postUrl": "//p0.meituan.net/future.jpg@120w_160h",
              "statusForList": 4,
              "statusDesc": "购买成功"
            },
            {
              "orderId": "1003",
              "performanceName": "【北京】取消场次",
              "dpCityName": "北京",
              "shopName": "工人体育场",
              "startTimeDateFormatted": "2025.09.01",
              "totalPrice": 680,
              "ticketCount": 1,
              "statusForList": 8,
              "statusDesc": "已退款"
            },
            {
              "orderId": "1004",
              "couponPackageOrder": true,
              "performanceName": "优惠券包"
            }
          ]
        }"""
        val payload = MaoyanOrderParser.parsePayload(raw)
        assertTrue(payload.loggedIn)
        assertEquals(3, payload.orders.size)

        val past = payload.orders[0]
        assertTrue(past.validPaid)
        assertEquals("https://p0.pipi.cn/poster.jpg", past.posterUrl)
        val parsedFull = past.toParsed(splitPerTicket = false, today = today)
        assertEquals("夏夜巡回演唱会", parsedFull.title)
        assertEquals("上海", parsedFull.city)
        assertEquals("梅赛德斯-奔驰文化中心", parsedFull.venue)
        assertEquals("1160", parsedFull.paidPrice)
        assertEquals("580", parsedFull.priceText)
        assertEquals("已看", parsedFull.status)
        val parsedSplit = past.toParsed(splitPerTicket = true, today = today)
        assertEquals("580", parsedSplit.paidPrice)

        val future = payload.orders[1]
        assertTrue(future.validPaid)
        assertEquals("https://p0.meituan.net/future.jpg", future.posterUrl)
        val futureParsed = future.toParsed(today = today)
        assertEquals("待看", futureParsed.status)
        assertEquals("音乐节", futureParsed.category)

        val refunded = payload.orders[2]
        assertFalse(refunded.validPaid)

        val unlogin = MaoyanOrderParser.parsePayload("""{"unlogin":true,"orders":[],"error":"请先登录"}""")
        assertFalse(unlogin.loggedIn)
        assertTrue(unlogin.orders.isEmpty())
    }

    @Test fun maoyanHostAndPosterRestrictions() {
        assertTrue(MaoyanOrderParser.allowsHost("https://show.maoyan.com/qqw#/order-list"))
        assertTrue(MaoyanOrderParser.allowsHost("https://passport.maoyan.com/login?pagesource=show"))
        assertFalse(MaoyanOrderParser.allowsHost("maoyan://order/123"))
        assertFalse(MaoyanOrderParser.allowsHost("http://show.maoyan.com/qqw"))
        assertFalse(MaoyanOrderParser.allowsHost("https://show.maoyan.com.evil.example/qqw"))
        assertFalse(MaoyanOrderParser.allowsHost("https://user@show.maoyan.com/qqw"))
    }

    @Test fun visionResponseSingleAndMultiItems() {
        val singleBody = """{
          "choices": [{
            "message": {
              "content": "```json\n{\"items\":[{\"title\":\"【上海】小岛乐队巡回演唱会\",\"artist\":\"小岛乐队\",\"city\":\"上海市\",\"venue\":\"梅赛德斯-奔驰文化中心\",\"date\":\"2025-11-22 19:30\",\"category\":\"演唱会\",\"status\":\"已看\",\"facePrice\":\"580\",\"paidPrice\":\"580.00\",\"seat\":\"看台 305区 8排 12座\",\"refunded\":false}]}\n```"
            }
          }]
        }"""
        val single = VisionImport.parseResponse(singleBody, today = today)
        assertEquals(1, single.size)
        val data = single.first().data
        assertEquals("小岛乐队巡回演唱会", data.title)
        assertEquals("小岛乐队", data.artist)
        assertEquals("上海", data.city)
        assertEquals("梅赛德斯-奔驰文化中心", data.venue)
        assertEquals("580", data.paidPrice)
        assertEquals("看台 305区 8排 12座", data.seat)
        assertEquals("已看", data.status)
        val applied = data.applyTo(Entry(false), data.singlePrice.orEmpty())
        assertEquals("580", applied.face)
        assertEquals("580", applied.price)
        assertEquals("看台 305区 8排 12座", applied.seat)
        assertEquals("已看", applied.status)
        assertEquals("2025-11-22 19:30", applied.whenText)

        val multiBody = """{
          "choices": [{
            "message": {
              "content": [
                {"type":"text","text":"{\"items\":[{\"title\":\"第一场音乐节\",\"city\":\"南京\",\"venue\":\"江北公园\",\"date\":\"2025-05-01\",\"paidPrice\":\"399\",\"refunded\":false},{\"title\":\"已退演出\",\"city\":\"苏州\",\"date\":\"2025-06-01\",\"paidPrice\":\"680\",\"refunded\":true}]}"}
              ]
            }
          }]
        }"""
        val multi = VisionImport.parseResponse(multiBody, today = today)
        assertEquals(2, multi.size)
        assertFalse(multi[0].refunded)
        assertEquals("音乐节", multi[0].data.category)
        assertEquals("已看", multi[0].data.status)
        assertTrue(multi[1].refunded)
    }

    @Test fun visionEndpointValidation() {
        assertTrue(VisionConfig.validEndpoint("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
        assertTrue(VisionConfig.validEndpoint("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"))
        for (bad in listOf(
            "", "http://api.openai.com/v1/chat/completions",
            "https://user:pass@api.openai.com/v1/chat/completions",
            "https://api.openai.com:8443/v1/chat/completions",
            "file:///etc/passwd"
        )) {
            assertFalse(bad, VisionConfig.validEndpoint(bad))
        }
    }

    @Test fun offlineOrderScreenshotOcrAndLayoutMerging() {
        // Simulates a Fenwandao/Maoyan order detail screenshot with poster art on the left,
        // order creation time noise, and horizontal label-value pairs for paid price and seat.
        val lines = listOf(
            TicketScreenshot.Line("订单详情", TicketScreenshot.Box(420, 60, 660, 110)),
            TicketScreenshot.Line("已完成", TicketScreenshot.Box(60, 140, 220, 190)),
            // Poster noise on the left column
            TicketScreenshot.Line("2025 TOUR", TicketScreenshot.Box(60, 260, 250, 320)),
            // Right column title + date + venue
            TicketScreenshot.Line("【杭州】星海巡回演唱会", TicketScreenshot.Box(320, 240, 980, 300)),
            TicketScreenshot.Line("2025.10.18 周六 19:30", TicketScreenshot.Box(320, 340, 820, 390)),
            TicketScreenshot.Line("杭州奥体中心体育场", TicketScreenshot.Box(320, 410, 800, 460)),
            // Horizontal pairs
            TicketScreenshot.Line("座位号", TicketScreenshot.Box(60, 560, 200, 610)),
            TicketScreenshot.Line("看台 208区 12排 6座", TicketScreenshot.Box(540, 562, 1000, 610)),
            TicketScreenshot.Line("票面价", TicketScreenshot.Box(60, 650, 200, 700)),
            TicketScreenshot.Line("¥580.00", TicketScreenshot.Box(800, 652, 1000, 700)),
            TicketScreenshot.Line("实付款", TicketScreenshot.Box(60, 740, 200, 790)),
            TicketScreenshot.Line("¥580.00", TicketScreenshot.Box(800, 742, 1000, 790)),
            // Order metadata noise date that must NOT override the concert date
            TicketScreenshot.Line("下单时间：2025-08-01 12:00:05", TicketScreenshot.Box(60, 900, 720, 945))
        )
        val merged = TicketScreenshot.details(lines, 1080)
        val parsed = TicketText.parse(merged, screenshot = true, today = today)!!
        assertEquals("星海巡回演唱会", parsed.title)
        assertEquals("杭州", parsed.city)
        assertEquals("杭州奥体中心体育场", parsed.venue)
        assertEquals(LocalDate.of(2025, 10, 18), parsed.day)
        assertEquals("580", parsed.paidPrice)
        assertEquals("580", parsed.singlePrice)
        assertEquals("看台 208区 12排 6座", parsed.seat)
        assertEquals("已看", parsed.status)
    }

    @Test fun onlineCatalogParsingAndMergePreservesOrderFields() {
        val maoyanJson = """{"code":200,"data":{"performanceVOList":[{
          "performanceId":517846,
          "name":"【武汉】嘉年华2027周杰伦世界巡回演唱会",
          "cityName":"武汉",
          "shopName":"武汉体育中心主体育场",
          "showTimeRange":"2027.04.09 - 04.11",
          "priceRange":"580-2380",
          "posterUrl":"https://p0.pipi.cn/poster.jpg?imageMogr2/quality/80",
          "celebrityVOS":[{"celebrityName":"周杰伦"}]
        }]}}"""
        val liveLabModules = """{"code":10000,"data":[{"id":3,"moduleType":3},{"id":7,"moduleName":"全部演出","moduleType":7}]}"""
        val liveLabProjects = """{"code":10000,"data":{"list":[{
          "projectId":2415544376,
          "name":"李荣浩「黑马」世界巡回演唱会-福州站",
          "shortCity":"福州",
          "venueName":"福州海峡奥体中心体育场",
          "lowestPrice":380.0,
          "dateRange":"2027.01.16",
          "posterUrl":"https://livelabassets.livelab.com.cn/poster.jpg",
          "artistNameList":["李荣浩"]
        }]}}"""
        val myHits = OnlineCatalog.parseMaoyanSearch(maoyanJson)
        assertEquals(1, myHits.size)
        assertEquals("周杰伦", myHits.first().artist)
        assertEquals("https://p0.pipi.cn/poster.jpg", myHits.first().image)

        assertEquals(7, OnlineCatalog.parseLiveLabAllModuleId(liveLabModules))
        val llHits = OnlineCatalog.parseLiveLabProjects(liveLabProjects)
        assertEquals(1, llHits.size)
        assertEquals("李荣浩", llHits.first().artist)

        val ocrWithTypo = Parsed(
            title = "嘉年华2027周杰伦世界巡回演唱合",
            city = "武汉",
            venue = "武汉体育中心",
            dateText = "2027.04.10 19:30",
            paidPrice = "1280",
            seat = "内场 A区 3排 5座",
            status = "待看"
        )
        val best = OnlineCatalog.matchBest(ocrWithTypo, myHits + llHits)!!
        assertEquals(Platform.MAOYAN, best.platform)
        val merged = OnlineCatalog.merge(ocrWithTypo, best)
        assertEquals("嘉年华2027周杰伦世界巡回演唱会", merged.title)
        assertEquals("周杰伦", merged.artist)
        assertEquals("https://p0.pipi.cn/poster.jpg", merged.image)
        // Must preserve exact screenshot order date, paid price, and seat!
        assertEquals("2027.04.10 19:30", merged.dateText)
        assertEquals("1280", merged.paidPrice)
        assertEquals("内场 A区 3排 5座", merged.seat)

        // Wrong city must not match
        assertNull(OnlineCatalog.matchBest(ocrWithTypo.copy(city = "上海"), myHits))
    }

    @Test fun duplicateDetection() {
        val existing = listOf(
            Entry(false, id = 1, title = "夏夜巡回演唱会", city = "上海", venue = "梅赛德斯-奔驰文化中心",
                date = LocalDateTime.of(2025, 8, 16, 19, 30))
        )
        assertTrue(ImportDuplicate.matches(existing, Parsed("夏夜巡回演唱会", city = "上海", dateText = "2025.08.16 19:30")))
        assertFalse(ImportDuplicate.matches(existing, Parsed("夏夜巡回演唱会", city = "上海", dateText = "2025.08.17 19:30")))
        assertFalse(ImportDuplicate.matches(existing, Parsed("完全不同的演出", city = "杭州", dateText = "2025.08.16 19:30")))
    }
}
