package app.wary.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

class FormatTest {
    @Test
    fun `usd prices keep precision for micro caps`() {
        assertEquals("$1,234.57", Format.usdPrice(1234.5678))
        assertEquals("$1.50", Format.usdPrice(1.5))
        assertEquals("$0.1931", Format.usdPrice(0.1930695124))
        assertEquals("$0.0₅1765", Format.usdPrice(0.000001764604807))
        assertEquals("$0.0₆19", Format.usdPrice(0.00000019))
        assertEquals("—", Format.usdPrice(null))
    }

    @Test
    fun `compact usd`() {
        assertEquals("$1.26M", Format.usdCompact(1_259_094.9))
        assertEquals("$138", Format.usdCompact(138.2))
        assertEquals("$12.4K", Format.usdCompact(12_400.0))
        assertEquals("$2.50K", Format.usdCompact(2_500.0))
        assertEquals("$0.06", Format.usdCompact(0.056))
        assertEquals("$5.75", Format.usdCompact(5.748))
    }

    @Test
    fun `signed percentages use a real minus sign`() {
        assertEquals("+12.3%", Format.percentSigned(12.34))
        assertEquals("−88.2%", Format.percentSigned(-88.23))
    }

    @Test
    fun `ages and ago`() {
        val now = Instant.parse("2026-12-05T06:00:00Z")
        assertEquals("30 minutes", Format.age(Duration.ofMinutes(30)))
        assertEquals("3 hours", Format.age(Duration.ofHours(3)))
        assertEquals("7 months", Format.age(Duration.ofDays(218)))
        assertEquals("5 min ago", Format.ago(now.minusSeconds(300), now))
        assertEquals("just now", Format.ago(now.minusSeconds(10), now))
    }
}
