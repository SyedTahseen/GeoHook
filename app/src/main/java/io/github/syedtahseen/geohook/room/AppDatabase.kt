package io.github.syedtahseen.geohook.room

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import javax.inject.Inject

@Database(entities = [Favorite::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun favoriteDao(): FavoriteDao

    class Callback @Inject constructor() : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            // Starter places shown in the "You" tab on a fresh install. Higher id = listed first.
            val defaults = listOf(
                Triple("Eiffel Tower, Paris", 48.858370, 2.294481),
                Triple("Times Square, New York", 40.758000, -73.985500),
                Triple("Big Ben, London", 51.500729, -0.124625),
                Triple("Burj Khalifa, Dubai", 25.197197, 55.274376),
                Triple("Sydney Opera House", -33.856784, 151.215297),
            )
            defaults.forEachIndexed { index, (name, lat, lng) ->
                db.execSQL(
                    "INSERT OR IGNORE INTO Favorite (id, address, lat, lng) VALUES (?, ?, ?, ?)",
                    arrayOf<Any>(defaults.size - 1 - index, name, lat, lng)
                )
            }
        }
    }
}