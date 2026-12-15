package com.mgtravels.desktop.platform

import com.mgtravels.shared.core.DateTimeUtils
import com.mgtravels.shared.model.LocalBackupFileItem
import com.mgtravels.shared.model.LocalBackupNaming
import com.mgtravels.shared.model.LocalBackupStorage
import com.mgtravels.shared.model.LocalBackupWriteResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class WindowsLocalBackupStorage : LocalBackupStorage {

    override suspend fun saveXlsxBackup(
        dateKey: String,
        preferredFileName: String,
        bytes: ByteArray,
        customRootDir: String
    ): Result<LocalBackupWriteResult> = withContext(Dispatchers.IO) {
        runCatching {
            val (year, month) = DateTimeUtils.yearAndMonthFolderParts(dateKey)
            val root = WindowsPaths.documentsBackupsRoot(customRootDir)
            val targetDir = File(File(root, year), month).apply { mkdirs() }
            val existingNames = targetDir.listFiles()?.map { it.name }?.toSet().orEmpty()
            val finalName = LocalBackupNaming.resolveNonOverwritingFileName(preferredFileName, existingNames)
            val outFile = File(targetDir, finalName)
            outFile.writeBytes(bytes)
            LocalBackupWriteResult(
                savedFileName = finalName,
                relativeFolder = LocalBackupNaming.relativeFolderForDate(dateKey),
                uriOrPath = outFile.absolutePath,
                sizeBytes = outFile.length()
            )
        }
    }

    override suspend fun listBackups(customRootDir: String): List<LocalBackupFileItem> = withContext(Dispatchers.IO) {
        val root = WindowsPaths.documentsBackupsRoot(customRootDir)
        if (!root.exists()) return@withContext emptyList()
        val items = mutableListOf<LocalBackupFileItem>()
        root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".xlsx", ignoreCase = true) }
            .forEach { file ->
                val relFolder = file.parentFile?.relativeToOrNull(root)?.path?.replace('\\', '/').orEmpty()
                items += LocalBackupFileItem(
                    id = file.absolutePath,
                    fileName = file.name,
                    folderPath = if (relFolder.isBlank()) "Backups" else "Backups/$relFolder",
                    uriOrPath = file.absolutePath,
                    sizeBytes = file.length(),
                    modifiedAtMillis = file.lastModified()
                )
            }
        items.sortedByDescending { it.modifiedAtMillis }
    }

    override suspend fun readBackupBytes(item: LocalBackupFileItem): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            File(item.uriOrPath).readBytes()
        }
    }
}
