package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos ORDER BY createdAt DESC")
    fun observeAllNewestFirst(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos ORDER BY createdAt ASC")
    fun observeAllOldestFirst(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE isFavorite = 1 ORDER BY createdAt DESC")
    fun observeFavoritesNewestFirst(): Flow<List<PhotoEntity>>

    // Indexed paged queries so galleries with hundreds/thousands of prints never load all rows into RAM at once
    @Query("SELECT * FROM photos ORDER BY createdAt DESC LIMIT :limit")
    fun observePageNewest(limit: Int): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos ORDER BY createdAt ASC LIMIT :limit")
    fun observePageOldest(limit: Int): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE isFavorite = 1 ORDER BY createdAt DESC LIMIT :limit")
    fun observeFavoritesPageNewest(limit: Int): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE isFavorite = 1 ORDER BY createdAt ASC LIMIT :limit")
    fun observeFavoritesPageOldest(limit: Int): Flow<List<PhotoEntity>>

    @Query("SELECT COUNT(*) FROM photos")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE isFavorite = 1")
    fun observeFavoritesCount(): Flow<Int>

    @Query("SELECT originalPath FROM photos UNION SELECT renderedPath FROM photos")
    suspend fun getAllReferencedPaths(): List<String>

    @Query("SELECT editStateJson FROM photos WHERE editStateJson != ''")
    suspend fun getAllEditStateJsons(): List<String>

    @Query("SELECT * FROM photos WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<PhotoEntity?>

    @Query("SELECT * FROM photos WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PhotoEntity?

    @Query("SELECT * FROM photos ORDER BY createdAt DESC LIMIT 1")
    fun observeLatest(): Flow<PhotoEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(photo: PhotoEntity): Long

    @Update
    suspend fun update(photo: PhotoEntity)

    @Query("UPDATE photos SET isFavorite = NOT isFavorite WHERE id = :id")
    suspend fun toggleFavorite(id: Long)

    @Query("UPDATE photos SET caption = :caption, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateCaption(id: Long, caption: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM photos WHERE id = :id")
    suspend fun deleteById(id: Long)
}
