package com.hurleywong.liverecord

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class EntryTest {
    private val today = LocalDate.of(2026,12,21)
    private val live = Entry(false,title="冬日现场",city="成都",artist="Nova",date=today.atTime(20,0))

    @Test fun calendarDays() {
        assertEquals("今天",live.countdown(today))
        assertEquals("还有 1 天",live.countdown(today.minusDays(1)))
        assertEquals("1 天前",live.countdown(today.plusDays(1)))
    }
    @Test fun costsExcludeFaceValue() {
        assertEquals("125.30",live.copy(face="299",price="100.10",extra="25.20").spent.toPlainString())
        listOf("-1","0.005","NaN","1e9","1..2").forEach { assertFalse(validPrice(it)) }
    }
    @Test fun requiredFields() {
        assertNull(live.error())
        assertNotNull(live.copy(city=" ").error())
        assertNotNull(Entry(true,title="Live").error())
        assertNull(Entry(true,title="Live",artist="Nova").error())
    }
    @Test fun search() {
        assertTrue(live.matches("nova"))
        assertTrue(live.matches("成都"))
        assertTrue(Entry(true,tracks="One\nTwo").matches("two"))
    }
}
