package com.mgtravels.desktop.platform

import java.io.File

object WindowsPaths {
    private val osName: String = System.getProperty("os.name").orEmpty()
    val isWindows: Boolean = osName.contains("Windows", ignoreCase = true)

    fun appDataDir(): File {
        val base = if (isWindows) {
            System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                ?: File(System.getProperty("user.home"), "AppData/Roaming").absolutePath
        } else {
            System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
                ?: File(System.getProperty("user.home"), ".local/share").absolutePath
        }
        return File(base, "MG TRAVELS").apply { mkdirs() }
    }

    fun localAppDataDir(): File {
        val base = if (isWindows) {
            System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
                ?: File(System.getProperty("user.home"), "AppData/Local").absolutePath
        } else {
            System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                ?: File(System.getProperty("user.home"), ".config").absolutePath
        }
        return File(base, "MG TRAVELS").apply { mkdirs() }
    }

    fun documentsBackupsRoot(customRootDir: String = ""): File {
        if (customRootDir.isNotBlank()) {
            return File(customRootDir).apply { mkdirs() }
        }
        val docsDir = File(System.getProperty("user.home"), "Documents")
        return File(docsDir, "MG TRAVELS/Backups").apply { mkdirs() }
    }

    fun databaseFile(): File = File(File(appDataDir(), "db").apply { mkdirs() }, "mg_travels_desktop.db")
    fun stagingReportsDir(): File = File(appDataDir(), "reports").apply { mkdirs() }
    fun receiptsDir(): File = File(appDataDir(), "receipts").apply { mkdirs() }
    fun configDir(): File = File(localAppDataDir(), "config").apply { mkdirs() }
    fun tileCacheDir(): File = File(localAppDataDir(), "osm_tiles").apply { mkdirs() }
}
