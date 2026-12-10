package com.example.data.remote

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class AppwriteAuthResult(
    val userId: String,
    val email: String,
    val name: String,
    val sessionId: String,
    val sessionSecret: String
)

data class AppwriteSessionInfo(
    val id: String,
    val deviceName: String,
    val osName: String,
    val clientName: String,
    val ip: String,
    val current: Boolean,
    val expire: String
)

data class AppwriteDoc(
    val id: String,
    val data: Map<String, Any?>,
    val updatedAt: String
) {
    fun toJsonString(): String = AppwriteClient.mapAdapter.toJson(data)
}

data class AppwriteStorageFile(
    val id: String,
    val bucketId: String,
    val name: String,
    val signature: String,
    val mimeType: String,
    val sizeOriginal: Long,
    val createdAt: String,
    val updatedAt: String
)

class AppwriteHttpException(val statusCode: Int, message: String) : IllegalStateException(message)

/**
 * Pure OkHttp + Moshi Appwrite Cloud REST API v1 client supporting:
 * - User signup, email login, password recovery, multi-device sessions & revocation
 * - Database document sync with pagination & user-scoped read/update/delete permissions
 * - Storage bucket upload, listing, download & delete for automatic Excel backups
 *
 * Security: Uses ONLY client-side Project ID + Endpoint + per-user X-Appwrite-Session.
 * Never holds or sends any Appwrite server API keys.
 */
class AppwriteClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun cleanEndpoint(endpoint: String): String =
        endpoint.trim().trimEnd('/').let {
            if (it.endsWith("/v1")) it else "$it/v1"
        }

    private fun parseMap(raw: String): Map<String, Any?> =
        if (raw.isBlank()) emptyMap()
        else runCatching { mapAdapter.fromJson(raw) }.getOrNull().orEmpty()

    private fun extractErrorMessage(bodyStr: String, fallback: String): String {
        val map = parseMap(bodyStr)
        val msg = map["message"]?.toString()?.trim()
        return if (!msg.isNullOrBlank()) msg else fallback
    }

    suspend fun createAccountAndLogin(
        endpoint: String,
        projectId: String,
        email: String,
        password: String,
        name: String
    ): Result<AppwriteAuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val createBody = mapAdapter.toJson(
                mapOf(
                    "userId" to "unique()",
                    "email" to email.trim(),
                    "password" to password,
                    "name" to name.trim()
                )
            ).toRequestBody(jsonMedia)

            val createReq = Request.Builder()
                .url("$base/account")
                .addHeader("X-Appwrite-Project", projectId)
                .post(createBody)
                .build()

            http.newCall(createReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw AppwriteHttpException(
                        resp.code,
                        extractErrorMessage(bodyStr, "Appwrite signup failed (${resp.code})")
                    )
                }
            }
            loginWithEmail(endpoint, projectId, email, password).getOrThrow()
        }
    }

    suspend fun loginWithEmail(
        endpoint: String,
        projectId: String,
        email: String,
        password: String
    ): Result<AppwriteAuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val body = mapAdapter.toJson(
                mapOf(
                    "email" to email.trim(),
                    "password" to password
                )
            ).toRequestBody(jsonMedia)

            val req = Request.Builder()
                .url("$base/account/sessions/email")
                .addHeader("X-Appwrite-Project", projectId)
                .post(body)
                .build()

            var sessionId = ""
            var userId = ""
            var sessionSecret = ""

            http.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw AppwriteHttpException(
                        resp.code,
                        extractErrorMessage(bodyStr, "Appwrite login failed (${resp.code})")
                    )
                }
                val map = parseMap(bodyStr)
                sessionId = map["\$id"]?.toString().orEmpty()
                userId = map["userId"]?.toString().orEmpty()
                sessionSecret = map["secret"]?.toString().orEmpty().ifBlank {
                    resp.headers("Set-Cookie")
                        .firstOrNull { it.contains("a_session_") }
                        ?.substringAfter("=")
                        ?.substringBefore(";")
                        .orEmpty()
                }
            }

            val profile = fetchCurrentAccount(endpoint, projectId, sessionSecret).getOrNull()
            AppwriteAuthResult(
                userId = profile?.first?.ifBlank { null } ?: userId,
                email = profile?.second?.ifBlank { null } ?: email.trim(),
                name = profile?.third?.ifBlank { null } ?: email.substringBefore("@"),
                sessionId = sessionId,
                sessionSecret = sessionSecret
            )
        }
    }

    suspend fun fetchCurrentAccount(
        endpoint: String,
        projectId: String,
        sessionSecret: String
    ): Result<Triple<String, String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val req = Request.Builder()
                .url("$base/account")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw AppwriteHttpException(resp.code, "Session verification failed (${resp.code})")
                }
                val map = parseMap(bodyStr)
                Triple(
                    map["\$id"]?.toString().orEmpty(),
                    map["email"]?.toString().orEmpty(),
                    map["name"]?.toString().orEmpty()
                )
            }
        }
    }

    suspend fun sendPasswordRecovery(
        endpoint: String,
        projectId: String,
        email: String,
        redirectUrl: String = "https://cloud.appwrite.io"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val body = mapAdapter.toJson(
                mapOf(
                    "email" to email.trim(),
                    "url" to redirectUrl
                )
            ).toRequestBody(jsonMedia)

            val req = Request.Builder()
                .url("$base/account/recovery")
                .addHeader("X-Appwrite-Project", projectId)
                .post(body)
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val bodyStr = resp.body?.string().orEmpty()
                    throw AppwriteHttpException(
                        resp.code,
                        extractErrorMessage(bodyStr, "Recovery request failed (${resp.code})")
                    )
                }
            }
        }
    }

    suspend fun listSessions(
        endpoint: String,
        projectId: String,
        sessionSecret: String
    ): Result<List<AppwriteSessionInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val req = Request.Builder()
                .url("$base/account/sessions")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw AppwriteHttpException(resp.code, "Unable to load sessions (${resp.code})")
                }
                val root = parseMap(bodyStr)
                @Suppress("UNCHECKED_CAST")
                val sessions = root["sessions"] as? List<Map<String, Any?>> ?: emptyList()
                sessions.map { s ->
                    val dName = s["deviceName"]?.toString()?.takeIf { it.isNotBlank() }
                        ?: s["deviceModel"]?.toString()?.takeIf { it.isNotBlank() }
                        ?: "Android Device"
                    AppwriteSessionInfo(
                        id = s["\$id"]?.toString().orEmpty(),
                        deviceName = dName,
                        osName = s["osName"]?.toString().orEmpty(),
                        clientName = s["clientName"]?.toString().orEmpty(),
                        ip = s["ip"]?.toString().orEmpty(),
                        current = s["current"] as? Boolean ?: false,
                        expire = s["expire"]?.toString().orEmpty()
                    )
                }
            }
        }
    }

    suspend fun deleteSession(
        endpoint: String,
        projectId: String,
        sessionSecret: String,
        sessionId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val req = Request.Builder()
                .url("$base/account/sessions/$sessionId")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .delete()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw AppwriteHttpException(resp.code, "Revoke session failed (${resp.code})")
                }
            }
        }
    }

    suspend fun deleteAllSessions(
        endpoint: String,
        projectId: String,
        sessionSecret: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val req = Request.Builder()
                .url("$base/account/sessions")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .delete()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw AppwriteHttpException(resp.code, "Revoke all sessions failed (${resp.code})")
                }
            }
        }
    }

    suspend fun listDocuments(
        endpoint: String,
        projectId: String,
        databaseId: String,
        collectionId: String,
        sessionSecret: String
    ): Result<List<AppwriteDoc>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val allDocs = mutableListOf<AppwriteDoc>()
            var offset = 0
            val pageSize = 100

            while (true) {
                val limitQ = URLEncoder.encode("""{"method":"limit","values":[$pageSize]}""", "UTF-8")
                val offsetQ = URLEncoder.encode("""{"method":"offset","values":[$offset]}""", "UTF-8")
                val url = "$base/databases/$databaseId/collections/$collectionId/documents?queries[]=$limitQ&queries[]=$offsetQ"
                val req = Request.Builder()
                    .url(url)
                    .addHeader("X-Appwrite-Project", projectId)
                    .addHeader("X-Appwrite-Session", sessionSecret)
                    .get()
                    .build()

                var batchSize = 0
                http.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw AppwriteHttpException(
                            resp.code,
                            extractErrorMessage(bodyStr, "Sync fetch $collectionId failed (${resp.code})")
                        )
                    }
                    val root = parseMap(bodyStr)
                    @Suppress("UNCHECKED_CAST")
                    val docs = root["documents"] as? List<Map<String, Any?>> ?: emptyList()
                    batchSize = docs.size
                    docs.forEach { doc ->
                        allDocs += AppwriteDoc(
                            id = doc["\$id"]?.toString().orEmpty(),
                            data = doc,
                            updatedAt = doc["\$updatedAt"]?.toString().orEmpty()
                        )
                    }
                }
                if (batchSize < pageSize) break
                offset += pageSize
            }
            allDocs
        }
    }

    suspend fun upsertDocument(
        endpoint: String,
        projectId: String,
        databaseId: String,
        collectionId: String,
        documentId: String,
        accountId: String,
        dataJson: String,
        sessionSecret: String
    ): Result<AppwriteDoc> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val dataMap = parseMap(dataJson)
            val permissions = userPermissions(accountId)

            val patchPayload = mapAdapter.toJson(
                mapOf(
                    "data" to dataMap,
                    "permissions" to permissions
                )
            ).toRequestBody(jsonMedia)

            val patchReq = Request.Builder()
                .url("$base/databases/$databaseId/collections/$collectionId/documents/$documentId")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .patch(patchPayload)
                .build()

            http.newCall(patchReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val map = parseMap(bodyStr)
                    return@runCatching AppwriteDoc(
                        id = map["\$id"]?.toString().orEmpty(),
                        data = map,
                        updatedAt = map["\$updatedAt"]?.toString().orEmpty()
                    )
                }
                if (resp.code != 404) {
                    throw AppwriteHttpException(
                        resp.code,
                        extractErrorMessage(bodyStr, "Appwrite update failed (${resp.code})")
                    )
                }
            }

            val createPayload = mapAdapter.toJson(
                mapOf(
                    "documentId" to documentId,
                    "data" to dataMap,
                    "permissions" to permissions
                )
            ).toRequestBody(jsonMedia)

            val postReq = Request.Builder()
                .url("$base/databases/$databaseId/collections/$collectionId/documents")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .post(createPayload)
                .build()

            http.newCall(postReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw AppwriteHttpException(
                        resp.code,
                        extractErrorMessage(bodyStr, "Appwrite create failed (${resp.code})")
                    )
                }
                val map = parseMap(bodyStr)
                AppwriteDoc(
                    id = map["\$id"]?.toString().orEmpty(),
                    data = map,
                    updatedAt = map["\$updatedAt"]?.toString().orEmpty()
                )
            }
        }
    }

    suspend fun deleteDocument(
        endpoint: String,
        projectId: String,
        databaseId: String,
        collectionId: String,
        documentId: String,
        sessionSecret: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val req = Request.Builder()
                .url("$base/databases/$databaseId/collections/$collectionId/documents/$documentId")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .delete()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) {
                    throw AppwriteHttpException(resp.code, "Appwrite delete failed (${resp.code})")
                }
            }
        }
    }

    // ==================== APPWRITE STORAGE (EXCEL BACKUPS) ====================

    suspend fun uploadStorageFile(
        endpoint: String,
        projectId: String,
        bucketId: String,
        fileId: String = "unique()",
        fileName: String,
        bytes: ByteArray,
        accountId: String,
        sessionSecret: String,
        mimeType: String = XLSX_MIME
    ): Result<AppwriteStorageFile> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("fileId", fileId)
                .addFormDataPart("file", fileName, bytes.toRequestBody(mimeType.toMediaType()))
                .apply {
                    userPermissions(accountId).forEach { perm ->
                        addFormDataPart("permissions[]", perm)
                    }
                }
                .build()

            val req = Request.Builder()
                .url("$base/storage/buckets/$bucketId/files")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .post(multipart)
                .build()

            http.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw AppwriteHttpException(
                        resp.code,
                        extractErrorMessage(bodyStr, "Appwrite storage upload failed (${resp.code})")
                    )
                }
                parseStorageFile(parseMap(bodyStr), bucketId)
            }
        }
    }

    suspend fun listStorageFiles(
        endpoint: String,
        projectId: String,
        bucketId: String,
        sessionSecret: String
    ): Result<List<AppwriteStorageFile>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val files = mutableListOf<AppwriteStorageFile>()
            var offset = 0
            val pageSize = 100

            while (true) {
                val limitQ = URLEncoder.encode("""{"method":"limit","values":[$pageSize]}""", "UTF-8")
                val offsetQ = URLEncoder.encode("""{"method":"offset","values":[$offset]}""", "UTF-8")
                val req = Request.Builder()
                    .url("$base/storage/buckets/$bucketId/files?queries[]=$limitQ&queries[]=$offsetQ")
                    .addHeader("X-Appwrite-Project", projectId)
                    .addHeader("X-Appwrite-Session", sessionSecret)
                    .get()
                    .build()

                var batchSize = 0
                http.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw AppwriteHttpException(
                            resp.code,
                            extractErrorMessage(bodyStr, "Failed to list Appwrite Storage backups (${resp.code})")
                        )
                    }
                    val root = parseMap(bodyStr)
                    @Suppress("UNCHECKED_CAST")
                    val list = root["files"] as? List<Map<String, Any?>> ?: emptyList()
                    batchSize = list.size
                    list.forEach { f -> files += parseStorageFile(f, bucketId) }
                }
                if (batchSize < pageSize) break
                offset += pageSize
            }
            files.sortedByDescending { it.updatedAt.ifBlank { it.createdAt } }
        }
    }

    suspend fun downloadStorageFile(
        endpoint: String,
        projectId: String,
        bucketId: String,
        fileId: String,
        sessionSecret: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val req = Request.Builder()
                .url("$base/storage/buckets/$bucketId/files/$fileId/download")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val bodyStr = resp.body?.string().orEmpty()
                    throw AppwriteHttpException(
                        resp.code,
                        extractErrorMessage(bodyStr, "Download failed (${resp.code})")
                    )
                }
                resp.body?.bytes() ?: ByteArray(0)
            }
        }
    }

    private fun parseStorageFile(map: Map<String, Any?>, defaultBucketId: String): AppwriteStorageFile {
        val sizeVal = when (val raw = map["sizeOriginal"]) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull() ?: 0L
            else -> 0L
        }
        return AppwriteStorageFile(
            id = map["\$id"]?.toString().orEmpty(),
            bucketId = map["bucketId"]?.toString().orEmpty().ifBlank { defaultBucketId },
            name = map["name"]?.toString().orEmpty(),
            signature = map["signature"]?.toString().orEmpty(),
            mimeType = map["mimeType"]?.toString().orEmpty(),
            sizeOriginal = sizeVal,
            createdAt = map["\$createdAt"]?.toString().orEmpty(),
            updatedAt = map["\$updatedAt"]?.toString().orEmpty()
        )
    }

    companion object {
        const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val PDF_MIME = "application/pdf"
        const val APPWRITE_EXCEL_ROOT = "MG-TRAVELS-EXCEL"

        private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

        fun userPermissions(accountId: String): List<String> = listOf(
            "read(\"user:$accountId\")",
            "update(\"user:$accountId\")",
            "delete(\"user:$accountId\")"
        )

        fun isAuthFailure(err: Throwable?): Boolean =
            err is AppwriteHttpException && (err.statusCode == 401 || err.statusCode == 403)
    }
}
