package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class DriveFileItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val modifiedTime: String,
    val description: String = ""
)

object DriveFolderStructure {
    const val ROOT = "MG TRAVELS"
    const val COMPLETE_BACKUPS = "Complete Backups"
    const val DAILY_REPORTS = "Daily Excel Reports"
    const val WEEKLY_REPORTS = "Weekly Excel Reports"
    const val MONTHLY_REPORTS = "Monthly Excel Reports"
    const val YEARLY_REPORTS = "Yearly Excel Reports"
    const val BOOKING_RECEIPTS = "Booking Receipts"
    const val EXPORTED_RECORDS = "Exported Records"

    val ALL_SUBFOLDERS = listOf(
        COMPLETE_BACKUPS,
        DAILY_REPORTS,
        WEEKLY_REPORTS,
        MONTHLY_REPORTS,
        YEARLY_REPORTS,
        BOOKING_RECEIPTS,
        EXPORTED_RECORDS
    )
}

/**
 * Google Drive REST API v3 client managing the exact MG TRAVELS/ folder hierarchy,
 * versioned backups, Excel reports, and PDF receipts independently of Appwrite.
 */
class GoogleDriveService {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    private val folderMime = "application/vnd.google-apps.folder"

    suspend fun fetchUserEmail(accessToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress,displayName)")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Drive auth check failed (${resp.code})")
                JSONObject(body).optJSONObject("user")?.optString("emailAddress").orEmpty()
            }
        }
    }

    suspend fun ensureFolderHierarchy(accessToken: String): Result<Map<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val rootId = findOrCreateFolder(accessToken, DriveFolderStructure.ROOT, null)
            val map = mutableMapOf(DriveFolderStructure.ROOT to rootId)
            for (sub in DriveFolderStructure.ALL_SUBFOLDERS) {
                map[sub] = findOrCreateFolder(accessToken, sub, rootId)
            }
            map
        }
    }

    private fun findOrCreateFolder(accessToken: String, name: String, parentId: String?): String {
        val parentClause = if (parentId != null) " and '$parentId' in parents" else " and 'root' in parents"
        val query = "name='${name.replace("'", "\\'")}' and mimeType='$folderMime' and trashed=false$parentClause"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val listReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=$encodedQ&fields=files(id,name)")
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()

        http.newCall(listReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Drive folder lookup failed (${resp.code})")
            val files = JSONObject(body).optJSONArray("files") ?: JSONArray()
            if (files.length() > 0) {
                return files.getJSONObject(0).getString("id")
            }
        }

        val meta = JSONObject().apply {
            put("name", name)
            put("mimeType", folderMime)
            if (parentId != null) put("parents", JSONArray().put(parentId))
        }
        val createReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?fields=id")
            .addHeader("Authorization", "Bearer $accessToken")
            .post(meta.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        http.newCall(createReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Drive folder create failed (${resp.code})")
            return JSONObject(body).getString("id")
        }
    }

    suspend fun uploadFile(
        accessToken: String,
        folderName: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        overwriteExistingByName: Boolean,
        description: String = "",
        onProgress: (Float) -> Unit = {}
    ): Result<DriveFileItem> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress(0.15f)
            val folders = ensureFolderHierarchy(accessToken).getOrThrow()
            val folderId = folders[folderName] ?: folders[DriveFolderStructure.ROOT]!!
            onProgress(0.35f)

            val existingId = if (overwriteExistingByName) {
                findFileInFolder(accessToken, folderId, fileName)
            } else null

            val metadata = JSONObject().apply {
                put("name", fileName)
                put("mimeType", mimeType)
                if (description.isNotBlank()) put("description", description)
                if (existingId == null) put("parents", JSONArray().put(folderId))
            }

            val multipartBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addPart(
                    okhttp3.Headers.headersOf("Content-Type", "application/json; charset=UTF-8"),
                    metadata.toString().toRequestBody("application/json; charset=UTF-8".toMediaType())
                )
                .addPart(
                    okhttp3.Headers.headersOf("Content-Type", mimeType),
                    bytes.toRequestBody(mimeType.toMediaType())
                )
                .build()

            onProgress(0.65f)
            val url = if (existingId != null) {
                "https://www.googleapis.com/upload/drive/v3/files/$existingId?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime,description"
            } else {
                "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime,description"
            }

            val reqBuilder = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
            val req = if (existingId != null) reqBuilder.patch(multipartBody).build() else reqBuilder.post(multipartBody).build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Drive upload failed (${resp.code}): $body")
                }
                onProgress(1f)
                val obj = JSONObject(body)
                DriveFileItem(
                    id = obj.getString("id"),
                    name = obj.optString("name", fileName),
                    mimeType = obj.optString("mimeType", mimeType),
                    size = obj.optLong("size", bytes.size.toLong()),
                    modifiedTime = obj.optString("modifiedTime"),
                    description = obj.optString("description")
                )
            }
        }
    }

    suspend fun uploadLocalFile(
        accessToken: String,
        folderName: String,
        file: File,
        mimeType: String,
        overwriteExistingByName: Boolean,
        onProgress: (Float) -> Unit = {}
    ): Result<DriveFileItem> = uploadFile(
        accessToken = accessToken,
        folderName = folderName,
        fileName = file.name,
        mimeType = mimeType,
        bytes = file.readBytes(),
        overwriteExistingByName = overwriteExistingByName,
        onProgress = onProgress
    )

    private fun findFileInFolder(accessToken: String, folderId: String, fileName: String): String? {
        val q = "name='${fileName.replace("'", "\\'")}' and '$folderId' in parents and trashed=false"
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=${URLEncoder.encode(q, "UTF-8")}&fields=files(id)")
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: return null
            return if (arr.length() > 0) arr.getJSONObject(0).getString("id") else null
        }
    }

    suspend fun listFilesInFolder(
        accessToken: String,
        folderName: String
    ): Result<List<DriveFileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val folders = ensureFolderHierarchy(accessToken).getOrThrow()
            val folderId = folders[folderName] ?: return@runCatching emptyList()
            val q = "'$folderId' in parents and trashed=false"
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files?q=${URLEncoder.encode(q, "UTF-8")}&orderBy=modifiedTime%20desc&fields=files(id,name,mimeType,size,modifiedTime,description)")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Drive list failed (${resp.code})")
                val arr = JSONObject(body).optJSONArray("files") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        add(
                            DriveFileItem(
                                id = obj.getString("id"),
                                name = obj.optString("name"),
                                mimeType = obj.optString("mimeType"),
                                size = obj.optLong("size"),
                                modifiedTime = obj.optString("modifiedTime"),
                                description = obj.optString("description")
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun downloadFileContent(
        accessToken: String,
        fileId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException("Drive download failed (${resp.code})")
                body
            }
        }
    }
}
