package com.tanglaile.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DoseDao {
    @Query("SELECT * FROM dose_records WHERE date BETWEEN :from AND :to")
    fun observeRange(from: String, to: String): Flow<List<DoseRecord>>

    @Query("SELECT * FROM dose_records WHERE date = :date LIMIT 1")
    suspend fun get(date: String): DoseRecord?

    @Query("SELECT MIN(date) FROM dose_records")
    fun observeEarliest(): Flow<String?>

    @Query("SELECT COUNT(*) FROM dose_records")
    fun observeCount(): Flow<Int>

    @Upsert
    suspend fun upsert(record: DoseRecord)

    @Query("DELETE FROM dose_records WHERE date = :date")
    suspend fun delete(date: String)

    @Query("SELECT * FROM dose_records ORDER BY date")
    suspend fun getAll(): List<DoseRecord>

    @Query("DELETE FROM dose_records")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<DoseRecord>)
}
