package com.deeman.boxes.sync

import com.deeman.boxes.core.Timestamps
import com.deeman.boxes.data.db.BoxesDatabase
import com.deeman.boxes.data.db.ConflictEntity
import com.deeman.boxes.data.prefs.AppPreferences
import com.deeman.boxes.remote.SheetGateway
import com.deeman.boxes.remote.SheetSchema
import com.deeman.boxes.remote.SheetsApiException
import com.deeman.boxes.remote.SheetsNetworkException
import com.deeman.boxes.remote.TokenUnavailableException
import com.deeman.boxes.remote.PushRequest
import com.deeman.boxes.remote.PushResult
import com.deeman.boxes.remote.SpreadsheetMeta
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Two-way synchronisation between Room (source of truth for the UI) and one Google Spreadsheet.
 *
 * Order of operations:
 *  1. read the sheet (row numbers included),
 *  2. merge it into Room - conflicts are recorded, never auto-overwritten,
 *  3. push local changes (updates, appends, deletions),
 *  4. only after the sheet confirmed the write, clear the "dirty" flags.
 *
 * Everything is offline-first: if any step fails, local data and pending flags stay as they are.
 */
class SyncEngine(
    private val db: BoxesDatabase,
    private val gateway: SheetGateway,
    private val prefs: AppPreferences,
    private val status: SyncStatusStore,
    private val tokenProvider: () -> String?,
) {
    private val mutex = Mutex()

    suspend fun sync(): SyncOutcome = mutex.withLock { runSync() }

    private suspend fun runSync(): SyncOutcome {
        val spreadsheetId = prefs.currentSpreadsheetId()
        if (spreadsheetId.isNullOrBlank()) {
            val outcome = SyncOutcome.NotConfigured
            status.applyOutcome(outcome, null)
            return outcome
        }
        if (tokenProvider().isNullOrBlank()) {
            val outcome = SyncOutcome.NeedSignIn
            status.applyOutcome(outcome, null)
            return outcome
        }

        status.setPhase(SyncPhase.SYNCING)
        return try {
            val meta = gateway.readMeta(spreadsheetId)
            val missing = SheetSchema.REQUIRED_TABS.filterNot { it in meta.titles }
            if (missing.isNotEmpty()) {
                val outcome = SyncOutcome.StructureMissing(missing)
                status.applyOutcome(outcome, null)
                return outcome
            }

            val snapshot = gateway.readSnapshot(spreadsheetId)
            val now = Timestamps.now()
            val localBoxes = db.boxDao().getAll()
            val localItems = db.itemDao().getAll()
            val plan = MergeEngine.plan(
                localBoxes = localBoxes,
                localItems = localItems,
                remoteBoxes = snapshot.boxes,
                remoteItems = snapshot.items,
                now = now,
                ignoredBoxRows = snapshot.ignoredBoxRows,
                ignoredItemRows = snapshot.ignoredItemRows,
            )
            applyPlan(plan, now)

            val pushResult = pushPendingChanges(spreadsheetId, meta)

            val conflictCount = db.conflictDao().getAll().size
            val fetched = plan.insertBoxes.size + plan.insertItems.size +
                plan.updateBoxes.size + plan.updateItems.size
            val outcome = SyncOutcome.Success(
                fetched = fetched,
                pushed = pushResult.written,
                deleted = pushResult.deleted,
                conflicts = conflictCount,
                ignoredRows = snapshot.ignoredBoxRows + snapshot.ignoredItemRows,
            )
            val finishedAt = Timestamps.now()
            prefs.setLastSync(finishedAt, null)
            status.applyOutcome(outcome, finishedAt)
            outcome
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: TokenUnavailableException) {
            SyncOutcome.NeedSignIn.also { status.applyOutcome(it, null) }
        } catch (error: SheetsNetworkException) {
            SyncOutcome.Offline(error.message ?: "Нет подключения к интернету").also { recordFailure(it) }
        } catch (error: SheetsApiException) {
            SyncOutcome.Failure(describe(error)).also { recordFailure(it) }
        } catch (error: Exception) {
            SyncOutcome.Failure(error.message ?: "Неизвестная ошибка синхронизации").also { recordFailure(it) }
        }
    }

    private suspend fun recordFailure(outcome: SyncOutcome) {
        val message = when (outcome) {
            is SyncOutcome.Failure -> outcome.message
            is SyncOutcome.Offline -> outcome.message
            else -> null
        }
        prefs.setLastSync(null, message)
        status.applyOutcome(outcome, null)
    }

    private fun describe(error: SheetsApiException): String = when (error.statusCode) {
        401 -> "Google отклонил токен доступа. Войдите заново в настройках."
        403 -> "Нет прав на изменение таблицы (или закончилась квота Google API): ${error.message}"
        404 -> "Таблица не найдена. Проверьте ссылку и доступ аккаунта."
        else -> "Ошибка Google Таблиц (${error.statusCode}): ${error.message}"
    }

    private suspend fun applyPlan(plan: MergeEngine.Plan, now: Long) {
        db.withTransaction {
            if (plan.insertBoxes.isNotEmpty()) db.boxDao().upsertAll(plan.insertBoxes)
            if (plan.updateBoxes.isNotEmpty()) db.boxDao().upsertAll(plan.updateBoxes)
            if (plan.insertItems.isNotEmpty()) db.itemDao().upsertAll(plan.insertItems)
            if (plan.updateItems.isNotEmpty()) db.itemDao().upsertAll(plan.updateItems)
            if (plan.deleteItemIds.isNotEmpty()) db.itemDao().deleteByIds(plan.deleteItemIds)
            if (plan.deleteBoxIds.isNotEmpty()) db.boxDao().deleteByIds(plan.deleteBoxIds)

            if (plan.conflicts.isNotEmpty()) {
                db.conflictDao().upsertAll(plan.conflicts.map { it.toEntity(now) })
                val boxIds = plan.conflicts.filter { it.entityType == MergeEngine.EntityType.BOX }.map { it.entityId }
                val itemIds = plan.conflicts.filter { it.entityType == MergeEngine.EntityType.ITEM }.map { it.entityId }
                val boxes = boxIds.mapNotNull { db.boxDao().get(it) }.map { it.copy(hasConflict = true) }
                if (boxes.isNotEmpty()) db.boxDao().upsertAll(boxes)
                val items = itemIds.mapNotNull { db.itemDao().get(it) }.map { it.copy(hasConflict = true) }
                if (items.isNotEmpty()) db.itemDao().upsertAll(items)
            }
        }
    }

    private suspend fun pushPendingChanges(spreadsheetId: String, meta: SpreadsheetMeta): PushResult {
        val pendingBoxes = db.boxDao().getPending().filterNot { it.hasConflict }
        val pendingItems = db.itemDao().getPending().filterNot { it.hasConflict }
        if (pendingBoxes.isEmpty() && pendingItems.isEmpty()) return PushResult(written = 0, deleted = 0)

        // Fresh row numbers: another device may have moved rows since the pull a moment ago.
        val snapshot = gateway.readSnapshot(spreadsheetId)
        val boxRows = snapshot.boxes.associate { it.id to it.rowNumber }
        val itemRows = snapshot.items.associate { it.id to it.rowNumber }

        val result = gateway.push(
            spreadsheetId,
            PushRequest(
                boxes = pendingBoxes,
                items = pendingItems,
                remoteBoxRows = boxRows,
                remoteItemRows = itemRows,
                boxSheetId = meta.tab(SheetSchema.BOXES_TAB)?.sheetId ?: 0,
                itemSheetId = meta.tab(SheetSchema.ITEMS_TAB)?.sheetId ?: 0,
            ),
        )

        db.withTransaction {
            val syncedBoxes = pendingBoxes.filterNot { it.deleted }
                .map { it.copy(dirty = false, syncedUpdatedAt = it.updatedAt) }
            if (syncedBoxes.isNotEmpty()) db.boxDao().upsertAll(syncedBoxes)
            val removedBoxIds = pendingBoxes.filter { it.deleted }.map { it.id }
            if (removedBoxIds.isNotEmpty()) db.boxDao().deleteByIds(removedBoxIds)

            val syncedItems = pendingItems.filterNot { it.deleted }
                .map { it.copy(dirty = false, syncedUpdatedAt = it.updatedAt) }
            if (syncedItems.isNotEmpty()) db.itemDao().upsertAll(syncedItems)
            val removedItemIds = pendingItems.filter { it.deleted }.map { it.id }
            if (removedItemIds.isNotEmpty()) db.itemDao().deleteByIds(removedItemIds)
        }
        return result
    }

    private fun MergeEngine.DetectedConflict.toEntity(now: Long) = ConflictEntity(
        key = MergeEngine.conflictKey(entityType, entityId),
        entityType = entityType,
        entityId = entityId,
        title = title,
        localUpdatedAt = localUpdatedAt,
        remoteUpdatedAt = remoteUpdatedAt,
        localPayload = payloadToJson(localPayload),
        remotePayload = payloadToJson(remotePayload),
        detectedAt = now,
    )

    private fun payloadToJson(payload: Map<String, String>): String =
        buildJsonObject { payload.forEach { (key, value) -> put(key, value) } }.toString()

    companion object {
        private val payloadJson = Json { ignoreUnknownKeys = true }

        fun payloadFromJson(raw: String): Map<String, String> = runCatching {
            payloadJson.parseToJsonElement(raw).jsonObject
                .mapValues { (_, value) -> value.jsonPrimitive.content }
        }.getOrDefault(emptyMap())
    }
}
