package com.florapin.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.time.Instant

/** Vérifie le rattachement de la bibliothèque antérieure à l'isolation des comptes. */
internal object LegacyAccountData {
    fun owner(context: Context, current: String?, previous: String?, accountCreatedAt: String?): String? {
        // Le profil hors ligne contient la date de création fournie par le serveur.
        if (previous == null || (current != null && current != previous)) return null
        val database = context.getDatabasePath(FloraDatabase.DB_NAME)
        if (!database.isFile) return previous

        return runCatching {
            val createdAt = Instant.parse(accountCreatedAt).toEpochMilli()
            SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                val columns = db.rawQuery("PRAGMA table_info(flowers)", null).use { cursor ->
                    buildSet {
                        val name = cursor.getColumnIndexOrThrow("name")
                        while (cursor.moveToNext()) add(cursor.getString(name))
                    }
                }
                val personal = if ("sharedAlbumCopy" in columns) "sharedAlbumCopy = 0 AND " else ""
                val hasOwnerColumn = "ownerId" in columns
                val conflict = if (hasOwnerColumn) "(ownerId IS NULL AND createdAt < ?) OR ownerId <> ?"
                else "createdAt < ?"
                val arguments = if (!hasOwnerColumn) arrayOf(createdAt.toString())
                else arrayOf(createdAt.toString(), previous)
                val hasConflict = db.rawQuery(
                    "SELECT 1 FROM flowers WHERE $personal($conflict) LIMIT 1",
                    arguments,
                ).use { it.moveToFirst() }
                previous.takeUnless { hasConflict }
            }
        }.getOrNull()
    }
}
