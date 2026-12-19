package com.deeman.boxes.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BoxDao {

    @Query(
        """
        SELECT b.*, (SELECT COUNT(*) FROM items i WHERE i.box_id = b.id AND i.deleted = 0) AS itemCount
        FROM boxes b
        WHERE b.deleted = 0
        ORDER BY b.sort_key ASC, b.name ASC
        """
    )
    fun observeBoxes(): Flow<List<BoxWithCount>>

    @Query(
        """
        SELECT b.*, (SELECT COUNT(*) FROM items i WHERE i.box_id = b.id AND i.deleted = 0) AS itemCount
        FROM boxes b
        WHERE b.id = :id AND b.deleted = 0
        """
    )
    fun observeBox(id: String): Flow<BoxWithCount?>

    @Query("SELECT * FROM boxes WHERE id = :id")
    suspend fun get(id: String): BoxEntity?

    @Query("SELECT * FROM boxes")
    suspend fun getAll(): List<BoxEntity>

    @Query("SELECT COUNT(*) FROM items WHERE box_id = :boxId AND deleted = 0")
    suspend fun countItems(boxId: String): Int

    @Upsert
    suspend fun upsert(box: BoxEntity)

    @Upsert
    suspend fun upsertAll(boxes: List<BoxEntity>)

    @Query("DELETE FROM boxes WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("SELECT COUNT(*) FROM boxes WHERE dirty = 1 OR deleted = 1")
    fun observePendingBoxes(): Flow<Int>

    @Query("SELECT * FROM boxes WHERE dirty = 1 OR deleted = 1")
    suspend fun getPending(): List<BoxEntity>
}
