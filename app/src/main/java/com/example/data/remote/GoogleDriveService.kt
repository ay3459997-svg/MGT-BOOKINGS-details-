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
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class DriveFileItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val size: Long,
    val modifiedTime: String,
    val description: String = "",
    val sha256: String = ""
)

sealed class DriveXlsxUploadResult {
    data class Uploaded(val file: DriveFileItem, val wasUpdated: Boolean) : DriveXlsxUploadResult()
    data class SkippedDuplicate(val file: DriveFileItem, val sha256: String) : DriveXlsxUploadResult()
}

class DriveAuthException(val httpCode: Int, message: String) : IllegalStateException(message)

class DriveUploadException(
    val httpCode: Int,
    val isRetryable: Boolean,
    message: String
) : IllegalStateException(message)

object DriveFolderStructure {
    const val EXCEL_BACKUPS = "MG TRAVELS Backups"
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
 * Google Drive REST API v3 client managing:
 * - Genuine .xlsx booking backups in the "MG TRAVELS Backups" folder with SHA-256 duplicate prevention
 * - Legacy/complete encrypted backup archives and receipts
 * Never logs or persists plain-text access tokens.
 */
class GoogleDriveService(
    rawBaseUrl: String = "https://www.googleapis.com",
    private val http: OkHttpClient = defaultOkHttpClient()
) {
    private val baseUrl: String = rawBaseUrl.trimEnd('/')
    private val folderMime = "application/vnd.google-apps.folder"
    private val xlsxMime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    companion object {
        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    private fun throwMappedHttpError(action: String, code: Int, body: String): Nothing {
        val parsedMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        val detail = parsedMsg.ifBlank { "HTTP $code" }
        when (code) {
            401, 403 -> throw DriveAuthException(
                code,
                "Google Drive authorization required or expired ($detail). Please reconnect."
            )
            408, 429, in 500..599 -> throw DriveUploadException(
                httpCode = code,
                isRetryable = true,
                message = "$action temporarily failed ($detail). Will retry automatically."
            )
            else -> throw DriveUploadException(
                httpCode = code,
                isRetryable = false,
                message = "$action failed ($detail)."
            )
        }
    }

    suspend fun fetchUserEmail(accessToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (accessToken.isBlank()) throw DriveAuthException(401, "Missing Google Drive authorization.")
            val req = Request.Builder()
                .url("$baseUrl/drive/v3/about?fields=user(emailAddress,displayName)")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throwMappedHttpError("Drive account check", resp.code, body)
                JSONObject(body).optJSONObject("user")?.optString("emailAddress").orEmpty()
            }
        }
    }

    /**
     * Ensures the top-level "MG TRAVELS Backups" folder exists and uploads a genuine .xlsx file.
     * Prevents unnecessary duplicate uploads when Drive already holds the same filename with matching SHA-256.
     */
    suspend fun uploadXlsxBackup(
        accessToken: String,
        fileName: String,
        bytes: ByteArray,
        sha256: String,
        folderName: String = DriveFolderStructure.EXCEL_BACKUPS,
        onProgress: (Float) -> Unit = {}
    ): Result<DriveXlsxUploadResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (accessToken.isBlank()) {
                throw DriveAuthException(401, "Google Drive authorization is missing. Please reconnect.")
            }
            if (bytes.isEmpty()) {
                throw DriveUploadException(400, false, "Cannot upload empty Excel backup file.")
            }
            onProgress(0.15f)
            val folderId = findOrCreateFolder(accessToken, folderName, null)
            onProgress(0.35f)

            val existing = findFileWithMetadataInFolder(accessToken, folderId, fileName)
            if (existing != null && existing.sha256.equals(sha256, ignoreCase = true)) {
                onProgress(1f)
                return@runCatching DriveXlsxUploadResult.SkippedDuplicate(existing, sha256)
            }

            onProgress(0.55f)
            val appProps = JSONObject().apply {
                put("sha256", sha256)
                put("source", "MG_TRAVELS")
            }
            val metadata = JSONObject().apply {
                put("name", fileName)
                put("mimeType", xlsxMime)
                put("description", "MG TRAVELS Booking Backup | SHA256:$sha256")
                put("appProperties", appProps)
                if (existing == null) put("parents", JSONArray().put(folderId))
            }

            val multipartBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addPart(
                    okhttp3.Headers.headersOf("Content-Type", "application/json; charset=UTF-8"),
                    metadata.toString().toRequestBody("application/json; charset=UTF-8".toMediaType())
                )
                .addPart(
                    okhttp3.Headers.headersOf("Content-Type", xlsxMime),
                    bytes.toRequestBody(xlsxMime.toMediaType())
                )
                .build()

            val targetUrl = if (existing != null) {
                "$baseUrl/upload/drive/v3/files/${existing.id}?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime,description,appProperties"
            } else {
                "$baseUrl/upload/drive/v3/files?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime,description,appProperties"
            }

            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .addHeader("Authorization", "Bearer $accessToken")
            val req = if (existing != null) reqBuilder.patch(multipartBody).build() else reqBuilder.post(multipartBody).build()

            onProgress(0.8f)
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throwMappedHttpError("Drive .xlsx upload", resp.code, body)
                }
                val obj = runCatching { JSONObject(body) }.getOrNull()
                    ?: throw DriveUploadException(resp.code, true, "Drive returned an unreadable confirmation response.")
                val confirmedId = obj.optString("id", "")
                if (confirmedId.isBlank()) {
                    throw DriveUploadException(resp.code, true, "Google Drive did not confirm an uploaded file ID.")
                }
                onProgress(1f)
                DriveXlsxUploadResult.Uploaded(
                    file = parseDriveFileItem(obj, defaultName = fileName, defaultMime = xlsxMime, defaultSize = bytes.size.toLong(), fallbackSha256 = sha256),
                    wasUpdated = existing != null
                )
            }
        }
    }

    suspend fun listXlsxBackups(
        accessToken: String,
        folderName: String = DriveFolderStructure.EXCEL_BACKUPS
    ): Result<List<DriveFileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            if (accessToken.isBlank()) throw DriveAuthException(401, "Google Drive authorization is missing.")
            val folderId = findFolderOnly(accessToken, folderName, null) ?: return@runCatching emptyList()
            val q = "'$folderId' in parents and trashed=false"
            val req = Request.Builder()
                .url("$baseUrl/drive/v3/files?q=${URLEncoder.encode(q, "UTF-8")}&orderBy=modifiedTime%20desc&fields=files(id,name,mimeType,size,modifiedTime,description,appProperties)")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throwMappedHttpError("Drive backup list", resp.code, body)
                val arr = JSONObject(body).optJSONArray("files") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        add(parseDriveFileItem(arr.getJSONObject(i)))
                    }
                }
            }
        }
    }

    suspend fun ensureFolderHierarchy(accessToken: String): Result<Map<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            if (accessToken.isBlank()) throw DriveAuthException(401, "Missing Google Drive authorization.")
            val backupsFolderId = findOrCreateFolder(accessToken, DriveFolderStructure.EXCEL_BACKUPS, null)
            val rootId = findOrCreateFolder(accessToken, DriveFolderStructure.ROOT, null)
            val map = mutableMapOf(
                DriveFolderStructure.EXCEL_BACKUPS to backupsFolderId,
                DriveFolderStructure.ROOT to rootId
            )
            for (sub in DriveFolderStructure.ALL_SUBFOLDERS) {
                map[sub] = findOrCreateFolder(accessToken, sub, rootId)
            }
            map
        }
    }

    private fun findFolderOnly(accessToken: String, name: String, parentId: String?): String? {
        val parentClause = if (parentId != null) " and '$parentId' in parents" else " and 'root' in parents"
        val query = "name='${name.replace("'", "\\'")}' and mimeType='$folderMime' and trashed=false$parentClause"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val listReq = Request.Builder()
            .url("$baseUrl/drive/v3/files?q=$encodedQ&fields=files(id,name)")
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()

        http.newCall(listReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throwMappedHttpError("Drive folder lookup", resp.code, body)
            val files = JSONObject(body).optJSONArray("files") ?: JSONArray()
            if (files.length() > 0) {
                return files.getJSONObject(0).getString("id")
            }
        }
        return null
    }

    private fun findOrCreateFolder(accessToken: String, name: String, parentId: String?): String {
        findFolderOnly(accessToken, name, parentId)?.let { return it }

        val meta = JSONObject().apply {
            put("name", name)
            put("mimeType", folderMime)
            if (parentId != null) put("parents", JSONArray().put(parentId))
        }
        val createReq = Request.Builder()
            .url("$baseUrl/drive/v3/files?fields=id")
            .addHeader("Authorization", "Bearer $accessToken")
            .post(meta.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        http.newCall(createReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throwMappedHttpError("Drive folder creation", resp.code, body)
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
            if (accessToken.isBlank()) throw DriveAuthException(401, "Missing Google Drive authorization.")
            onProgress(0.15f)
            val folders = ensureFolderHierarchy(accessToken).getOrThrow()
            val folderId = folders[folderName] ?: folders[DriveFolderStructure.ROOT]!!
            onProgress(0.35f)

            val existing = if (overwriteExistingByName) {
                findFileWithMetadataInFolder(accessToken, folderId, fileName)
            } else null

            val metadata = JSONObject().apply {
                put("name", fileName)
                put("mimeType", mimeType)
                if (description.isNotBlank()) put("description", description)
                if (existing == null) put("parents", JSONArray().put(folderId))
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
            val url = if (existing != null) {
                "$baseUrl/upload/drive/v3/files/${existing.id}?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime,description,appProperties"
            } else {
                "$baseUrl/upload/drive/v3/files?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime,description,appProperties"
            }

            val reqBuilder = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $accessToken")
            val req = if (existing != null) reqBuilder.patch(multipartBody).build() else reqBuilder.post(multipartBody).build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throwMappedHttpError("Drive upload", resp.code, body)
                }
                onProgress(1f)
                val obj = JSONObject(body)
                val confirmedId = obj.optString("id", "")
                if (confirmedId.isBlank()) {
                    throw DriveUploadException(resp.code, true, "Google Drive did not confirm file ID.")
                }
                parseDriveFileItem(obj, defaultName = fileName, defaultMime = mimeType, defaultSize = bytes.size.toLong())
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

    private fun findFileWithMetadataInFolder(
        accessToken: String,
        folderId: String,
        fileName: String
    ): DriveFileItem? {
        val q = "name='${fileName.replace("'", "\\'")}' and '$folderId' in parents and trashed=false"
        val req = Request.Builder()
            .url("$baseUrl/drive/v3/files?q=${URLEncoder.encode(q, "UTF-8")}&fields=files(id,name,mimeType,size,modifiedTime,description,appProperties)")
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throwMappedHttpError("Drive file lookup", resp.code, body)
            val arr = JSONObject(body).optJSONArray("files") ?: return null
            return if (arr.length() > 0) parseDriveFileItem(arr.getJSONObject(0)) else null
        }
    }

    private fun parseDriveFileItem(
        obj: JSONObject,
        defaultName: String = "",
        defaultMime: String = "",
        defaultSize: Long = 0L,
        fallbackSha256: String = ""
    ): DriveFileItem {
        val propsSha = obj.optJSONObject("appProperties")?.optString("sha256").orEmpty()
        val desc = obj.optString("description")
        val descSha = if (propsSha.isBlank() && desc.contains("SHA256:")) {
            desc.substringAfter("SHA256:").trim().take(64)
        } else {
            ""
        }
        return DriveFileItem(
            id = obj.getString("id"),
            name = obj.optString("name", defaultName),
            mimeType = obj.optString("mimeType", defaultMime),
            size = obj.optLong("size", defaultSize),
            modifiedTime = obj.optString("modifiedTime"),
            description = desc,
            sha256 = propsSha.ifBlank { descSha }.ifBlank { fallbackSha256 }
        )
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
                .url("$baseUrl/drive/v3/files?q=${URLEncoder.encode(q, "UTF-8")}&orderBy=modifiedTime%20desc&fields=files(id,name,mimeType,size,modifiedTime,description,appProperties)")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throwMappedHttpError("Drive folder listing", resp.code, body)
                val arr = JSONObject(body).optJSONArray("files") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        add(parseDriveFileItem(arr.getJSONObject(i)))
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
            if (accessToken.isBlank()) throw DriveAuthException(401, "Missing Google Drive authorization.")
            val req = Request.Builder()
                .url("$baseUrl/drive/v3/files/$fileId?alt=media")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throwMappedHttpError("Drive download", resp.code, body)
                body
            }
        }
    }

    companion object Helpers {
        fun isAuthFailure(t: Throwable?): Boolean = t is DriveAuthException
        fun isRetryableFailure(t: Throwable?): Boolean =
            t is IOException || (t is DriveUploadException && t.isRetryable)
    }
}
