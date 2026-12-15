package com.mgtravels.desktop.platform

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class DesktopPreferencesState(
    val isLoggedIn: Boolean = false,
    val accountId: String = "",
    val username: String = "",
    val email: String = "",
    val displayName: String = "",
    val currentSessionId: String = "",
    val deviceId: String = "",
    val authMode: String = "APPWRITE",
    val appwriteEndpoint: String = "https://sgp.cloud.appwrite.io/v1",
    val appwriteProjectId: String = "6b1a8689001d0d790c48",
    val appwriteDatabaseId: String = "6b1aa182000c75d53cd8",
    val appwriteBucketId: String = "mg_travels_excel_backups",
    val autoLocalBackup: Boolean = true,
    val autoCloudBackup: Boolean = true,
    val localBackupStatus: String = "IDLE",
    val localBackupMessage: String = "",
    val lastLocalBackupTimeMillis: Long = 0L,
    val cloudBackupStatus: String = "IDLE",
    val cloudBackupMessage: String = "",
    val lastCloudBackupTimeMillis: Long = 0L,
    val customBackupDir: String = "",
    val lastSyncTimeMillis: Long = 0L,
    val themeMode: String = "LIGHT",
    val languageCode: String = "en",
    val nominatimBaseUrl: String = "https://nominatim.openstreetmap.org",
    val osrmBaseUrl: String = "https://router.project-osrm.org",
    val dailySummaryNotifications: Boolean = true,
    val reminderHoursBefore: Int = 2,
    val expiryReminderDays: Int = 15
)

private data class PersistedPrefsEnvelope(
    val state: DesktopPreferencesState = DesktopPreferencesState(),
    val encryptedSessionToken: String = "",
    val cloudUploadedHashes: Map<String, String> = emptyMap(),
    val localSavedHashes: Map<String, String> = emptyMap()
)

/**
 * Windows-compatible secure preferences & session token storage.
 * Uses Windows DPAPI (`Crypt32Util.cryptProtectData`) on Windows 10/11 to encrypt
 * the Appwrite session token under the current Windows user credentials,
 * with AES-256-GCM fallback on non-Windows JVM hosts (e.g. Linux CI tests).
 */
class WindowsSecurePrefs(
    private val configDir: File = WindowsPaths.configDir()
) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val envelopeAdapter = moshi.adapter(PersistedPrefsEnvelope::class.java)
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, String::class.java)
    private val prefsFile = File(configDir.apply { mkdirs() }, "mg_travels_prefs.json")
    private val keyFile = File(configDir, "desktop_vault.key")

    private val lock = Any()
    private var envelope: PersistedPrefsEnvelope = loadFromDisk()
    private val _stateFlow = MutableStateFlow(envelope.state)
    val stateFlow: Flow<DesktopPreferencesState> = _stateFlow.asStateFlow()

    private fun loadFromDisk(): PersistedPrefsEnvelope {
        if (!prefsFile.exists()) return PersistedPrefsEnvelope()
        return runCatching {
            envelopeAdapter.fromJson(prefsFile.readText(Charsets.UTF_8)) ?: PersistedPrefsEnvelope()
        }.getOrDefault(PersistedPrefsEnvelope())
    }

    private fun saveEnvelope(transform: (PersistedPrefsEnvelope) -> PersistedPrefsEnvelope) {
        synchronized(lock) {
            envelope = transform(envelope)
            prefsFile.parentFile?.mkdirs()
            prefsFile.writeText(envelopeAdapter.toJson(envelope), Charsets.UTF_8)
            _stateFlow.value = envelope.state
        }
    }

    fun currentState(): DesktopPreferencesState = synchronized(lock) { envelope.state }

    fun getOrCreateDeviceId(): String {
        val cur = currentState().deviceId
        if (cur.isNotBlank()) return cur
        val generated = "WIN-${UUID.randomUUID().toString().take(12).uppercase()}"
        saveEnvelope { it.copy(state = it.state.copy(deviceId = generated)) }
        return generated
    }

    fun saveSession(
        accountId: String,
        username: String,
        email: String,
        displayName: String,
        sessionId: String,
        sessionSecret: String,
        authMode: String
    ) {
        val encrypted = encryptSecret(sessionSecret)
        saveEnvelope { env ->
            env.copy(
                state = env.state.copy(
                    isLoggedIn = true,
                    accountId = accountId,
                    username = username,
                    email = email,
                    displayName = displayName,
                    currentSessionId = sessionId,
                    authMode = authMode
                ),
                encryptedSessionToken = encrypted
            )
        }
    }

    fun getDecryptedSessionToken(): String = synchronized(lock) {
        val raw = envelope.encryptedSessionToken
        if (raw.isBlank()) return@synchronized ""
        decryptSecret(raw)
    }

    fun clearSession() {
        saveEnvelope { env ->
            env.copy(
                state = env.state.copy(
                    isLoggedIn = false,
                    accountId = "",
                    currentSessionId = ""
                ),
                encryptedSessionToken = ""
            )
        }
    }

    fun saveAppwriteConfig(
        endpoint: String,
        projectId: String,
        databaseId: String,
        bucketId: String
    ) {
        saveEnvelope { env ->
            env.copy(
                state = env.state.copy(
                    appwriteEndpoint = endpoint.trim().ifBlank { "https://sgp.cloud.appwrite.io/v1" },
                    appwriteProjectId = projectId.trim().ifBlank { "6b1a8689001d0d790c48" },
                    appwriteDatabaseId = databaseId.trim().ifBlank { "6b1aa182000c75d53cd8" },
                    appwriteBucketId = bucketId.trim().ifBlank { "mg_travels_excel_backups" }
                )
            )
        }
    }

    fun setThemeMode(mode: String) {
        saveEnvelope { it.copy(state = it.state.copy(themeMode = mode)) }
    }

    fun setLanguage(code: String) {
        saveEnvelope { it.copy(state = it.state.copy(languageCode = code)) }
    }

    fun setBackupToggles(autoLocal: Boolean, autoCloud: Boolean) {
        saveEnvelope {
            it.copy(state = it.state.copy(autoLocalBackup = autoLocal, autoCloudBackup = autoCloud))
        }
    }

    fun setLocalBackupStatus(status: String, message: String, timeMillis: Long? = null) {
        saveEnvelope { env ->
            env.copy(
                state = env.state.copy(
                    localBackupStatus = status,
                    localBackupMessage = message,
                    lastLocalBackupTimeMillis = timeMillis ?: env.state.lastLocalBackupTimeMillis
                )
            )
        }
    }

    fun setCloudBackupStatus(status: String, message: String, timeMillis: Long? = null) {
        saveEnvelope { env ->
            env.copy(
                state = env.state.copy(
                    cloudBackupStatus = status,
                    cloudBackupMessage = message,
                    lastCloudBackupTimeMillis = timeMillis ?: env.state.lastCloudBackupTimeMillis
                )
            )
        }
    }

    fun setCustomBackupDir(path: String) {
        saveEnvelope { it.copy(state = it.state.copy(customBackupDir = path)) }
    }

    fun setReminderSettings(hoursBefore: Int, expiryDays: Int, dailySummary: Boolean) {
        saveEnvelope {
            it.copy(
                state = it.state.copy(
                    reminderHoursBefore = hoursBefore.coerceIn(1, 72),
                    expiryReminderDays = expiryDays.coerceIn(1, 90),
                    dailySummaryNotifications = dailySummary
                )
            )
        }
    }

    fun updateLastSyncTime(timeMillis: Long) {
        saveEnvelope { it.copy(state = it.state.copy(lastSyncTimeMillis = timeMillis)) }
    }

    fun getCloudUploadedHash(periodKey: String): String = synchronized(lock) {
        envelope.cloudUploadedHashes[periodKey].orEmpty()
    }

    fun recordCloudUploadedHash(periodKey: String, sha256: String) {
        saveEnvelope { env ->
            env.copy(cloudUploadedHashes = env.cloudUploadedHashes + (periodKey to sha256))
        }
    }

    fun getLocalSavedHash(periodKey: String): String = synchronized(lock) {
        envelope.localSavedHashes[periodKey].orEmpty()
    }

    fun recordLocalSavedHash(periodKey: String, sha256: String) {
        saveEnvelope { env ->
            env.copy(localSavedHashes = env.localSavedHashes + (periodKey to sha256))
        }
    }

    private fun encryptSecret(plainText: String): String {
        if (plainText.isBlank()) return ""
        val bytes = plainText.toByteArray(Charsets.UTF_8)
        if (WindowsPaths.isWindows) {
            runCatching {
                val protected = Crypt32Util.cryptProtectData(bytes)
                return "DPAPI:${Base64.getEncoder().encodeToString(protected)}"
            }
        }
        val key = getOrCreateAesKey()
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val enc = cipher.doFinal(bytes)
        val combined = iv + enc
        return "AES:${Base64.getEncoder().encodeToString(combined)}"
    }

    private fun decryptSecret(stored: String): String {
        if (stored.isBlank()) return ""
        return runCatching {
            when {
                stored.startsWith("DPAPI:") && WindowsPaths.isWindows -> {
                    val raw = Base64.getDecoder().decode(stored.removePrefix("DPAPI:"))
                    Crypt32Util.cryptUnprotectData(raw).toString(Charsets.UTF_8)
                }
                stored.startsWith("AES:") -> {
                    val raw = Base64.getDecoder().decode(stored.removePrefix("AES:"))
                    if (raw.size <= 12) return ""
                    val iv = raw.copyOfRange(0, 12)
                    val enc = raw.copyOfRange(12, raw.size)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(128, iv))
                    cipher.doFinal(enc).toString(Charsets.UTF_8)
                }
                else -> ""
            }
        }.getOrDefault("")
    }

    private fun getOrCreateAesKey(): SecretKeySpec {
        val bytes = if (keyFile.exists()) {
            runCatching { Base64.getDecoder().decode(keyFile.readText().trim()) }.getOrNull()
        } else null
        val valid = if (bytes != null && bytes.size == 32) {
            bytes
        } else {
            ByteArray(32).also { SecureRandom().nextBytes(it) }.also { created ->
                keyFile.parentFile?.mkdirs()
                keyFile.writeText(Base64.getEncoder().encodeToString(created))
                keyFile.setReadable(false, false)
                keyFile.setReadable(true, true)
                keyFile.setWritable(false, false)
                keyFile.setWritable(true, true)
            }
        }
        return SecretKeySpec(valid, "AES")
    }
}
