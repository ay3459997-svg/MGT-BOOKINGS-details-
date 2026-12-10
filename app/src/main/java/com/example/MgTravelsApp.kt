package com.example

import android.app.Application
import com.example.core.SecurePreferences
import com.example.data.local.MgTravelsDatabase
import com.example.data.remote.AppwriteClient
import com.example.data.remote.OsmMapsService
import com.example.data.repository.MgTravelsRepository
import com.example.domain.NotificationHelper
import com.example.domain.ReminderAndSyncWorker
import org.osmdroid.config.Configuration
import java.io.File

class MgTravelsApp : Application() {
    lateinit var database: MgTravelsDatabase
        private set
    lateinit var preferences: SecurePreferences
        private set
    lateinit var repository: MgTravelsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        Configuration.getInstance().apply {
            userAgentValue = "MGTravelsAndroid/1.0"
            osmdroidBasePath = File(filesDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid_tiles")
        }

        database = MgTravelsDatabase.getInstance(this)
        preferences = SecurePreferences(this)
        repository = MgTravelsRepository(
            context = this,
            db = database,
            prefs = preferences,
            appwrite = AppwriteClient(),
            osm = OsmMapsService()
        )

        NotificationHelper.ensureChannels(this)
        ReminderAndSyncWorker.schedule(this)
    }
}
