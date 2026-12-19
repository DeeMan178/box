package com.deeman.boxes.data.model

import com.deeman.boxes.data.db.BoxWithCount
import com.deeman.boxes.data.db.ItemEntity
import com.deeman.boxes.data.db.SearchRow

data class Box(
    val id: String,
    val code: String,
    val name: String,
    val location: String,
    val note: String,
    val itemCount: Int,
    val updatedAt: Long,
    val hasConflict: Boolean,
    val dirty: Boolean,
) {
    val title: String get() = name.ifBlank { if (code.isBlank()) "Без названия" else "Коробка $code" }
    val badge: String get() = code.ifBlank { "—" }
}

data class Item(
    val id: String,
    val boxId: String,
    val name: String,
    val quantity: String,
    val unit: String,
    val details: String,
    val note: String,
    val updatedAt: Long,
    val hasConflict: Boolean,
    val dirty: Boolean,
) {
    val title: String get() = name.ifBlank { "Без названия" }
    val quantityLabel: String
        get() = when {
            quantity.isBlank() && unit.isBlank() -> ""
            unit.isBlank() -> quantity
            quantity.isBlank() -> unit
            else -> "$quantity $unit"
        }
    val hasDetails: Boolean get() = details.isNotBlank() || note.isNotBlank()
}

data class BoxDetails(val box: Box, val items: List<Item>)

data class SearchHit(
    val itemId: String,
    val name: String,
    val quantity: String,
    val unit: String,
    val note: String,
    val details: String,
    val boxId: String,
    val boxCode: String,
    val boxName: String,
    val boxLocation: String,
) {
    val title: String get() = name.ifBlank { "Без названия" }
    val boxLabel: String get() = if (boxCode.isBlank()) boxName else "$boxCode · $boxName"
    val quantityLabel: String
        get() = when {
            quantity.isBlank() && unit.isBlank() -> ""
            unit.isBlank() -> quantity
            quantity.isBlank() -> unit
            else -> "$quantity $unit"
        }

    val haystack: String
        get() = listOf(name, quantity, unit, note, details, boxCode, boxName, boxLocation)
            .joinToString(" ")
            .lowercase()
}

data class BoxOption(val id: String, val label: String, val itemCount: Int)

data class ConflictInfo(
    val key: String,
    val entityType: String,
    val entityId: String,
    val title: String,
    val localUpdatedAt: Long,
    val remoteUpdatedAt: Long,
    val local: Map<String, String>,
    val remote: Map<String, String>,
) {
    val isBox: Boolean get() = entityType == "BOX"

    /** Payload entries that make sense for a human. */
    fun visible(payload: Map<String, String>): List<Pair<String, String>> =
        payload.filterKeys { !it.startsWith("_") && it != "boxId" }.map { it.key to it.value }
}

data class ImportRun(
    val id: String,
    val spreadsheetId: String,
    val createdAt: Long,
    val boxCount: Int,
    val itemCount: Int,
    val skippedCount: Int,
    val summary: String,
)

internal fun BoxWithCount.toModel(): Box = Box(
    id = box.id,
    code = box.code,
    name = box.name,
    location = box.location,
    note = box.note,
    itemCount = itemCount,
    updatedAt = box.updatedAt,
    hasConflict = box.hasConflict,
    dirty = box.dirty,
)

internal fun ItemEntity.toModel(): Item = Item(
    id = id,
    boxId = boxId,
    name = name,
    quantity = quantity,
    unit = unit,
    details = details,
    note = note,
    updatedAt = updatedAt,
    hasConflict = hasConflict,
    dirty = dirty,
)

internal fun SearchRow.toModel(): SearchHit = SearchHit(
    itemId = itemId,
    name = itemName,
    quantity = quantity,
    unit = unit,
    note = note,
    details = details,
    boxId = boxId,
    boxCode = boxCode,
    boxName = boxName,
    boxLocation = boxLocation,
)
