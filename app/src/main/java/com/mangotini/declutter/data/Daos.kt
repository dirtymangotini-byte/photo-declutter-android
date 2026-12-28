package com.mangotini.declutter.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos ORDER BY dateTakenMs DESC, mediaId DESC")
    fun observeAll(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos")
    suspend fun getAll(): List<PhotoEntity>

    @Query("SELECT mediaId FROM photos")
    suspend fun getAllIds(): List<Long>

    @Upsert
    suspend fun upsertAll(items: List<PhotoEntity>)

    @Upsert
    suspend fun upsert(item: PhotoEntity)

    @Query("DELETE FROM photos WHERE mediaId NOT IN (:ids)")
    suspend fun deleteNotIn(ids: List<Long>)

    @Query("DELETE FROM photos")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM photos")
    suspend fun count(): Int
}

@Dao
interface MarkDao {
    @Query("SELECT * FROM marks")
    fun observeAll(): Flow<List<MarkEntity>>

    @Query("SELECT * FROM marks")
    suspend fun getAll(): List<MarkEntity>

    @Upsert
    suspend fun upsert(mark: MarkEntity)

    @Query("DELETE FROM marks WHERE mediaId = :mediaId")
    suspend fun clear(mediaId: Long)
}

@Database(entities = [PhotoEntity::class, MarkEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun photoDao(): PhotoDao
    abstract fun markDao(): MarkDao
}
