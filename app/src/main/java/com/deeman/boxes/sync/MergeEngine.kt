package com.deeman.boxes.sync

import com.deeman.boxes.core.Text
import com.deeman.boxes.data.db.BoxEntity
import com.deeman.boxes.data.db.ItemEntity
import com.deeman.boxes.remote.RemoteBox
import com.deeman.boxes.remote.RemoteItem
import com.deeman.boxes.remote.SheetSchema

/**
 * Pure merge logic between the local Room database and the spreadsheet.
 *
 * Rules (per record):
 *  - only in the sheet  -> insert locally (nothing is lost, nothing is auto-created in the sheet)
 *  - only locally, never synced -> push (new record)
 *  - only locally, already synced, unchanged locally -> the sheet row disappeared: delete locally
 *  - changed on one side only -> that side wins
 *  - changed on both sides -> CONFLICT, nothing is overwritten, the user chooses
 *  - changed locally but never synced to this row (`syncedUpdatedAt == null`) -> push it: there is no
 *    common base to compare with, and this is also the state right after the user chose "оставить моё"
 *
 * "Changed locally" is tracked by the `dirty` flag, "changed remotely" by comparing the sheet
 * timestamp with the value we last successfully wrote (`syncedUpdatedAt`).
 */
object MergeEngine {

    /** Box used when the sheet contains items whose box id does not exist. Keeps orphaned rows visible. */
    const val ORPHAN_BOX_ID = "00000000-0000-4000-8000-000000000000"
    const val ORPHAN_BOX_CODE = "?"
    const val ORPHAN_BOX_NAME = "Неизвестная коробка"

    data class DetectedConflict(
        val entityType: String,
        val entityId: String,
        val title: String,
        val localUpdatedAt: Long,
        val remoteUpdatedAt: Long,
        val localPayload: Map<String, String>,
        val remotePayload: Map<String, String>,
    )

    data class Plan(
        val insertBoxes: List<BoxEntity> = emptyList(),
        val updateBoxes: List<BoxEntity> = emptyList(),
        val deleteBoxIds: List<String> = emptyList(),
        val insertItems: List<ItemEntity> = emptyList(),
        val updateItems: List<ItemEntity> = emptyList(),
        val deleteItemIds: List<String> = emptyList(),
        val conflicts: List<DetectedConflict> = emptyList(),
        val ignoredRemoteBoxRows: Int = 0,
        val ignoredRemoteItemRows: Int = 0,
    ) {
        val isEmpty: Boolean
            get() = insertBoxes.isEmpty() && updateBoxes.isEmpty() && deleteBoxIds.isEmpty() &&
                insertItems.isEmpty() && updateItems.isEmpty() && deleteItemIds.isEmpty() &&
                conflicts.isEmpty()
    }

    fun plan(
        localBoxes: List<BoxEntity>,
        localItems: List<ItemEntity>,
        remoteBoxes: List<RemoteBox>,
        remoteItems: List<RemoteItem>,
        now: Long,
        ignoredBoxRows: Int = 0,
        ignoredItemRows: Int = 0,
    ): Plan {
        val insertBoxes = mutableListOf<BoxEntity>()
        val updateBoxes = mutableListOf<BoxEntity>()
        val deleteBoxIds = mutableListOf<String>()
        val insertItems = mutableListOf<ItemEntity>()
        val updateItems = mutableListOf<ItemEntity>()
        val deleteItemIds = mutableListOf<String>()
        val conflicts = mutableListOf<DetectedConflict>()

        val localBoxById = localBoxes.associateBy { it.id }
        val remoteBoxById = remoteBoxes.filter { it.id.isNotBlank() }.associateBy { it.id }
        val localItemById = localItems.associateBy { it.id }
        val remoteItemById = remoteItems.filter { it.id.isNotBlank() }.associateBy { it.id }

        // ---------- boxes: remote -> local ----------
        for (remote in remoteBoxById.values) {
            val local = localBoxById[remote.id]
            if (local == null) {
                insertBoxes += SheetSchema.boxFromRemote(remote, now)
                continue
            }
            if (local.deleted || local.hasConflict) continue
            val base = local.syncedUpdatedAt
            val localChanged = local.dirty
            val remoteChanged = remoteChanged(base, remote.updatedAt)
            when {
                !localChanged && remoteChanged -> updateBoxes += SheetSchema.boxFromRemote(remote, now)
                localChanged && base == null -> Unit // never synced on this device: local version is pushed
                localChanged && remoteChanged -> conflicts += DetectedConflict(
                    entityType = EntityType.BOX,
                    entityId = local.id,
                    title = local.code.ifBlank { local.name }.ifBlank { "Коробка" },
                    localUpdatedAt = local.updatedAt,
                    remoteUpdatedAt = remote.updatedAt ?: 0L,
                    localPayload = SheetSchema.boxPayload(local),
                    remotePayload = SheetSchema.remoteBoxPayload(remote),
                )
            }
        }

        // ---------- boxes: local -> gone from sheet ----------
        for (local in localBoxes) {
            if (remoteBoxById.containsKey(local.id)) continue
            if (local.deleted || local.hasConflict) continue
            val base = local.syncedUpdatedAt
            val localChanged = local.dirty
            val hasItems = localItems.any { it.boxId == local.id && !it.deleted }
            when {
                // Removed in the sheet by the user and untouched locally: follow the sheet.
                !localChanged && base != null && !hasItems -> deleteBoxIds += local.id
                // Anything else: keep the box (data is never dropped silently); it will be pushed back.
                else -> Unit
            }
        }

        // ---------- orphan items / boxes ----------
        val knownBoxIds = (localBoxById.keys + insertBoxes.map { it.id } + remoteBoxById.keys).toMutableSet()
        val orphanItemSources = remoteItems.filter { it.id.isNotBlank() && it.boxId.isNotBlank() && it.boxId !in knownBoxIds }
            .takeIf { it.isNotEmpty() }

        if (orphanItemSources != null) {
            if (ORPHAN_BOX_ID !in knownBoxIds) {
                insertBoxes += SheetSchema.newBox(
                    id = ORPHAN_BOX_ID,
                    code = ORPHAN_BOX_CODE,
                    name = ORPHAN_BOX_NAME,
                    location = "",
                    note = "Создана приложением: в таблице есть вещи со ссылкой на несуществующую коробку.",
                    now = now,
                )
                knownBoxIds += ORPHAN_BOX_ID
            }
        }

        // ---------- items: remote -> local ----------
        for (remote in remoteItemById.values) {
            val local = localItemById[remote.id]
            val targetBoxId = if (remote.boxId in knownBoxIds) remote.boxId else ORPHAN_BOX_ID
            if (local == null) {
                val entity = SheetSchema.itemFromRemote(remote, now)
                insertItems += if (targetBoxId != remote.boxId) {
                    SheetSchema.refreshDerived(entity.copy(boxId = targetBoxId, dirty = true, syncedUpdatedAt = null))
                } else {
                    entity
                }
                continue
            }
            if (local.deleted || local.hasConflict) continue
            val base = local.syncedUpdatedAt
            val localChanged = local.dirty
            val remoteChanged = remoteChanged(base, remote.updatedAt)
            when {
                !localChanged && remoteChanged -> updateItems += SheetSchema.itemFromRemote(remote, now)
                localChanged && base == null -> Unit // never synced on this device: local version is pushed
                localChanged && remoteChanged -> conflicts += DetectedConflict(
                    entityType = EntityType.ITEM,
                    entityId = local.id,
                    title = local.name.ifBlank { "Вещь" },
                    localUpdatedAt = local.updatedAt,
                    remoteUpdatedAt = remote.updatedAt ?: 0L,
                    localPayload = SheetSchema.itemPayload(local),
                    remotePayload = SheetSchema.remoteItemPayload(remote),
                )
            }
        }

        // ---------- items: local -> gone from sheet ----------
        for (local in localItems) {
            if (remoteItemById.containsKey(local.id)) continue
            if (local.deleted || local.hasConflict) continue
            val base = local.syncedUpdatedAt
            val localChanged = local.dirty
            if (!localChanged && base != null) deleteItemIds += local.id
            // Otherwise the item was created or edited locally before the sheet ever got it: keep it.
        }

        return Plan(
            insertBoxes = insertBoxes,
            updateBoxes = updateBoxes,
            deleteBoxIds = deleteBoxIds,
            insertItems = insertItems,
            updateItems = updateItems,
            deleteItemIds = deleteItemIds,
            conflicts = conflicts,
            ignoredRemoteBoxRows = ignoredBoxRows,
            ignoredRemoteItemRows = ignoredItemRows,
        )
    }

    /**
     * Was the sheet row modified after the version this device last saw?
     * An unreadable timestamp is treated conservatively: if we had a known base, assume "changed".
     */
    private fun remoteChanged(base: Long?, remoteUpdatedAt: Long?): Boolean = when {
        remoteUpdatedAt == null -> base != null
        base == null -> true
        else -> remoteUpdatedAt != base
    }

    object EntityType {
        const val BOX = "BOX"
        const val ITEM = "ITEM"
    }

    fun conflictKey(entityType: String, entityId: String): String = "$entityType:$entityId"

    fun normalizeForSearch(query: String): String = Text.normalize(query)
}
