package com.example.core

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
    val appwriteBucketId: String = "mg_travels_excel_backups",
    // Dual Independent Backup Settings & Live Status
    val autoLocalBackup: Boolean = true,
    val autoCloudBackup: Boolean = true,
    val localBackupStatus: String = "IDLE", // IDLE, SUCCESSFUL, FAILED
    val localBackupMessage: String = "",
    val lastLocalBackupTimeMillis: Long = 0L,
    val cloudBackupStatus: String = "IDLE", // IDLE, SUCCESSFUL, PENDING, FAILED
    val cloudBackupMessage: String = "",
    val lastCloudBackupTimeMillis: Long = 0L,
    val safBackupTreeUri: String = "",
    val lastSyncTimeMillis: Long = 0L,
    // Appearance & Localization
    val themeMode: String = "SYSTEM", // LIGHT, DARK, SYSTEM
    val languageCode: String = "en",
    // OpenStreetMap Endpoints
    val nominatimBaseUrl: String = "https://nominatim.openstreetmap.org",
    val osrmBaseUrl: String = "https://router.project-osrm.org",
    // Configurable Local Notification Timings (Non-AI)
    val dailySummaryNotifications: Boolean = true,
    val reminderHoursBefore: Int = 2,
    val expiryReminderDays: Int = 15
)

class SecurePreferences(private val context: Context) {

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, String::class.java)
    private val hashMapAdapter = moshi.adapter<Map<String, String>>(mapType)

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
        val APPWRITE_BUCKET_ID = stringPreferencesKey("appwrite_bucket_id")
        val AUTO_LOCAL_BACKUP = booleanPreferencesKey("auto_local_backup")
        val AUTO_CLOUD_BACKUP = booleanPreferencesKey("auto_cloud_backup")
        val LOCAL_BACKUP_STATUS = stringPreferencesKey("local_backup_status")
        val LOCAL_BACKUP_MESSAGE = stringPreferencesKey("local_backup_message")
        val LAST_LOCAL_BACKUP_TIME = longPreferencesKey("last_local_backup_time")
        val CLOUD_BACKUP_STATUS = stringPreferencesKey("cloud_backup_status")
        val CLOUD_BACKUP_MESSAGE = stringPreferencesKey("cloud_backup_message")
        val LAST_CLOUD_BACKUP_TIME = longPreferencesKey("last_cloud_backup_time")
        val SAF_BACKUP_TREE_URI = stringPreferencesKey("saf_backup_tree_uri")
        val CLOUD_UPLOADED_HASHES = stringPreferencesKey("appwrite_uploaded_hashes_json")
        val LOCAL_SAVED_HASHES = stringPreferencesKey("local_saved_hashes_json")
        val LAST_SYNC_TIME = longPreferencesKey("last_sync_time")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val NOMINATIM_URL = stringPreferencesKey("nominatim_url")
        val OSRM_URL = stringPreferencesKey("osrm_url")
        val DAILY_SUMMARY_NOTIFS = booleanPreferencesKey("daily_summary_notifs")
        val REMINDER_HOURS_BEFORE = intPreferencesKey("reminder_hours_before")
        val EXPIRY_REMINDER_DAYS = intPreferencesKey("expiry_reminder_days")
    }

    val stateFlow: Flow<AppPreferencesState> = context.dataStore.data.map { prefs ->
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
            appwriteDatabaseId = prefs[Keys.APPWRITE_DATABASE_ID].orEmpty().ifBlank { "mg_travels_db" },
            appwriteBucketId = prefs[Keys.APPWRITE_BUCKET_ID].orEmpty().ifBlank { "mg_travels_excel_backups" },
            autoLocalBackup = prefs[Keys.AUTO_LOCAL_BACKUP] ?: true,
            autoCloudBackup = prefs[Keys.AUTO_CLOUD_BACKUP] ?: true,
            localBackupStatus = prefs[Keys.LOCAL_BACKUP_STATUS] ?: "IDLE",
            localBackupMessage = prefs[Keys.LOCAL_BACKUP_MESSAGE] ?: "",
            lastLocalBackupTimeMillis = prefs[Keys.LAST_LOCAL_BACKUP_TIME] ?: 0L,
            cloudBackupStatus = prefs[Keys.CLOUD_BACKUP_STATUS] ?: "IDLE",
            cloudBackupMessage = prefs[Keys.CLOUD_BACKUP_MESSAGE] ?: "",
            lastCloudBackupTimeMillis = prefs[Keys.LAST_CLOUD_BACKUP_TIME] ?: 0L,
            safBackupTreeUri = prefs[Keys.SAF_BACKUP_TREE_URI] ?: "",
            lastSyncTimeMillis = prefs[Keys.LAST_SYNC_TIME] ?: 0L,
            themeMode = prefs[Keys.THEME_MODE] ?: "SYSTEM",
            languageCode = prefs[Keys.LANGUAGE_CODE] ?: "en",
            nominatimBaseUrl = prefs[Keys.NOMINATIM_URL] ?: "https://nominatim.openstreetmap.org",
            osrmBaseUrl = prefs[Keys.OSRM_URL] ?: "https://router.project-osrm.org",
            dailySummaryNotifications = prefs[Keys.DAILY_SUMMARY_NOTIFS] ?: true,
            reminderHoursBefore = prefs[Keys.REMINDER_HOURS_BEFORE] ?: 2,
            expiryReminderDays = prefs[Keys.EXPIRY_REMINDER_DAYS] ?: 15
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

    suspend fun saveAppwriteConfig(
        endpoint: String,
        projectId: String,
        databaseId: String,
        bucketId: String = "mg_travels_excel_backups"
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.APPWRITE_ENDPOINT] = endpoint.trim().ifBlank { "https://cloud.appwrite.io/v1" }
            prefs[Keys.APPWRITE_PROJECT_ID] = projectId.trim()
            prefs[Keys.APPWRITE_DATABASE_ID] = databaseId.trim().ifBlank { "mg_travels_db" }
            prefs[Keys.APPWRITE_BUCKET_ID] = bucketId.trim().ifBlank { "mg_travels_excel_backups" }
        }
    }

    suspend fun setLocalBackupStatus(status: String, message: String, timeMillis: Long? = null) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LOCAL_BACKUP_STATUS] = status
            prefs[Keys.LOCAL_BACKUP_MESSAGE] = message
            if (timeMillis != null && status == "SUCCESSFUL") {
                prefs[Keys.LAST_LOCAL_BACKUP_TIME] = timeMillis
            }
        }
    }

    suspend fun setCloudBackupStatus(status: String, message: String, timeMillis: Long? = null) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CLOUD_BACKUP_STATUS] = status
            prefs[Keys.CLOUD_BACKUP_MESSAGE] = message
            if (timeMillis != null && status == "SUCCESSFUL") {
                prefs[Keys.LAST_CLOUD_BACKUP_TIME] = timeMillis
            }
        }
    }

    suspend fun setBackupToggles(autoLocal: Boolean, autoCloud: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTO_LOCAL_BACKUP] = autoLocal
            prefs[Keys.AUTO_CLOUD_BACKUP] = autoCloud
        }
    }

    suspend fun setSafBackupTreeUri(uriString: String) {
        context.dataStore.edit { it[Keys.SAF_BACKUP_TREE_URI] = uriString }
    }

    suspend fun getCloudUploadedHash(periodKey: String): String {
        val raw = context.dataStore.data.first()[Keys.CLOUD_UPLOADED_HASHES] ?: "{}"
        return runCatching { hashMapAdapter.fromJson(raw)?.get(periodKey).orEmpty() }.getOrDefault("")
    }

    suspend fun recordCloudUploadedHash(periodKey: String, sha256: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CLOUD_UPLOADED_HASHES] ?: "{}"
            val map = runCatching { hashMapAdapter.fromJson(current)?.toMutableMap() }.getOrNull() ?: mutableMapOf()
            map[periodKey] = sha256
            prefs[Keys.CLOUD_UPLOADED_HASHES] = hashMapAdapter.toJson(map)
        }
    }

    suspend fun getLocalSavedHash(periodKey: String): String {
        val raw = context.dataStore.data.first()[Keys.LOCAL_SAVED_HASHES] ?: "{}"
        return runCatching { hashMapAdapter.fromJson(raw)?.get(periodKey).orEmpty() }.getOrDefault("")
    }

    suspend fun recordLocalSavedHash(periodKey: String, sha256: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.LOCAL_SAVED_HASHES] ?: "{}"
            val map = runCatching { hashMapAdapter.fromJson(current)?.toMutableMap() }.getOrNull() ?: mutableMapOf()
            map[periodKey] = sha256
            prefs[Keys.LOCAL_SAVED_HASHES] = hashMapAdapter.toJson(map)
        }
    }

    suspend fun setThemeMode(mode: String) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    suspend fun setLanguageCode(code: String) {
        context.dataStore.edit { it[Keys.LANGUAGE_CODE] = code }
    }

    suspend fun setMapProviders(nominatimUrl: String, osrmUrl: String) {
        context.dataStore.edit {
            it[Keys.NOMINATIM_URL] = nominatimUrl.trim().ifBlank { "https://nominatim.openstreetmap.org" }
            it[Keys.OSRM_URL] = osrmUrl.trim().ifBlank { "https://router.project-osrm.org" }
        }
    }

    suspend fun setReminderSettings(
        dailySummary: Boolean,
        hoursBefore: Int,
        expiryDays: Int
    ) {
        context.dataStore.edit {
            it[Keys.DAILY_SUMMARY_NOTIFS] = dailySummary
            it[Keys.REMINDER_HOURS_BEFORE] = hoursBefore.coerceIn(1, 72)
            it[Keys.EXPIRY_REMINDER_DAYS] = expiryDays.coerceIn(1, 90)
        }
    }

    suspend fun updateLastSyncTime(millis: Long) {
        context.dataStore.edit { it[Keys.LAST_SYNC_TIME] = millis }
    }
}
