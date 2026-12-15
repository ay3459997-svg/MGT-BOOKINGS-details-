package com.mgtravels.desktop.platform

import com.mgtravels.shared.domain.WhatsAppMessageBuilder
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.FilenameFilter
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URI
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.UIManager

object DesktopPlatformServices {
    private var trayIcon: TrayIcon? = null

    fun ensureSystemTray() {
        if (trayIcon != null || GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) return
        runCatching {
            val stream = DesktopPlatformServices::class.java.getResourceAsStream("/images/mg_travels_logo.png") ?: return
            val image = ImageIO.read(stream) ?: return
            val icon = TrayIcon(image, "MG TRAVELS").apply {
                isImageAutoSize = true
            }
            SystemTray.getSystemTray().add(icon)
            trayIcon = icon
        }
    }

    fun showDesktopNotification(title: String, message: String) {
        if (GraphicsEnvironment.isHeadless()) return
        ensureSystemTray()
        runCatching {
            trayIcon?.displayMessage(title, message, TrayIcon.MessageType.INFO)
        }
    }

    fun isNetworkAvailable(endpointUrl: String = "https://sgp.cloud.appwrite.io/v1"): Boolean {
        val hasInterface = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().any { nif ->
                nif.isUp && !nif.isLoopback && !nif.isVirtual
            }
        }.getOrDefault(false)
        if (!hasInterface) return false
        val host = runCatching { URI(endpointUrl).host }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "sgp.cloud.appwrite.io"
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, 443), 2500)
                true
            }
        }.getOrDefault(true)
    }

    fun openUrl(url: String): Boolean = runCatching {
        if (GraphicsEnvironment.isHeadless() || !Desktop.isDesktopSupported()) return false
        Desktop.getDesktop().browse(URI(url))
        true
    }.getOrDefault(false)

    fun openWhatsApp(rawPhone: String, message: String): Boolean {
        val url = WhatsAppMessageBuilder.buildWhatsAppUrl(rawPhone, message)
        return openUrl(url)
    }

    fun copyToClipboard(text: String) {
        if (GraphicsEnvironment.isHeadless()) return
        runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        }
    }

    fun openFile(file: File): Boolean = runCatching {
        if (GraphicsEnvironment.isHeadless() || !Desktop.isDesktopSupported() || !file.exists()) return false
        Desktop.getDesktop().open(file)
        true
    }.getOrDefault(false)

    fun revealFolder(fileOrDir: File): Boolean = runCatching {
        val target = if (fileOrDir.isDirectory) fileOrDir else (fileOrDir.parentFile ?: fileOrDir)
        if (GraphicsEnvironment.isHeadless() || !Desktop.isDesktopSupported() || !target.exists()) return false
        Desktop.getDesktop().open(target)
        true
    }.getOrDefault(false)

    fun pickXlsxFile(): File? {
        if (GraphicsEnvironment.isHeadless()) return null
        return runCatching {
            val dialog = FileDialog(null as Frame?, "Select MG TRAVELS Excel Backup (.xlsx)", FileDialog.LOAD).apply {
                filenameFilter = FilenameFilter { _, name -> name.endsWith(".xlsx", ignoreCase = true) }
                isVisible = true
            }
            val dir = dialog.directory
            val file = dialog.file
            if (dir != null && file != null) File(dir, file) else null
        }.getOrNull()
    }

    fun pickSaveXlsxLocation(suggestedName: String): File? {
        if (GraphicsEnvironment.isHeadless()) return null
        return runCatching {
            val dialog = FileDialog(null as Frame?, "Save Excel File", FileDialog.SAVE).apply {
                file = suggestedName
                isVisible = true
            }
            val dir = dialog.directory
            val file = dialog.file
            if (dir != null && file != null) {
                val finalName = if (file.endsWith(".xlsx", ignoreCase = true)) file else "$file.xlsx"
                File(dir, finalName)
            } else null
        }.getOrNull()
    }

    fun pickDirectory(currentDir: String): File? {
        if (GraphicsEnvironment.isHeadless()) return null
        return runCatching {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
            val chooser = JFileChooser(currentDir.takeIf { it.isNotBlank() }?.let { File(it) } ?: WindowsPaths.documentsBackupsRoot()).apply {
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                dialogTitle = "Select Local Backup Folder"
            }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                chooser.selectedFile
            } else null
        }.getOrNull()
    }

    fun deviceName(): String {
        val host = runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull().orEmpty()
        return if (host.isNotBlank()) host else "Windows PC"
    }

    fun osDescription(): String {
        val name = System.getProperty("os.name").orEmpty().ifBlank { "Windows" }
        val ver = System.getProperty("os.version").orEmpty()
        return "$name $ver".trim()
    }
}
