package com.deeman.boxes.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A box (коробка). [id] is a stable UUID and never depends on the row position in the sheet.
 * `dirty` means "there are local changes that still have to be pushed to Google Sheets".
 * `deleted` is a soft-delete tombstone that is removed only after the sheet confirmed the row deletion.
 */
@Entity(tableName = "boxes")
data class BoxEntity(
    @PrimaryKey val id: String,
    val code: String,
    val name: String,
    val location: String,
    val note: String,
    val updatedAt: Long,
    val syncedUpdatedAt: Long? = null,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
    val hasConflict: Boolean = false,
    @ColumnInfo(name = "import_run_id") val importRunId: String? = null,
    @ColumnInfo(name = "sort_key") val sortKey: String = "",
    @ColumnInfo(name = "search_text") val searchText: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
)

@Entity(tableName = "items", indices = [Index("box_id")])
data class ItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "box_id") val boxId: String,
    val name: String,
    val quantity: String = "",
    val unit: String = "",
    val details: String = "",
    val note: String = "",
    val updatedAt: Long,
    val syncedUpdatedAt: Long? = null,
    val dirty: Boolean = false,
    val deleted: Boolean = false,
    val hasConflict: Boolean = false,
    @ColumnInfo(name = "import_run_id") val importRunId: String? = null,
    @ColumnInfo(name = "sort_key") val sortKey: String = "",
    @ColumnInfo(name = "search_text") val searchText: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
)

/**
 * A detected concurrent edit (device A and the spreadsheet both changed the same record).
 * Nothing is merged automatically: the user decides.
 */
@Entity(tableName = "conflicts")
data class ConflictEntity(
    @PrimaryKey val key: String, // "BOX:<id>" / "ITEM:<id>"
    val entityType: String,
    val entityId: String,
    val title: String,
    val localUpdatedAt: Long,
    val remoteUpdatedAt: Long,
    /** JSON map of the local field values. */
    val localPayload: String,
    /** JSON map of the sheet field values. */
    val remotePayload: String,
    val detectedAt: Long,
)

/** One row per explicit import run, so the user can review and undo an import. */
@Entity(tableName = "import_runs")
data class ImportRunEntity(
    @PrimaryKey val id: String,
    val spreadsheetId: String,
    val createdAt: Long,
    val boxCount: Int,
    val itemCount: Int,
    val skippedCount: Int,
    val summary: String,
)

data class BoxWithCount(
    @androidx.room.Embedded val box: BoxEntity,
    val itemCount: Int,
)

data class SearchRow(
    val itemId: String,
    val itemName: String,
    val quantity: String,
    val unit: String,
    val note: String,
    val details: String,
    val boxId: String,
    val boxCode: String,
    val boxName: String,
    val boxLocation: String,
)
