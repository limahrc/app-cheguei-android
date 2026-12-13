package br.com.bfproducoes.cheguei.domain.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeFormatter {
    private val ptBr = Locale.forLanguageTag("pt-BR")
    private val timeOnlyFormatter = DateTimeFormatter.ofPattern("HH:mm", ptBr)
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm", ptBr)

    fun formatSmartTimestamp(
        epochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        if (epochMillis <= 0L) return "--:--"
        val zoned = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
        val today = LocalDate.now(zoneId)
        return if (zoned.toLocalDate() == today) {
            "às ${zoned.format(timeOnlyFormatter)}"
        } else {
            "em ${zoned.format(dateTimeFormatter)}"
        }
    }
}
