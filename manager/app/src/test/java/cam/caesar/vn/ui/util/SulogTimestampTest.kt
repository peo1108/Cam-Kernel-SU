package cam.caesar.vn.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

class SulogTimestampTest {
    private val utc = ZoneId.of("UTC")
    private val now = 1_798_848_000_000L // 2027-01-02 00:00:00 UTC
    private val boot = now - 3_600_000L

    private fun text(ns: String?, bootMillis: Long? = boot, zone: ZoneId = utc) =
        parseSulogTimestampText(ns, zone, bootMillis, now)

    @Test
    fun `unix time is shown as it is, whatever the boot time`() {
        assertEquals("2027-01-01 00:00:00", text("1798761600000000000"))
        assertEquals("2027-01-01 00:00:00", text("1798761600000000000", bootMillis = null))
        assertEquals("2027-01-01 07:00:00", text("1798761600000000000", zone = ZoneId.of("Asia/Ho_Chi_Minh")))
    }

    @Test
    fun `uptime from an older kernel counts from this boot`() {
        assertEquals("2027-01-01 23:01:00", text("60000000000"))
    }

    @Test
    fun `uptime that would be in the future or has no boot time is not shown`() {
        assertNull(text("7200000000000"))
        assertNull(text("60000000000", bootMillis = null))
    }

    @Test
    fun `missing and invalid values are not shown`() {
        listOf(null, "", "abc", "-1", "99999999999999999999").forEach { assertNull(text(it)) }
    }
}
