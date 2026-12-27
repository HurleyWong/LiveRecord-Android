package com.hurleywong.liverecord

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class CardDesignTest {
    @Test
    fun hueBlendUsesShortestCircularArcForWarmPosters() {
        // Blending warm coral (15 deg) toward midnight indigo (238 deg) must travel across magenta/violet, never green.
        val blended = CardDesign.blendHue(15f, 238f, 0.74f)
        assertTrue("Expected indigo-plum hue (>230 or <20), got $blended", blended > 230f || blended < 20f)
    }

    @Test
    fun paletteAdaptsToWarmConcertPosterAndPreservesCardLegibility() {
        val coral = 0xFFFF7A66.toInt()
        val samples = IntArray(64) { coral }
        val p = CardDesign.extractPalette(samples, album = false)

        val topHsv = CardDesign.rgbToHsv(p.cardTop)
        val midHsv = CardDesign.rgbToHsv(p.cardMid)
        val bgHsv = CardDesign.rgbToHsv(p.bgTop)

        assertTrue("Card top should stay warm coral/peach, hue=${topHsv[0]}", topHsv[0] < 40f || topHsv[0] > 340f)
        assertTrue("Card mid must stay bright for dark ink text, v=${midHsv[2]}", midHsv[2] >= 0.95f)
        assertTrue("Card mid must keep soft low saturation, s=${midHsv[1]}", midHsv[1] <= 0.15f)
        assertTrue("Backdrop should stay moody dark, v=${bgHsv[2]}", bgHsv[2] <= 0.25f)
        assertTrue("Backdrop must not turn olive-green, hue=${bgHsv[0]}", bgHsv[0] > 230f || bgHsv[0] < 30f)
    }

    @Test
    fun paletteHandlesEmptyOrMonochromeFallbackCleanly() {
        val emptyConcert = CardDesign.extractPalette(IntArray(0), album = false)
        val monoAlbum = CardDesign.extractPalette(IntArray(32) { 0xFF1A1A1A.toInt() }, album = true)

        assertTrue(CardDesign.rgbToHsv(emptyConcert.cardMid)[2] >= 0.95f)
        assertTrue(CardDesign.rgbToHsv(monoAlbum.cardMid)[2] >= 0.95f)
        assertNotEquals(emptyConcert.cardTop, emptyConcert.bgTop)
        assertNotEquals(monoAlbum.cardTop, monoAlbum.bgTop)
    }

    @Test
    fun serialIsDeterministicSixDigits() {
        val saved = Entry(false, id = 42L, title = "测试演唱会")
        assertEquals("000042", CardDesign.serial(saved))

        val unsaved = Entry(true, id = 0L, title = "叶惠美", artist = "周杰伦", date = LocalDateTime.of(2003, 7, 31, 0, 0))
        val s1 = CardDesign.serial(unsaved)
        val s2 = CardDesign.serial(unsaved)
        assertEquals(6, s1.length)
        assertTrue(s1.all(Char::isDigit))
        assertEquals(s1, s2)
    }

    @Test
    fun trackPreviewFormatsUpToThreeNumberedTracks() {
        assertEquals("", CardDesign.trackPreview("   \n  "))
        assertEquals(
            "01 以父之名  ·  02 懦夫  ·  03 晴天",
            CardDesign.trackPreview("以父之名\n懦夫\n晴天\n三年二班")
        )
        assertEquals(4, CardDesign.trackList("以父之名\n懦夫\n晴天\n三年二班").size)
    }
}
