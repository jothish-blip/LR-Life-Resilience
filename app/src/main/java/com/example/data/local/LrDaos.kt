package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AnalysisRecordDao {
    @Query("SELECT * FROM analysis_records ORDER BY analysisTimestamp DESC")
    fun observeAll(): Flow<List<AnalysisRecordEntity>>

    @Query("SELECT * FROM analysis_records ORDER BY analysisTimestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AnalysisRecordEntity>>

    @Query("SELECT * FROM analysis_records WHERE analysisId = :id LIMIT 1")
    suspend fun getById(id: String): AnalysisRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: AnalysisRecordEntity)

    @Query("UPDATE analysis_records SET isSaved = :saved WHERE analysisId = :id")
    suspend fun setSaved(id: String, saved: Boolean)

    @Query("DELETE FROM analysis_records WHERE analysisId = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM analysis_records WHERE analysisId IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM analysis_records WHERE analysisTimestamp < :cutoffTimestamp")
    suspend fun deleteOlderThan(cutoffTimestamp: Long)

    @Query("DELETE FROM analysis_records")
    suspend fun clearAll()
}

@Dao
interface TrustedContactDao {
    @Query("SELECT * FROM trusted_contacts ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<TrustedContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: TrustedContactEntity): Long

    @Query("DELETE FROM trusted_contacts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM trusted_contacts")
    suspend fun clearAll()
}

@Dao
interface SafetyChecklistDao {
    @Query("SELECT * FROM safety_checklists")
    fun observeAll(): Flow<List<SafetyChecklistStateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SafetyChecklistStateEntity)

    @Query("DELETE FROM safety_checklists")
    suspend fun clearAll()
}

@Dao
interface ConsentRecordDao {
    @Query("SELECT * FROM consent_records ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<ConsentRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: ConsentRecordEntity)

    @Query("DELETE FROM consent_records")
    suspend fun clearAll()
}

@Dao
interface ThreatIntelligenceCacheDao {
    @Query("SELECT * FROM threat_intelligence_cache WHERE indicatorHash = :hash AND expiresAt > :now LIMIT 1")
    suspend fun findValid(hash: String, now: Long): ThreatIntelligenceCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ThreatIntelligenceCacheEntity)

    @Query("DELETE FROM threat_intelligence_cache WHERE expiresAt <= :now")
    suspend fun purgeExpired(now: Long)

    @Query("DELETE FROM threat_intelligence_cache")
    suspend fun clearAll()
}
