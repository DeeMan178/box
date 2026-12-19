package com.deeman.boxes.importer

import androidx.room.withTransaction
import com.deeman.boxes.core.Ids
import com.deeman.boxes.core.Timestamps
import com.deeman.boxes.data.BoxRepository
import com.deeman.boxes.data.db.BoxesDatabase
import com.deeman.boxes.remote.SheetSchema
import com.deeman.boxes.remote.SheetsApi
import com.deeman.boxes.sync.SyncScheduler

data class ImportTabPreview(
    val tab: String,
    val detectedRows: Int,
    val newRows: Int,
    val alreadyImported: Int,
    val samples: List<String>,
    val headerDetected: Boolean,
)

data class ImportPreview(
    val tabs: List<ImportTabPreview>,
    val emptyTabs: List<String>,
)

data class ImportSummary(
    val runId: String,
    val boxesCreated: Int,
    val itemsCreated: Int,
    val skipped: Int,
    val perTab: List<String>,
)

/**
 * Explicit, one-way import of the old "one tab per box" spreadsheet into the new two-tab schema.
 *
 * Safety rules:
 *  - source tabs are only ever read, never modified or deleted;
 *  - ids are deterministic (spreadsheet + tab + row content), so running the import twice does not
 *    create duplicates;
 *  - the run is recorded and can be undone from the settings screen;
 *  - ambiguous rows keep their original text in "Подробности".
 */
class LegacyImporter(
    private val api: SheetsApi,
    private val db: BoxesDatabase,
    private val repository: BoxRepository,
    private val syncScheduler: SyncScheduler,
) {

    suspend fun preview(spreadsheetId: String): ImportPreview {
        val meta = api.getMeta(spreadsheetId)
        val candidates = meta.tabs.map { it.title }.filterNot { it in SheetSchema.REQUIRED_TABS }
        val existingItemIds = db.itemDao().getAll().map { it.id }.toHashSet()

        val tabs = mutableListOf<ImportTabPreview>()
        val empty = mutableListOf<String>()
        for (tab in candidates) {
            val parsed = parseTab(spreadsheetId, tab)
            if (parsed.items.isEmpty()) {
                empty += tab
                continue
            }
            val ids = itemIds(spreadsheetId, tab, parsed.items)
            tabs += ImportTabPreview(
                tab = tab,
                detectedRows = parsed.items.size,
                newRows = ids.count { it !in existingItemIds },
                alreadyImported = ids.count { it in existingItemIds },
                samples = parsed.items.take(3).map { it.name },
                headerDetected = parsed.headerDetected,
            )
        }
        return ImportPreview(tabs = tabs, emptyTabs = empty)
    }

    suspend fun run(spreadsheetId: String, tabs: List<String>): ImportSummary {
        val runId = Ids.random()
        val now = Timestamps.now()
        // Network first, database transaction second: never keep a transaction open over HTTP.
        val reads = tabs.map { tab -> tab to parseTab(spreadsheetId, tab) }

        var boxesCreated = 0
        var itemsCreated = 0
        var skipped = 0
        val perTab = mutableListOf<String>()

        db.withTransaction {
            for ((tab, parsed) in reads) {
                if (parsed.items.isEmpty()) {
                    perTab += "$tab: нет данных"
                    continue
                }
                val boxId = Ids.deterministic("box", spreadsheetId, tab)
                val code = BoxTabParser.boxCodeFromTab(tab)
                val existingBox = db.boxDao().get(boxId)
                if (existingBox == null) {
                    db.boxDao().upsert(
                        SheetSchema.newBox(
                            id = boxId,
                            code = code,
                            name = tab,
                            location = "",
                            note = "Импортировано из вкладки «$tab»",
                            now = now,
                            importRunId = runId,
                        ),
                    )
                    boxesCreated++
                } else if (existingBox.deleted) {
                    db.boxDao().upsert(existingBox.copy(deleted = false, dirty = true, updatedAt = now))
                }

                val ids = itemIds(spreadsheetId, tab, parsed.items)
                var createdHere = 0
                var skippedHere = 0
                parsed.items.forEachIndexed { index, item ->
                    val itemId = ids[index]
                    val existing = db.itemDao().get(itemId)
                    when {
                        existing == null -> {
                            db.itemDao().upsert(
                                SheetSchema.newItem(
                                    id = itemId,
                                    boxId = boxId,
                                    name = item.name,
                                    quantity = item.quantity,
                                    unit = item.unit,
                                    details = item.details,
                                    note = item.note,
                                    now = now,
                                    importRunId = runId,
                                ),
                            )
                            createdHere++
                        }
                        existing.deleted -> {
                            db.itemDao().upsert(existing.copy(deleted = false, dirty = true, updatedAt = now))
                            createdHere++
                        }
                        else -> skippedHere++
                    }
                }
                itemsCreated += createdHere
                skipped += skippedHere
                perTab += "$tab: +$createdHere (уже было: $skippedHere)"
            }
        }

        repository.recordImportRun(
            id = runId,
            spreadsheetId = spreadsheetId,
            boxCount = boxesCreated,
            itemCount = itemsCreated,
            skippedCount = skipped,
            summary = perTab.joinToString("; "),
        )
        if (itemsCreated > 0 || boxesCreated > 0) syncScheduler.requestSync()

        return ImportSummary(
            runId = runId,
            boxesCreated = boxesCreated,
            itemsCreated = itemsCreated,
            skipped = skipped,
            perTab = perTab,
        )
    }

    private suspend fun parseTab(spreadsheetId: String, tab: String): BoxTabParser.Result {
        val range = "${SheetSchema.quoteTab(tab)}!A1:Z2000"
        val values = api.getValues(spreadsheetId, range)
        return BoxTabParser.parse(values)
    }

    private fun itemIds(spreadsheetId: String, tab: String, items: List<BoxTabParser.ParsedItem>): List<String> {
        val counters = mutableMapOf<String, Int>()
        return items.map { item ->
            val occurrence = counters.getOrDefault(item.key, 0)
            counters[item.key] = occurrence + 1
            Ids.deterministic("item", spreadsheetId, tab, item.key, occurrence.toString())
        }
    }
}
