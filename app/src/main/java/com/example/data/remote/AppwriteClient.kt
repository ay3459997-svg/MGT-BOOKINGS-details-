package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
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
    val data: JSONObject,
    val updatedAt: String
)

/**
 * Pure OkHttp Appwrite Cloud REST API v1 client supporting:
 * - Account signup, email/username login, password recovery, session management & device revocation
 * - Multi-device database document sync with X-Appwrite-Project & X-Appwrite-Session auth
 * - Account-level document permissions (read/write/update/delete restricted to user:<id>)
 */
class AppwriteClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun cleanEndpoint(endpoint: String): String =
        endpoint.trim().trimEnd('/').let {
            if (it.endsWith("/v1")) it else "$it/v1"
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
            val createBody = JSONObject().apply {
                put("userId", "unique()")
                put("email", email.trim())
                put("password", password)
                put("name", name.trim())
            }.toString().toRequestBody(jsonMedia)

            val createReq = Request.Builder()
                .url("$base/account")
                .addHeader("X-Appwrite-Project", projectId)
                .post(createBody)
                .build()

            http.newCall(createReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching { JSONObject(bodyStr).optString("message") }.getOrNull()
                    throw IllegalStateException(msg?.ifBlank { null } ?: "Appwrite signup failed (${resp.code})")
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
            val body = JSONObject().apply {
                put("email", email.trim())
                put("password", password)
            }.toString().toRequestBody(jsonMedia)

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
                    val msg = runCatching { JSONObject(bodyStr).optString("message") }.getOrNull()
                    throw IllegalStateException(msg?.ifBlank { null } ?: "Appwrite login failed (${resp.code})")
                }
                val json = JSONObject(bodyStr)
                sessionId = json.optString("\$id")
                userId = json.optString("userId")
                sessionSecret = json.optString("secret").ifBlank {
                    // Fallback to Set-Cookie session cookie if secret field isn't returned
                    resp.headers("Set-Cookie")
                        .firstOrNull { it.contains("a_session_") }
                        ?.substringAfter("=")
                        ?.substringBefore(";")
                        .orEmpty()
                }
            }

            // Fetch account profile using the session
            val profile = fetchCurrentAccount(endpoint, projectId, sessionSecret).getOrNull()
            AppwriteAuthResult(
                userId = profile?.first ?: userId,
                email = profile?.second ?: email.trim(),
                name = profile?.third ?: email.substringBefore("@"),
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
                    throw IllegalStateException("Session verification failed (${resp.code})")
                }
                val json = JSONObject(bodyStr)
                Triple(json.optString("\$id"), json.optString("email"), json.optString("name"))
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
            val body = JSONObject().apply {
                put("email", email.trim())
                put("url", redirectUrl)
            }.toString().toRequestBody(jsonMedia)

            val req = Request.Builder()
                .url("$base/account/recovery")
                .addHeader("X-Appwrite-Project", projectId)
                .post(body)
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val bodyStr = resp.body?.string().orEmpty()
                    val msg = runCatching { JSONObject(bodyStr).optString("message") }.getOrNull()
                    throw IllegalStateException(msg?.ifBlank { null } ?: "Recovery request failed (${resp.code})")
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
                if (!resp.isSuccessful) throw IllegalStateException("Unable to load sessions (${resp.code})")
                val arr = JSONObject(bodyStr).optJSONArray("sessions") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val s = arr.getJSONObject(i)
                        add(
                            AppwriteSessionInfo(
                                id = s.optString("\$id"),
                                deviceName = s.optString("deviceName").ifBlank { s.optString("deviceModel", "Device") },
                                osName = s.optString("osName"),
                                clientName = s.optString("clientName"),
                                ip = s.optString("ip"),
                                current = s.optBoolean("current", false),
                                expire = s.optString("expire")
                            )
                        )
                    }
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
                if (!resp.isSuccessful) throw IllegalStateException("Revoke session failed (${resp.code})")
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
                if (!resp.isSuccessful) throw IllegalStateException("Revoke all sessions failed (${resp.code})")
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
            val req = Request.Builder()
                .url("$base/databases/$databaseId/collections/$collectionId/documents")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Sync fetch $collectionId failed (${resp.code})")
                val arr = JSONObject(bodyStr).optJSONArray("documents") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val doc = arr.getJSONObject(i)
                        add(AppwriteDoc(doc.optString("\$id"), doc, doc.optString("\$updatedAt")))
                    }
                }
            }
        }
    }

    suspend fun upsertDocument(
        endpoint: String,
        projectId: String,
        databaseId: String,
        collectionId: String,
        documentId: String,
        accountId: String,
        data: JSONObject,
        sessionSecret: String
    ): Result<AppwriteDoc> = withContext(Dispatchers.IO) {
        runCatching {
            val base = cleanEndpoint(endpoint)
            val permissions = JSONArray().apply {
                put("read(\"user:$accountId\")")
                put("update(\"user:$accountId\")")
                put("delete(\"user:$accountId\")")
            }
            val patchPayload = JSONObject().apply {
                put("data", data)
                put("permissions", permissions)
            }.toString().toRequestBody(jsonMedia)

            // Try PATCH first (update existing), fallback to POST (create) on 404
            val patchReq = Request.Builder()
                .url("$base/databases/$databaseId/collections/$collectionId/documents/$documentId")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .patch(patchPayload)
                .build()

            http.newCall(patchReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val json = JSONObject(bodyStr)
                    return@runCatching AppwriteDoc(json.optString("\$id"), json, json.optString("\$updatedAt"))
                }
                if (resp.code != 404) {
                    throw IllegalStateException("Appwrite update failed (${resp.code}): $bodyStr")
                }
            }

            val createPayload = JSONObject().apply {
                put("documentId", documentId)
                put("data", data)
                put("permissions", permissions)
            }.toString().toRequestBody(jsonMedia)

            val postReq = Request.Builder()
                .url("$base/databases/$databaseId/collections/$collectionId/documents")
                .addHeader("X-Appwrite-Project", projectId)
                .addHeader("X-Appwrite-Session", sessionSecret)
                .post(createPayload)
                .build()

            http.newCall(postReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Appwrite create failed (${resp.code}): $bodyStr")
                }
                val json = JSONObject(bodyStr)
                AppwriteDoc(json.optString("\$id"), json, json.optString("\$updatedAt"))
            }
        }
    }
}
