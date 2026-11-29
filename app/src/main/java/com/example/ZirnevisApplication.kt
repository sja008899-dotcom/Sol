package com.example

import android.app.Application
import com.example.zirnevis.data.ProjectStore
import com.example.zirnevis.device.DeviceHealthChecker
import com.example.zirnevis.device.ExportForegroundService
import com.example.zirnevis.media.OnDeviceSpeechTranscriber
import com.example.zirnevis.media.SubtitleBurnInExporter
import com.example.zirnevis.media.VoskModelManager
import com.example.zirnevis.translation.SubtitleTranslator

class AppContainer(application: Application) {
    val projectStore by lazy { ProjectStore(application) }
    val voskModelManager by lazy { VoskModelManager(application) }
    val speechTranscriber by lazy { OnDeviceSpeechTranscriber(application, voskModelManager) }
    val subtitleTranslator by lazy { SubtitleTranslator(application) }
    val exporter by lazy { SubtitleBurnInExporter(application) }
    val deviceHealthChecker by lazy { DeviceHealthChecker(application) }
}

class ZirnevisApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        ExportForegroundService.ensureChannel(this)
        container = AppContainer(this)
    }
}
