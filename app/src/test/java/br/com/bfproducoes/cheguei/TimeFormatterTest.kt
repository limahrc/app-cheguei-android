package br.com.bfproducoes.cheguei

import br.com.bfproducoes.cheguei.domain.util.TimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TimeFormatterTest {

    @Test
    fun `zero or negative timestamp returns placeholder`() {
        assertEquals("--:--", TimeFormatter.formatSmartTimestamp(0L))
    }

    @Test
    fun `today timestamp formats with as HH mm`() {
        val zone = ZoneId.of("America/Sao_Paulo")
        val now = ZonedDateTime.now(zone).withHour(18).withMinute(35)
        val formatted = TimeFormatter.formatSmartTimestamp(
            epochMillis = now.toInstant().toEpochMilli(),
            zoneId = zone
        )
        assertEquals("às 18:35", formatted)
    }

    @Test
    fun `past day timestamp includes day and month`() {
        val zone = ZoneId.of("America/Sao_Paulo")
        val past = ZonedDateTime.now(zone).minusDays(3).withHour(9).withMinute(5)
        val formatted = TimeFormatter.formatSmartTimestamp(
            epochMillis = past.toInstant().toEpochMilli(),
            zoneId = zone
        )
        assertTrue(formatted.startsWith("em "))
        assertTrue(formatted.endsWith("às 09:05"))
    }
}
