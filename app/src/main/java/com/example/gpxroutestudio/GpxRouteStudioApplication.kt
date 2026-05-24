package com.example.gpxroutestudio

import android.app.Application
import org.osmdroid.config.Configuration
import java.io.File

class GpxRouteStudioApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // Configure osmdroid before any MapView is created.
        Configuration.getInstance().apply {
            // OSM tile policy requires a meaningful User-Agent (Decision 1).
            userAgentValue = packageName
            // Override default tile cache path to app-managed storage so that
            // Android's "Clear app data" wipes it correctly (Decision 7).
            osmdroidTileCache = File(cacheDir, "osmdroid")
        }
    }
}
