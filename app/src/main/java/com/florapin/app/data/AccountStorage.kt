package com.florapin.app.data

import android.content.Context
import com.florapin.app.network.auth.EncryptedTokenStore
import java.io.File
import java.security.MessageDigest

/** Emplacements privés d'un compte, conservés quand la session est fermée. */
internal class AccountStorage private constructor(private val suffix: String) {
    fun name(base: String): String = base + suffix

    fun photosDir(context: Context): File = if (suffix.isEmpty()) {
        File(context.filesDir, "photos")
    } else {
        File(context.filesDir, "account_photos/$suffix")
    }

    fun savedPhotosDir(context: Context): File = File(context.filesDir, name("saved_flowers"))

    fun imageCacheDir(context: Context): File = File(context.cacheDir, name("florapin_images"))

    companion object {
        fun current(context: Context): AccountStorage {
            val store = EncryptedTokenStore(context)
            return forAccount(store.userId(), store.legacyDataOwnerId())
        }

        fun forAccount(accountId: String?, legacyOwnerId: String?): AccountStorage {
            if (accountId.isNullOrBlank()) return AccountStorage("_signed_out")
            if (accountId == legacyOwnerId) return AccountStorage("")
            val digest = MessageDigest.getInstance("SHA-256").digest(accountId.toByteArray(Charsets.UTF_8))
            return AccountStorage(digest.joinToString("", prefix = "_") { "%02x".format(it) })
        }
    }
}
