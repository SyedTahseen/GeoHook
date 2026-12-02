package io.github.syedtahseen.geohook.room

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFavorite(favorite: Favorite): Long

    @Update
    suspend fun updateFavorite(favorite: Favorite)

    @Delete
    suspend fun deleteFavorite(favorite: Favorite)

    @Query("SELECT * FROM favorite ORDER BY id DESC")
    fun getAllFavorites(): Flow<List<Favorite>>

    @Query("SELECT * FROM favorite ORDER BY id ASC")
    suspend fun getAllOnce(): List<Favorite>

    @Query("DELETE FROM favorite")
    suspend fun deleteAll()

    @Query("SELECT COALESCE(MAX(id), -1) + 1 FROM favorite")
    suspend fun getNextId(): Long
}
