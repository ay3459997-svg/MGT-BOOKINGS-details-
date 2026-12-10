package com.example.domain

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.example.core.DateTimeUtils
import com.example.data.remote.AppwriteClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LocalBackupWriteResult(
    val savedFileName: String,
    val relativeFolder: String,
    val uriOrPath: String,
    val sizeBytes: Long
)

data class LocalBackupFileItem(
    val id: String,
    val fileName: String,
    val folderPath: String,
    val uriOrPath: String,
    val isContentUri: Boolean,
    val sizeBytes: Long,
    val modifiedAtMillis: Long
)

interface LocalBackupStorage {
    suspend fun saveXlsxBackup(
        dateKey: String,
        preferredFileName: String,
        bytes: ByteArray,
        safTreeUri: String = ""
    ): Result<LocalBackupWriteResult>

    suspend fun listBackups(safTreeUri: String = ""): List<LocalBackupFileItem>

    suspend fun readBackupBytes(item: LocalBackupFileItem): Result<ByteArray>
}

object LocalBackupNaming {
    fun relativeFolderForDate(dateKey: String): String {
        val (year, month) = DateTimeUtils.yearAndMonthFolderParts(dateKey)
        return "Documents/MG TRAVELS/Backups/$year/$month"
    }

    /**
     * Never overwrites or deletes existing backup files:
     * if [desiredName] exists in [existingNames], generates `name_HHmmss.xlsx`
     * (and `_2`, `_3`, ... if needed within the same second).
     */
    fun resolveNonOverwritingFileName(
        desiredName: String,
        existingNames: Set<String>,
        timestampMillis: Long = System.currentTimeMillis()
    ): String {
        if (desiredName !in existingNames) return desiredName
        val base = desiredName.removeSuffix(".xlsx")
        val stamp = SimpleDateFormat("HHmmss", Locale.ENGLISH).format(Date(timestampMillis))
        val candidate = "${base}_$stamp.xlsx"
        if (candidate !in existingNames) return candidate
        var counter = 2
        while (true) {
            val numbered = "${base}_${stamp}_$counter.xlsx"
            if (numbered !in existingNames) return numbered
            counter++
        }
    }
}

/**
 * Pure JVM / Directory-backed implementation (used on pre-API-29 devices and unit tests).
 * Guarantees non-overwriting and never auto-deletes any prior backup file.
 */
class DirectoryLocalBackupStorage(private val baseBackupsDir: File) : LocalBackupStorage {
    override suspend fun saveXlsxBackup(
        dateKey: String,
        preferredFileName: String,
        bytes: ByteArray,
        safTreeUri: String
    ): Result<LocalBackupWriteResult> = withContext(Dispatchers.IO) {
        runCatching {
            val (year, month) = DateTimeUtils.yearAndMonthFolderParts(dateKey)
            val targetDir = File(baseBackupsDir, "$year/$month").apply { mkdirs() }
            val existing = targetDir.listFiles()?.map { it.name }?.toSet().orEmpty()
            val finalName = LocalBackupNaming.resolveNonOverwritingFileName(preferredFileName, existing)
            val targetFile = File(targetDir, finalName)
            targetFile.writeBytes(bytes)
            if (!targetFile.exists() || targetFile.length() <= 0L) {
                throw IllegalStateException("Failed to verify written local backup file")
            }
            LocalBackupWriteResult(
                savedFileName = finalName,
                relativeFolder = "Documents/MG TRAVELS/Backups/$year/$month",
                uriOrPath = targetFile.absolutePath,
                sizeBytes = targetFile.length()
            )
        }
    }

    override suspend fun listBackups(safTreeUri: String): List<LocalBackupFileItem> = withContext(Dispatchers.IO) {
        if (!baseBackupsDir.exists()) return@withContext emptyList()
        baseBackupsDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".xlsx", ignoreCase = true) }
            .map { file ->
                val rel = file.parentFile?.relativeToOrNull(baseBackupsDir)?.path ?: ""
                LocalBackupFileItem(
                    id = "FILE:${file.absolutePath}",
                    fileName = file.name,
                    folderPath = if (rel.isBlank()) "MG TRAVELS/Backups" else "Documents/MG TRAVELS/Backups/$rel",
                    uriOrPath = file.absolutePath,
                    isContentUri = false,
                    sizeBytes = file.length(),
                    modifiedAtMillis = file.lastModified()
                )
            }
            .sortedByDescending { it.modifiedAtMillis }
            .toList()
    }

    override suspend fun readBackupBytes(item: LocalBackupFileItem): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching { File(item.uriOrPath).readBytes() }
    }
}

/**
 * Zero-permission Android Local Phone Backup storage saving into:
 * `Documents/MG TRAVELS/Backups/<Year>/<MonthName>/`
 * via optional SAF Tree URI and Android 10+ MediaStore Documents collection,
 * plus app-private mirror fallback for offline reliability across all API levels (24-36).
 */
class AndroidLocalBackupStorage(private val context: Context) : LocalBackupStorage {

    private val internalMirror = DirectoryLocalBackupStorage(File(context.filesDir, "MG TRAVELS/Backups"))

    override suspend fun saveXlsxBackup(
        dateKey: String,
        preferredFileName: String,
        bytes: ByteArray,
        safTreeUri: String
    ): Result<LocalBackupWriteResult> = withContext(Dispatchers.IO) {
        runCatching {
            val (year, month) = DateTimeUtils.yearAndMonthFolderParts(dateKey)
            val relPath = "${Environment.DIRECTORY_DOCUMENTS}/MG TRAVELS/Backups/$year/$month"

            // Always persist internal fallback copy as safety net (never overwrites)
            val mirrorRes = internalMirror.saveXlsxBackup(dateKey, preferredFileName, bytes).getOrThrow()

            // 1. If user granted a custom SAF folder (OpenDocumentTree), write there without overwriting
            if (safTreeUri.isNotBlank()) {
                val safWrite = writeToSafTree(Uri.parse(safTreeUri), year, month, preferredFileName, bytes)
                if (safWrite.isSuccess) return@runCatching safWrite.getOrThrow()
            }

            // 2. Android 10+ (API 29+): Write directly to public Documents/MG TRAVELS/Backups/<Year>/<Month>/ with zero storage permissions
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val mediaRes = writeToMediaStoreDocuments(relPath, year, month, preferredFileName, bytes)
                if (mediaRes.isSuccess) return@runCatching mediaRes.getOrThrow()
            }

            // Fallback on API 24-28 (without requesting dangerous WRITE_EXTERNAL_STORAGE)
            mirrorRes
        }
    }

    private fun writeToMediaStoreDocuments(
        relPath: String,
        year: String,
        month: String,
        desiredName: String,
        bytes: ByteArray
    ): Result<LocalBackupWriteResult> = runCatching {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri("external")

        // Check existing names in this exact Documents/MG TRAVELS/Backups/<Year>/<Month>/ folder so we NEVER overwrite
        val existingNames = mutableSetOf<String>()
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
        val selectionArgs = arrayOf("$relPath/", relPath)
        resolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                if (nameIdx >= 0) cursor.getString(nameIdx)?.let { existingNames += it }
            }
        }

        val finalName = LocalBackupNaming.resolveNonOverwritingFileName(desiredName, existingNames)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, finalName)
            put(MediaStore.MediaColumns.MIME_TYPE, AppwriteClient.XLSX_MIME)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IllegalStateException("MediaStore refused to create $finalName in $relPath")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("Unable to open output stream for $uri")
        } finally {
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        }

        LocalBackupWriteResult(
            savedFileName = finalName,
            relativeFolder = "Documents/MG TRAVELS/Backups/$year/$month",
            uriOrPath = uri.toString(),
            sizeBytes = bytes.size.toLong()
        )
    }

    private fun writeToSafTree(
        treeUri: Uri,
        year: String,
        month: String,
        desiredName: String,
        bytes: ByteArray
    ): Result<LocalBackupWriteResult> = runCatching {
        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        val yearDocUri = findOrCreateSubdir(treeUri, rootDocUri, year)
        val monthDocUri = findOrCreateSubdir(treeUri, yearDocUri, month)

        val existing = listChildNames(treeUri, monthDocUri)
        val finalName = LocalBackupNaming.resolveNonOverwritingFileName(desiredName, existing)
        val fileUri = DocumentsContract.createDocument(
            resolver, monthDocUri, AppwriteClient.XLSX_MIME, finalName
        ) ?: throw IllegalStateException("SAF could not create $finalName")

        resolver.openOutputStream(fileUri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: throw IllegalStateException("Unable to open SAF output stream")

        LocalBackupWriteResult(
            savedFileName = finalName,
            relativeFolder = "Documents/MG TRAVELS/Backups/$year/$month",
            uriOrPath = fileUri.toString(),
            sizeBytes = bytes.size.toLong()
        )
    }

    private fun findOrCreateSubdir(treeUri: Uri, parentDocUri: Uri, name: String): Uri {
        val resolver = context.contentResolver
        val parentId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { c ->
            val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (c.moveToNext()) {
                val cName = if (nameIdx >= 0) c.getString(nameIdx) else null
                val cMime = if (mimeIdx >= 0) c.getString(mimeIdx) else null
                if (cName == name && cMime == DocumentsContract.Document.MIME_TYPE_DIR && idIdx >= 0) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(idIdx))
                }
            }
        }
        return DocumentsContract.createDocument(
            resolver, parentDocUri, DocumentsContract.Document.MIME_TYPE_DIR, name
        ) ?: throw IllegalStateException("Failed to create folder $name")
    }

    private fun listChildNames(treeUri: Uri, parentDocUri: Uri): Set<String> {
        val resolver = context.contentResolver
        val parentId = DocumentsContract.getDocumentId(parentDocUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val names = mutableSetOf<String>()
        resolver.query(childrenUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            while (c.moveToNext()) {
                if (nameIdx >= 0) c.getString(nameIdx)?.let { names += it }
            }
        }
        return names
    }

    override suspend fun listBackups(safTreeUri: String): List<LocalBackupFileItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<LocalBackupFileItem>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val resolver = context.contentResolver
                val collection = MediaStore.Files.getContentUri("external")
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED
                )
                val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                val selectionArgs = arrayOf("${Environment.DIRECTORY_DOCUMENTS}/MG TRAVELS/Backups/%")
                resolver.query(collection, projection, selection, selectionArgs, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { c ->
                    val idIdx = c.getColumnIndex(MediaStore.MediaColumns._ID)
                    val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val relIdx = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val modIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    while (c.moveToNext()) {
                        val name = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else ""
                        if (!name.endsWith(".xlsx", ignoreCase = true)) continue
                        val id = if (idIdx >= 0) c.getLong(idIdx) else 0L
                        val uri = Uri.withAppendedPath(collection, id.toString())
                        items += LocalBackupFileItem(
                            id = "MS:$id",
                            fileName = name,
                            folderPath = if (relIdx >= 0) c.getString(relIdx).orEmpty().trimEnd('/') else "Documents/MG TRAVELS/Backups",
                            uriOrPath = uri.toString(),
                            isContentUri = true,
                            sizeBytes = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L,
                            modifiedAtMillis = if (modIdx >= 0) c.getLong(modIdx) * 1000L else 0L
                        )
                    }
                }
            }
        }
        val seenKeys = items.map { "${it.folderPath}/${it.fileName}" }.toSet()
        internalMirror.listBackups().forEach { internalItem ->
            val key = "${internalItem.folderPath}/${internalItem.fileName}"
            if (key !in seenKeys) items += internalItem
        }
        items.sortedByDescending { it.modifiedAtMillis }
    }

    override suspend fun readBackupBytes(item: LocalBackupFileItem): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            if (item.isContentUri) {
                context.contentResolver.openInputStream(Uri.parse(item.uriOrPath))?.use { it.readBytes() }
                    ?: throw IllegalStateException("Unable to read ${item.fileName}")
            } else {
                File(item.uriOrPath).readBytes()
            }
        }
    }
}
