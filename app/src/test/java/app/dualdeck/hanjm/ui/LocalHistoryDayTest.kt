package app.dualdeck.hanjm.ui

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalHistoryDayTest {
    @Test fun groupingUsesTheLocalDateAndPreservesUnknownLegacyTimes() {
        val zone = ZoneId.of("Asia/Shanghai")
        val today = LocalDate.of(2026, 12, 21)
        fun stamp(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("今天", localHistoryDay(stamp(today), today, zone))
        assertEquals("昨天", localHistoryDay(stamp(today.minusDays(1)), today, zone))
        assertEquals("2026-12-01", localHistoryDay(stamp(today.withDayOfMonth(1)), today, zone))
        assertEquals("较早记录", localHistoryDay(0, today, zone))
    }
}
