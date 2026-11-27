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

    @Query("SELECT * FROM dose_records WHERE date = :date")
    suspend fun getDay(date: String): List<DoseRecord>

    @Query("SELECT MIN(date) FROM dose_records")
    fun observeEarliest(): Flow<String?>

    @Query("SELECT COUNT(*) FROM dose_records")
    fun observeCount(): Flow<Int>

    @Upsert
    suspend fun upsert(record: DoseRecord)

    @Query("DELETE FROM dose_records WHERE date = :date AND slot = :slot")
    suspend fun delete(date: String, slot: Int)

    @Query("DELETE FROM dose_records WHERE date = :date")
    suspend fun deleteDay(date: String)

    @Query("SELECT * FROM dose_records ORDER BY date, slot")
    suspend fun getAll(): List<DoseRecord>

    @Query("DELETE FROM dose_records")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<DoseRecord>)
}

@Dao
interface RegimenDao {
    @Query("SELECT * FROM regimens ORDER BY effectiveFrom")
    fun observeAll(): Flow<List<Regimen>>

    @Query("SELECT * FROM regimens ORDER BY effectiveFrom")
    suspend fun all(): List<Regimen>

    @Upsert
    suspend fun upsert(regimen: Regimen)

    // 保存新方案时清掉它之后的待生效版本，避免被旧草稿继续覆盖
    @Query("DELETE FROM regimens WHERE effectiveFrom > :date")
    suspend fun deleteAfter(date: String)

    @Query("DELETE FROM regimens")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(regimens: List<Regimen>)
}
