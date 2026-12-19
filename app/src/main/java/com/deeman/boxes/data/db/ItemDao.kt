package com.deeman.boxes.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemDao {

    @Query("SELECT * FROM items WHERE box_id = :boxId AND deleted = 0 ORDER BY sort_key ASC, name ASC")
    fun observeByBox(boxId: String): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun get(id: String): ItemEntity?

    @Query("SELECT * FROM items WHERE id = :id AND deleted = 0")
    fun observeItem(id: String): Flow<ItemEntity?>

    @Query("SELECT * FROM items")
    suspend fun getAll(): List<ItemEntity>

    @Query("SELECT * FROM items WHERE dirty = 1 OR deleted = 1")
    suspend fun getPending(): List<ItemEntity>

    @Query("SELECT * FROM items WHERE import_run_id = :runId")
    suspend fun byImportRun(runId: String): List<ItemEntity>

    /**
     * Case-insensitive search across every box.
     * The stored `search_text` / `sort_key` columns are already lowercased, because SQLite's
     * built-in LIKE is only case-insensitive for ASCII and Cyrillic needs the explicit lowercase copy.
     */
    @Query(
        """
        SELECT i.id AS itemId, i.name AS itemName, i.quantity AS quantity, i.unit AS unit,
               i.note AS note, i.details AS details,
               i.box_id AS boxId, b.code AS boxCode, b.name AS boxName, b.location AS boxLocation
        FROM items i
        JOIN boxes b ON b.id = i.box_id
        WHERE i.deleted = 0 AND b.deleted = 0
          AND (:boxId IS NULL OR i.box_id = :boxId)
          AND (
                :query = ''
                OR i.search_text LIKE '%' || :query || '%' ESCAPE '\'
                OR b.search_text LIKE '%' || :query || '%' ESCAPE '\'
              )
        ORDER BY i.sort_key ASC, i.name ASC
        LIMIT 500
        """
    )
    fun search(query: String, boxId: String?): Flow<List<SearchRow>>

    @Query("SELECT COUNT(*) FROM items WHERE dirty = 1 OR deleted = 1")
    fun observePendingItems(): Flow<Int>

    @Upsert
    suspend fun upsert(item: ItemEntity)

    @Upsert
    suspend fun upsertAll(items: List<ItemEntity>)

    @Query("DELETE FROM items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("UPDATE items SET box_id = :boxId, updated_at = :now, dirty = 1, sort_key = sort_key WHERE id IN (:ids)")
    suspend fun reassignBox(ids: List<String>, boxId: String, now: Long)
}
