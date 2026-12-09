package com.florapin.app.data

import androidx.room.Dao
import androidx.room.Query

@Dao
internal interface PhotoFileReferencesDao {
    @Query(
        "SELECT EXISTS(SELECT 1 FROM flowers WHERE imagePath = :path " +
            "UNION ALL SELECT 1 FROM flower_photos WHERE imagePath = :path " +
            "UNION ALL SELECT 1 FROM saved_flowers WHERE imagePath = :path)",
    )
    suspend fun contains(path: String): Boolean
}
