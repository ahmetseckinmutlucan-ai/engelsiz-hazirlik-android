package com.engelsizhazirlik.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.engelsizhazirlik.app.data.local.SampleBookSeeder
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class EngelsizHazirlikApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var sampleBookSeeder: SampleBookSeeder

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Mandatory pdfbox-android resource initialization before any PDF operations.
        PDFBoxResourceLoader.init(applicationContext)

        // Idempotent seeding of the 5-question Turkish & Math demo test on first launch.
        appScope.launch {
            runCatching { sampleBookSeeder.seedIfNeeded() }
        }
    }
}
