package com.deeman.boxes.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Timestamps are stored as epoch millis locally and as ISO-8601 UTC strings in the spreadsheet,
 * so the sheet stays human readable. [parse] is deliberately tolerant: data typed by hand into
 * the spreadsheet must never crash or silently corrupt a record.
 */
object Timestamps {
    private val localDateTimeFormats = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd.MM.yyyy"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd"),
    )

    fun now(): Long = System.currentTimeMillis()

    fun toIso(millis: Long): String = Instant.ofEpochMilli(millis).toString()

    /** Returns epoch millis, or null when the cell cannot be understood. */
    fun parse(raw: String?): Long? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null

        value.toLongOrNull()?.let { number ->
            // Google Sheets serial date (days since 1899-12-30) shows up when a user types a date
            // into the "changed at" column and Sheets converts the cell into a date.
            return if (number in 20_000L..90_000L) serialDateToMillis(number) else number
        }

        runCatching { return Instant.parse(value).toEpochMilli() }
        runCatching { return LocalDateTime.parse(value.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli() }
        for (format in localDateTimeFormats) {
            runCatching {
                return when (format.toString().contains("H")) {
                    true -> LocalDateTime.parse(value, format).toInstant(ZoneOffset.UTC).toEpochMilli()
                    false -> LocalDate.parse(value, format).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
                }
            }
        }
        if (value.length > 8) {
            runCatching { return Instant.from(DateTimeFormatter.ISO_OFFSET_DATE_TIME.parse(value)).toEpochMilli() }
        }
        return null
    }

    private fun serialDateToMillis(serial: Long): Long = (serial - 25_569L) * 86_400_000L

    fun formatForUi(millis: Long?): String {
        if (millis == null || millis <= 0L) return "никогда"
        val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).format(formatter)
    }
}

object Ids {
    /** Stable, deterministic id used by the importer so re-running an import never duplicates rows. */
    fun deterministic(vararg parts: String): String {
        val name = parts.joinToString("\u0001")
        return UUID.nameUUIDFromBytes(name.toByteArray(Charsets.UTF_8)).toString()
    }

    fun random(): String = UUID.randomUUID().toString()
}

/** Case-insensitive helper: search columns store already lowercased text. */
object Text {
    fun normalize(value: String?): String = value.orEmpty().trim().lowercase()

    fun searchBlob(vararg parts: String?): String =
        parts.filterNotNull().joinToString(" ").trim().lowercase()

    /** Escapes SQL LIKE wildcards so user input is treated literally. */
    fun escapeLike(value: String): String =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
