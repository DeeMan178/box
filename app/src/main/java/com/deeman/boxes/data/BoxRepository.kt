package com.deeman.boxes.data

import androidx.room.withTransaction
import com.deeman.boxes.core.Ids
import com.deeman.boxes.core.Text
import com.deeman.boxes.core.Timestamps
import com.deeman.boxes.data.db.BoxEntity
import com.deeman.boxes.data.db.BoxesDatabase
import com.deeman.boxes.data.db.ItemEntity
import com.deeman.boxes.data.model.Box
import com.deeman.boxes.data.model.BoxDetails
import com.deeman.boxes.data.model.BoxOption
import com.deeman.boxes.data.model.ConflictInfo
import com.deeman.boxes.data.model.ImportRun
import com.deeman.boxes.data.model.Item
import com.deeman.boxes.data.model.SearchHit
import com.deeman.boxes.data.model.toModel
import com.deeman.boxes.remote.SheetSchema
import com.deeman.boxes.sync.MergeEngine
import com.deeman.boxes.sync.SyncEngine
import com.deeman.boxes.sync.SyncScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * The only thing the UI talks to. Every mutation writes to Room first (so it survives a crash or
 * a closed app) and then asks WorkManager for a background sync.
 */
class BoxRepository(
    private val db: BoxesDatabase,
    private val syncScheduler: SyncScheduler,
) {

    // ------------------------------------------------------------------ reads

    fun observeBoxes(): Flow<List<Box>> =
        db.boxDao().observeBoxes().map { boxes -> boxes.map { it.toModel() } }

    fun observeBoxOptions(): Flow<List<BoxOption>> =
        db.boxDao().observeBoxes().map { boxes ->
            boxes.map { row ->
                val code = row.box.code.trim()
                val name = row.box.name.trim()
                val label = when {
                    code.isBlank() && name.isBlank() -> "Без названия"
                    code.isBlank() -> name
                    name.isBlank() -> "Коробка $code"
                    else -> "$code · $name"
                }
                BoxOption(row.box.id, label, row.itemCount)
            }
        }

    fun observeBox(boxId: String): Flow<BoxDetails?> = combine(
        db.boxDao().observeBox(boxId),
        db.itemDao().observeByBox(boxId),
    ) { box, items ->
        box?.let { BoxDetails(it.toModel(), items.map { item -> item.toModel() }) }
    }

    fun observeItem(itemId: String): Flow<Item?> =
        db.itemDao().observeItem(itemId).map { it?.toModel() }

    fun observePendingCount(): Flow<Int> = combine(
        db.boxDao().observePendingBoxes(),
        db.itemDao().observePendingItems(),
    ) { boxes, items -> boxes + items }

    fun observeConflicts(): Flow<List<ConflictInfo>> =
        db.conflictDao().observeAll().map { conflicts ->
            conflicts.map { conflict ->
                ConflictInfo(
                    key = conflict.key,
                    entityType = conflict.entityType,
                    entityId = conflict.entityId,
                    title = conflict.title,
                    localUpdatedAt = conflict.localUpdatedAt,
                    remoteUpdatedAt = conflict.remoteUpdatedAt,
                    local = SyncEngine.payloadFromJson(conflict.localPayload),
                    remote = SyncEngine.payloadFromJson(conflict.remotePayload),
                )
            }
        }

    fun observeImportRuns(): Flow<List<ImportRun>> =
        db.importRunDao().observeAll().map { runs ->
            runs.map {
                ImportRun(
                    id = it.id,
                    spreadsheetId = it.spreadsheetId,
                    createdAt = it.createdAt,
                    boxCount = it.boxCount,
                    itemCount = it.itemCount,
                    skippedCount = it.skippedCount,
                    summary = it.summary,
                )
            }
        }

    suspend fun getBox(boxId: String): Box? = db.boxDao().get(boxId)?.let { box ->
        Box(
            id = box.id,
            code = box.code,
            name = box.name,
            location = box.location,
            note = box.note,
            itemCount = db.boxDao().countItems(box.id),
            updatedAt = box.updatedAt,
            hasConflict = box.hasConflict,
            dirty = box.dirty,
        )
    }

    suspend fun getItem(itemId: String): Item? = db.itemDao().get(itemId)?.toModel()

    // ------------------------------------------------------------------ boxes

    suspend fun createBox(code: String, name: String, location: String, note: String): String {
        val now = Timestamps.now()
        val box = SheetSchema.newBox(
            id = Ids.random(),
            code = code,
            name = name,
            location = location,
            note = note,
            now = now,
        )
        db.boxDao().upsert(box)
        syncScheduler.requestSync()
        return box.id
    }

    suspend fun updateBox(id: String, code: String, name: String, location: String, note: String) {
        val existing = db.boxDao().get(id) ?: return
        val updated = existing.copy(
            code = code.trim(),
            name = name.trim(),
            location = location.trim(),
            note = note.trim(),
            updatedAt = Timestamps.now(),
            dirty = true,
        )
        db.boxDao().upsert(SheetSchema.refreshDerived(updated))
        syncScheduler.requestSync()
    }

    /**
     * Deletes a box only when it is empty. Returns the amount of items that still block deletion,
     * so the UI can show an explicit warning instead of silently removing things.
     */
    suspend fun deleteBox(id: String): Int {
        val items = db.itemDao().getAll().count { it.boxId == id }
        if (items > 0) return items
        val box = db.boxDao().get(id) ?: return 0
        db.boxDao().upsert(box.copy(deleted = true, dirty = true, updatedAt = Timestamps.now()))
        syncScheduler.requestSync()
        return 0
    }

    // ------------------------------------------------------------------ items

    suspend fun createItem(
        boxId: String,
        name: String,
        quantity: String,
        unit: String,
        details: String,
        note: String,
    ): String {
        val now = Timestamps.now()
        val item = SheetSchema.newItem(
            id = Ids.random(),
            boxId = boxId,
            name = name,
            quantity = quantity,
            unit = unit,
            details = details,
            note = note,
            now = now,
        )
        db.itemDao().upsert(item)
        syncScheduler.requestSync()
        return item.id
    }

    suspend fun updateItem(
        id: String,
        boxId: String,
        name: String,
        quantity: String,
        unit: String,
        details: String,
        note: String,
    ) {
        val existing = db.itemDao().get(id) ?: return
        val updated = existing.copy(
            boxId = boxId,
            name = name.trim(),
            quantity = quantity.trim(),
            unit = unit.trim(),
            details = details.trim(),
            note = note.trim(),
            updatedAt = Timestamps.now(),
            dirty = true,
        )
        db.itemDao().upsert(SheetSchema.refreshDerived(updated))
        syncScheduler.requestSync()
    }

    suspend fun deleteItem(id: String) {
        val existing = db.itemDao().get(id) ?: return
        db.itemDao().upsert(existing.copy(deleted = true, dirty = true, updatedAt = Timestamps.now()))
        syncScheduler.requestSync()
    }

    // ------------------------------------------------------------------ search

    fun search(rawQuery: String, boxId: String?): Flow<List<SearchHit>> {
        val tokens = Text.normalize(rawQuery).split(' ').filter { it.isNotBlank() }
        val roomQuery = Text.escapeLike(tokens.firstOrNull().orEmpty())
        return db.itemDao().search(roomQuery, boxId).map { rows ->
            rows.map { it.toModel() }.filter { hit -> tokens.all { hit.haystack.contains(it) } }
        }
    }

    // --------------------------------------------------------------- conflicts

    suspend fun resolveConflict(key: String, keepLocal: Boolean) {
        val conflict = db.conflictDao().get(key) ?: return
        val now = Timestamps.now()
        if (conflict.entityType == MergeEngine.EntityType.BOX) {
            val local = db.boxDao().get(conflict.entityId)
            val payload = SyncEngine.payloadFromJson(if (keepLocal) conflict.localPayload else conflict.remotePayload)
            val updated: BoxEntity? = when {
                keepLocal && local != null -> local.copy(
                    updatedAt = now,
                    // null = "no common base": the next sync pushes this version over the sheet row
                    // instead of reporting the very same conflict again.
                    syncedUpdatedAt = null,
                    dirty = true,
                    hasConflict = false,
                    deleted = false,
                )
                keepLocal -> SheetSchema.newBox(
                    id = conflict.entityId,
                    code = payload["Код"].orEmpty(),
                    name = payload["Название"].orEmpty(),
                    location = payload["Место хранения"].orEmpty(),
                    note = payload["Примечание"].orEmpty(),
                    now = now,
                )
                local != null -> local.copy(
                    code = payload["Код"].orEmpty(),
                    name = payload["Название"].orEmpty(),
                    location = payload["Место хранения"].orEmpty(),
                    note = payload["Примечание"].orEmpty(),
                    updatedAt = conflict.remoteUpdatedAt,
                    syncedUpdatedAt = conflict.remoteUpdatedAt,
                    dirty = false,
                    hasConflict = false,
                )
                else -> null
            }
            if (updated != null) db.boxDao().upsert(SheetSchema.refreshDerived(updated))
        } else {
            val local = db.itemDao().get(conflict.entityId)
            val payload = SyncEngine.payloadFromJson(if (keepLocal) conflict.localPayload else conflict.remotePayload)
            val remoteBoxId = payload["boxId"]
            val updated: ItemEntity? = when {
                keepLocal && local != null -> local.copy(
                    updatedAt = now,
                    // null = "no common base": the next sync pushes this version over the sheet row
                    // instead of reporting the very same conflict again.
                    syncedUpdatedAt = null,
                    dirty = true,
                    hasConflict = false,
                    deleted = false,
                )
                keepLocal -> SheetSchema.newItem(
                    id = conflict.entityId,
                    boxId = payload["boxId"].orEmpty(),
                    name = payload["Название"].orEmpty(),
                    quantity = payload["Количество"].orEmpty(),
                    unit = payload["Единица"].orEmpty(),
                    details = payload["Подробности"].orEmpty(),
                    note = payload["Примечание"].orEmpty(),
                    now = now,
                )
                local != null -> local.copy(
                    boxId = remoteBoxId ?: local.boxId,
                    name = payload["Название"].orEmpty(),
                    quantity = payload["Количество"].orEmpty(),
                    unit = payload["Единица"].orEmpty(),
                    details = payload["Подробности"].orEmpty(),
                    note = payload["Примечание"].orEmpty(),
                    updatedAt = conflict.remoteUpdatedAt,
                    syncedUpdatedAt = conflict.remoteUpdatedAt,
                    dirty = false,
                    hasConflict = false,
                )
                else -> null
            }
            if (updated != null) db.itemDao().upsert(SheetSchema.refreshDerived(updated))
        }
        db.conflictDao().delete(key)
        syncScheduler.requestSync()
    }

    // ---------------------------------------------------------------- importer

    suspend fun recordImportRun(
        id: String,
        spreadsheetId: String,
        boxCount: Int,
        itemCount: Int,
        skippedCount: Int,
        summary: String,
    ) {
        db.importRunDao().upsert(
            com.deeman.boxes.data.db.ImportRunEntity(
                id = id,
                spreadsheetId = spreadsheetId,
                createdAt = Timestamps.now(),
                boxCount = boxCount,
                itemCount = itemCount,
                skippedCount = skippedCount,
                summary = summary,
            ),
        )
    }

    /** Undo of an explicit import: items are marked as deleted and later removed from the sheet. */
    suspend fun undoImport(runId: String): Int {
        val now = Timestamps.now()
        val items = db.itemDao().byImportRun(runId)
        val boxes = db.boxDao().getAll().filter { it.importRunId == runId }
        var removed = 0
        db.withTransaction {
            for (item in items) {
                if (item.deleted) continue
                db.itemDao().upsert(item.copy(deleted = true, dirty = true, updatedAt = now))
                removed++
            }
            for (box in boxes) {
                if (db.boxDao().countItems(box.id) == 0) {
                    db.boxDao().upsert(
                        box.copy(deleted = true, dirty = true, updatedAt = now),
                    )
                }
            }
        }
        if (removed > 0) syncScheduler.requestSync()
        return removed
    }

    // ------------------------------------------------------------- maintenance

    suspend fun hardDeleteAllLocalData() {
        db.withTransaction {
            db.itemDao().deleteByIds(db.itemDao().getAll().map { it.id })
            db.boxDao().deleteByIds(db.boxDao().getAll().map { it.id })
            db.conflictDao().clear()
        }
    }
}
