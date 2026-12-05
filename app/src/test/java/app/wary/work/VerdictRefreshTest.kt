package app.wary.work

import app.wary.data.net.AppJson
import app.wary.data.store.StoredLevel
import app.wary.data.store.WatchItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class VerdictRefreshTest {
    private val now = Instant.parse("2026-12-06T08:00:00Z")

    private fun item(verdictAgo: Duration?, checkedAgo: Duration? = Duration.ZERO) = WatchItem(
        mint = "SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3",
        addedAtEpochSec = now.minus(Duration.ofDays(1)).epochSecond,
        level = StoredLevel.CAUTION,
        lastCheckedEpochSec = checkedAgo?.let { now.minus(it).epochSecond },
        lastVerdictEpochSec = verdictAgo?.let { now.minus(it).epochSecond },
    )

    @Test
    fun `a verdict read a few minutes ago is not read again`() {
        assertFalse(item(verdictAgo = Duration.ofMinutes(20)).verdictRefreshDue(now))
    }

    @Test
    fun `a verdict older than six hours is read again`() {
        assertTrue(item(verdictAgo = Duration.ofHours(6).plusMinutes(1)).verdictRefreshDue(now))
        assertFalse(item(verdictAgo = Duration.ofHours(5).plusMinutes(59)).verdictRefreshDue(now))
    }

    @Test
    fun `the price check running every cycle does not postpone the verdict`() {
        assertTrue(item(verdictAgo = Duration.ofHours(7), checkedAgo = Duration.ZERO).verdictRefreshDue(now))
    }

    @Test
    fun `an item stored without a verdict time is read at the next cycle`() {
        assertTrue(item(verdictAgo = null).verdictRefreshDue(now))
    }

    @Test
    fun `a watch item saved by an older build still loads`() {
        val saved = """{"mint":"SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3","addedAtEpochSec":1,"level":"CAUTION","lastCheckedEpochSec":5}"""
        val loaded = AppJson.decodeFromString(WatchItem.serializer(), saved)
        assertNull(loaded.lastVerdictEpochSec)
        assertTrue(loaded.verdictRefreshDue(now))
    }
}
