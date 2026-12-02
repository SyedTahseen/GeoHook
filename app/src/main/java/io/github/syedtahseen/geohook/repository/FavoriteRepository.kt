package io.github.syedtahseen.geohook.repository

import io.github.syedtahseen.geohook.room.Favorite
import io.github.syedtahseen.geohook.room.FavoriteDao
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class FavoriteRepository @Inject constructor(private val favoriteDao: FavoriteDao) {

    val allFavorites: Flow<List<Favorite>>
        get() = favoriteDao.getAllFavorites()

    suspend fun addFavorite(favorite: Favorite): Long = favoriteDao.insertFavorite(favorite)

    suspend fun updateFavorite(favorite: Favorite) = favoriteDao.updateFavorite(favorite)

    suspend fun deleteFavorite(favorite: Favorite) = favoriteDao.deleteFavorite(favorite)

    suspend fun getAllOnce(): List<Favorite> = favoriteDao.getAllOnce()

    /** Replaces every saved place with [items]; ids are reassigned 0..n-1 (first item = oldest). */
    suspend fun replaceAll(items: List<Favorite>) {
        favoriteDao.deleteAll()
        items.forEachIndexed { i, f -> favoriteDao.insertFavorite(f.copy(id = i.toLong())) }
    }

    suspend fun getNextId(): Long = favoriteDao.getNextId()
}
