package com.hurleywong.liverecord

import org.junit.Assert.*
import org.junit.Test

class ClipboardTest {
    private val album="https://www.douban.com/doubanapp/dispatch/music/25930767"
    private val event="https://show.maoyan.com/qqw#/detail/488799"

    @Test fun recognizeAlbumWithoutCurrentTabOrTrackingParameters() {
        val item=ClipboardLink.find("听过《吉姆餐厅》 "+album+"?dt_dapp=1 来自豆瓣")!!
        assertTrue(item.platform.album)
        assertEquals("https://music.douban.com/subject/25930767/",item.link)
        assertEquals(item,ClipboardLink.find("douban://douban.com/music/25930767"))
        val apple=ClipboardLink.find("https://music.apple.com/us/album/demo/1441164426?i=123")!!
        assertEquals(Platform.APPLE,apple.platform)
        assertEquals("https://music.apple.com/us/album/1441164426",apple.link)
    }

    @Test fun concertPlatformsUseTheSameDetailUrlsAsManualImport() {
        for((url,platform) in mapOf(
            "https://detail.damai.cn/item.htm?id=123&spm=tracking" to Platform.DAMAI,
            "https://www.showstart.com/event/123" to Platform.SHOW,
            event to Platform.MAOYAN,
            "https://m.livelab.com.cn/hppreview/pages/concert/detail?id=692&type=1" to Platform.LIVELAB
        )) {
            val item=ClipboardLink.find("【分享】 "+url+"。")!!
            assertEquals(platform,item.platform)
            assertFalse(item.platform.album)
            assertFalse(item.mini)
            assertEquals(Source.find(url,false),Source.find(item.link,false))
        }
    }

    @Test fun useFirstRecognizedDetailLink() {
        assertEquals(Platform.DOUBAN,ClipboardLink.find("https://example.org/ $album $event")?.platform)
        assertEquals(Platform.MAOYAN,ClipboardLink.find("$event $album")?.platform)
        assertEquals(Platform.DOUBAN,Source.find("$event $album",true)?.platform)
        assertEquals(Platform.MAOYAN,Source.find("$album $event",false)?.platform)
    }

    @Test fun miniProgramsKeepOnlyTheCode() {
        for(name in listOf("纷玩岛","缤玩岛","猫眼演出")) {
            val code="#小程序://$name/abc123Example"
            val item=ClipboardLink.find("在微信打开 $code。附加文字")!!
            assertEquals(code,item.link)
            assertTrue(item.mini)
            assertFalse(item.platform.album)
        }
    }

    @Test fun ignoreUnrelatedOrInvalidItems() {
        listOf("","演唱会票价：580元","https://www.douban.com/doubanapp/dispatch/movie/25930767",
            "https://music.apple.com/cn/playlist/demo/123","https://music.douban.com.fake.com/subject/123",
            "https://user@show.maoyan.com/qqw#/detail/488799","https://example.org/","content://media/external/images/1",
            "https://m.damai.cn/order?id=123","https://www.damai.cn/artist/123/",
            "#小程序://其他应用/abc123","#小程序://纷玩岛/","x".repeat(8192)+event).forEach {
            assertNull(ClipboardLink.find(it))
        }
    }
}
