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

    private fun Request.Builder.withAppwriteHeaders(
        projectId: String,
        sessionSecret: String? = null
    ): Request.Builder = apply {
        addHeader("X-Appwrite-Project", projectId.trim())
        addHeader("X-Appwrite-Response-Format", "1.6.0")
        val cleanSecret = sessionSecret?.trim().orEmpty()
        if (cleanSecret.isNotBlank()) {
            addHeader("X-Appwrite-Session", cleanSecret)
        }
    }

    private fun requireValidSession(sessionSecret: String) {
        val clean = sessionSecret.trim()
        if (clean.isBlank() || clean.startsWith("SES-")) {
            throw AppwriteHttpException(
                401,
                "Authenticated Appwrite user session is missing or offline-only. Sign out and sign in with your Appwrite Cloud account."
            )
        }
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
                .withAppwriteHeaders(projectId)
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
            val resolvedProject = projectId.trim()
            val body = mapAdapter.toJson(
                mapOf(
                    "email" to email.trim(),
                    "password" to password
                )
            ).toRequestBody(jsonMedia)

            val req = Request.Builder()
                .url("$base/account/sessions/email")
                .withAppwriteHeaders(resolvedProject)
                .post(body)
                .build()

            var sessionId = ""
            var userId = ""
            var candidates: List<String> = emptyList()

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
                candidates = collectSessionSecretCandidates(
                    map = map,
                    fallbackCookiesHeader = resp.header("X-Fallback-Cookies").orEmpty(),
                    setCookieHeaders = resp.headers("Set-Cookie"),
                    projectId = resolvedProject
                )
            }

            if (candidates.isEmpty()) {
                throw AppwriteHttpException(
                    401,
                    "Appwrite login succeeded but did not issue an active session token. Verify Project ID and Appwrite endpoint."
                )
            }

            var verifiedSecret = ""
            var verifiedProfile: Triple<String, String, String>? = null
            var lastVerifyError: Throwable? = null

            for (candidate in candidates) {
                val res = fetchCurrentAccount(endpoint, resolvedProject, candidate)
                if (res.isSuccess) {
                    verifiedSecret = candidate
                    verifiedProfile = res.getOrNull()
                    break
                } else {
                    lastVerifyError = res.exceptionOrNull()
                }
            }

            if (verifiedSecret.isBlank() || verifiedProfile == null) {
                val err = lastVerifyError
                if (err is AppwriteHttpException) throw err
                throw AppwriteHttpException(
                    401,
                    err?.message ?: "Unable to verify Appwrite session against /account."
                )
            }

            AppwriteAuthResult(
                userId = verifiedProfile.first.ifBlank { userId },
                email = verifiedProfile.second.ifBlank { email.trim() },
                name = verifiedProfile.third.ifBlank { email.substringBefore("@") },
                sessionId = sessionId,
                sessionSecret = verifiedSecret
            )
        }
    }

    /**
     * Collects candidate session tokens in order of Appwrite Cloud preference:
     * 1. Explicit JSON `secret` field (if returned by Appwrite SSR/test server)
     * 2. Full `a_session_<projectId>` cookie / X-Fallback-Cookies base64 envelope
     *    (used directly by Appwrite's `X-Appwrite-Session` -> `Auth::decodeSession`)
     * 3. Inner `"secret"` field decoded from the base64 cookie JSON (fallback for legacy servers)
     */
    private fun collectSessionSecretCandidates(
        map: Map<String, Any?>,
        fallbackCookiesHeader: String,
        setCookieHeaders: List<String>,
        projectId: String
    ): List<String> {
        val result = mutableListOf<String>()
        val rawBodySecret = map["secret"]?.toString().orEmpty().trim()
        if (rawBodySecret.isNotBlank()) {
            result += rawBodySecret
        }

        val fallbackMap = parseMap(fallbackCookiesHeader)
        val fromFallback = (fallbackMap["a_session_$projectId"]
            ?: fallbackMap.entries.firstOrNull { it.key.startsWith("a_session_") && !it.key.endsWith("_legacy") }?.value
            ?: fallbackMap.entries.firstOrNull { it.key.startsWith("a_session_") }?.value)
            ?.toString().orEmpty()

        val rawCookie = fromFallback.ifBlank {
            val preferred = setCookieHeaders.firstOrNull { it.contains("a_session_$projectId=") }
                ?: setCookieHeaders.firstOrNull { it.contains("a_session_") && !it.contains("_legacy=") }
                ?: setCookieHeaders.firstOrNull { it.contains("a_session_") }
            preferred?.substringAfter("=")?.substringBefore(";")
                ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
                .orEmpty()
        }.trim()

        if (rawCookie.isNotBlank()) {
            result += rawCookie
            // Also keep decoded inner secret as fallback if a custom Appwrite deployment expects it
            val decodedJson = decodeBase64Utf8(rawCookie)
            if (!decodedJson.isNullOrBlank() && decodedJson.trimStart().startsWith("{")) {
                val innerSecret = parseMap(decodedJson)["secret"]?.toString().orEmpty().trim()
                if (innerSecret.isNotBlank()) {
                    result += innerSecret
                }
            }
        }

        return result.filter { it.isNotBlank() && !it.startsWith("SES-") }.distinct()
    }

    private fun decodeBase64Utf8(input: String): String? {
        val clean = input.trim().replace('-', '+').replace('_', '/').filter { !it.isWhitespace() }
        if (clean.isEmpty()) return null
        val table = IntArray(256) { -1 }
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        chars.forEachIndexed { idx, c -> table[c.code] = idx }
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            if (ch == '=') break
            val code = if (ch.code < 256) table[ch.code] else -1
            if (code < 0) return null
            buffer = (buffer shl 6) or code
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    suspend fun fetchCurrentAccount(
        endpoint: String,
        projectId: String,
        sessionSecret: String
    ): Result<Triple<String, String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            requireValidSession(sessionSecret)
            val base = cleanEndpoint(endpoint)
            val req = Request.Builder()
                .url("$base/account")
                .withAppwriteHeaders(projectId, sessionSecret)
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw AppwriteHttpException(
                        resp.code,
                        extractErrorMessage(bodyStr, "Session verification failed (${resp.code})")
                    )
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
            val resolvedProject = projectId.trim()
            val resolvedBucket = bucketId.trim().ifBlank { DEFAULT_BUCKET_ID }
            require(resolvedProject.isNotBlank()) { "Appwrite Project ID is required." }
            requireValidSession(sessionSecret)

            // Individual file permissions MUST NEVER include create(...) permissions
            val sanitizedPermissions = userPermissions(accountId)
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("create(", ignoreCase = true) }

            fun executeUpload(includeFilePermissions: Boolean): Pair<Int, String> {
                val multipart = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("fileId", fileId)
                    .addFormDataPart("file", fileName, bytes.toRequestBody(mimeType.toMediaType()))
                    .apply {
                        if (includeFilePermissions) {
                            sanitizedPermissions.forEach { perm ->
                                addFormDataPart("permissions[]", perm)
                            }
                        }
                    }
                    .build()

                val req = Request.Builder()
                    .url("$base/storage/buckets/$resolvedBucket/files")
                    .withAppwriteHeaders(resolvedProject, sessionSecret)
                    .post(multipart)
                    .build()

                return http.newCall(req).execute().use { resp ->
                    resp.code to resp.body?.string().orEmpty()
                }
            }

            var (code, bodyStr) = executeUpload(includeFilePermissions = sanitizedPermissions.isNotEmpty())
            // If bucket has File Security disabled, Appwrite rejects per-file permissions[] with 400 -> retry once relying on bucket-level Users CRUD permissions
            if (code == 400 && sanitizedPermissions.isNotEmpty() &&
                (bodyStr.contains("file security", ignoreCase = true) ||
                    bodyStr.contains("permissions", ignoreCase = true))
            ) {
                val retry = executeUpload(includeFilePermissions = false)
                code = retry.first
                bodyStr = retry.second
            }

            if (code !in 200..299) {
                val rawErr = extractErrorMessage(bodyStr, "Appwrite storage upload failed ($code)")
                val detailedErr = formatStoragePermissionError(code, rawErr, resolvedBucket)
                throw AppwriteHttpException(code, detailedErr)
            }

            val uploaded = parseStorageFile(parseMap(bodyStr), resolvedBucket)
            if (uploaded.id.isBlank()) {
                throw AppwriteHttpException(502, "Appwrite did not confirm a file ID after upload.")
            }
            uploaded
        }
    }

    private fun formatStoragePermissionError(statusCode: Int, rawMessage: String, bucketId: String): String {
        val isGuestScopeErr = rawMessage.contains("guests", ignoreCase = true) ||
            rawMessage.contains("Only [\"any\",\"guests\"]", ignoreCase = true)
        val isCreatePermErr = rawMessage.contains("Missing \"create\" permission", ignoreCase = true)
        return when {
            isGuestScopeErr ->
                "$rawMessage — Active Appwrite user session was not authenticated (treated as Guest). Sign out and sign in again with your Appwrite account, and confirm bucket '$bucketId' allows Users Create/Read/Update/Delete."
            (statusCode == 401 || statusCode == 403) && isCreatePermErr ->
                "$rawMessage — Configure bucket '$bucketId' permissions in Appwrite Console for role Users (Create, Read, Update, Delete)."
            else -> rawMessage
        }
    }

    private enum class StorageQueryMode { JSON_CURSOR, LEGACY_OFFSET, PLAIN }

    suspend fun listStorageFiles(
        endpoint: String,
        projectId: String,
        bucketId: String,
        sessionSecret: String
    ): Result<List<AppwriteStorageFile>> = withContext(Dispatchers.IO) {
        runCatching {
            requireValidSession(sessionSecret)
            val base = cleanEndpoint(endpoint)
            val resolvedProject = projectId.trim()
            val resolvedBucket = bucketId.trim().ifBlank { DEFAULT_BUCKET_ID }
            val collected = linkedMapOf<String, AppwriteStorageFile>()
            val pageSize = 100
            var queryMode = StorageQueryMode.JSON_CURSOR
            var cursorId: String? = null
            var offset = 0

            while (true) {
                val url = buildListFilesUrl(base, resolvedBucket, queryMode, pageSize, offset, cursorId)
                val req = Request.Builder()
                    .url(url)
                    .withAppwriteHeaders(resolvedProject, sessionSecret)
                    .get()
                    .build()

                var pageItems: List<AppwriteStorageFile> = emptyList()
                var shouldRetryFallback = false

                http.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        // Some Appwrite versions reject JSON queries[] with HTTP 400; fall back cleanly before failing
                        if (resp.code == 400 && offset == 0 && cursorId == null && queryMode != StorageQueryMode.PLAIN) {
                            shouldRetryFallback = true
                            queryMode = when (queryMode) {
                                StorageQueryMode.JSON_CURSOR -> StorageQueryMode.LEGACY_OFFSET
                                StorageQueryMode.LEGACY_OFFSET -> StorageQueryMode.PLAIN
                                StorageQueryMode.PLAIN -> StorageQueryMode.PLAIN
                            }
                        } else {
                            throw AppwriteHttpException(
                                resp.code,
                                extractErrorMessage(bodyStr, "Failed to list Appwrite Storage backups (HTTP ${resp.code})")
                            )
                        }
                    } else {
                        val root = parseMap(bodyStr)
                        @Suppress("UNCHECKED_CAST")
                        val list = root["files"] as? List<Map<String, Any?>> ?: emptyList()
                        pageItems = list.map { f -> parseStorageFile(f, resolvedBucket) }
                    }
                }

                if (shouldRetryFallback) continue

                if (pageItems.isEmpty()) break

                var newlyAdded = 0
                for (item in pageItems) {
                    val key = item.id.ifBlank { "${item.name}_${item.createdAt}" }
                    if (!collected.containsKey(key)) newlyAdded++
                    collected[key] = item
                }

                if (queryMode == StorageQueryMode.PLAIN || pageItems.size < pageSize || newlyAdded == 0) {
                    break
                }
                cursorId = pageItems.lastOrNull()?.id?.takeIf { it.isNotBlank() }
                offset += pageItems.size
                if (queryMode == StorageQueryMode.JSON_CURSOR && cursorId == null) break
            }

            collected.values.sortedByDescending { it.updatedAt.ifBlank { it.createdAt } }
        }
    }

    private fun buildListFilesUrl(
        base: String,
        bucketId: String,
        mode: StorageQueryMode,
        pageSize: Int,
        offset: Int,
        cursorId: String?
    ): String {
        val basePath = "$base/storage/buckets/$bucketId/files"
        return when (mode) {
            StorageQueryMode.JSON_CURSOR -> {
                val limitQ = URLEncoder.encode("""{"method":"limit","values":[$pageSize]}""", "UTF-8")
                if (cursorId.isNullOrBlank()) {
                    "$basePath?queries[]=$limitQ"
                } else {
                    val cursorQ = URLEncoder.encode("""{"method":"cursorAfter","values":["$cursorId"]}""", "UTF-8")
                    "$basePath?queries[]=$limitQ&queries[]=$cursorQ"
                }
            }
            StorageQueryMode.LEGACY_OFFSET -> {
                val limitQ = URLEncoder.encode("limit($pageSize)", "UTF-8")
                if (offset <= 0) {
                    "$basePath?queries[]=$limitQ"
                } else {
                    val offsetQ = URLEncoder.encode("offset($offset)", "UTF-8")
                    "$basePath?queries[]=$limitQ&queries[]=$offsetQ"
                }
            }
            StorageQueryMode.PLAIN -> basePath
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
            requireValidSession(sessionSecret)
            val base = cleanEndpoint(endpoint)
            val resolvedBucket = bucketId.trim().ifBlank { DEFAULT_BUCKET_ID }
            val req = Request.Builder()
                .url("$base/storage/buckets/$resolvedBucket/files/$fileId/download")
                .withAppwriteHeaders(projectId, sessionSecret)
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
        const val DEFAULT_BUCKET_ID = "mg_travels_excel_backups"

        private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

        /**
         * Individual file/document permissions for an authenticated Appwrite user.
         * Never includes `create(...)`, because create permissions apply at the bucket/collection level only.
         */
        fun userPermissions(accountId: String): List<String> {
            val cleanId = accountId.trim()
            if (cleanId.isBlank()) return emptyList()
            return listOf(
                "read(\"user:$cleanId\")",
                "update(\"user:$cleanId\")",
                "delete(\"user:$cleanId\")"
            )
        }

        /** Recommended bucket-level CRUD permissions for authenticated users (`Role.users()`). */
        val RECOMMENDED_BUCKET_PERMISSIONS = listOf(
            "create(\"users\")",
            "read(\"users\")",
            "update(\"users\")",
            "delete(\"users\")"
        )

        fun isAuthFailure(err: Throwable?): Boolean =
            err is AppwriteHttpException && (err.statusCode == 401 || err.statusCode == 403)

        fun isExcelBackupFile(file: AppwriteStorageFile): Boolean =
            file.name.endsWith(".xlsx", ignoreCase = true) ||
                file.mimeType.equals(XLSX_MIME, ignoreCase = true) ||
                file.mimeType.contains("spreadsheetml", ignoreCase = true)

        fun shortFileName(file: AppwriteStorageFile): String =
            file.name.substringAfterLast('/').ifBlank { file.name }

        fun yearMonthFolderLabel(file: AppwriteStorageFile): String {
            val segments = file.name.split('/').filter { it.isNotBlank() }
            if (segments.size >= 3) {
                val rootIdx = segments.indexOfFirst { it.equals(APPWRITE_EXCEL_ROOT, ignoreCase = true) }
                if (rootIdx >= 0 && rootIdx + 2 < segments.size) {
                    return "${segments[rootIdx + 1]} / ${segments[rootIdx + 2]}"
                }
                if (segments.size >= 3 && segments[0].length == 4 && segments[0].all { it.isDigit() }) {
                    return "${segments[0]} / ${segments[1]}"
                }
            }
            val short = shortFileName(file)
            val datePrefix = short.removeSuffix(".xlsx").take(10)
            if (com.example.core.DateTimeUtils.isValidDate(datePrefix)) {
                val (yr, mo) = com.example.core.DateTimeUtils.yearAndMonthFolderParts(datePrefix)
                return "$yr / $mo"
            }
            val iso = file.updatedAt.ifBlank { file.createdAt }
            val isoDateMatch = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(iso)
            if (isoDateMatch != null) {
                val (yr, moNum, dy) = isoDateMatch.destructured
                val (yrName, moName) = com.example.core.DateTimeUtils.yearAndMonthFolderParts("$dy-$moNum-$yr")
                return "$yrName / $moName"
            }
            return "Cloud Excel Backups"
        }

        fun formatFileSize(bytes: Long): String {
            if (bytes <= 0L) return "0 KB"
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(java.util.Locale.ENGLISH, "%.1f KB", kb)
            val mb = kb / 1024.0
            return String.format(java.util.Locale.ENGLISH, "%.2f MB", mb)
        }

        fun formatUploadDateTime(file: AppwriteStorageFile): String {
            val raw = file.updatedAt.ifBlank { file.createdAt }.trim()
            if (raw.isBlank()) return "Unknown date"
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'"
            )
            for (p in patterns) {
                val parsed = runCatching {
                    java.text.SimpleDateFormat(p, java.util.Locale.ENGLISH).apply {
                        if (p.endsWith("'Z'")) timeZone = java.util.TimeZone.getTimeZone("UTC")
                    }.parse(raw)
                }.getOrNull()
                if (parsed != null) {
                    return com.example.core.DateTimeUtils.formatDateTime12(parsed.time)
                }
            }
            return raw
        }
    }
}
