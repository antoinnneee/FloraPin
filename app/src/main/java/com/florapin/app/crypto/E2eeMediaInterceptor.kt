package com.florapin.app.crypto

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * Intercepteur OkHttp pour Coil : si une réponse S3/MinIO commence par le
 * préfixe binaire `FPE1` ([CryptoEngine.isEncryptedBlob]), déchiffre le blob
 * avec la clé enregistrée dans [MediaKeyRegistry] pour cette URL et restitue un
 * `ResponseBody` `image/webp`.
 */
class E2eeMediaInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (!response.isSuccessful) return response
        val body = response.body ?: return response

        val bytes = body.bytes()
        val key = if (CryptoEngine.isEncryptedBlob(bytes)) {
            MediaKeyRegistry.keyForUrl(request.url.toString())
        } else {
            null
        }

        val plainBytes = if (key != null) {
            runCatching { CryptoEngine.decryptBlob(bytes, key, CryptoEngine.AAD_MEDIA) }
                .getOrNull() ?: bytes
        } else {
            bytes
        }

        val mediaType = if (key != null && !CryptoEngine.isEncryptedBlob(plainBytes)) {
            "image/webp".toMediaType()
        } else {
            body.contentType() ?: "image/webp".toMediaType()
        }

        return response.newBuilder()
            .body(plainBytes.toResponseBody(mediaType))
            .header("Content-Type", mediaType.toString())
            .header("Content-Length", plainBytes.size.toString())
            .build()
    }
}
