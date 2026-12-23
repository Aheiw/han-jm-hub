package app.dualdeck.hanjm.ui

import org.junit.Assert.*
import org.junit.Test

class DiscoveryFilterTest {
    @Test fun matchAllUnlessAnySelected() {
        val filter = SiteFilter(tags = setOf("Blue", "Gold"))
        assertFalse(filter.matches(listOf("Blue")))
        assertTrue(filter.matches(listOf("blue", "gold")))
        assertTrue(filter.copy(any = true).matches(listOf("GOLD")))
        assertFalse(filter.copy(any = true).matches(listOf("Blueberry")))
    }

    @Test fun relativeTimesAndDates() {
        val now = 1800000000000L
        assertEquals(now - 7200000L, uploadMillis("2 小時前", now))
        assertEquals(now - 60000L, uploadMillis("1 分钟前", now))
        assertTrue(uploadMillis("2025-01-01", now)!! < uploadMillis("2 天前", now)!!)
        assertNull(uploadMillis("未知", now))
    }
}
