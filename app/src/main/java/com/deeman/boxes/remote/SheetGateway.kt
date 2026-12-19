package com.deeman.boxes.remote

import com.deeman.boxes.data.db.BoxEntity
import com.deeman.boxes.data.db.ItemEntity
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class RemoteSnapshot(
    val boxes: List<RemoteBox>,
    val items: List<RemoteItem>,
    val ignoredBoxRows: Int,
    val ignoredItemRows: Int,
)

data class EnsureResult(
    val createdTabs: List<String>,
    val headersWritten: List<String>,
    val protectedColumnsAdded: Int,
)

data class PushRequest(
    val boxes: List<BoxEntity>,
    val items: List<ItemEntity>,
    val remoteBoxRows: Map<String, Int>,
    val remoteItemRows: Map<String, Int>,
    val boxSheetId: Int,
    val itemSheetId: Int,
)

data class PushResult(val written: Int, val deleted: Int)

/**
 * Higher level spreadsheet operations: read everything, prepare the tab structure, write changes.
 * Row numbers are always resolved from a fresh read, never cached across syncs.
 */
class SheetGateway(private val api: SheetsApi) {

    suspend fun readMeta(spreadsheetId: String): SpreadsheetMeta = api.getMeta(spreadsheetId)

    suspend fun readSnapshot(spreadsheetId: String): RemoteSnapshot {
        val boxRows = api.getValues(spreadsheetId, SheetSchema.boxRange())
        val itemRows = api.getValues(spreadsheetId, SheetSchema.itemRange())

        var ignoredBoxes = 0
        val boxes = mutableListOf<RemoteBox>()
        boxRows.forEachIndexed { index, cells ->
            val rowNumber = index + 1
            if (index == 0 && SheetSchema.isHeaderRow(cells)) return@forEachIndexed
            if (cells.all { it.isNullOrBlank() }) return@forEachIndexed
            val parsed = SheetSchema.parseBoxRow(cells, rowNumber)
            if (parsed == null) ignoredBoxes++ else boxes += parsed
        }

        var ignoredItems = 0
        val items = mutableListOf<RemoteItem>()
        itemRows.forEachIndexed { index, cells ->
            val rowNumber = index + 1
            if (index == 0 && SheetSchema.isHeaderRow(cells)) return@forEachIndexed
            if (cells.all { it.isNullOrBlank() }) return@forEachIndexed
            val parsed = SheetSchema.parseItemRow(cells, rowNumber)
            if (parsed == null) ignoredItems++ else items += parsed
        }

        return RemoteSnapshot(boxes = boxes, items = items, ignoredBoxRows = ignoredBoxes, ignoredItemRows = ignoredItems)
    }

    /**
     * Explicit user action ("Подготовить таблицу"): creates the missing tabs, writes header rows
     * into empty ones and adds warning-only protections to service columns.
     * Existing data rows are never touched.
     */
    suspend fun ensureStructure(spreadsheetId: String): EnsureResult {
        var meta = api.getMeta(spreadsheetId)
        val missing = SheetSchema.REQUIRED_TABS.filterNot { it in meta.titles }
        if (missing.isNotEmpty()) {
            val requests = buildJsonArray {
                missing.forEach { tab ->
                    addJsonObject {
                        put(
                            "addSheet",
                            buildJsonObject {
                                put(
                                    "properties",
                                    buildJsonObject {
                                        put("title", tab)
                                        put("gridProperties", buildJsonObject { put("frozenRowCount", 1) })
                                    },
                                )
                            },
                        )
                    }
                }
            }
            api.batchUpdate(spreadsheetId, requests)
            meta = api.getMeta(spreadsheetId)
        }

        // Headers are written only when the first row of a tab is empty, so existing user data is safe.
        val headerUpdates = mutableListOf<ValueUpdate>()
        val headersWritten = mutableListOf<String>()
        val headerPlan = listOf(
            SheetSchema.BOXES_TAB to SheetSchema.BOX_HEADERS,
            SheetSchema.ITEMS_TAB to SheetSchema.ITEM_HEADERS,
            SheetSchema.META_TAB to SheetSchema.META_HEADERS,
        )
        for ((tab, headers) in headerPlan) {
            val firstRow = runCatching {
                api.getValues(spreadsheetId, "${SheetSchema.quoteTab(tab)}!A1:${columnLetter(headers.size)}1")
            }.getOrDefault(emptyList())
            val isEmpty = firstRow.isEmpty() || firstRow.first().all { it.isNullOrBlank() }
            if (isEmpty) {
                headerUpdates += ValueUpdate(
                    range = "${SheetSchema.quoteTab(tab)}!A1:${columnLetter(headers.size)}1",
                    values = listOf(headers),
                )
                headersWritten += tab
            }
        }
        api.batchUpdateValues(spreadsheetId, headerUpdates)

        api.batchUpdateValues(
            spreadsheetId,
            listOf(
                ValueUpdate(
                    range = "${SheetSchema.quoteTab(SheetSchema.META_TAB)}!A2:B3",
                    values = listOf(
                        listOf("schemaVersion", SheetSchema.SCHEMA_VERSION.toString()),
                        listOf("app", "Коробки (Android)"),
                    ),
                ),
            ),
        )

        var protectedAdded = 0
        val protectionRequests = buildJsonArray {
            val boxSheetId = meta.tab(SheetSchema.BOXES_TAB)?.sheetId
            val itemSheetId = meta.tab(SheetSchema.ITEMS_TAB)?.sheetId
            if (boxSheetId != null && PROTECTION_BOX_ID !in meta.protectionDescriptions) {
                add(protectionRequest(boxSheetId, 0, 1, PROTECTION_BOX_ID))
                protectedAdded++
            }
            if (boxSheetId != null && PROTECTION_BOX_DATE !in meta.protectionDescriptions) {
                add(protectionRequest(boxSheetId, SheetSchema.BOX_HEADERS.size - 1, SheetSchema.BOX_HEADERS.size, PROTECTION_BOX_DATE))
                protectedAdded++
            }
            if (itemSheetId != null && PROTECTION_ITEM_ID !in meta.protectionDescriptions) {
                add(protectionRequest(itemSheetId, 0, 1, PROTECTION_ITEM_ID))
                protectedAdded++
            }
            if (itemSheetId != null && PROTECTION_ITEM_DATE !in meta.protectionDescriptions) {
                add(protectionRequest(itemSheetId, SheetSchema.ITEM_HEADERS.size - 1, SheetSchema.ITEM_HEADERS.size, PROTECTION_ITEM_DATE))
                protectedAdded++
            }
        }
        if (protectionRequests.isNotEmpty()) {
            // Protection needs edit rights; a read-only or shared table must not fail the whole setup.
            val added = runCatching {
                api.batchUpdate(spreadsheetId, protectionRequests)
                protectedAdded
            }.getOrDefault(0)
            protectedAdded = added
        }

        return EnsureResult(createdTabs = missing, headersWritten = headersWritten, protectedColumnsAdded = protectedAdded)
    }

    /** Writes changed rows, appends new rows and deletes removed rows. */
    suspend fun push(spreadsheetId: String, request: PushRequest): PushResult {
        val valueUpdates = mutableListOf<ValueUpdate>()
        val boxAppends = mutableListOf<List<String>>()
        val itemAppends = mutableListOf<List<String>>()
        val deletions = mutableListOf<Pair<Int, Int>>() // sheetId to zero-based row index
        var written = 0

        for (box in request.boxes) {
            val rowNumber = request.remoteBoxRows[box.id]
            if (box.deleted) {
                if (rowNumber != null) deletions += request.boxSheetId to (rowNumber - 1)
                continue
            }
            if (rowNumber != null) {
                valueUpdates += ValueUpdate("${SheetSchema.BOXES_TAB}!A$rowNumber", listOf(SheetSchema.boxValues(box)))
            } else {
                boxAppends += SheetSchema.boxValues(box)
            }
            written++
        }

        for (item in request.items) {
            val rowNumber = request.remoteItemRows[item.id]
            if (item.deleted) {
                if (rowNumber != null) deletions += request.itemSheetId to (rowNumber - 1)
                continue
            }
            if (rowNumber != null) {
                valueUpdates += ValueUpdate("${SheetSchema.ITEMS_TAB}!A$rowNumber", listOf(SheetSchema.itemValues(item)))
            } else {
                itemAppends += SheetSchema.itemValues(item)
            }
            written++
        }

        api.batchUpdateValues(spreadsheetId, valueUpdates)
        api.appendValues(spreadsheetId, SheetSchema.boxAppendRange(), boxAppends)
        api.appendValues(spreadsheetId, SheetSchema.itemAppendRange(), itemAppends)

        val deletedRows = deletions.size
        if (deletions.isNotEmpty()) {
            val ordered = deletions.sortedByDescending { it.second }
            val requests: JsonArray = buildJsonArray {
                ordered.forEach { (sheetId, rowIndex) ->
                    addJsonObject {
                        put(
                            "deleteDimension",
                            buildJsonObject {
                                put(
                                    "range",
                                    buildJsonObject {
                                        put("sheetId", sheetId)
                                        put("dimension", "ROWS")
                                        put("startIndex", rowIndex)
                                        put("endIndex", rowIndex + 1)
                                    },
                                )
                            },
                        )
                    }
                }
            }
            api.batchUpdate(spreadsheetId, requests)
        }

        return PushResult(written = written, deleted = deletedRows)
    }

    private fun protectionRequest(sheetId: Int, startColumn: Int, endColumn: Int, description: String) =
        buildJsonObject {
            put(
                "addProtectedRange",
                buildJsonObject {
                    put(
                        "protectedRange",
                        buildJsonObject {
                            put(
                                "range",
                                buildJsonObject {
                                    put("sheetId", sheetId)
                                    put("startColumnIndex", startColumn)
                                    put("endColumnIndex", endColumn)
                                },
                            )
                            put("description", description)
                            put("warningOnly", true)
                        },
                    )
                },
            )
        }

    companion object {
        const val PROTECTION_BOX_ID = "Служебный столбец ID (коробки)"
        const val PROTECTION_BOX_DATE = "Служебный столбец «Дата изменения» (коробки)"
        const val PROTECTION_ITEM_ID = "Служебный столбец ID (вещи)"
        const val PROTECTION_ITEM_DATE = "Служебный столбец «Дата изменения» (вещи)"

        private val alphabet = ('A'..'Z').toList()

        fun columnLetter(columnCount: Int): String {
            if (columnCount <= 0) return "A"
            return if (columnCount <= 26) {
                alphabet[columnCount - 1].toString()
            } else {
                val first = (columnCount - 1) / 26
                val second = (columnCount - 1) % 26
                "${alphabet[first - 1]}${alphabet[second]}"
            }
        }
    }
}
