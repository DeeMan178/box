package com.deeman.boxes.remote

import com.deeman.boxes.core.Text
import com.deeman.boxes.core.Timestamps
import com.deeman.boxes.data.db.BoxEntity
import com.deeman.boxes.data.db.ItemEntity

/**
 * Everything about the spreadsheet layout lives here, so the mapping between Google Sheets rows
 * and local entities stays in one place and can be unit-tested without Android.
 *
 * Layout (one spreadsheet, three tabs):
 *   "Коробки": ID | Код | Название | Место хранения | Примечание | Дата изменения
 *   "Вещи":    ID | ID коробки | Название | Количество | Единица | Подробности | Примечание | Дата изменения
 *   "Настройки": служебная вкладка (версия схемы, служебные отметки)
 */
object SheetSchema {
    const val BOXES_TAB = "Коробки"
    const val ITEMS_TAB = "Вещи"
    const val META_TAB = "Настройки"

    const val SCHEMA_VERSION = 1

    val BOX_HEADERS = listOf("ID", "Код", "Название", "Место хранения", "Примечание", "Дата изменения")
    val ITEM_HEADERS = listOf(
        "ID", "ID коробки", "Название", "Количество", "Единица", "Подробности", "Примечание", "Дата изменения",
    )
    val META_HEADERS = listOf("Ключ", "Значение")

    /** Header row is row 1, data starts on row 2. */
    const val DATA_START_ROW = 2

    val REQUIRED_TABS = listOf(BOXES_TAB, ITEMS_TAB, META_TAB)

    fun boxRange(): String = "$BOXES_TAB!A1:F20000"
    fun itemRange(): String = "$ITEMS_TAB!A1:H20000"
    fun metaRange(): String = "$META_TAB!A1:B200"

    fun boxRowRange(rowNumber: Int): String = "$BOXES_TAB!A$rowNumber:F$rowNumber"
    fun itemRowRange(rowNumber: Int): String = "$ITEMS_TAB!A$rowNumber:H$rowNumber"
    fun boxRowForWrite(rowNumber: Int): String = "$BOXES_TAB!A$rowNumber"
    fun itemRowForWrite(rowNumber: Int): String = "$ITEMS_TAB!A$rowNumber"

    fun boxAppendRange(): String = "$BOXES_TAB!A1:F1"
    fun itemAppendRange(): String = "$ITEMS_TAB!A1:H1"

    /** Quotes a tab name for A1 notation. */
    fun quoteTab(name: String): String = "'" + name.replace("'", "''") + "'"

    fun isDataId(value: String?): Boolean {
        val v = value?.trim().orEmpty()
        if (v.length < 8 || v.length > 64) return false
        return v.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    }

    fun boxValues(box: BoxEntity): List<String> = listOf(
        box.id,
        box.code,
        box.name,
        box.location,
        box.note,
        Timestamps.toIso(box.updatedAt),
    )

    fun itemValues(item: ItemEntity): List<String> = listOf(
        item.id,
        item.boxId,
        item.name,
        item.quantity,
        item.unit,
        item.details,
        item.note,
        Timestamps.toIso(item.updatedAt),
    )

    fun parseBoxRow(cells: List<String?>, rowNumber: Int): RemoteBox? {
        val id = cells.getOrNull(0)?.trim().orEmpty()
        if (!isDataId(id)) return null
        return RemoteBox(
            id = id,
            code = cells.getOrNull(1).orEmpty().trim(),
            name = cells.getOrNull(2).orEmpty().trim(),
            location = cells.getOrNull(3).orEmpty().trim(),
            note = cells.getOrNull(4).orEmpty().trim(),
            updatedAt = Timestamps.parse(cells.getOrNull(5)),
            rowNumber = rowNumber,
        )
    }

    fun parseItemRow(cells: List<String?>, rowNumber: Int): RemoteItem? {
        val id = cells.getOrNull(0)?.trim().orEmpty()
        if (!isDataId(id)) return null
        return RemoteItem(
            id = id,
            boxId = cells.getOrNull(1).orEmpty().trim(),
            name = cells.getOrNull(2).orEmpty().trim(),
            quantity = cells.getOrNull(3).orEmpty().trim(),
            unit = cells.getOrNull(4).orEmpty().trim(),
            details = cells.getOrNull(5).orEmpty().trim(),
            note = cells.getOrNull(6).orEmpty().trim(),
            updatedAt = Timestamps.parse(cells.getOrNull(7)),
            rowNumber = rowNumber,
        )
    }

    /** True when the first row looks like our header row (so it must never be treated as data). */
    fun isHeaderRow(cells: List<String?>): Boolean {
        val first = cells.getOrNull(0)?.trim()?.uppercase().orEmpty()
        return first == "ID"
    }

    fun newBox(
        id: String,
        code: String,
        name: String,
        location: String,
        note: String,
        now: Long,
        importRunId: String? = null,
    ): BoxEntity = BoxEntity(
        id = id,
        code = code.trim(),
        name = name.trim(),
        location = location.trim(),
        note = note.trim(),
        updatedAt = now,
        syncedUpdatedAt = null,
        dirty = true,
        deleted = false,
        hasConflict = false,
        importRunId = importRunId,
        sortKey = Text.normalize(code.ifBlank { name }),
        searchText = Text.searchBlob(code, name, location, note),
        createdAt = now,
    )

    fun newItem(
        id: String,
        boxId: String,
        name: String,
        quantity: String,
        unit: String,
        details: String,
        note: String,
        now: Long,
        importRunId: String? = null,
    ): ItemEntity = ItemEntity(
        id = id,
        boxId = boxId,
        name = name.trim(),
        quantity = quantity.trim(),
        unit = unit.trim(),
        details = details.trim(),
        note = note.trim(),
        updatedAt = now,
        syncedUpdatedAt = null,
        dirty = true,
        deleted = false,
        hasConflict = false,
        importRunId = importRunId,
        sortKey = Text.normalize(name),
        searchText = Text.searchBlob(name, quantity, unit, details, note),
        createdAt = now,
    )

    fun boxFromRemote(remote: RemoteBox, now: Long): BoxEntity {
        val updatedAt = remote.updatedAt ?: 0L
        return BoxEntity(
            id = remote.id,
            code = remote.code,
            name = remote.name,
            location = remote.location,
            note = remote.note,
            updatedAt = updatedAt,
            syncedUpdatedAt = updatedAt,
            dirty = false,
            deleted = false,
            hasConflict = false,
            sortKey = Text.normalize(remote.code.ifBlank { remote.name }),
            searchText = Text.searchBlob(remote.code, remote.name, remote.location, remote.note),
            createdAt = now,
        )
    }

    fun itemFromRemote(remote: RemoteItem, now: Long): ItemEntity {
        val updatedAt = remote.updatedAt ?: 0L
        return ItemEntity(
            id = remote.id,
            boxId = remote.boxId,
            name = remote.name,
            quantity = remote.quantity,
            unit = remote.unit,
            details = remote.details,
            note = remote.note,
            updatedAt = updatedAt,
            syncedUpdatedAt = updatedAt,
            dirty = false,
            deleted = false,
            hasConflict = false,
            sortKey = Text.normalize(remote.name),
            searchText = Text.searchBlob(remote.name, remote.quantity, remote.unit, remote.details, remote.note),
            createdAt = now,
        )
    }

    fun refreshDerived(entity: BoxEntity): BoxEntity = entity.copy(
        sortKey = Text.normalize(entity.code.ifBlank { entity.name }),
        searchText = Text.searchBlob(entity.code, entity.name, entity.location, entity.note),
    )

    fun refreshDerived(entity: ItemEntity): ItemEntity = entity.copy(
        sortKey = Text.normalize(entity.name),
        searchText = Text.searchBlob(entity.name, entity.quantity, entity.unit, entity.details, entity.note),
    )

    /** Human readable payload used for conflict previews and for restoring the sheet version. */
    fun boxPayload(box: BoxEntity): Map<String, String> = mapOf(
        "Код" to box.code,
        "Название" to box.name,
        "Место хранения" to box.location,
        "Примечание" to box.note,
    )

    fun itemPayload(item: ItemEntity): Map<String, String> = mapOf(
        "boxId" to item.boxId,
        "Название" to item.name,
        "Количество" to item.quantity,
        "Единица" to item.unit,
        "Подробности" to item.details,
        "Примечание" to item.note,
    )

    fun remoteBoxPayload(remote: RemoteBox): Map<String, String> = mapOf(
        "Код" to remote.code,
        "Название" to remote.name,
        "Место хранения" to remote.location,
        "Примечание" to remote.note,
    )

    fun remoteItemPayload(remote: RemoteItem): Map<String, String> = mapOf(
        "boxId" to remote.boxId,
        "Название" to remote.name,
        "Количество" to remote.quantity,
        "Единица" to remote.unit,
        "Подробности" to remote.details,
        "Примечание" to remote.note,
    )
}

data class RemoteBox(
    val id: String,
    val code: String,
    val name: String,
    val location: String,
    val note: String,
    val updatedAt: Long?,
    val rowNumber: Int,
)

data class RemoteItem(
    val id: String,
    val boxId: String,
    val name: String,
    val quantity: String,
    val unit: String,
    val details: String,
    val note: String,
    val updatedAt: Long?,
    val rowNumber: Int,
)
