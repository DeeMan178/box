package com.deeman.boxes

import com.deeman.boxes.core.Text
import com.deeman.boxes.core.Timestamps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class TimestampsTest {

    @Test
    fun `iso timestamp is parsed`() {
        assertEquals(Instant.parse("2024-12-01T10:00:00Z").toEpochMilli(), Timestamps.parse("2024-12-01T10:00:00Z"))
    }

    @Test
    fun `epoch millis are accepted`() {
        assertEquals(1_700_000_000_000L, Timestamps.parse("1700000000000"))
    }

    @Test
    fun `google sheets serial date is converted`() {
        // 45000 days after 1899-12-30
        val millis = Timestamps.parse("45000")
        assertEquals((45000L - 25569L) * 86_400_000L, millis)
    }

    @Test
    fun `human written date is understood`() {
        assertEquals(
            Instant.parse("2024-12-01T10:30:00Z").toEpochMilli(),
            Timestamps.parse("01.12.2024 10:30"),
        )
    }

    @Test
    fun `garbage and empty values are reported as unknown`() {
        assertNull(Timestamps.parse(""))
        assertNull(Timestamps.parse(null))
        assertNull(Timestamps.parse("позавчера"))
    }

    @Test
    fun `round trip keeps the millisecond value`() {
        val millis = 1_735_689_600_000L
        assertEquals(millis, Timestamps.parse(Timestamps.toIso(millis)))
    }

    @Test
    fun `like wildcards are escaped so search input stays literal`() {
        assertEquals("100\\%", Text.escapeLike("100%"))
        assertEquals("a\\_b", Text.escapeLike("a_b"))
    }

    @Test
    fun `search blob is lowercased`() {
        assertEquals("скотч шт прозрачный", Text.searchBlob("Скотч", "шт", null, "Прозрачный"))
    }
}
