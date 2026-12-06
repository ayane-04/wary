package app.wary.ui.report

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ReportRefreshTest {
    private val shownAt = Instant.parse("2026-12-06T05:30:00Z")

    @Test
    fun `a report shown again picks up the newer one the quick check fetched`() {
        assertTrue(shouldRefresh(shownAt, cachedAt = shownAt.plusSeconds(240), now = shownAt.plusSeconds(250)))
    }

    @Test
    fun `a report still current is left alone`() {
        assertFalse(shouldRefresh(shownAt, cachedAt = shownAt, now = shownAt.plusSeconds(90)))
        assertFalse(shouldRefresh(shownAt, cachedAt = null, now = shownAt.plusSeconds(90)))
    }

    @Test
    fun `a report older than the cache reloads`() {
        assertTrue(shouldRefresh(shownAt, cachedAt = shownAt, now = shownAt.plus(Duration.ofMinutes(20))))
    }
}
