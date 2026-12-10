package com.example.core

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.util.UUID

private val Context.dataStore by preferencesDataStore(name = "mg_travels_secure_prefs")

data class AppPreferencesState(
    val isLoggedIn: Boolean = false,
    val accountId: String = "",
    val username: String = "",
    val email: String = "",
    val displayName: String = "",
    val currentSessionId: String = "",
    val deviceId: String = "",
    val authMode: String = "APPWRITE", // APPWRITE or OFFLINE_VAULT
    val appwriteEndpoint: String = "https://cloud.appwrite.io/v1",
    val appwriteProjectId: String = "",
    val appwriteDatabaseId: String = "mg_travels_db",
    val driveConnectedEmail: String = "",
    val driveAutoBackup: Boolean = true,
    val driveAutoUploadReports: Boolean = true,
    val driveBackupStatus: String = "NOT_CONNECTED", // NOT_CONNECTED, CONNECTED, UP_TO_DATE, QUEUED, UPLOADING, OFFLINE, NEEDS_RECONNECT, ERROR
    val driveStatusMessage: String = "",
    val lastSyncTimeMillis: Long = 0L,
    val lastBackupTimeMillis: Long = 0L,
    val themeMode: String = "SYSTEM", // LIGHT, DARK, SYSTEM
    val languageCode: String = "en",
    val nominatimBaseUrl: String = "https://nominatim.openstreetmap.org",
    val osrmBaseUrl: String = "https://router.project-osrm.org",
    val dailySummaryNotifications: Boolean = true,
    val expiryReminderDays: Int = 15
)

class SecurePreferences(private val context: Context) {

    private object Keys {
        val IS_LOGGED_IN = booleanPreferencesKey("is_logged_in")
        val ACCOUNT_ID = stringPreferencesKey("account_id")
        val USERNAME = stringPreferencesKey("username")
        val EMAIL = stringPreferencesKey("email")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val SESSION_ID = stringPreferencesKey("session_id")
        val ENCRYPTED_SESSION_TOKEN = stringPreferencesKey("enc_session_token")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val AUTH_MODE = stringPreferencesKey("auth_mode")
        val APPWRITE_ENDPOINT = stringPreferencesKey("appwrite_endpoint")
        val APPWRITE_PROJECT_ID = stringPreferencesKey("appwrite_project_id")
        val APPWRITE_DATABASE_ID = stringPreferencesKey("appwrite_database_id")
        val ENCRYPTED_DRIVE_TOKEN = stringPreferencesKey("enc_drive_token")
        val DRIVE_CONNECTED_EMAIL = stringPreferencesKey("drive_connected_email")
        val DRIVE_AUTO_BACKUP = booleanPreferencesKey("drive_auto_backup")
        val DRIVE_AUTO_UPLOAD_REPORTS = booleanPreferencesKey("drive_auto_upload_reports")
        val DRIVE_BACKUP_STATUS = stringPreferencesKey("drive_backup_status")
        val DRIVE_STATUS_MESSAGE = stringPreferencesKey("drive_status_message")
        val DRIVE_UPLOADED_HASHES = stringPreferencesKey("drive_uploaded_hashes_json")
        val LAST_SYNC_TIME = longPreferencesKey("last_sync_time")
        val LAST_BACKUP_TIME = longPreferencesKey("last_backup_time")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val NOMINATIM_URL = stringPreferencesKey("nominatim_url")
        val OSRM_URL = stringPreferencesKey("osrm_url")
        val DAILY_SUMMARY_NOTIFS = booleanPreferencesKey("daily_summary_notifs")
    }

    val stateFlow: Flow<AppPreferencesState> = context.dataStore.data.map { prefs ->
        val connectedEmail = prefs[Keys.DRIVE_CONNECTED_EMAIL] ?: ""
        val defaultDriveStatus = if (connectedEmail.isBlank()) "NOT_CONNECTED" else "CONNECTED"
        AppPreferencesState(
            isLoggedIn = prefs[Keys.IS_LOGGED_IN] ?: false,
            accountId = prefs[Keys.ACCOUNT_ID] ?: "",
            username = prefs[Keys.USERNAME] ?: "",
            email = prefs[Keys.EMAIL] ?: "",
            displayName = prefs[Keys.DISPLAY_NAME] ?: "",
            currentSessionId = prefs[Keys.SESSION_ID] ?: "",
            deviceId = prefs[Keys.DEVICE_ID] ?: "",
            authMode = prefs[Keys.AUTH_MODE] ?: "APPWRITE",
            appwriteEndpoint = prefs[Keys.APPWRITE_ENDPOINT] ?: "https://cloud.appwrite.io/v1",
            appwriteProjectId = prefs[Keys.APPWRITE_PROJECT_ID] ?: "",
            appwriteDatabaseId = prefs[Keys.APPWRITE_DATABASE_ID] ?: "mg_travels_db",
            driveConnectedEmail = connectedEmail,
            driveAutoBackup = prefs[Keys.DRIVE_AUTO_BACKUP] ?: true,
            driveAutoUploadReports = prefs[Keys.DRIVE_AUTO_UPLOAD_REPORTS] ?: true,
            driveBackupStatus = prefs[Keys.DRIVE_BACKUP_STATUS] ?: defaultDriveStatus,
            driveStatusMessage = prefs[Keys.DRIVE_STATUS_MESSAGE] ?: "",
            lastSyncTimeMillis = prefs[Keys.LAST_SYNC_TIME] ?: 0L,
            lastBackupTimeMillis = prefs[Keys.LAST_BACKUP_TIME] ?: 0L,
            themeMode = prefs[Keys.THEME_MODE] ?: "SYSTEM",
            languageCode = prefs[Keys.LANGUAGE_CODE] ?: "en",
            nominatimBaseUrl = prefs[Keys.NOMINATIM_URL] ?: "https://nominatim.openstreetmap.org",
            osrmBaseUrl = prefs[Keys.OSRM_URL] ?: "https://router.project-osrm.org",
            dailySummaryNotifications = prefs[Keys.DAILY_SUMMARY_NOTIFS] ?: true
        )
    }

    suspend fun getOrCreateDeviceId(): String {
        val current = context.dataStore.data.first()[Keys.DEVICE_ID]
        if (!current.isNullOrBlank()) return current
        val created = "AND-${UUID.randomUUID().toString().take(8).uppercase()}"
        context.dataStore.edit { it[Keys.DEVICE_ID] = created }
        return created
    }

    suspend fun saveSession(
        accountId: String,
        username: String,
        email: String,
        displayName: String,
        sessionId: String,
        sessionSecret: String,
        authMode: String
    ) {
        val encryptedToken = KeystoreCryptoManager.encryptLocalSecret(sessionSecret)
        val deviceId = getOrCreateDeviceId()
        context.dataStore.edit { prefs ->
            prefs[Keys.IS_LOGGED_IN] = true
            prefs[Keys.ACCOUNT_ID] = accountId
            prefs[Keys.USERNAME] = username
            prefs[Keys.EMAIL] = email
            prefs[Keys.DISPLAY_NAME] = displayName
            prefs[Keys.SESSION_ID] = sessionId
            prefs[Keys.ENCRYPTED_SESSION_TOKEN] = encryptedToken
            prefs[Keys.DEVICE_ID] = deviceId
            prefs[Keys.AUTH_MODE] = authMode
        }
    }

    suspend fun getDecryptedSessionToken(): String {
        val enc = context.dataStore.data.first()[Keys.ENCRYPTED_SESSION_TOKEN] ?: ""
        return KeystoreCryptoManager.decryptLocalSecret(enc)
    }

    suspend fun clearSession() {
        context.dataStore.edit { prefs ->
            prefs[Keys.IS_LOGGED_IN] = false
            prefs[Keys.SESSION_ID] = ""
            prefs[Keys.ENCRYPTED_SESSION_TOKEN] = ""
        }
    }

    suspend fun saveAppwriteConfig(endpoint: String, projectId: String, databaseId: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.APPWRITE_ENDPOINT] = endpoint.trim().ifBlank { "https://cloud.appwrite.io/v1" }
            prefs[Keys.APPWRITE_PROJECT_ID] = projectId.trim()
            prefs[Keys.APPWRITE_DATABASE_ID] = databaseId.trim().ifBlank { "mg_travels_db" }
        }
    }

    suspend fun saveDriveToken(email: String, accessToken: String) {
        val enc = KeystoreCryptoManager.encryptLocalSecret(accessToken)
        context.dataStore.edit { prefs ->
            prefs[Keys.DRIVE_CONNECTED_EMAIL] = email
            prefs[Keys.ENCRYPTED_DRIVE_TOKEN] = enc
            prefs[Keys.DRIVE_BACKUP_STATUS] = "CONNECTED"
            prefs[Keys.DRIVE_STATUS_MESSAGE] = ""
        }
    }

    suspend fun getDecryptedDriveToken(): String {
        val enc = context.dataStore.data.first()[Keys.ENCRYPTED_DRIVE_TOKEN] ?: ""
        return KeystoreCryptoManager.decryptLocalSecret(enc)
    }

    suspend fun clearDriveAuth() {
        context.dataStore.edit { prefs ->
            prefs[Keys.DRIVE_CONNECTED_EMAIL] = ""
            prefs[Keys.ENCRYPTED_DRIVE_TOKEN] = ""
            prefs[Keys.DRIVE_BACKUP_STATUS] = "NOT_CONNECTED"
            prefs[Keys.DRIVE_STATUS_MESSAGE] = ""
            prefs[Keys.DRIVE_UPLOADED_HASHES] = "{}"
        }
    }

    suspend fun setDriveStatus(status: String, message: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DRIVE_BACKUP_STATUS] = status
            prefs[Keys.DRIVE_STATUS_MESSAGE] = message
        }
    }

    suspend fun getUploadedFileHash(fileName: String): String {
        val raw = context.dataStore.data.first()[Keys.DRIVE_UPLOADED_HASHES] ?: "{}"
        return runCatching { JSONObject(raw).optString(fileName, "") }.getOrDefault("")
    }

    suspend fun recordUploadedFileHash(fileName: String, sha256: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.DRIVE_UPLOADED_HASHES] ?: "{}"
            val json = runCatching { JSONObject(current) }.getOrElse { JSONObject() }
            json.put(fileName, sha256)
            prefs[Keys.DRIVE_UPLOADED_HASHES] = json.toString()
        }
    }

    suspend fun setThemeMode(mode: String) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    suspend fun setLanguageCode(code: String) {
        context.dataStore.edit { it[Keys.LANGUAGE_CODE] = code }
    }

    suspend fun setDriveSettings(autoBackup: Boolean, autoUploadReports: Boolean) {
        context.dataStore.edit {
            it[Keys.DRIVE_AUTO_BACKUP] = autoBackup
            it[Keys.DRIVE_AUTO_UPLOAD_REPORTS] = autoUploadReports
        }
    }

    suspend fun setMapProviders(nominatimUrl: String, osrmUrl: String) {
        context.dataStore.edit {
            it[Keys.NOMINATIM_URL] = nominatimUrl.trim().ifBlank { "https://nominatim.openstreetmap.org" }
            it[Keys.OSRM_URL] = osrmUrl.trim().ifBlank { "https://router.project-osrm.org" }
        }
    }

    suspend fun setDailySummaryNotifications(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DAILY_SUMMARY_NOTIFS] = enabled }
    }

    suspend fun updateLastSyncTime(millis: Long) {
        context.dataStore.edit { it[Keys.LAST_SYNC_TIME] = millis }
    }

    suspend fun updateLastBackupTime(millis: Long) {
        context.dataStore.edit { it[Keys.LAST_BACKUP_TIME] = millis }
    }
}
