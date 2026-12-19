package com.deeman.boxes.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ConflictDao {

    @Query("SELECT * FROM conflicts ORDER BY detectedAt DESC")
    fun observeAll(): Flow<List<ConflictEntity>>

    @Query("SELECT * FROM conflicts")
    suspend fun getAll(): List<ConflictEntity>

    @Query("SELECT * FROM conflicts WHERE key = :key")
    suspend fun get(key: String): ConflictEntity?

    @Upsert
    suspend fun upsert(conflict: ConflictEntity)

    @Upsert
    suspend fun upsertAll(conflicts: List<ConflictEntity>)

    @Query("DELETE FROM conflicts WHERE key = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM conflicts")
    suspend fun clear()
}

@Dao
interface ImportRunDao {

    @Query("SELECT * FROM import_runs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ImportRunEntity>>

    @Query("SELECT * FROM import_runs WHERE id = :id")
    suspend fun get(id: String): ImportRunEntity?

    @Upsert
    suspend fun upsert(run: ImportRunEntity)
}
