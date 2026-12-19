package com.deeman.boxes.importer

/**
 * Parses one legacy tab ("Коробка 1", "Ремкоробка", ...) into items.
 *
 * The old tabs are not uniform, so the parser is deliberately forgiving:
 *  - the header row is detected by column names, not by position;
 *  - unknown columns are preserved in the "Подробности" field instead of being dropped;
 *  - nothing is corrected, reordered or guessed away from the user's text.
 *
 * Pure Kotlin, so it is fully unit-tested.
 */
object BoxTabParser {

    data class ParsedItem(
        val key: String,
        val name: String,
        val quantity: String,
        val unit: String,
        val details: String,
        val note: String,
    )

    data class Result(
        val items: List<ParsedItem>,
        val headerDetected: Boolean,
        val ignoredRows: Int,
    )

    private val nameHeaders = setOf(
        "название", "наименование", "вещь", "вещи", "предмет", "что", "что лежит",
        "наименование вещи", "name", "item",
    )
    private val quantityHeaders = setOf("количество", "кол-во", "кол-во.", "кол", "qty", "quantity", "штук", "шт")
    private val unitHeaders = setOf("единица", "единица измерения", "ед", "ед.", "ед. изм", "ед.изм", "unit")
    private val noteHeaders = setOf("примечание", "примечания", "комментарий", "комментарии", "заметка", "note", "comment")
    private val detailsHeaders = setOf(
        "подробности", "описание", "характеристики", "состояние", "details", "description",
    )

    private enum class Column { NAME, QUANTITY, UNIT, NOTE, DETAILS, OTHER }

    fun parse(rawRows: List<List<String?>>): Result {
        val rows = rawRows.map { row -> row.map { it?.trim().orEmpty() } }
        val headerIndex = detectHeaderRow(rows)
        val columns = if (headerIndex != null) mapColumns(rows[headerIndex]) else emptyMap()
        val dataRows = if (headerIndex != null) rows.drop(headerIndex + 1) else rows

        val items = mutableListOf<ParsedItem>()
        var ignored = 0

        for (row in dataRows) {
            if (row.all { it.isBlank() }) continue
            if (isRepeatedHeader(row)) continue

            val cells = row.mapIndexed { index, value -> index to value }.filter { it.second.isNotBlank() }
            if (cells.isEmpty()) continue

            fun valueOf(column: Column): String {
                val index = columns.entries.firstOrNull { it.value == column }?.key ?: return ""
                return row.getOrNull(index).orEmpty()
            }

            val nameColumnIndex = columns.entries.firstOrNull { it.value == Column.NAME }?.key
            val namedValue = nameColumnIndex?.let { row.getOrNull(it).orEmpty() }.orEmpty()
            val nameSourceIndex = if (namedValue.isNotBlank()) nameColumnIndex else cells.first().first
            val name = namedValue.ifBlank { cells.first().second }

            val headerRow = headerIndex?.let { rawRows.getOrNull(it) }
            val unmappedParts = cells
                .filter { (index, _) ->
                    val column = columns[index]
                    index != nameSourceIndex && (column == null || column == Column.OTHER)
                }
                .map { (index, value) ->
                    val title = headerRow?.getOrNull(index)?.trim()
                    val label = if (!title.isNullOrBlank() && headerIndex != null) title else "Столбец ${index + 1}"
                    "$label: $value"
                }

            val details = listOf(valueOf(Column.DETAILS), unmappedParts.joinToString("; "))
                .filter { it.isNotBlank() }
                .joinToString(" · ")

            val item = ParsedItem(
                key = cells.joinToString("\u001f") { it.second },
                name = name.trim(),
                quantity = valueOf(Column.QUANTITY).trim(),
                unit = valueOf(Column.UNIT).trim(),
                details = details.trim(),
                note = valueOf(Column.NOTE).trim(),
            )
            if (item.name.isBlank() && item.details.isBlank() && item.note.isBlank()) {
                ignored++
                continue
            }
            items += item
        }

        return Result(items = items, headerDetected = headerIndex != null, ignoredRows = ignored)
    }

    private fun detectHeaderRow(rows: List<List<String>>): Int? {
        val limit = minOf(3, rows.size)
        for (index in 0 until limit) {
            val row = rows[index]
            if (row.any { normalizeHeader(it) in nameHeaders }) return index
        }
        return null
    }

    private fun mapColumns(header: List<String>): Map<Int, Column> {
        val result = mutableMapOf<Int, Column>()
        val used = mutableSetOf<Column>()
        header.forEachIndexed { index, cell ->
            val value = normalizeHeader(cell)
            if (value.isBlank()) return@forEachIndexed
            val column = when {
                value in nameHeaders && Column.NAME !in used -> Column.NAME
                value in quantityHeaders && Column.QUANTITY !in used -> Column.QUANTITY
                value in unitHeaders && Column.UNIT !in used -> Column.UNIT
                value in detailsHeaders && Column.DETAILS !in used -> Column.DETAILS
                value in noteHeaders && Column.NOTE !in used -> Column.NOTE
                else -> Column.OTHER
            }
            used += column
            result[index] = column
        }
        return result
    }

    private fun isRepeatedHeader(row: List<String>): Boolean {
        val nonBlank = row.filter { it.isNotBlank() }
        if (nonBlank.isEmpty()) return false
        return nonBlank.all { normalizeHeader(it) in nameHeaders || normalizeHeader(it) in quantityHeaders ||
            normalizeHeader(it) in unitHeaders || normalizeHeader(it) in noteHeaders ||
            normalizeHeader(it) in detailsHeaders }
    }

    private fun normalizeHeader(value: String): String =
        value.trim().lowercase().trimEnd('.', ':', ' ').trim()

    /** "Коробка 1" -> "1", "Ремкоробка" -> "Ремкоробка". */
    fun boxCodeFromTab(tabName: String): String {
        val trimmed = tabName.trim()
        val match = Regex("^коробка\\s*№?\\s*(.+)$", RegexOption.IGNORE_CASE).find(trimmed)
        val code = match?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return code.ifBlank { trimmed }
    }
}
